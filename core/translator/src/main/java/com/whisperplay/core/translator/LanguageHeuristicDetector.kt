package com.whisperplay.core.translator

/**
 * Pure, testable script heuristic fallback for identifying subtitle language
 * when ML Kit language identification returns "und" on short/noisy cues.
 */
object LanguageHeuristicDetector {

    fun guessLanguageFromText(text: String): String {
        var hangul = 0
        var kana = 0
        var thai = 0
        var cjk = 0
        var latin = 0

        for (ch in text) {
            val code = ch.code
            when {
                code in 0xAC00..0xD7A3 || code in 0x1100..0x11FF || code in 0x3130..0x318F -> hangul++
                code in 0x3040..0x309F || code in 0x30A0..0x30FF -> kana++
                code in 0x0E00..0x0E7F -> thai++
                code in 0x4E00..0x9FFF -> cjk++
                ch in 'A'..'Z' || ch in 'a'..'z' -> latin++
            }
        }

        return when {
            hangul >= 3 && hangul >= kana && hangul >= thai -> "ko"
            kana >= 2 -> "ja"
            thai >= 3 -> "th"
            cjk >= 3 && kana == 0 -> "zh"
            latin >= 3 -> "en"
            else -> "en"
        }
    }
}
