package com.auramarker.translate.ui.model

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.auramarker.translate.domain.model.RecognitionResult
import com.auramarker.translate.domain.model.Language
import com.auramarker.translate.domain.repository.AsrModelRepository
import com.auramarker.translate.domain.repository.ChatRepository
import com.auramarker.translate.domain.repository.SpeechRecognizer
import com.auramarker.translate.domain.repository.TranslationRepository
import com.auramarker.translate.domain.usecase.GetChatHistoryUseCase
import com.auramarker.translate.domain.usecase.TranslateTextUseCase
import com.auramarker.translate.ui.state.ChatUiState
import com.auramarker.translate.ui.state.MainViewEvent
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class ChatViewModel @Inject constructor(
    private val getChatHistoryUseCase: GetChatHistoryUseCase,
    private val translateTextUseCase: TranslateTextUseCase,
    private val chatRepository: ChatRepository,
    private val translationRepository: TranslationRepository,
    private val speechRecognizer: SpeechRecognizer,
    private val asrModelRepository: AsrModelRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(ChatUiState())
    val uiState: StateFlow<ChatUiState> = _uiState.asStateFlow()

    private val _events = MutableSharedFlow<MainViewEvent>()
    val events = _events.asSharedFlow()

    init {
        observeChatHistory()
        observeSpeechRecognition()
        checkTranslationModelReady()
        checkAsrModelReady()
    }

    private fun observeChatHistory() {
        getChatHistoryUseCase()
            .onEach { messages ->
                _uiState.update { it.copy(messages = messages) }
            }
            .catch { e ->
                _events.emit(MainViewEvent.ShowToast("加载历史记录失败: ${e.message}"))
            }
            .launchIn(viewModelScope)
    }

    private fun observeSpeechRecognition() {
        viewModelScope.launch {
            speechRecognizer.recognitionState.collect { state ->
                _uiState.update { it.copy(recognitionState = state) }
            }
        }

        viewModelScope.launch {
            speechRecognizer.partialResult.collect { partial ->
                _uiState.update { it.copy(partialText = partial) }
            }
        }

        viewModelScope.launch {
            speechRecognizer.finalResult.collect { result ->
                result?.let { handleRecognitionResult(it) }
            }
        }
    }

    private fun checkTranslationModelReady() {
        val state = _uiState.value
        // 检查 中→目标 和 目标→中 两个方向的模型
        val zhToTarget = translationRepository.isModelDownloaded("zh", state.targetLang.code)
        val targetToZh = translationRepository.isModelDownloaded(state.targetLang.code, "zh")
        _uiState.update { it.copy(isTranslationModelReady = zhToTarget && targetToZh) }
    }

    /**
     * 发送文字消息（自动检测语言 + 翻译）
     */
    fun sendText(text: String) {
        if (text.isBlank()) return

        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }

            val state = _uiState.value
            translateTextUseCase(text, state.targetLang.code)
                .onSuccess {
                    _events.emit(MainViewEvent.ScrollToBottom)
                }
                .onFailure { e ->
                    _events.emit(MainViewEvent.ShowToast(e.message ?: "翻译失败"))
                }

            _uiState.update { it.copy(isLoading = false) }
        }
    }

    /**
     * 开始 PTT 语音识别
     * 使用 Whisper 模型（单模型覆盖全部语言）
     */
    fun startVoiceInput() {
        val targetLangCode = _uiState.value.targetLang.code
        if (!speechRecognizer.isModelReady(targetLangCode)) {
            viewModelScope.launch {
                _events.emit(MainViewEvent.ShowToast("正在下载语音模型，请稍候..."))
            }
            downloadAsrModel()
            return
        }
        speechRecognizer.startListening(targetLangCode)
    }

    fun stopVoiceInput() {
        speechRecognizer.stopListening()
    }

    fun cancelVoiceInput() {
        speechRecognizer.cancel()
        _uiState.update { it.copy(partialText = null) }
    }

    /**
     * 处理语音识别结果
     * 语音识别完成后，使用 TranslateTextUseCase 自动检测语言并翻译
     */
    private fun handleRecognitionResult(result: RecognitionResult) {
        val text = result.text
        if (text.isBlank()) return

        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, partialText = null) }

            val state = _uiState.value
            translateTextUseCase(text, state.targetLang.code)
                .onSuccess {
                    _events.emit(MainViewEvent.ScrollToBottom)
                }
                .onFailure { e ->
                    _events.emit(MainViewEvent.ShowToast(e.message ?: "翻译失败"))
                }

            _uiState.update { it.copy(isLoading = false) }
        }
    }

    fun setTargetLanguage(language: Language) {
        _uiState.update { it.copy(targetLang = language) }
        checkTranslationModelReady()
        checkAsrModelReady()
    }

    private fun downloadAsrModel() {
        viewModelScope.launch {
            try {
                _events.emit(MainViewEvent.ShowToast("正在下载语音模型（约 ${asrModelRepository.getModelSizeMB()}MB）..."))
                asrModelRepository.downloadModel()
                checkAsrModelReady()
                _events.emit(MainViewEvent.ShowToast("语音模型下载完成，支持全部语言"))
            } catch (e: Exception) {
                _events.emit(MainViewEvent.ShowToast("语音模型下载失败: ${e.message}"))
            }
        }
    }

    private fun checkAsrModelReady() {
        val ready = asrModelRepository.isModelReady()
        _uiState.update { it.copy(isAsrModelReady = ready) }
    }

    fun showError(message: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(errorMessage = message) }
            _events.emit(MainViewEvent.ShowToast(message))
        }
    }

    fun clearError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    fun clearHistory() {
        viewModelScope.launch {
            runCatching { chatRepository.clearHistory() }
                .onFailure { e -> _events.emit(MainViewEvent.ShowToast("清除历史失败: ${e.message}")) }
        }
    }

    override fun onCleared() {
        super.onCleared()
        speechRecognizer.cleanup()
    }
}