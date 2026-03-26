package com.auramarker.translate.domain.model

/**
 * 翻译语言对
 * @param sourceLang 源语言（BCP 47 code，如 "zh"、"en"）
 * @param targetLang 目标语言（BCP 47 code）
 */
data class LanguagePair(
    val sourceLang: String,
    val targetLang: String,
) {
    val key: String get() = "${sourceLang}_${targetLang}"

    fun reversed() = LanguagePair(targetLang, sourceLang)

    companion object {
        fun commonPairs() = listOf(
            LanguagePair("en", "zh"),
            LanguagePair("zh", "en"),
            LanguagePair("ja", "zh"),
            LanguagePair("zh", "ja"),
            LanguagePair("ko", "zh"),
            LanguagePair("zh", "ko"),
            LanguagePair("en", "ja"),
            LanguagePair("en", "ko"),
            LanguagePair("fr", "en"),
            LanguagePair("de", "en"),
            LanguagePair("ru", "en"),
            LanguagePair("es", "en"),
            LanguagePair("it", "en"),
        )

        fun needsPivot(sourceLang: String, targetLang: String): Boolean =
            sourceLang != "en" && targetLang != "en"

        fun modelPairsNeeded(sourceLang: String, targetLang: String): List<LanguagePair> {
            return if (needsPivot(sourceLang, targetLang)) {
                listOf(
                    LanguagePair(sourceLang, "en"),
                    LanguagePair("en", targetLang),
                )
            } else {
                listOf(LanguagePair(sourceLang, targetLang))
            }
        }
    }
}
