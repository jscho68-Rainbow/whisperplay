package com.whisperplay.core.sensevoice

import org.junit.Assert.assertEquals
import org.junit.Test

class SenseVoiceTextUtilsTest {

    @Test
    fun cleansControlTagsAndMapsLanguages() {
        assertEquals(
            "Hello world! Nice to meet you.",
            SherpaSenseVoiceEngine.cleanSenseVoiceText("<|en|><|NEUTRAL|><|Speech|> Hello world!  Nice to meet you. "),
        )
        assertEquals("ja", SherpaSenseVoiceEngine.mapSenseVoiceLanguage("ja"))
        assertEquals("en", SherpaSenseVoiceEngine.mapSenseVoiceLanguage("EN"))
        assertEquals("", SherpaSenseVoiceEngine.mapSenseVoiceLanguage("auto"))
    }
}
