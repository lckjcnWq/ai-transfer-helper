package com.auramarker.translate.ui.main

import com.auramarker.translate.data.ml.RecognitionResult
import com.auramarker.translate.data.ml.RecognitionState
import com.auramarker.translate.data.ml.VoskModelDownloader
import com.auramarker.translate.data.ml.VoskSpeechManager
import com.auramarker.translate.domain.model.ChatMessage
import com.auramarker.translate.domain.model.Language
import com.auramarker.translate.domain.model.MessageDirection
import com.auramarker.translate.domain.repository.ChatRepository
import com.auramarker.translate.domain.repository.TranslationRepository
import com.auramarker.translate.domain.usecase.GetChatHistoryUseCase
import com.auramarker.translate.domain.usecase.TranslateTextUseCase
import com.auramarker.translate.ui.model.ChatViewModel
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ChatViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    private lateinit var getChatHistoryUseCase: GetChatHistoryUseCase
    private lateinit var translateTextUseCase: TranslateTextUseCase
    private lateinit var chatRepository: ChatRepository
    private lateinit var translationRepository: TranslationRepository
    private lateinit var voskSpeechManager: VoskSpeechManager
    private lateinit var voskModelDownloader: VoskModelDownloader

    private lateinit var viewModel: ChatViewModel

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)

        getChatHistoryUseCase = mockk()
        translateTextUseCase = mockk()
        chatRepository = mockk()
        translationRepository = mockk()
        voskSpeechManager = mockk(relaxed = true)
        voskModelDownloader = mockk(relaxed = true)

        every { getChatHistoryUseCase() } returns flowOf(emptyList())
        every { voskSpeechManager.recognitionState } returns MutableStateFlow(RecognitionState.Idle)
        every { voskSpeechManager.partialResult } returns MutableStateFlow(null)
        every { voskSpeechManager.finalResult } returns MutableStateFlow(null)
        every { translationRepository.isModelDownloaded(any(), any()) } returns false
        every { voskSpeechManager.isModelReady(any()) } returns false

        viewModel = ChatViewModel(
            getChatHistoryUseCase,
            translateTextUseCase,
            chatRepository,
            translationRepository,
            voskSpeechManager,
            voskModelDownloader,
        )
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `initial state should have default values`() = runTest {
        advanceUntilIdle()
        val state = viewModel.uiState.value

        assertEquals("en", state.targetLang.code)
        assertFalse(state.isLoading)
        assertFalse(state.isTranslationModelReady)
        assertTrue(state.messages.isEmpty())
    }

    @Test
    fun `sendText should call translateTextUseCase and update loading state`() = runTest {
        val msg = ChatMessage(
            id = 1, originalText = "你好", translatedText = "Hello",
            sourceLang = "zh", targetLang = "en",
            direction = MessageDirection.SELF,
        )
        coEvery { translateTextUseCase("你好", "en") } returns Result.success(msg)

        viewModel.sendText("你好")
        advanceUntilIdle()

        coVerify { translateTextUseCase("你好", "en") }
        assertFalse(viewModel.uiState.value.isLoading)
    }

    @Test
    fun `sendText with blank text should be no-op`() = runTest {
        viewModel.sendText("  ")
        advanceUntilIdle()

        coVerify(exactly = 0) { translateTextUseCase(any(), any()) }
    }

    @Test
    fun `setTargetLanguage should update state and check model readiness`() = runTest {
        val japanese = Language.SUPPORTED.first { it.code == "ja" }
        every { translationRepository.isModelDownloaded("zh", "ja") } returns true
        every { translationRepository.isModelDownloaded("ja", "zh") } returns true

        viewModel.setTargetLanguage(japanese)
        advanceUntilIdle()

        assertEquals("ja", viewModel.uiState.value.targetLang.code)
        assertTrue(viewModel.uiState.value.isTranslationModelReady)
    }

    @Test
    fun `startVoiceInput should show download toast when model not ready`() = runTest {
        every { voskSpeechManager.isModelReady("en") } returns false
        every { voskModelDownloader.getModelSizeMB("en") } returns 40L
        coEvery { voskModelDownloader.downloadModel("en") } returns "path"

        viewModel.startVoiceInput()
        advanceUntilIdle()

        verify(exactly = 0) { voskSpeechManager.startListening(any()) }
    }

    @Test
    fun `startVoiceInput should start listening when model is ready`() = runTest {
        every { voskSpeechManager.isModelReady("en") } returns true

        viewModel.startVoiceInput()
        advanceUntilIdle()

        verify { voskSpeechManager.startListening("en") }
    }

    @Test
    fun `clearHistory should delegate to chatRepository`() = runTest {
        coEvery { chatRepository.clearHistory() } returns Unit

        viewModel.clearHistory()
        advanceUntilIdle()

        coVerify { chatRepository.clearHistory() }
    }

    @Test
    fun `showError should update errorMessage in state`() = runTest {
        viewModel.showError("test error")
        advanceUntilIdle()

        assertEquals("test error", viewModel.uiState.value.errorMessage)
    }

    @Test
    fun `clearError should reset errorMessage to null`() = runTest {
        viewModel.showError("test error")
        advanceUntilIdle()
        viewModel.clearError()

        assertEquals(null, viewModel.uiState.value.errorMessage)
    }
}
