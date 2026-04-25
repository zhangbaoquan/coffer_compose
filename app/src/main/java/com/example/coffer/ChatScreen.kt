package com.example.coffer

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.rememberDrawerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import coil.compose.AsyncImage
import androidx.compose.ui.layout.ContentScale
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.tooling.preview.Preview

/**
 * Gemma 4 E4B 聊天界面
 *
 * 包含：
 * - 顶部标题栏
 * - 消息列表（支持流式显示）
 * - 底部输入区域
 * - 模型加载状态提示
 */
@Composable
fun ChatScreen(viewModel: ChatViewModel) {
    val sessions by viewModel.sessions.collectAsState()
    val currentSessionId by viewModel.currentSessionId.collectAsState()
    val messages by viewModel.messages.collectAsState()
    val isModelReady by viewModel.isModelReady.collectAsState()
    val loadingStatus by viewModel.loadingStatus.collectAsState()
    val isGenerating by viewModel.isGenerating.collectAsState()
    val errorMessage by viewModel.errorMessage.collectAsState()

    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val coroutineScope = rememberCoroutineScope()

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(
                drawerContainerColor = Color(0xFF1A1A2E),
                drawerContentColor = Color.White
            ) {
                Spacer(modifier = Modifier.height(16.dp))
                // 新建对话按钮
                NavigationDrawerItem(
                    icon = { Icon(Icons.Default.Add, contentDescription = "New Chat") },
                    label = { Text("新的对话") },
                    selected = false,
                    onClick = {
                        viewModel.startNewChat()
                        coroutineScope.launch { drawerState.close() }
                    },
                    modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding),
                    colors = NavigationDrawerItemDefaults.colors(
                        unselectedContainerColor = Color(0xFF2A2A3E),
                        unselectedIconColor = Color.White,
                        unselectedTextColor = Color.White
                    )
                )
                
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = "历史记录",
                    color = Color(0xFF8E99A4),
                    fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 28.dp, vertical = 8.dp)
                )
                
                // 会话列表
                LazyColumn {
                    items(sessions) { session ->
                        NavigationDrawerItem(
                            label = { 
                                Text(
                                    text = session.title,
                                    maxLines = 1,
                                    color = if (session.id == currentSessionId) Color(0xFF4FC3F7) else Color.White
                                ) 
                            },
                            selected = session.id == currentSessionId,
                            onClick = {
                                viewModel.switchSession(session.id)
                                coroutineScope.launch { drawerState.close() }
                            },
                            modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding),
                            colors = NavigationDrawerItemDefaults.colors(
                                selectedContainerColor = Color(0xFF2A2A3E),
                                unselectedContainerColor = Color.Transparent
                            )
                        )
                    }
                }
            }
        }
    ) {
        ChatScreenContent(
            messages = messages,
            isModelReady = isModelReady,
            loadingStatus = loadingStatus,
            isGenerating = isGenerating,
            errorMessage = errorMessage,
            onClearError = { viewModel.clearError() },
            onSend = { text, uri -> viewModel.sendMessage(text, uri) },
            onMenuClick = { coroutineScope.launch { drawerState.open() } }
        )
    }
}

@Composable
fun ChatScreenContent(
    messages: List<ChatMessage>,
    isModelReady: Boolean,
    loadingStatus: String,
    isGenerating: Boolean,
    errorMessage: String?,
    onClearError: () -> Unit,
    onSend: (String, android.net.Uri?) -> Unit,
    onMenuClick: () -> Unit = {}
) {
    val snackbarHostState = remember { SnackbarHostState() }
    val listState = rememberLazyListState()

    // 新消息时自动滚动到底部
    LaunchedEffect(messages.size, messages.lastOrNull()?.text) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.size - 1)
        }
    }

    // 显示错误信息
    LaunchedEffect(errorMessage) {
        errorMessage?.let {
            snackbarHostState.showSnackbar(it)
            onClearError()
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        containerColor = Color(0xFF0F0F1A),
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
        ) {
            // ===== 顶部标题栏 =====
            HeaderBar(onMenuClick = onMenuClick)

            // ===== 消息列表 =====
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // 模型加载状态提示
                if (!isModelReady) {
                    item {
                        LoadingCard(statusText = loadingStatus)
                    }
                }

                // 空状态欢迎语
                if (isModelReady && messages.isEmpty()) {
                    item {
                        WelcomeCard()
                    }
                }

                // 聊天消息
                items(messages) { message ->
                    MessageBubble(message = message)
                }

                // AI 正在生成的指示器
                if (isGenerating) {
                    item {
                        Spacer(modifier = Modifier.height(4.dp))
                    }
                }
            }

            // ===== 底部输入区域 =====
            InputBar(
                isModelReady = isModelReady,
                isGenerating = isGenerating,
                onSend = onSend,
            )
        }
    }
}

