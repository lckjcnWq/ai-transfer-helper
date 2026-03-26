package com.auramarker.translate.domain.repository

/**
 * 语言检测仓库接口
 * 封装 MLKit Language Identification，自动检测输入文字的语言
 */
interface LanguageDetectionRepository {

    suspend fun detectLanguage(text: String): String
}
