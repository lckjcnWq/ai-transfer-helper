package com.auramarker.translate.data.ml

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.annotation.RequiresPermission
import androidx.core.content.ContextCompat
import com.auramarker.translate.domain.model.RecognitionResult
import com.auramarker.translate.domain.model.RecognitionState
import com.auramarker.translate.domain.repository.SpeechRecognizer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.abs

/**
 * 语音识别管理器基类（模板方法模式）
 *
 * 封装 AudioRecord 录音、权限检查、状态管理、音量计算等通用逻辑。
 * 子类只需实现：
 * - [onPrepareRecognizer] 加载/初始化识别引擎
 * - [onAudioChunk]        处理每一帧音频数据（Vosk 实时识别 / Whisper 缓存）
 * - [onRecordingStopped]  录音结束后的处理（Whisper 批量解码）
 * - [onCleanupResources]  释放子类特有资源
 * - [checkModelReady]     检查指定语言模型是否就绪
 */
abstract class BaseSpeechManager(
    protected val context: Context,
) : SpeechRecognizer {

    companion object {
        private const val TAG = "BaseSpeechManager"
        const val SAMPLE_RATE = 16000
        const val CHANNEL_CONFIG = AudioFormat.CHANNEL_IN_MONO
        const val AUDIO_FORMAT = AudioFormat.ENCODING_PCM_16BIT
        const val READ_CHUNK_SHORTS = 2048  // 2048 short = 4096 bytes ≈ 128ms@16kHz
    }

    protected var audioRecord: AudioRecord? = null
    protected var recordingExecutor: ExecutorService? = null

    @Volatile
    protected var isRecording = false
    protected var currentLanguage: String? = null

    protected val mainHandler = Handler(Looper.getMainLooper())

    // ========== StateFlow（统一管理）==========
    protected val _recognitionState = MutableStateFlow<RecognitionState>(RecognitionState.Idle)
    override val recognitionState: StateFlow<RecognitionState> = _recognitionState.asStateFlow()

    protected val _partialResult = MutableStateFlow<String?>(null)
    override val partialResult: StateFlow<String?> = _partialResult.asStateFlow()

    protected val _finalResult = MutableStateFlow<RecognitionResult?>(null)
    override val finalResult: StateFlow<RecognitionResult?> = _finalResult.asStateFlow()

    protected val _error = MutableStateFlow<String?>(null)
    override val error: StateFlow<String?> = _error.asStateFlow()

    protected val _audioLevel = MutableStateFlow(0f)
    override val audioLevel: StateFlow<Float> = _audioLevel.asStateFlow()

    // ========== 模板方法：子类必须实现 ==========

    /** 初始化/加载识别引擎（在录音线程外调用） */
    protected abstract fun onPrepareRecognizer(languageCode: String)

    /** 处理一帧音频数据（在录音线程中调用） */
    protected abstract fun onAudioChunk(buffer: ShortArray, readCount: Int)

    /** 录音停止后的处理（如 Whisper 批量解码），在录音线程中调用 */
    protected abstract fun onRecordingStopped()

    /** 释放子类特有资源 */
    protected abstract fun onCleanupResources()

    /** 检查指定语言模型是否就绪（委托给各自的 ModelDownloader） */
    protected abstract fun checkModelReady(languageCode: String): Boolean

    /** 获取子类标签（用于日志） */
    protected abstract val tag: String

    /** 获取录音线程名 */
    protected open val recordingThreadName: String get() = "SpeechRecording"

    /** AudioRecord 内部缓冲大小 */
    protected open val audioBufferSize: Int
        get() = AudioRecord.getMinBufferSize(SAMPLE_RATE, CHANNEL_CONFIG, AUDIO_FORMAT)
            .coerceAtLeast(SAMPLE_RATE * 2 * 2)

    // ========== SpeechRecognizer 接口实现 ==========

    @RequiresPermission(Manifest.permission.RECORD_AUDIO)
    override fun startListening(languageCode: String) {
        if (isRecording) {
            Log.w(tag, "Already recording, ignoring start request")
            return
        }

        if (!hasRecordPermission()) {
            mainHandler.post {
                _recognitionState.value = RecognitionState.Error("缺少麦克风权限，请在设置中授权")
                _error.value = "缺少麦克风权限"
            }
            return
        }

        if (!checkModelReady(languageCode)) {
            mainHandler.post {
                _recognitionState.value = RecognitionState.Error("语音模型未下载，请先下载")
                _error.value = "模型未就绪: $languageCode"
            }
            return
        }

        try {
            _partialResult.value = null
            _finalResult.value = null
            _error.value = null
            _recognitionState.value = RecognitionState.Listening
            currentLanguage = languageCode

            onPrepareRecognizer(languageCode)

            audioRecord = AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                SAMPLE_RATE,
                CHANNEL_CONFIG,
                AUDIO_FORMAT,
                audioBufferSize,
            )

            if (audioRecord?.state != AudioRecord.STATE_INITIALIZED) {
                throw IllegalStateException("AudioRecord 初始化失败")
            }

            audioRecord?.startRecording()
            isRecording = true

            recordingExecutor = Executors.newSingleThreadExecutor { r ->
                Thread(r, recordingThreadName).apply { isDaemon = true }
            }
            recordingExecutor?.submit { recordingLoop() }

            Log.d(tag, "Recording started for language: $languageCode")

        } catch (e: Exception) {
            Log.e(tag, "Failed to start listening", e)
            mainHandler.post {
                _recognitionState.value = RecognitionState.Error("语音识别启动失败: ${e.message}")
                _error.value = e.message
            }
            cleanupRecording()
        }
    }

    override fun stopListening() {
        if (!isRecording) return
        Log.d(tag, "Stopping recording...")
        _recognitionState.value = RecognitionState.Processing
        isRecording = false

        try {
            audioRecord?.stop()
        } catch (e: Exception) {
            Log.e(tag, "Error stopping AudioRecord", e)
        }
    }

    override fun cancel() {
        Log.d(tag, "Cancelling recognition")
        isRecording = false
        cleanupRecording()
        mainHandler.post {
            _recognitionState.value = RecognitionState.Idle
            _partialResult.value = null
            _finalResult.value = null
        }
    }

    override fun cleanup() {
        isRecording = false
        cleanupRecording()
        onCleanupResources()
        Log.d(tag, "$tag cleaned up")
    }

    // ========== 通用内部方法 ==========

    private fun recordingLoop() {
        val buffer = ShortArray(READ_CHUNK_SHORTS)

        while (isRecording) {
            val record = audioRecord ?: break
            val readCount = record.read(buffer, 0, buffer.size)
            if (readCount <= 0) continue

            // 音量计算
            val maxAmplitude = buffer.take(readCount).maxOfOrNull { abs(it.toInt()) } ?: 0
            val level = (maxAmplitude / 32768f).coerceIn(0f, 1f)
            mainHandler.post { _audioLevel.value = level }

            // 委托给子类处理
            onAudioChunk(buffer, readCount)
        }

        // 录音结束后处理
        onRecordingStopped()
        cleanupRecording()
    }

    protected fun cleanupRecording() {
        recordingExecutor?.shutdownNow()
        recordingExecutor = null

        try { audioRecord?.stop() } catch (_: Exception) { }
        audioRecord?.release()
        audioRecord = null
    }

    protected fun hasRecordPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context, Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
    }
}
