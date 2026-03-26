package com.auramarker.translate.domain.repository

import com.auramarker.translate.domain.model.DownloadStatus
import kotlinx.coroutines.flow.Flow

/**
 * 翻译仓库接口
 */
interface TranslationRepository {

    suspend fun translate(
        text: String,
        sourceLang: String,
        targetLang: String,
    ): Result<String>

    fun downloadModel(sourceLang: String, targetLang: String): Flow<DownloadStatus>

    fun isModelDownloaded(sourceLang: String, targetLang: String): Boolean

    fun getDownloadedLanguagePairs(): Flow<Set<String>>

    suspend fun deleteModel(sourceLang: String, targetLang: String)
}
