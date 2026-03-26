package com.auramarker.translate.data.ml

import android.content.Context
import android.util.Log
import com.auramarker.translate.domain.model.RecognitionResult
import com.auramarker.translate.domain.model.RecognitionState
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineSenseVoiceModelConfig
import com.k2fsa.sherpa.onnx.OfflineWhisperModelConfig
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 混合引擎离线语音识别管理器（基于 Sherpa-ONNX）
 *
 * 双引擎自动切换：
 *   - zh/en/ja/ko → SenseVoice（阿里 FunAudioLLM，CER 中文 ~3%，推理速度 15x Whisper）
 *   - fr/de/ru/es/it → Whisper-small（欧洲语言回退）
 *
 * PTT 交互流程：
 * 1. startListening(lang) → 开始录音，缓存 PCM 数据
 * 2. 录音中：实时更新 audioLevel
 * 3. stopListening() → 停止录音，根据语言自动选择引擎解码
 * 4. 解码完成 → 发射 finalResult，状态切换到 Done
 */
@Singleton
class WhisperSpeechManager @Inject constructor(
    @ApplicationContext context: Context,
    private val modelDownloader: WhisperModelDownloader,
) : BaseSpeechManager(context) {

    companion object {
        private const val MAX_RECORD_SECONDS = 30
    }

    override val tag: String = "WhisperSpeechManager"
    override val recordingThreadName: String = "WhisperRecording"

    private var senseVoiceRecognizer: OfflineRecognizer? = null
    private var whisperRecognizer: OfflineRecognizer? = null

    // ========== 录音缓冲区 ==========
    private val audioBuffer = mutableListOf<FloatArray>()
    private var totalSamples = 0

    // ========== 模型就绪检查 ==========

    override fun isModelReady(languageCode: String): Boolean = modelDownloader.isModelReadyForLang(languageCode)

    override fun getReadyLanguages(): Set<String> {
        val langs = mutableSetOf<String>()
        if (modelDownloader.isSenseVoiceReady()) langs.addAll(listOf("zh", "en", "ja", "ko"))
        if (modelDownloader.isWhisperReady()) langs.addAll(listOf("fr", "de", "ru", "es", "it"))
        return langs
    }

    override fun cancel() {
        super.cancel()
        audioBuffer.clear()
    }

    // ========== BaseSpeechManager 模板方法 ==========

    override fun checkModelReady(languageCode: String): Boolean =
        modelDownloader.isModelReadyForLang(languageCode)

    override fun onPrepareRecognizer(languageCode: String) {
        audioBuffer.clear()
        totalSamples = 0
        ensureRecognizerLoaded(languageCode)
    }

    override fun onAudioChunk(buffer: ShortArray, readCount: Int) {
        if (totalSamples >= SAMPLE_RATE * MAX_RECORD_SECONDS) {
            isRecording = false
            return
        }
        // 转换为 float [-1, 1] 并缓存
        val floatChunk = FloatArray(readCount) { buffer[it] / 32768f }
        synchronized(audioBuffer) {
            audioBuffer.add(floatChunk)
        }
        totalSamples += readCount
    }

    override fun onRecordingStopped() {
        decodeBufferedAudio()
    }

    override fun onCleanupResources() {
        audioBuffer.clear()
        senseVoiceRecognizer?.release()
        senseVoiceRecognizer = null
        whisperRecognizer?.release()
        whisperRecognizer = null
    }

    // ========== 内部实现 ==========

    private fun ensureRecognizerLoaded(languageCode: String) {
        val numThreads = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)

        if (modelDownloader.useSenseVoice(languageCode)) {
            if (senseVoiceRecognizer != null) return
            Log.d(tag, "Loading SenseVoice recognizer...")
            val config = OfflineRecognizerConfig(
                modelConfig = OfflineModelConfig(
                    senseVoice = OfflineSenseVoiceModelConfig(
                        model = modelDownloader.getSenseVoiceModelPath(),
                        useInverseTextNormalization = true,
                    ),
                    tokens = modelDownloader.getSenseVoiceTokensPath(),
                    modelType = "sense_voice",
                    numThreads = numThreads,
                    debug = false,
                ),
            )
            senseVoiceRecognizer = OfflineRecognizer(config = config)
            Log.d(tag, "SenseVoice recognizer loaded")
        } else {
            if (whisperRecognizer != null) return
            Log.d(tag, "Loading Whisper recognizer for lang=$languageCode")
            val config = OfflineRecognizerConfig(
                modelConfig = OfflineModelConfig(
                    whisper = OfflineWhisperModelConfig(
                        encoder = modelDownloader.getWhisperEncoderPath(),
                        decoder = modelDownloader.getWhisperDecoderPath(),
                        language = languageCode,
                        task = "transcribe",
                        tailPaddings = 3000,
                    ),
                    tokens = modelDownloader.getWhisperTokensPath(),
                    modelType = "whisper",
                    numThreads = numThreads,
                    debug = false,
                ),
            )
            whisperRecognizer = OfflineRecognizer(config = config)
            Log.d(tag, "Whisper recognizer loaded for lang=$languageCode")
        }
    }

    private fun decodeBufferedAudio() {
        try {
            val lang = currentLanguage ?: "zh"
            val useSV = modelDownloader.useSenseVoice(lang)
            val rec = if (useSV) senseVoiceRecognizer else whisperRecognizer
            val engineName = if (useSV) "SenseVoice" else "Whisper"

            if (rec == null) {
                Log.e(tag, "$engineName recognizer is null, cannot decode")
                mainHandler.post { _recognitionState.value = RecognitionState.Idle }
                return
            }

            // 合并所有音频块
            val allSamples: FloatArray
            synchronized(audioBuffer) {
                val totalLen = audioBuffer.sumOf { it.size }
                if (totalLen == 0) {
                    Log.d(tag, "No audio data recorded")
                    mainHandler.post {
                        _recognitionState.value = RecognitionState.Idle
                        _partialResult.value = null
                    }
                    return
                }
                allSamples = FloatArray(totalLen)
                var offset = 0
                for (chunk in audioBuffer) {
                    chunk.copyInto(allSamples, offset)
                    offset += chunk.size
                }
                audioBuffer.clear()
            }

            Log.d(tag, "Decoding ${allSamples.size} samples (${allSamples.size / SAMPLE_RATE.toFloat()}s) with $engineName lang=$lang")

            val stream = rec.createStream()
            stream.acceptWaveform(allSamples, SAMPLE_RATE)
            rec.decode(stream)
            val result = rec.getResult(stream)
            stream.release()

            val text = result.text.trim()
            Log.d(tag, "$engineName result: '$text' (lang=${result.lang})")

            mainHandler.post {
                if (text.isNotBlank()) {
                    _finalResult.value = RecognitionResult(text, lang)
                    _recognitionState.value = RecognitionState.Done
                } else {
                    _recognitionState.value = RecognitionState.Idle
                }
                _partialResult.value = null
            }

        } catch (e: Exception) {
            Log.e(tag, "Decode error", e)
            mainHandler.post {
                _recognitionState.value = RecognitionState.Error("识别失败: ${e.message}")
                _error.value = e.message
            }
        }
    }
}
