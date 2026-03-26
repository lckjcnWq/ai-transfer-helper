package com.auramarker.translate.data.ml

import android.content.Context
import android.util.Log
import com.auramarker.translate.domain.model.DownloadStatus
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import okhttp3.OkHttpClient
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 模型下载管理器
 *
 * 从 GitHub Releases / CDN 下载 Opus-MT ONNX 模型及配套文件。
 * 每个语言对需要下载：
 *   - model.onnx   (量化后的 ONNX 模型，~15-25MB)
 *   - vocab.json    (token → id 映射，~500KB)
 *
 */
@Singleton
class ModelDownloader @Inject constructor(
    @ApplicationContext private val context: Context,
    okHttpClient: OkHttpClient,
) : BaseDownloader(okHttpClient) {

    companion object {
        private const val TAG = "ModelDownloader"
        private const val MODELS_DIR = "translation_models"

        /**
         * 模型托管 URL（HuggingFace Xenova ONNX 模型，国内优先 hf-mirror）
         * Xenova 仓库命名：Xenova/opus-mt-{src}-{tgt}
         */
        private val HF_MIRRORS = listOf(
            "https://hf-mirror.com",
            "https://huggingface.co",
        )

        private val MODEL_FILES = listOf(
            "onnx/encoder_model_quantized.onnx" to "encoder.onnx",
            "onnx/decoder_model_quantized.onnx" to "decoder.onnx",
            "vocab.json" to "vocab.json",
            "config.json" to "config.json",
        )

        /**
         * Xenova 仓库命名与 BCP 47 不一致的语言代码映射（基于真实 HTTP 测试）。
         */
        private val LANG_CODE_VARIANTS = mapOf(
            "ja" to listOf("jap", "ja"),  // en-jap 可用，en-ja 不可用
        )

        /**
         * 获取给定语言对的所有可能 Xenova 仓库名。
         * 例如 (en, ja) → ["Xenova/opus-mt-en-ja", "Xenova/opus-mt-en-jap"]
         */
        fun candidateRepoNames(src: String, tgt: String): List<String> {
            val srcVariants = LANG_CODE_VARIANTS[src] ?: listOf(src)
            val tgtVariants = LANG_CODE_VARIANTS[tgt] ?: listOf(tgt)
            return srcVariants.flatMap { s ->
                tgtVariants.map { t -> "Xenova/opus-mt-$s-$t" }
            }
        }
    }

    /**
     * 下载翻译模型（model.onnx + vocab.json）
     */
    fun downloadTranslationModel(sourceLang: String, targetLang: String): Flow<DownloadStatus> =
        flow {
            emit(DownloadStatus.DOWNLOADING)

            val dirName = "opus-mt-${sourceLang}-${targetLang}"
            val targetDir = File(context.filesDir, "$MODELS_DIR/$dirName")
            val candidates = candidateRepoNames(sourceLang, targetLang)

            var lastError: Exception? = null
            for (repoName in candidates) {
                try {
                    Log.d(TAG, "Trying repo: $repoName")
                    downloadBatch(
                        targetDir = targetDir,
                        mirrors = HF_MIRRORS,
                        files = MODEL_FILES,
                        buildUrl = { mirror, remoteFile ->
                            "$mirror/$repoName/resolve/main/$remoteFile"
                        },
                    )
                    Log.d(TAG, "Download success: $repoName")
                    emit(DownloadStatus.DOWNLOADED)
                    return@flow
                } catch (e: Exception) {
                    lastError = e
                    Log.w(TAG, "Repo failed: $repoName — ${e.message}")
                }
            }
            throw lastError ?: IllegalStateException("All repo candidates failed for $dirName")
        }.catch { e ->
            Log.e(TAG, "Download flow error", e)
            emit(DownloadStatus.ERROR)
        }.flowOn(Dispatchers.IO)

    /**
     * 通用文件下载（带进度回调）
     */
    fun download(url: String, targetPath: String): Flow<DownloadStatus> = flow {
        emit(DownloadStatus.DOWNLOADING)

        downloadWithRetry(url, File(targetPath))

        emit(DownloadStatus.DOWNLOADED)
    }.catch { e ->
        Log.e(TAG, "Download flow error", e)
        emit(DownloadStatus.ERROR)
    }.flowOn(Dispatchers.IO)
}
