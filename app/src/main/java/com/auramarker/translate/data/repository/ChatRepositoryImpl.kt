package com.auramarker.translate.data.repository

import com.auramarker.translate.data.local.ChatMessageDao
import com.auramarker.translate.data.local.entity.ChatMessageEntity
import com.auramarker.translate.domain.model.ChatMessage
import com.auramarker.translate.domain.repository.ChatRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ChatRepositoryImpl @Inject constructor(
    private val chatMessageDao: ChatMessageDao,
) : ChatRepository {

    override fun getMessages(): Flow<List<ChatMessage>> {
        return chatMessageDao.getAllMessages().map { entities ->
            entities.map { it.toDomain() }
        }
    }

    override suspend fun saveMessage(message: ChatMessage): ChatMessage {
        val entity = ChatMessageEntity.fromDomain(message)
        val id = chatMessageDao.insertMessage(entity)
        return message.copy(id = id)
    }

    override suspend fun clearHistory() {
        chatMessageDao.deleteAllMessages()
    }
}
