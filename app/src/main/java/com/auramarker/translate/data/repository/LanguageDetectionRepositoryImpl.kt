package com.auramarker.translate.data.repository

import com.auramarker.translate.data.ml.LanguageDetector
import com.auramarker.translate.domain.repository.LanguageDetectionRepository
import javax.inject.Inject
import javax.inject.Singleton

/**
 * LanguageDetectionRepository 实现
 * 基于 MLKit Language Identification 的语言检测
 */
@Singleton
class LanguageDetectionRepositoryImpl @Inject constructor(
    private val languageDetector: LanguageDetector,
) : LanguageDetectionRepository {

    override suspend fun detectLanguage(text: String): String {
        return languageDetector.detectLanguage(text)
    }
}
