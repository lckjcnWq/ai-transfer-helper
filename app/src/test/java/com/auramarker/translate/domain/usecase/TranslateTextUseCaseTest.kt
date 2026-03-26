package com.auramarker.translate.domain.usecase

import com.auramarker.translate.domain.model.ChatMessage
import com.auramarker.translate.domain.model.MessageDirection
import com.auramarker.translate.domain.repository.ChatRepository
import com.auramarker.translate.domain.repository.LanguageDetectionRepository
import com.auramarker.translate.domain.repository.TranslationRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class TranslateTextUseCaseTest {

    private lateinit var translationRepository: TranslationRepository
    private lateinit var languageDetection: LanguageDetectionRepository
    private lateinit var chatRepository: ChatRepository
    private lateinit var useCase: TranslateTextUseCase

    @Before
    fun setup() {
        translationRepository = mockk()
        languageDetection = mockk()
        chatRepository = mockk()
        useCase = TranslateTextUseCase(translationRepository, languageDetection, chatRepository)
    }

    @Test
    fun `invoke with Chinese text targeting English should translate zh to en`() = runTest {
        coEvery { languageDetection.detectLanguage("你好") } returns "zh"
        coEvery { translationRepository.translate("你好", "zh", "en") } returns Result.success("Hello")
        val msgSlot = slot<ChatMessage>()
        coEvery { chatRepository.saveMessage(capture(msgSlot)) } coAnswers {
            msgSlot.captured.copy(id = 1)
        }

        val result = useCase("你好", targetLang = "en")

        assertTrue(result.isSuccess)
        val saved = msgSlot.captured
        assertEquals("你好", saved.originalText)
        assertEquals("Hello", saved.translatedText)
        assertEquals("zh", saved.sourceLang)
        assertEquals("en", saved.targetLang)
        assertEquals(MessageDirection.SELF, saved.direction)
    }

    @Test
    fun `invoke with target-language text should translate to fallback (OTHER direction)`() = runTest {
        coEvery { languageDetection.detectLanguage("Hello") } returns "en"
        coEvery { translationRepository.translate("Hello", "en", "zh") } returns Result.success("你好")
        val msgSlot = slot<ChatMessage>()
        coEvery { chatRepository.saveMessage(capture(msgSlot)) } coAnswers {
            msgSlot.captured.copy(id = 2)
        }

        val result = useCase("Hello", targetLang = "en", fallbackSourceLang = "zh")

        assertTrue(result.isSuccess)
        val saved = msgSlot.captured
        assertEquals(MessageDirection.OTHER, saved.direction)
        assertEquals("en", saved.sourceLang)
        assertEquals("zh", saved.targetLang)
    }

    @Test
    fun `invoke with undetermined language should use fallback`() = runTest {
        coEvery { languageDetection.detectLanguage("abc") } returns "und"
        coEvery { translationRepository.translate("abc", "zh", "en") } returns Result.success("abc-translated")
        val msgSlot = slot<ChatMessage>()
        coEvery { chatRepository.saveMessage(capture(msgSlot)) } coAnswers {
            msgSlot.captured.copy(id = 3)
        }

        val result = useCase("abc", targetLang = "en", fallbackSourceLang = "zh")

        assertTrue(result.isSuccess)
        assertEquals("zh", msgSlot.captured.sourceLang)
        assertEquals(MessageDirection.SELF, msgSlot.captured.direction)
    }

    @Test
    fun `invoke with blank text should return failure`() = runTest {
        val result = useCase("  ", targetLang = "en")
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is IllegalArgumentException)
    }

    @Test
    fun `invoke should propagate translation failure`() = runTest {
        coEvery { languageDetection.detectLanguage("test") } returns "en"
        coEvery {
            translationRepository.translate("test", "en", "zh")
        } returns Result.failure(IllegalStateException("Model not downloaded"))

        val result = useCase("test", targetLang = "en", fallbackSourceLang = "zh")

        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()?.message?.contains("Model not downloaded") == true)
    }

    @Test
    fun `translateWithDirection should skip language detection`() = runTest {
        coEvery {
            translationRepository.translate("Bonjour", "fr", "zh")
        } returns Result.success("你好")
        val msgSlot = slot<ChatMessage>()
        coEvery { chatRepository.saveMessage(capture(msgSlot)) } coAnswers {
            msgSlot.captured.copy(id = 4)
        }

        val result = useCase.translateWithDirection(
            text = "Bonjour",
            sourceLang = "fr",
            targetLang = "zh",
            direction = MessageDirection.OTHER,
        )

        assertTrue(result.isSuccess)
        assertEquals("fr", msgSlot.captured.sourceLang)
        assertEquals("zh", msgSlot.captured.targetLang)
        assertEquals(MessageDirection.OTHER, msgSlot.captured.direction)

        coVerify(exactly = 0) { languageDetection.detectLanguage(any()) }
    }
}
