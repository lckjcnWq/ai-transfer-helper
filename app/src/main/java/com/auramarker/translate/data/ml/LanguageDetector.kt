package com.auramarker.translate.data.ml

import com.google.mlkit.nl.languageid.LanguageIdentification
import com.google.mlkit.nl.languageid.LanguageIdentificationOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

/**
 * MLKit Language Identification 封装
 *
 * 离线检测输入文字的语言。
 */
@Singleton
class LanguageDetector @Inject constructor() {

    private val languageIdentifier = LanguageIdentification.getClient(
        LanguageIdentificationOptions.Builder()
            .setConfidenceThreshold(0.5f)
            .build()
    )

    /**
     * 检测文字语言
     * @return BCP 47 语言代码，检测失败返回 "und"（undetermined）
     */
    suspend fun detectLanguage(text: String): String = suspendCancellableCoroutine { cont ->
        if (text.isBlank()) {
            cont.resume("und")
            return@suspendCancellableCoroutine
        }

        languageIdentifier.identifyLanguage(text)
            .addOnSuccessListener { languageCode ->
                cont.resume(languageCode ?: "und")
            }
            .addOnFailureListener {
                cont.resume("und")
            }
    }

    fun cleanup() {
        languageIdentifier.close()
    }
}
