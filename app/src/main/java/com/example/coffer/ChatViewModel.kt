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
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch
import java.io.File

/**
 * ChatViewModel - 管理 Gemma 4 E2B 模型的加载、对话和 UI 状态
 *
 * 核心职责：
 * 1. 在后台线程初始化 LiteRT-LM Engine（避免阻塞 UI）
 * 2. 管理 Conversation 生命周期
 * 3. 通过 Flow 实现流式输出（打字机效果）
 * 4. 维护消息列表状态
 */
class ChatViewModel(application: Application) : AndroidViewModel(application) {

    companion object {
        private const val MODEL_FILENAME = "gemma-4-E2B-it.litertlm"
    }

    // ============ UI 状态 ============

    /** 聊天消息列表 */
    private val _messages = MutableStateFlow<List<ChatMessage>>(emptyList())
    val messages: StateFlow<List<ChatMessage>> = _messages.asStateFlow()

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

                _loadingStatus.value = "正在加载 Gemma 4 E2B 模型..."

                // 删除旧的 xnnpack cache 文件（避免缓存损坏导致崩溃）
                context.filesDir.listFiles()?.filter {
                    it.name.startsWith(MODEL_FILENAME) && it.name.contains("xnnpack_cache")
                }?.forEach { it.delete() }

                // 1. 配置 Engine
                val engineConfig = EngineConfig(
                    modelPath = modelFile.absolutePath,
                    backend = Backend.CPU(), // 先用 CPU 确保兼容性
                    cacheDir = context.cacheDir.absolutePath, // 使用 cacheDir 存放 xnnpack 缓存
                )

                // 2. 创建并初始化 Engine（耗时操作）
                val newEngine = Engine(engineConfig)
                _loadingStatus.value = "正在初始化推理引擎（约需 10-30 秒）..."
                newEngine.initialize()
                engine = newEngine

                // 3. 创建 Conversation
                val conversationConfig = ConversationConfig(
                    systemInstruction = Contents.of("你是一个乐于助人的中文AI助手，名叫 Gemma。请用简洁友好的中文回答用户的问题。"),
                    samplerConfig = SamplerConfig(
                        topK = 40,
                        topP = 0.95,
                        temperature = 0.8,
                    ),
                )
                conversation = newEngine.createConversation(conversationConfig)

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
     */
    fun sendMessage(userText: String) {
        if (userText.isBlank() || _isGenerating.value) return

        val currentConversation = conversation ?: return

        viewModelScope.launch(Dispatchers.IO) {
            // 1. 添加用户消息到列表
            _messages.value = _messages.value + ChatMessage(
                text = userText,
                isUser = true,
            )

            // 2. 添加一个空的 AI 消息占位符（用于流式填充）
            val aiMessageIndex = _messages.value.size
            _messages.value = _messages.value + ChatMessage(
                text = "",
                isUser = false,
            )

            _isGenerating.value = true

            try {
                // 3. 通过 Flow 发送消息并流式接收回复
                val responseBuilder = StringBuilder()
                currentConversation.sendMessageAsync(userText)
                    .catch { e ->
                        _errorMessage.value = "生成回复出错: ${e.message}"
                        _isGenerating.value = false
                    }
                    .collect { partialMessage ->
                        responseBuilder.append(partialMessage.toString())
                        // 更新 AI 消息内容（实现打字机效果）
                        val updatedMessages = _messages.value.toMutableList()
                        updatedMessages[aiMessageIndex] = ChatMessage(
                            text = responseBuilder.toString(),
                            isUser = false,
                        )
                        _messages.value = updatedMessages
                    }

            } catch (e: Exception) {
                _errorMessage.value = "发送消息失败: ${e.message}"
            } finally {
                _isGenerating.value = false
            }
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
}
