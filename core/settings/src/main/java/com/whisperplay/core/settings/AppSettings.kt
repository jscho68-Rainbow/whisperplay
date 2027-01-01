package com.whisperplay.core.settings

enum class SttEngineMode(
    val id: String,
    val label: String,
    val description: String,
) {
    AUTO(
        id = "auto",
        label = "언어별 자동 (추천)",
        description = "영/일/한/중은 SenseVoice 초고속, 필리핀어·태국어 등은 Whisper 자동 선택",
    ),
    SENSE_VOICE(
        id = "sensevoice",
        label = "SenseVoice 초고속",
        description = "영/일/한/중 5~10배 고속 처리 (미지원 언어는 Whisper로 자동 전환)",
    ),
    WHISPER(
        id = "whisper",
        label = "Whisper 다국어",
        description = "99개 언어 범용 지원 (+Silero VAD 가속)",
    );

    companion object {
        fun fromId(id: String?): SttEngineMode =
            entries.firstOrNull { it.id == id } ?: AUTO
    }
}

enum class ResolvedSttEngine(val shortLabel: String, val badgeLabel: String) {
    SENSE_VOICE("SenseVoice 초고속", "⚡ SenseVoice 고속 (5~10배)"),
    WHISPER("Whisper (+VAD)", "🌐 Whisper 다국어 (+VAD)"),
}

/**
 * Pure, testable engine selector routing languages to the fastest accurate on-device STT engine.
 */
object SttEngineRouter {
    val SENSE_VOICE_LANGUAGES: Set<String> = setOf("auto", "en", "ja", "ko", "zh")

    fun supportsSenseVoice(languageCode: String): Boolean =
        languageCode.lowercase() in SENSE_VOICE_LANGUAGES

    fun recommendedEngineForLanguage(languageCode: String): ResolvedSttEngine =
        if (supportsSenseVoice(languageCode)) ResolvedSttEngine.SENSE_VOICE else ResolvedSttEngine.WHISPER

    fun resolveEngine(
        mode: SttEngineMode,
        languageCode: String,
        senseVoiceInstalled: Boolean,
        whisperInstalled: Boolean,
    ): ResolvedSttEngine {
        val supportsFast = supportsSenseVoice(languageCode)
        return when (mode) {
            SttEngineMode.WHISPER -> ResolvedSttEngine.WHISPER
            SttEngineMode.SENSE_VOICE -> {
                if (supportsFast) ResolvedSttEngine.SENSE_VOICE else ResolvedSttEngine.WHISPER
            }
            SttEngineMode.AUTO -> {
                if (!supportsFast) {
                    ResolvedSttEngine.WHISPER
                } else if (senseVoiceInstalled || !whisperInstalled) {
                    ResolvedSttEngine.SENSE_VOICE
                } else {
                    // Gracefully keep working with existing Whisper model until user downloads SenseVoice
                    ResolvedSttEngine.WHISPER
                }
            }
        }
    }
}

data class AppSettings(
    val doubleTapSeekSeconds: Int = DEFAULT_DOUBLE_TAP_SEEK_SECONDS,
    val defaultLanguageCode: String = DEFAULT_LANGUAGE_CODE,
    val sttEngineMode: SttEngineMode = SttEngineMode.AUTO,
    val translateToKorean: Boolean = true,
    val selectedModelId: String = DEFAULT_MODEL_ID,
    val subtitleFontSizeSp: Int = DEFAULT_SUBTITLE_FONT_SIZE_SP,
    val subtitleBgAlphaPercent: Int = DEFAULT_SUBTITLE_BG_ALPHA_PERCENT,
    val subtitlesEnabledByDefault: Boolean = true,
) {
    companion object {
        const val DEFAULT_DOUBLE_TAP_SEEK_SECONDS = 10
        const val DEFAULT_LANGUAGE_CODE = "auto"
        const val DEFAULT_MODEL_ID = "small-q5_1"
        const val DEFAULT_SUBTITLE_FONT_SIZE_SP = 18
        const val DEFAULT_SUBTITLE_BG_ALPHA_PERCENT = 20
        const val MIN_SUBTITLE_FONT_SIZE_SP = 10
        const val MAX_SUBTITLE_FONT_SIZE_SP = 36

        val DOUBLE_TAP_SEEK_OPTIONS = listOf(5, 10, 15, 30)
        val SUBTITLE_FONT_SIZE_OPTIONS = listOf(14, 18, 22, 26)
        val SUBTITLE_BG_ALPHA_OPTIONS = listOf(
            0 to "투명 (그림자만)",
            20 to "아주 옅게 (추천)",
            45 to "반투명",
        )
    }
}

data class LanguageOption(
    val code: String,
    val label: String,
    val recommendedEngine: ResolvedSttEngine,
)

object SupportedLanguages {
    val all: List<LanguageOption> = listOf(
        LanguageOption("auto", "자동 감지 (Auto)", ResolvedSttEngine.SENSE_VOICE),
        LanguageOption("en", "영어 (English)", ResolvedSttEngine.SENSE_VOICE),
        LanguageOption("ja", "일본어 (日本語)", ResolvedSttEngine.SENSE_VOICE),
        LanguageOption("ko", "한국어 (Korean)", ResolvedSttEngine.SENSE_VOICE),
        LanguageOption("zh", "중국어 (中文)", ResolvedSttEngine.SENSE_VOICE),
        LanguageOption("tl", "필리핀어 (Filipino / Tagalog)", ResolvedSttEngine.WHISPER),
        LanguageOption("th", "태국어 (ไทย)", ResolvedSttEngine.WHISPER),
        LanguageOption("vi", "베트남어 (Tiếng Việt)", ResolvedSttEngine.WHISPER),
        LanguageOption("id", "인도네시아어 (Bahasa Indonesia)", ResolvedSttEngine.WHISPER),
        LanguageOption("es", "스페인어 (Español)", ResolvedSttEngine.WHISPER),
        LanguageOption("fr", "프랑스어 (Français)", ResolvedSttEngine.WHISPER),
        LanguageOption("de", "독일어 (Deutsch)", ResolvedSttEngine.WHISPER),
    )

    fun labelFor(code: String): String =
        all.firstOrNull { it.code == code }?.label ?: code
}
