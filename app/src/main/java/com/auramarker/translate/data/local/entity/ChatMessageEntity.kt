package com.auramarker.translate.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.auramarker.translate.domain.model.ChatMessage
import com.auramarker.translate.domain.model.MessageDirection

/**
 * 对话消息数据库实体
 * Room 映射到 ChatMessage domain model
 */
@Entity(tableName = "chat_messages")
data class ChatMessageEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val originalText: String,
    val translatedText: String,
    val sourceLang: String,
    val targetLang: String,
    val timestamp: Long,
    val direction: String,   // MessageDirection.name
) {
    fun toDomain(): ChatMessage = ChatMessage(
        id = id,
        originalText = originalText,
        translatedText = translatedText,
        sourceLang = sourceLang,
        targetLang = targetLang,
        timestamp = timestamp,
        direction = MessageDirection.valueOf(direction),
        isPartial = false,
    )

    companion object {
        fun fromDomain(message: ChatMessage): ChatMessageEntity = ChatMessageEntity(
            id = message.id,
            originalText = message.originalText,
            translatedText = message.translatedText,
            sourceLang = message.sourceLang,
            targetLang = message.targetLang,
            timestamp = message.timestamp,
            direction = message.direction.name,
        )
    }
}
