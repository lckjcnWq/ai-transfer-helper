package com.auramarker.translate.ui.state

import com.auramarker.translate.domain.model.RecognitionState
import com.auramarker.translate.domain.model.ChatMessage
import com.auramarker.translate.domain.model.Language

data class ChatUiState(
    val messages: List<ChatMessage> = emptyList(),
    val targetLang: Language = Language.SUPPORTED.first { it.code == "en" },
    val detectedLang: String? = null,
    val isLoading: Boolean = false,
    val isTranslationModelReady: Boolean = false,
    val isAsrModelReady: Boolean = false,
    val partialText: String? = null,
    val recognitionState: RecognitionState = RecognitionState.Idle,
    val errorMessage: String? = null,
    val isModelManagerVisible: Boolean = false,
    val isLanguageSheetVisible: Boolean = false,
)

/**
 * ViewEvents：一次性 UI 事件（不能持久化）
 */
sealed class MainViewEvent {
    data class ShowToast(val message: String) : MainViewEvent()
    data object ScrollToBottom : MainViewEvent()
    data object RequestMicPermission : MainViewEvent()
    data object ShowLanguageSheet : MainViewEvent()
    data object ShowModelManager : MainViewEvent()
}