// ==================== 子组件 ====================

/**
 * 顶部标题栏
 */
@Composable
private fun HeaderBar(onMenuClick: () -> Unit = {}) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                Brush.horizontalGradient(
                    colors = listOf(
                        Color(0xFF1A1A2E),
                        Color(0xFF16213E),
                    )
                )
            )
            .padding(horizontal = 20.dp, vertical = 16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onMenuClick, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Default.Menu, contentDescription = "Menu", tint = Color.White)
            }
            Spacer(modifier = Modifier.width(8.dp))
            // Gemma 图标占位
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.linearGradient(
                            colors = listOf(Color(0xFF4FC3F7), Color(0xFF7C4DFF))
                        )
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Text("G", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp)
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column {
                Text(
                    text = "Gemma 4 E4B",
                    color = Color.White,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 18.sp,
                )
                Text(
                    text = "On-Device AI · LiteRT-LM",
                    color = Color(0xFF8E99A4),
                    fontSize = 12.sp,
                )
            }
        }
    }
}

/**
 * 模型加载中卡片
 */
@Composable
private fun LoadingCard(statusText: String) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 32.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF1A1A2E)),
        shape = RoundedCornerShape(16.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            CircularProgressIndicator(
                color = Color(0xFF4FC3F7),
                strokeWidth = 3.dp,
                modifier = Modifier.size(48.dp),
            )
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = statusText,
                color = Color(0xFFB0BEC5),
                fontSize = 14.sp,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "首次加载约需 5-10 秒",
                color = Color(0xFF546E7A),
                fontSize = 12.sp,
            )
        }
    }
}

/**
 * 欢迎卡片（模型加载完成、无消息时显示）
 */
@Composable
private fun WelcomeCard() {
    AnimatedVisibility(visible = true, enter = fadeIn()) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 32.dp),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF1A1A2E)),
            shape = RoundedCornerShape(16.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("🤖", fontSize = 48.sp)
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = "Gemma 4 已就绪",
                    color = Color.White,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 20.sp,
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "模型运行在设备端，无需联网\n输入任何问题开始对话",
                    color = Color(0xFF8E99A4),
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                )
            }
        }
    }
}

/**
 * 消息气泡
 */
@Composable
private fun MessageBubble(message: ChatMessage) {
    val isUser = message.isUser

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start,
    ) {
        Box(
            modifier = Modifier
                .widthIn(max = 300.dp)
                .clip(
                    RoundedCornerShape(
                        topStart = 16.dp,
                        topEnd = 16.dp,
                        bottomStart = if (isUser) 16.dp else 4.dp,
                        bottomEnd = if (isUser) 4.dp else 16.dp,
                    )
                )
                .background(
                    if (isUser) {
                        Brush.linearGradient(
                            colors = listOf(Color(0xFF4FC3F7), Color(0xFF7C4DFF))
                        )
                    } else {
                        Brush.linearGradient(
                            colors = listOf(Color(0xFF1E2A3A), Color(0xFF1A1F35))
                        )
                    }
                )
                .padding(horizontal = 14.dp, vertical = 10.dp),
        ) {
            Column {
                if (message.imageUri != null) {
                    AsyncImage(
                        model = message.imageUri,
                        contentDescription = "User Image",
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(150.dp)
                            .clip(RoundedCornerShape(8.dp)),
                        contentScale = ContentScale.Crop
                    )
                    if (message.text.isNotBlank()) {
                        Spacer(modifier = Modifier.height(8.dp))
                    }
                }
                if (message.text.isNotBlank() || message.imageUri == null) {
                    Text(
                        text = message.text.ifEmpty { "..." },
                        color = if (isUser) Color.White else Color(0xFFE0E0E0),
                        fontSize = 15.sp,
                        lineHeight = 22.sp,
                    )
                }
            }
        }
    }
}

/**
 * 底部输入栏
 */
