package com.auramarker.translate.domain.model

/** 语音识别状态 */
sealed class RecognitionState {
    data object Idle : RecognitionState()
    data object Listening : RecognitionState()
    data object Processing : RecognitionState()
    data object Done : RecognitionState()
    data class Error(val message: String) : RecognitionState()
}

/** 识别结果 */
data class RecognitionResult(
    val text: String,
    val languageCode: String? = null,
)
