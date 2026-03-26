package com.auramarker.translate.data.ml

import android.content.Context
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 语音识别模型下载管理器（混合引擎）
 *
 * 从 HuggingFace（hf-mirror.com 国内镜像）下载两套模型：
 *
 * 1. SenseVoice（阿里 FunAudioLLM）— 中/英/日/韩 识别（CER 中文 ~3%，WER 英文 ~3%）
 *    {filesDir}/sensevoice/
 *      ├── model.int8.onnx  (228MB)
 *      └── tokens.txt       (0.3MB)
 *
 * 2. Whisper-small — 欧洲语言回退（fr/de/ru/es/it）
 *    {filesDir}/whisper-small/
 *      ├── small-encoder.int8.onnx  (107MB)
 *      ├── small-decoder.int8.onnx  (250MB)
 *      └── small-tokens.txt         (0.8MB)
 */
@Singleton
class WhisperModelDownloader @Inject constructor(
    @ApplicationContext private val context: Context,
    okHttpClient: OkHttpClient,
) : BaseDownloader(okHttpClient) {

    companion object {
        private const val TAG = "WhisperModelDownloader"

        private val HF_MIRRORS = listOf(
            "https://hf-mirror.com",
            "https://huggingface.co",
        )

        // ===== SenseVoice (zh/en/ja/ko) =====
        private const val SENSE_VOICE_DIR = "sensevoice"
        private const val SENSE_VOICE_REPO = "csukuangfj/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-2024-07-17"
        private val SENSE_VOICE_FILES = listOf("model.int8.onnx" to "model.int8.onnx", "tokens.txt" to "tokens.txt")
        private const val SENSE_VOICE_SIZE_MB = 229L

        // ===== Whisper-small (fr/de/ru/es/it) =====
        private const val WHISPER_DIR = "whisper-small"
        private const val WHISPER_REPO = "csukuangfj/sherpa-onnx-whisper-small"
        private val WHISPER_FILES = listOf(
            "small-encoder.int8.onnx" to "small-encoder.int8.onnx",
            "small-decoder.int8.onnx" to "small-decoder.int8.onnx",
            "small-tokens.txt" to "small-tokens.txt",
        )
        private const val WHISPER_SIZE_MB = 358L

        /** SenseVoice 支持的语言（高精度） */
        val SENSE_VOICE_LANGS = setOf("zh", "en", "ja", "ko")

        /** 两套模型估算总大小（MB）用于 UI 显示 */
        const val MODEL_SIZE_MB = SENSE_VOICE_SIZE_MB + WHISPER_SIZE_MB  // ~587MB
    }

    /** 给定语言是否使用 SenseVoice */
    fun useSenseVoice(lang: String): Boolean = lang in SENSE_VOICE_LANGS

    // ===== SenseVoice 路径 =====
    fun getSenseVoiceDir(): File = File(context.filesDir, SENSE_VOICE_DIR)
    fun getSenseVoiceModelPath(): String = File(getSenseVoiceDir(), "model.int8.onnx").absolutePath
    fun getSenseVoiceTokensPath(): String = File(getSenseVoiceDir(), "tokens.txt").absolutePath

    // ===== Whisper 路径 =====
    fun getWhisperDir(): File = File(context.filesDir, WHISPER_DIR)
    fun getWhisperEncoderPath(): String = File(getWhisperDir(), "small-encoder.int8.onnx").absolutePath
    fun getWhisperDecoderPath(): String = File(getWhisperDir(), "small-decoder.int8.onnx").absolutePath
    fun getWhisperTokensPath(): String = File(getWhisperDir(), "small-tokens.txt").absolutePath

    fun isSenseVoiceReady(): Boolean {
        val dir = getSenseVoiceDir()
        return SENSE_VOICE_FILES.all { (_, local) -> File(dir, local).let { f -> f.exists() && f.length() > 0 } }
    }

    fun isWhisperReady(): Boolean {
        val dir = getWhisperDir()
        return WHISPER_FILES.all { (_, local) -> File(dir, local).let { f -> f.exists() && f.length() > 0 } }
    }

    /**
     * 检查指定语言的模型是否已就绪
     */
    fun isModelReady(): Boolean = isSenseVoiceReady() && isWhisperReady()

    fun isModelReadyForLang(lang: String): Boolean {
        return if (useSenseVoice(lang)) isSenseVoiceReady() else isWhisperReady()
    }

    /**
     * 下载两套模型（约 587MB）
     */
    suspend fun downloadModel(
        onProgress: (Float) -> Unit = {},
    ): String = withContext(Dispatchers.IO) {
        // 1. 下载 SenseVoice
        Log.d(TAG, "Downloading SenseVoice model (~${SENSE_VOICE_SIZE_MB}MB)")
        downloadBatch(
            targetDir = getSenseVoiceDir(),
            mirrors = HF_MIRRORS,
            files = SENSE_VOICE_FILES,
            buildUrl = { mirror, remoteFile -> "$mirror/$SENSE_VOICE_REPO/resolve/main/$remoteFile" },
            onFileProgress = { p -> onProgress(p * 0.4f) },
        )

        // 2. 下载 Whisper-small
        Log.d(TAG, "Downloading Whisper-small model (~${WHISPER_SIZE_MB}MB)")
        downloadBatch(
            targetDir = getWhisperDir(),
            mirrors = HF_MIRRORS,
            files = WHISPER_FILES,
            buildUrl = { mirror, remoteFile -> "$mirror/$WHISPER_REPO/resolve/main/$remoteFile" },
            onFileProgress = { p -> onProgress(0.4f + p * 0.6f) },
        )

        Log.d(TAG, "All ASR models download complete")
        context.filesDir.absolutePath
    }

    /**
     * 删除已下载的所有模型
     */
    fun deleteModel(): Boolean {
        val a = getSenseVoiceDir().deleteRecursively()
        val b = getWhisperDir().deleteRecursively()
        if (a || b) Log.d(TAG, "ASR models deleted")
        return a && b
    }
}
