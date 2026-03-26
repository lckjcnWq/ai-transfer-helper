package com.auramarker.translate.domain.usecase

import com.auramarker.translate.domain.model.ChatMessage
import com.auramarker.translate.domain.repository.ChatRepository
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject

/**
 * 获取对话历史 UseCase
 */
class GetChatHistoryUseCase @Inject constructor(
    private val chatRepository: ChatRepository,
) {
    /**
     * @return Flow 所有消息，按时间升序（最旧在前）
     */
    operator fun invoke(): Flow<List<ChatMessage>> {
        return chatRepository.getMessages()
    }
}
