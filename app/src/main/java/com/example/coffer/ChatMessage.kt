package com.example.coffer

/**
 * 聊天消息数据类
 *
 * @param text 消息文本内容
 * @param isUser true 表示用户消息，false 表示 AI 回复
 * @param timestamp 消息时间戳
 */
data class ChatMessage(
    val text: String,
    val isUser: Boolean,
    val timestamp: Long = System.currentTimeMillis(),
)
