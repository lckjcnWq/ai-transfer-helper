package com.auramarker.translate.domain.repository

import com.auramarker.translate.domain.model.ChatMessage
import kotlinx.coroutines.flow.Flow

/**
 * 对话消息仓库接口
 * Domain 层定义，Data 层实现
 */
interface ChatRepository {
    fun getMessages(): Flow<List<ChatMessage>>

    suspend fun saveMessage(message: ChatMessage): ChatMessage

    suspend fun clearHistory()
}
