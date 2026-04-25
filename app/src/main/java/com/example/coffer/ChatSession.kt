package com.example.coffer

import java.util.UUID

/**
 * 聊天会话记录模型
 * 
 * @param id 会话的唯一标识
 * @param title 会话标题（通常为第一条消息的前几个字符）
 * @param messages 属于该会话的所有消息
 */
data class ChatSession(
    val id: String = UUID.randomUUID().toString(),
    val title: String = "新对话",
    val messages: List<ChatMessage> = emptyList()
)
