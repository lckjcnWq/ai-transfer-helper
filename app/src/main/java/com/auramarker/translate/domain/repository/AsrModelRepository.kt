package com.auramarker.translate.domain.repository

/**
 * ASR（语音识别）模型仓库接口
 */
interface AsrModelRepository {

    fun isModelReady(): Boolean

    fun isModelReadyForLang(languageCode: String): Boolean

    fun getModelSizeMB(): Long

    suspend fun downloadModel(onProgress: (Float) -> Unit = {})

    fun deleteModel(): Boolean
}
