package com.auramarker.translate.data.repository

import android.util.Log
import com.auramarker.translate.data.ml.ModelDownloader
import com.auramarker.translate.data.ml.OnnxTranslationEngine
import com.auramarker.translate.domain.model.DownloadStatus
import com.auramarker.translate.domain.model.LanguagePair
import com.auramarker.translate.domain.repository.TranslationRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.Dispatchers
import javax.inject.Inject
import javax.inject.Singleton

/**
 * TranslationRepository 实现
 * 基于 Opus-MT + ONNX Runtime 的端侧翻译
 *
 */
@Singleton
class TranslationRepositoryImpl @Inject constructor(
    private val engine: OnnxTranslationEngine,
    private val modelDownloader: ModelDownloader,
) : TranslationRepository {

    companion object {
        private const val TAG = "TranslationRepo"
    }

    private val _downloadedPairs = MutableStateFlow<Set<String>>(emptySet())

    init {
        refreshDownloadedPairs()
    }

    override suspend fun translate(
        text: String,
        sourceLang: String,
        targetLang: String,
    ): Result<String> {
        val needed = LanguagePair.modelPairsNeeded(sourceLang, targetLang)
        for (pair in needed) {
            if (!engine.isModelReady(pair.sourceLang, pair.targetLang)) {
                return Result.failure(
                    IllegalStateException("翻译模型未下载: ${pair.sourceLang}→${pair.targetLang}")
                )
            }
        }

        return runCatching {
            if (LanguagePair.needsPivot(sourceLang, targetLang)) {
                Log.d(TAG, "Pivot: $sourceLang → en → $targetLang")
                engine.loadModel(sourceLang, "en")
                val intermediate = engine.translate(text).getOrThrow()
                engine.loadModel("en", targetLang)
                engine.translate(intermediate).getOrThrow()
            } else {
                engine.loadModel(sourceLang, targetLang)
                engine.translate(text).getOrThrow()
            }
        }
    }

    override fun downloadModel(sourceLang: String, targetLang: String): Flow<DownloadStatus> {
        val needed = LanguagePair.modelPairsNeeded(sourceLang, targetLang)
        return flow {
            emit(DownloadStatus.DOWNLOADING)
            for (pair in needed) {
                if (engine.isModelReady(pair.sourceLang, pair.targetLang)) {
                    Log.d(TAG, "Model already ready: ${pair.key}, skip")
                    continue
                }
                Log.d(TAG, "Downloading model: ${pair.key}")
                modelDownloader.downloadTranslationModel(pair.sourceLang, pair.targetLang)
                    .collect { status ->
                        if (status == DownloadStatus.ERROR) {
                            throw IllegalStateException("下载失败: ${pair.key}")
                        }
                    }
            }
            refreshDownloadedPairs()
            emit(DownloadStatus.DOWNLOADED)
        }.flowOn(Dispatchers.IO)
    }

    override fun isModelDownloaded(sourceLang: String, targetLang: String): Boolean {
        return LanguagePair.modelPairsNeeded(sourceLang, targetLang).all { pair ->
            engine.isModelReady(pair.sourceLang, pair.targetLang)
        }
    }

    override fun getDownloadedLanguagePairs(): Flow<Set<String>> = _downloadedPairs

    override suspend fun deleteModel(sourceLang: String, targetLang: String) {
        LanguagePair.modelPairsNeeded(sourceLang, targetLang).forEach { pair ->
            engine.deleteModel(pair.sourceLang, pair.targetLang)
        }
        refreshDownloadedPairs()
    }

    private fun refreshDownloadedPairs() {
        _downloadedPairs.value = engine.getDownloadedPairs()
    }
}
