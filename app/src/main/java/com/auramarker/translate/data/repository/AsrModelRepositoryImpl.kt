package com.auramarker.translate.data.repository

import com.auramarker.translate.data.ml.WhisperModelDownloader
import com.auramarker.translate.domain.repository.AsrModelRepository
import javax.inject.Inject
import javax.inject.Singleton

/**
 * AsrModelRepository 实现
 * 委托给 WhisperModelDownloader 处理实际的模型管理
 */
@Singleton
class AsrModelRepositoryImpl @Inject constructor(
    private val whisperModelDownloader: WhisperModelDownloader,
) : AsrModelRepository {

    override fun isModelReady(): Boolean = whisperModelDownloader.isModelReady()

    override fun isModelReadyForLang(languageCode: String): Boolean =
        whisperModelDownloader.isModelReadyForLang(languageCode)

    override fun getModelSizeMB(): Long = WhisperModelDownloader.MODEL_SIZE_MB

    override suspend fun downloadModel(onProgress: (Float) -> Unit) {
        whisperModelDownloader.downloadModel(onProgress)
    }

    override fun deleteModel(): Boolean = whisperModelDownloader.deleteModel()
}
