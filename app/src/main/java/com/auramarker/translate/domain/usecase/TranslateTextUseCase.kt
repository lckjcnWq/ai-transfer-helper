package com.auramarker.translate.domain.usecase

import com.auramarker.translate.domain.model.ChatMessage
import com.auramarker.translate.domain.model.MessageDirection
import com.auramarker.translate.domain.repository.ChatRepository
import com.auramarker.translate.domain.repository.LanguageDetectionRepository
import com.auramarker.translate.domain.repository.TranslationRepository
import javax.inject.Inject

/**
 * 翻译文本并持久化 UseCase
 */
class TranslateTextUseCase @Inject constructor(
    private val translationRepository: TranslationRepository,
    private val languageDetection: LanguageDetectionRepository,
    private val chatRepository: ChatRepository,
) {
    suspend operator fun invoke(
        text: String,
        targetLang: String,
        fallbackSourceLang: String = "zh",
    ): Result<ChatMessage> {
        if (text.isBlank()) {
            return Result.failure(IllegalArgumentException("翻译文本不能为空"))
        }

        val detectedLang = languageDetection.detectLanguage(text)
        val effectiveSourceLang = if (detectedLang == "und") fallbackSourceLang else detectedLang

        val isMyMessage = effectiveSourceLang != targetLang
        val sourceLang: String
        val destLang: String

        if (isMyMessage) {
            sourceLang = effectiveSourceLang
            destLang = targetLang
        } else {
            sourceLang = targetLang
            destLang = fallbackSourceLang
        }

        return translationRepository.translate(text, sourceLang, destLang)
            .map { translatedText ->
                val message = ChatMessage(
                    originalText = text,
                    translatedText = translatedText,
                    sourceLang = sourceLang,
                    targetLang = destLang,
                    direction = if (isMyMessage) MessageDirection.SELF else MessageDirection.OTHER,
                    timestamp = System.currentTimeMillis(),
                )
                chatRepository.saveMessage(message)
            }
    }

    /**
     * 直接指定翻译方向的翻译（跳过语言检测）
     * 用于已知翻译方向的场景（如语音识别后已确定语言）
     */
    suspend fun translateWithDirection(
        text: String,
        sourceLang: String,
        targetLang: String,
        direction: MessageDirection,
    ): Result<ChatMessage> {
        if (text.isBlank()) {
            return Result.failure(IllegalArgumentException("翻译文本不能为空"))
        }

        return translationRepository.translate(text, sourceLang, targetLang)
            .map { translatedText ->
                val message = ChatMessage(
                    originalText = text,
                    translatedText = translatedText,
                    sourceLang = sourceLang,
                    targetLang = targetLang,
                    direction = direction,
                    timestamp = System.currentTimeMillis(),
                )
                chatRepository.saveMessage(message)
            }
    }
}
