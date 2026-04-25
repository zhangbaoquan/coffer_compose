package com.example.coffer

import android.net.Uri

/**
 * 聊天消息数据类
 *
 * @param text 消息文本内容
 * @param isUser true 表示用户消息，false 表示 AI 回复
 * @param timestamp 消息时间戳
 * @param imageUri 可选：用户发送的图片（多模态输入）
 */
data class ChatMessage(
    val text: String,
    val isUser: Boolean,
    val timestamp: Long = System.currentTimeMillis(),
    val imageUri: Uri? = null,
)
