package com.auramarker.translate.domain.model

/**
 * 对话消息
 * @param id 数据库主键，0 表示未持久化
 * @param originalText 原文
 * @param translatedText 译文
 * @param sourceLang 源语言 BCP 47 code
 * @param targetLang 目标语言 BCP 47 code
 * @param direction 消息方向：SELF = 我方，OTHER = 对方
 * @param isPartial 是否为流式识别中间结果
 */
data class ChatMessage(
    val id: Long = 0,
    val originalText: String,
    val translatedText: String,
    val sourceLang: String,
    val targetLang: String,
    val timestamp: Long = System.currentTimeMillis(),
    val direction: MessageDirection,
    val isPartial: Boolean = false,
)

enum class MessageDirection {
    SELF,   // 我方说的话
    OTHER,  // 对方说的话（用于展示模拟场景）
}
