package com.auramarker.translate.domain.model

/**
 * 翻译语言（BCP 47 标准）
 * @param code BCP 47 language code, e.g. "zh", "en", "ja", "ko"
 * @param displayName 显示名称
 * @param nativeName 本地名称
 */
data class Language(
    val code: String,
    val displayName: String,
    val nativeName: String,
) {
    companion object {
        val SUPPORTED = listOf(
            Language("zh", "简体中文", "中文"),
            Language("en", "英文", "English"),
            Language("ja", "日文", "日本語"),
            Language("ko", "韩文", "한국어"),
            Language("fr", "法文", "Français"),
            Language("de", "德文", "Deutsch"),
            Language("ru", "俄文", "Русский"),
            Language("es", "西班牙文", "Español"),
            Language("it", "意大利文", "Italiano"),
        )

        fun findByCode(code: String): Language? = SUPPORTED.find { it.code == code }
        fun findByDisplayName(name: String): Language? = SUPPORTED.find {
            it.displayName == name || it.nativeName == name
        }
    }
}