@Composable
private fun InputBar(
    isModelReady: Boolean,
    isGenerating: Boolean,
    onSend: (String, android.net.Uri?) -> Unit,
) {
    var inputText by remember { mutableStateOf("") }
    var selectedImageUri by remember { mutableStateOf<android.net.Uri?>(null) }
    
    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        selectedImageUri = uri
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xFF1A1A2E))
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        // 图片预览区
        if (selectedImageUri != null) {
            Box(modifier = Modifier.padding(bottom = 8.dp)) {
                AsyncImage(
                    model = selectedImageUri,
                    contentDescription = "Selected Image",
                    modifier = Modifier
                        .size(60.dp)
                        .clip(RoundedCornerShape(8.dp)),
                    contentScale = ContentScale.Crop
                )
                IconButton(
                    onClick = { selectedImageUri = null },
                    modifier = Modifier
                        .size(20.dp)
                        .align(Alignment.TopEnd)
                        .padding(2.dp)
                        .background(Color.Black.copy(alpha = 0.5f), CircleShape)
                ) {
                    Icon(Icons.Default.Close, contentDescription = "Remove Image", tint = Color.White, modifier = Modifier.size(12.dp))
                }
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
        ) {
            // 选择图片按钮
            IconButton(
                onClick = { launcher.launch("image/*") },
                enabled = isModelReady && !isGenerating,
                modifier = Modifier.size(40.dp)
            ) {
                Icon(Icons.Default.Add, contentDescription = "Add Image", tint = Color(0xFF8E99A4))
            }
            
            Spacer(modifier = Modifier.width(4.dp))

            OutlinedTextField(
                value = inputText,
                onValueChange = { inputText = it },
                modifier = Modifier.weight(1f),
                placeholder = {
                    Text(
                        text = if (!isModelReady) "模型加载中..." else "输入消息...",
                        color = Color(0xFF546E7A),
                    )
                },
                enabled = isModelReady && !isGenerating,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color(0xFFB0BEC5),
                    cursorColor = Color(0xFF4FC3F7),
                    focusedBorderColor = Color(0xFF4FC3F7),
                    unfocusedBorderColor = Color(0xFF2A2A3E),
                    focusedContainerColor = Color(0xFF0F0F1A),
                    unfocusedContainerColor = Color(0xFF0F0F1A),
                ),
                shape = RoundedCornerShape(24.dp),
                singleLine = false,
                maxLines = 4,
            )

            Spacer(modifier = Modifier.width(8.dp))

            // 发送按钮
            val canSend = isModelReady && !isGenerating && (inputText.isNotBlank() || selectedImageUri != null)
            IconButton(
                onClick = {
                    if (canSend) {
                        onSend(inputText, selectedImageUri)
                        inputText = ""
                        selectedImageUri = null
                    }
                },
                enabled = canSend,
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(
                        if (canSend) {
                            Brush.linearGradient(
                                colors = listOf(Color(0xFF4FC3F7), Color(0xFF7C4DFF))
                            )
                        } else {
                            Brush.linearGradient(
                                colors = listOf(Color(0xFF2A2A3E), Color(0xFF2A2A3E))
                            )
                        }
                    ),
            ) {
                if (isGenerating) {
                    CircularProgressIndicator(
                        color = Color.White,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(20.dp),
                    )
                } else {
                    Text(
                        text = "↑",
                        color = Color.White,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
    }
}

// ==================== 预览区域 ====================

@Preview(showBackground = true, backgroundColor = 0xFF0F0F1A)
@Composable
fun ChatScreenPreview_Loading() {
    MaterialTheme {
        ChatScreenContent(
            messages = emptyList(),
            isModelReady = false,
            loadingStatus = "正在加载 Gemma 4 E4B 模型...",
            isGenerating = false,
            errorMessage = null,
            onClearError = {},
            onSend = { _, _ -> }
        )
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF0F0F1A)
@Composable
fun ChatScreenPreview_Chatting() {
    MaterialTheme {
        ChatScreenContent(
            messages = listOf(
                ChatMessage("你好！", isUser = true),
                ChatMessage("你好！我是运行在设备端的 Gemma 4，请问有什么我可以帮你的吗？", isUser = false),
                ChatMessage("你能做什么？", isUser = true)
            ),
            isModelReady = true,
            loadingStatus = "",
            isGenerating = true,
            errorMessage = null,
            onClearError = {},
            onSend = { _, _ -> }
        )
    }
}
