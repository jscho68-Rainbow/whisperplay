package com.whisperplay.core.translator

import org.junit.Assert.assertEquals
import org.junit.Test

class LanguageHeuristicDetectorTest {

    @Test
    fun detectsScriptsAccurately() {
        assertEquals("ko", LanguageHeuristicDetector.guessLanguageFromText("안녕하세요 반갑습니다"))
        assertEquals("ja", LanguageHeuristicDetector.guessLanguageFromText("こんにちは、元気ですか？"))
        assertEquals("th", LanguageHeuristicDetector.guessLanguageFromText("สวัสดีครับ ยินดีที่ได้รู้จัก"))
        assertEquals("zh", LanguageHeuristicDetector.guessLanguageFromText("你好世界今天天气很好"))
        assertEquals("en", LanguageHeuristicDetector.guessLanguageFromText("Hello everyone welcome back"))
    }
}
