package com.auramarker.translate.domain.repository

import com.auramarker.translate.domain.model.RecognitionResult
import com.auramarker.translate.domain.model.RecognitionState
import kotlinx.coroutines.flow.StateFlow

/**
 * 语音识别器接口（Domain 层抽象）
 *
 * 统一 Vosk / Whisper / SenseVoice 等不同引擎的对外 API，
 * ViewModel 仅依赖此接口，不感知具体引擎实现。
 *
 * PTT 交互流程：
 * 1. startListening(lang) → 开始录音 + 实时识别
 * 2. stopListening()      → 停止录音 + 获取最终结果
 * 3. cancel()             → 取消本次识别
 */
interface SpeechRecognizer {

    val recognitionState: StateFlow<RecognitionState>
    val partialResult: StateFlow<String?>
    val finalResult: StateFlow<RecognitionResult?>
    val error: StateFlow<String?>
    val audioLevel: StateFlow<Float>

    /** 检查指定语言的模型是否已就绪 */
    fun isModelReady(languageCode: String): Boolean

    /** 获取所有已就绪的语言 */
    fun getReadyLanguages(): Set<String>

    /** 开始录音 + 识别 */
    fun startListening(languageCode: String)

    /** 停止录音，触发最终结果 */
    fun stopListening()

    /** 取消本次识别 */
    fun cancel()

    /** 释放所有资源 */
    fun cleanup()
}
