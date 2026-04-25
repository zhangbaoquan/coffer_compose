package com.example.coffer

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.SamplerConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File

/**
 * ChatViewModel - 管理 Gemma 4 E4B 模型的加载、对话和 UI 状态
 *
 * 核心职责：
 * 1. 在后台线程初始化 LiteRT-LM Engine（避免阻塞 UI）
 * 2. 管理 Conversation 生命周期
 * 3. 通过 Flow 实现流式输出（打字机效果）
 * 4. 维护消息列表状态
 */
class ChatViewModel(application: Application) : AndroidViewModel(application) {

    companion object {
        private const val MODEL_FILENAME = "gemma-4-E4B-it.litertlm"
    }

    // ============ UI 状态 ============

    /** 聊天会话列表 */
    private val _sessions = MutableStateFlow<List<ChatSession>>(listOf(ChatSession()))
    val sessions: StateFlow<List<ChatSession>> = _sessions.asStateFlow()

    /** 当前选中的会话 ID */
    private val _currentSessionId = MutableStateFlow(_sessions.value.first().id)
    val currentSessionId: StateFlow<String> = _currentSessionId.asStateFlow()

    /** 当前会话的聊天消息列表（动态派生） */
    val messages: StateFlow<List<ChatMessage>> = combine(_sessions, _currentSessionId) { sessionList, id ->
        sessionList.find { it.id == id }?.messages ?: emptyList()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /** 模型是否已加载完成 */
    private val _isModelReady = MutableStateFlow(false)
    val isModelReady: StateFlow<Boolean> = _isModelReady.asStateFlow()

    /** 模型加载进度文本 */
    private val _loadingStatus = MutableStateFlow("正在初始化模型...")
    val loadingStatus: StateFlow<String> = _loadingStatus.asStateFlow()

    /** AI 是否正在生成回复 */
    private val _isGenerating = MutableStateFlow(false)
    val isGenerating: StateFlow<Boolean> = _isGenerating.asStateFlow()

    /** 错误信息 */
    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    // ============ LiteRT-LM 引擎 ============

    private var engine: Engine? = null
    private var conversation: Conversation? = null

    init {
        initializeModel()
    }

    private fun getConversationConfig() = ConversationConfig(
        systemInstruction = Contents.of("你是一个乐于助人的中文AI助手，名叫 Gemma。请用简洁友好的中文回答用户的问题。"),
        samplerConfig = SamplerConfig(
            topK = 40,
            topP = 0.95,
            temperature = 0.8,
        ),
    )

    /**
     * 在后台协程中初始化 LiteRT-LM Engine
     * 加载模型文件，创建对话实例
     */
    private fun initializeModel() {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val context = getApplication<Application>()
                val modelFile = File(context.filesDir, MODEL_FILENAME)

                // 检查模型文件是否存在
                if (!modelFile.exists()) {
                    _errorMessage.value = "模型文件不存在: ${modelFile.absolutePath}\n请通过 adb 将模型推送到设备"
                    _loadingStatus.value = "模型文件缺失"
                    return@launch
                }

                _loadingStatus.value = "正在加载 Gemma 4 E4B 模型..."

                // 删除旧的 xnnpack cache 文件（避免缓存损坏导致崩溃）
                context.filesDir.listFiles()?.filter {
                    it.name.startsWith(MODEL_FILENAME) && it.name.contains("xnnpack_cache")
                }?.forEach { it.delete() }

                // 1. 配置 Engine（视觉后端必须用 GPU，CPU ViT 有已知的 SIGSEGV 崩溃）
                val engineConfig = EngineConfig(
                    modelPath = modelFile.absolutePath,
                    backend = Backend.CPU(),
                    visionBackend = Backend.GPU(), // 多模态视觉处理使用 GPU
                    cacheDir = context.cacheDir.absolutePath,
                )

                // 2. 创建并初始化 Engine（耗时操作）
                val newEngine = Engine(engineConfig)
                _loadingStatus.value = "正在初始化推理引擎（约需 10-30 秒）..."
                newEngine.initialize()
                engine = newEngine

                // 3. 创建 Conversation
                conversation = newEngine.createConversation(getConversationConfig())

                _isModelReady.value = true
                _loadingStatus.value = "模型加载完成！"

            } catch (e: Exception) {
                _errorMessage.value = "模型加载失败: ${e.message}"
                _loadingStatus.value = "加载失败"
            }
        }
    }

    /**
     * 发送用户消息并获取 AI 流式回复
     *
     * @param userText 用户输入的文本
     * @param imageUri 用户选择的图片 (可选)
     */
    fun sendMessage(userText: String, imageUri: android.net.Uri? = null) {
        if ((userText.isBlank() && imageUri == null) || _isGenerating.value) return

        val currentConversation = conversation ?: return

        viewModelScope.launch(Dispatchers.IO) {
            val sessionList = _sessions.value
            val currentId = _currentSessionId.value
            val sessionIndex = sessionList.indexOfFirst { it.id == currentId }
            if (sessionIndex == -1) return@launch
            
            val session = sessionList[sessionIndex]
            
            // 自动更新标题
            val newTitle = if (session.messages.isEmpty()) {
                userText.take(10) + if (userText.length > 10) "..." else ""
            } else {
                session.title
            }

            // 1. 添加用户消息到列表
            var currentMessages = session.messages + ChatMessage(text = userText, isUser = true, imageUri = imageUri)
            
            // 2. 添加一个空的 AI 消息占位符（用于流式填充）
            val aiMessageIndex = currentMessages.size
            currentMessages = currentMessages + ChatMessage(text = "", isUser = false)
            
            // 更新 session 列表
            _sessions.value = sessionList.toMutableList().apply {
                this[sessionIndex] = session.copy(title = newTitle, messages = currentMessages)
            }

            _isGenerating.value = true

            try {
                // 3. 准备消息体（支持多模态图片+文本）
                val responseBuilder = StringBuilder()
                val flow = if (imageUri != null) {
                    val tempFilePath = resizeImageAndSaveToFile(imageUri)
                    if (tempFilePath != null) {
                        val contents = com.google.ai.edge.litertlm.Contents.of(
                            com.google.ai.edge.litertlm.Content.ImageFile(tempFilePath),
                            com.google.ai.edge.litertlm.Content.Text(userText)
                        )
                        currentConversation.sendMessageAsync(contents)
                    } else {
                        currentConversation.sendMessageAsync(userText)
                    }
                } else {
                    currentConversation.sendMessageAsync(userText)
                }

                flow.catch { e ->
                        _errorMessage.value = "生成回复出错: ${e.message}"
                        _isGenerating.value = false
                    }
                    .collect { partialMessage ->
                        responseBuilder.append(partialMessage.toString())
                        
                        // 更新 AI 消息内容（实现打字机效果）
                        val latestSessionList = _sessions.value
                        val latestIndex = latestSessionList.indexOfFirst { it.id == currentId }
                        if (latestIndex != -1) {
                            val latestSession = latestSessionList[latestIndex]
                            val updatedMessages = latestSession.messages.toMutableList()
                            updatedMessages[aiMessageIndex] = ChatMessage(
                                text = responseBuilder.toString(),
                                isUser = false,
                            )
                            _sessions.value = latestSessionList.toMutableList().apply {
                                this[latestIndex] = latestSession.copy(messages = updatedMessages)
                            }
                        }
                    }

            } catch (e: Exception) {
                _errorMessage.value = "发送消息失败: ${e.message}"
            } finally {
                _isGenerating.value = false
            }
        }
    }

    /** 开始新对话 */
    fun startNewChat() {
        if (isGenerating.value) return
        
        viewModelScope.launch(Dispatchers.IO) {
            conversation?.close()
            conversation = engine?.createConversation(getConversationConfig())
            
            val newSession = ChatSession()
            _sessions.value = listOf(newSession) + _sessions.value
            _currentSessionId.value = newSession.id
            clearError()
        }
    }

    /** 切换历史对话 */
    fun switchSession(sessionId: String) {
        if (isGenerating.value) return
        if (_currentSessionId.value == sessionId) return
        
        _currentSessionId.value = sessionId
        clearError()
        
        viewModelScope.launch(Dispatchers.IO) {
            conversation?.close()
            conversation = engine?.createConversation(getConversationConfig())
        }
    }

    /**
     * 清除错误信息
     */
    fun clearError() {
        _errorMessage.value = null
    }

    /**
     * 释放 LiteRT-LM 资源
     */
    override fun onCleared() {
        super.onCleared()
        try {
            conversation?.close()
            engine?.close()
        } catch (e: Exception) {
            // 忽略关闭时的异常
        }
    }

    /** 压缩图片并保存到缓存文件，返回文件绝对路径 */
    private fun resizeImageAndSaveToFile(uri: android.net.Uri): String? {
        return try {
            val context = getApplication<Application>()
            val options = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { 
                android.graphics.BitmapFactory.decodeStream(it, null, options) 
            }
            
            val maxDimen = 512
            var inSampleSize = 1
            if (options.outHeight > maxDimen || options.outWidth > maxDimen) {
                val halfHeight = options.outHeight / 2
                val halfWidth = options.outWidth / 2
                while (halfHeight / inSampleSize >= maxDimen && halfWidth / inSampleSize >= maxDimen) {
                    inSampleSize *= 2
                }
            }

            val decodeOptions = android.graphics.BitmapFactory.Options().apply { this.inSampleSize = inSampleSize }
            val bitmap = context.contentResolver.openInputStream(uri)?.use { 
                android.graphics.BitmapFactory.decodeStream(it, null, decodeOptions) 
            } ?: return null

            val tempFile = java.io.File(context.cacheDir, "temp_upload_image.jpg")
            java.io.FileOutputStream(tempFile).use { out ->
                bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 80, out)
            }
            bitmap.recycle()
            tempFile.absolutePath
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }
}
