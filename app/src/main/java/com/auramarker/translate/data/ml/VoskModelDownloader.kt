package com.auramarker.translate.data.ml

import android.content.Context
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipInputStream
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Vosk 模型下载管理器
 *
 * 从 alphacephei.com 官方服务器下载 Vosk 语音识别模型，
 * 自动解压到 app-specific files 目录，供 VoskSpeechManager 使用。
 *
 * 模型下载 URL 格式：https://alphacephei.com/vosk/models/<model-name>.zip
 * 模型解压后存放路径：/data/data/<pkg>/files/<model-name>/
 *
 * 下载策略：
 * - 用户首次选择语言时触发下载
 * - 下载完成后自动加载模型，无需重启 App
 * - 模型文件持久化存储（不受 App 升级影响，仅卸载清除）
 */
@Singleton
class VoskModelDownloader @Inject constructor(
    @ApplicationContext private val context: Context,
    okHttpClient: OkHttpClient,
) : BaseDownloader(okHttpClient) {

    companion object {
        private const val TAG = "VoskModelDownloader"
        private const val VOSK_MODEL_BASE_URL = "https://alphacephei.com/vosk/models"

        /** BCP47 语言代码 → Vosk 模型名称 */
        private val LANGUAGE_MODEL_MAP = mapOf(
            "zh" to "vosk-model-small-cn-0.22",
            "en" to "vosk-model-small-en-us-0.15",
            "ja" to "vosk-model-small-ja-0.22",
            "ko" to "vosk-model-small-ko-0.22",
            "fr" to "vosk-model-small-fr-0.22",
            "de" to "vosk-model-small-de-0.15",
            "ru" to "vosk-model-small-ru-0.22",
            "es" to "vosk-model-small-es-0.42",
            "it" to "vosk-model-small-it-0.22",
        )

        /** 模型估算大小（MB）用于 UI 显示 */
        private val LANGUAGE_MODEL_SIZE = mapOf(
            "zh" to 42L,
            "en" to 40L,
            "ja" to 48L,
            "ko" to 82L,
            "fr" to 41L,
            "de" to 45L,
            "ru" to 45L,
            "es" to 39L,
            "it" to 48L,
        )
    }

    private val _downloadState = MutableStateFlow<Map<String, ModelDownloadState>>(emptyMap())
    val downloadState: StateFlow<Map<String, ModelDownloadState>> = _downloadState.asStateFlow()

    /**
     * 获取模型名称（如 "vosk-model-small-cn-0.22"）
     */
    fun getModelName(languageCode: String): String? = LANGUAGE_MODEL_MAP[languageCode]

    /**
     * 获取模型估算大小（MB）
     */
    fun getModelSizeMB(languageCode: String): Long = LANGUAGE_MODEL_SIZE[languageCode] ?: 40L

    /**
     * 获取模型下载 URL
     */
    fun getModelUrl(languageCode: String): String? {
        val modelName = LANGUAGE_MODEL_MAP[languageCode] ?: return null
        return "$VOSK_MODEL_BASE_URL/$modelName.zip"
    }

    /**
     * 获取模型本地路径（解压后）
     */
    fun getModelPath(languageCode: String): String? {
        val modelName = LANGUAGE_MODEL_MAP[languageCode] ?: return null
        val path = File(context.filesDir, modelName).absolutePath
        return if (File(path).exists()) path else null
    }

    /**
     * 检查模型是否已就绪（已下载且解压）
     */
    fun isModelReady(languageCode: String): Boolean = getModelPath(languageCode) != null

    /**
     * 获取所有已就绪的语言
     */
    fun getReadyLanguages(): Set<String> {
        return LANGUAGE_MODEL_MAP.keys.filter { isModelReady(it) }.toSet()
    }

    /**
     * 下载并解压指定语言的 Vosk 模型
     *
     * @param languageCode BCP47 code
     * @return suspend 挂起直到下载完成，成功返回模型路径，失败抛异常
     */
    suspend fun downloadModel(languageCode: String): String = withContext(Dispatchers.IO) {
        val modelName = LANGUAGE_MODEL_MAP[languageCode]
            ?: throw IllegalArgumentException("Unsupported language: $languageCode")

        val modelPath = File(context.filesDir, modelName).absolutePath

        if (File(modelPath).exists()) {
            Log.d(TAG, "Model already downloaded: $modelName")
            _downloadState.value = _downloadState.value + (languageCode to ModelDownloadState.Downloaded)
            return@withContext modelPath
        }

        val url = getModelUrl(languageCode) ?: throw IllegalStateException("No URL for $languageCode")

        Log.d(TAG, "Starting download: $url -> $modelPath")
        _downloadState.value = _downloadState.value + (languageCode to ModelDownloadState.Downloading(0f))

        val tempZip = File(context.cacheDir, "$modelName.zip")
        try {
            // 1. 用 BaseDownloader 下载 zip 文件（带重试 + 进度）
            downloadWithRetry(url, tempZip) { progress ->
                _downloadState.value = _downloadState.value + (languageCode to ModelDownloadState.Downloading(progress))
            }
            Log.d(TAG, "Download complete, extracting: $modelName")

            // 2. 解压 zip 到目标目录
            extractZip(tempZip, File(modelPath))

            Log.d(TAG, "Model unpacked successfully: $modelName")
            _downloadState.value = _downloadState.value + (languageCode to ModelDownloadState.Downloaded)
            modelPath
        } catch (e: Exception) {
            Log.e(TAG, "Model download failed: $modelName", e)
            File(modelPath).deleteRecursively()
            _downloadState.value = _downloadState.value + (languageCode to ModelDownloadState.Error(e.message ?: "Unknown error"))
            throw e
        } finally {
            tempZip.delete()
        }
    }

    /**
     * 解压 zip 到目标目录，自动剥离顶层目录，含 Zip Slip 防护
     */
    private fun extractZip(zipFile: File, targetDir: File) {
        targetDir.mkdirs()
        val canonicalTargetPath = targetDir.canonicalPath
        ZipInputStream(BufferedInputStream(zipFile.inputStream())).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                // zip 内通常有一层模型名目录，需要剥掉顶层目录
                val entryName = entry.name
                val stripped = if (entryName.contains("/")) {
                    entryName.substringAfter("/")
                } else {
                    entryName
                }
                if (stripped.isNotEmpty()) {
                    val outFile = File(targetDir, stripped)
                    // Zip Slip 防护：确保解压路径不逃逸目标目录
                    if (!outFile.canonicalPath.startsWith(canonicalTargetPath)) {
                        throw SecurityException("Zip entry outside target dir: ${entry.name}")
                    }
                    if (entry.isDirectory) {
                        outFile.mkdirs()
                    } else {
                        outFile.parentFile?.mkdirs()
                        FileOutputStream(outFile).use { fos ->
                            zis.copyTo(fos)
                        }
                    }
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
    }

    /**
     * 删除已下载的模型
     */
    fun deleteModel(languageCode: String): Boolean {
        val modelName = LANGUAGE_MODEL_MAP[languageCode] ?: return false
        val modelPath = File(context.filesDir, modelName)
        val deleted = modelPath.deleteRecursively()
        if (deleted) {
            _downloadState.value = _downloadState.value + (languageCode to ModelDownloadState.NotDownloaded)
        }
        return deleted
    }

    /**
     * 获取当前下载状态
     */
    fun getState(languageCode: String): ModelDownloadState {
        return _downloadState.value[languageCode] ?: ModelDownloadState.NotDownloaded
    }
}

/** 模型下载状态 */
sealed class ModelDownloadState {
    data object NotDownloaded : ModelDownloadState()
    data class Downloading(val progress: Float) : ModelDownloadState() // 0.0 ~ 1.0
    data object Downloaded : ModelDownloadState()
    data class Error(val message: String) : ModelDownloadState()
}
