package com.whisperplay.core.settings

data class AppSettings(
    val doubleTapSeekSeconds: Int = DEFAULT_DOUBLE_TAP_SEEK_SECONDS,
    val defaultLanguageCode: String = DEFAULT_LANGUAGE_CODE,
    val selectedModelId: String = DEFAULT_MODEL_ID,
    val subtitleFontSizeSp: Int = DEFAULT_SUBTITLE_FONT_SIZE_SP,
    val subtitlesEnabledByDefault: Boolean = true,
) {
    companion object {
        const val DEFAULT_DOUBLE_TAP_SEEK_SECONDS = 10
        const val DEFAULT_LANGUAGE_CODE = "auto"
        const val DEFAULT_MODEL_ID = "small-q5_1"
        const val DEFAULT_SUBTITLE_FONT_SIZE_SP = 18

        val DOUBLE_TAP_SEEK_OPTIONS = listOf(5, 10, 15, 30)
        val SUBTITLE_FONT_SIZE_OPTIONS = listOf(14, 18, 22, 26)
    }
}

data class LanguageOption(
    val code: String,
    val label: String,
)

object SupportedLanguages {
    val all: List<LanguageOption> = listOf(
        LanguageOption("auto", "자동 감지 (Auto)"),
        LanguageOption("en", "영어 (English)"),
        LanguageOption("ja", "일본어 (日本語)"),
        LanguageOption("tl", "필리핀어 (Filipino / Tagalog)"),
        LanguageOption("th", "태국어 (ไทย)"),
        LanguageOption("ko", "한국어 (Korean)"),
        LanguageOption("zh", "중국어 (中文)"),
        LanguageOption("vi", "베트남어 (Tiếng Việt)"),
        LanguageOption("id", "인도네시아어 (Bahasa Indonesia)"),
        LanguageOption("es", "스페인어 (Español)"),
        LanguageOption("fr", "프랑스어 (Français)"),
        LanguageOption("de", "독일어 (Deutsch)"),
    )

    fun labelFor(code: String): String =
        all.firstOrNull { it.code == code }?.label ?: code
}
