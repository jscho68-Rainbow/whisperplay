package com.whisperplay.core.settings

import org.junit.Assert.assertEquals
import org.junit.Test

class SttEngineRouterTest {

    @Test
    fun recommendsSenseVoiceForEnglishJapaneseKoreanChineseAndWhisperForTagalogThai() {
        assertEquals(ResolvedSttEngine.SENSE_VOICE, SttEngineRouter.recommendedEngineForLanguage("en"))
        assertEquals(ResolvedSttEngine.SENSE_VOICE, SttEngineRouter.recommendedEngineForLanguage("ja"))
        assertEquals(ResolvedSttEngine.SENSE_VOICE, SttEngineRouter.recommendedEngineForLanguage("ko"))
        assertEquals(ResolvedSttEngine.WHISPER, SttEngineRouter.recommendedEngineForLanguage("tl"))
        assertEquals(ResolvedSttEngine.WHISPER, SttEngineRouter.recommendedEngineForLanguage("th"))
    }

    @Test
    fun autoModeUsesSenseVoiceWhenInstalledAndFallsBackToWhisperOtherwise() {
        assertEquals(
            ResolvedSttEngine.SENSE_VOICE,
            SttEngineRouter.resolveEngine(
                mode = SttEngineMode.AUTO,
                languageCode = "ja",
                senseVoiceInstalled = true,
                whisperInstalled = true,
            ),
        )
        assertEquals(
            ResolvedSttEngine.WHISPER,
            SttEngineRouter.resolveEngine(
                mode = SttEngineMode.AUTO,
                languageCode = "ja",
                senseVoiceInstalled = false,
                whisperInstalled = true,
            ),
        )
        assertEquals(
            ResolvedSttEngine.WHISPER,
            SttEngineRouter.resolveEngine(
                mode = SttEngineMode.AUTO,
                languageCode = "tl",
                senseVoiceInstalled = true,
                whisperInstalled = true,
            ),
        )
    }
}
