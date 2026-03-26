package com.auramarker.translate.data.ml

import android.content.Context
import android.util.Log
import com.auramarker.translate.domain.model.RecognitionResult
import com.auramarker.translate.domain.model.RecognitionState
import dagger.hilt.android.qualifiers.ApplicationContext
import org.vosk.Model
import org.vosk.Recognizer
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs

/**
 * Vosk 离线语音识别管理器
 *
 * Vosk 采用实时流式识别：录音过程中逐帧喂入音频，实时产出 partial / final 结果。
 * full模型识别率：70%左右
 */
@Singleton
class VoskSpeechManager @Inject constructor(
    @ApplicationContext context: Context,
    private val modelDownloader: VoskModelDownloader,
) : BaseSpeechManager(context) {

    companion object {
        private const val SILENCE_THRESHOLD = 10
        private const val SPEECH_AMPLITUDE_MIN = 500
    }

    override val tag: String = "VoskSpeechManager"
    override val recordingThreadName: String get() = "VoskRecording-${currentLanguage}"

    override val audioBufferSize: Int
        get() = super.audioBufferSize.coerceAtLeast(SAMPLE_RATE * 10 * 2)

    private var recognizer: Recognizer? = null
    private var currentModel: Model? = null
    private var previousLanguage: String? = null

    // Vosk 实时识别用的 byte 缓冲区
    private val byteBuffer = ByteArray(READ_CHUNK_SHORTS * 2)
    private var silenceFrames = 0
    private var speechDetected = false

    // ========== 模型就绪检查（委托给 modelDownloader）==========

    override fun isModelReady(languageCode: String): Boolean = modelDownloader.isModelReady(languageCode)

    override fun getReadyLanguages(): Set<String> = modelDownloader.getReadyLanguages()

    // ========== BaseSpeechManager 模板方法 ==========

    override fun checkModelReady(languageCode: String): Boolean =
        modelDownloader.isModelReady(languageCode)

    override fun onPrepareRecognizer(languageCode: String) {
        silenceFrames = 0
        speechDetected = false

        val modelPath = modelDownloader.getModelPath(languageCode)
            ?: throw IllegalStateException("Model path is null for $languageCode")

        if (currentModel == null || previousLanguage != languageCode) {
            Log.d(tag, "Loading Vosk model for $languageCode from: $modelPath")
            recognizer?.close()
            recognizer = null
            currentModel?.close()
            currentModel = Model(modelPath)
            previousLanguage = languageCode
        }

        recognizer = Recognizer(currentModel, SAMPLE_RATE.toFloat()).apply {
            setMaxAlternatives(1)
        }
    }

    override fun onAudioChunk(buffer: ShortArray, readCount: Int) {
        // short → byte（Vosk 需要 PCM16LE byte 数据）
        for (i in 0 until readCount) {
            byteBuffer[i * 2] = (buffer[i].toInt() and 0xFF).toByte()
            byteBuffer[i * 2 + 1] = (buffer[i].toInt() shr 8 and 0xFF).toByte()
        }

        val rec = this.recognizer ?: run {
            isRecording = false
            return
        }

        val languageCode = currentLanguage ?: "und"

        try {
            val isFinal = rec.acceptWaveForm(byteBuffer, readCount * 2)

            if (isFinal) {
                val result = rec.result
                val text = parseTextFromJson(result)
                if (text.isNotBlank()) {
                    Log.d(tag, "Final result: $text")
                    mainHandler.post {
                        _finalResult.value = RecognitionResult(text, languageCode)
                        _recognitionState.value = RecognitionState.Done
                        _partialResult.value = null
                    }
                    isRecording = false
                    return
                }
            } else {
                val partial = rec.partialResult
                val partialText = parsePartialFromJson(partial)
                if (partialText.isNotBlank()) {
                    mainHandler.post { _partialResult.value = partialText }
                }

                // 静音检测
                val maxAmplitude = buffer.take(readCount).maxOfOrNull { abs(it.toInt()) } ?: 0
                if (!speechDetected && maxAmplitude > SPEECH_AMPLITUDE_MIN) {
                    speechDetected = true
                    silenceFrames = 0
                } else if (speechDetected) {
                    if (maxAmplitude < SPEECH_AMPLITUDE_MIN) {
                        silenceFrames++
                        if (silenceFrames > SILENCE_THRESHOLD) {
                            val text = parsePartialFromJson(partial)
                            if (text.isNotBlank()) {
                                Log.d(tag, "Silence timeout, triggering final: $text")
                                mainHandler.post {
                                    _finalResult.value = RecognitionResult(text, languageCode)
                                    _recognitionState.value = RecognitionState.Done
                                    _partialResult.value = null
                                }
                            }
                            isRecording = false
                            return
                        }
                    } else {
                        silenceFrames = 0
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(tag, "Error during recognition", e)
            mainHandler.post {
                _recognitionState.value = RecognitionState.Error("识别过程出错: ${e.message}")
            }
            isRecording = false
        }
    }

    override fun onRecordingStopped() {
        // 录音循环结束后（用户松手），提取 recognizer 剩余的最终结果
        try {
            val rec = this.recognizer
            val languageCode = currentLanguage ?: "und"
            if (rec != null && _recognitionState.value == RecognitionState.Processing) {
                val finalJson = rec.finalResult
                val text = parseTextFromJson(finalJson)
                if (text.isNotBlank()) {
                    Log.d(tag, "Final result after stop: $text")
                    mainHandler.post {
                        _finalResult.value = RecognitionResult(text, languageCode)
                        _recognitionState.value = RecognitionState.Done
                        _partialResult.value = null
                    }
                } else {
                    Log.d(tag, "No speech detected")
                    mainHandler.post {
                        _recognitionState.value = RecognitionState.Idle
                        _partialResult.value = null
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(tag, "Error extracting final result", e)
            mainHandler.post {
                _recognitionState.value = RecognitionState.Idle
            }
        }
    }

    override fun onCleanupResources() {
        recognizer?.close()
        recognizer = null
        currentModel?.close()
        currentModel = null
    }

    // ========== JSON 解析工具 ==========

    private fun parseTextFromJson(json: String): String {
        return try {
            """"text"\s*:\s*"([^"]*)"""".toRegex().find(json)?.groupValues?.getOrNull(1) ?: json
        } catch (_: Exception) { json }
    }

    private fun parsePartialFromJson(json: String): String {
        return try {
            """"partial"\s*:\s*"([^"]*)"""".toRegex().find(json)?.groupValues?.getOrNull(1) ?: ""
        } catch (_: Exception) { "" }
    }
}
