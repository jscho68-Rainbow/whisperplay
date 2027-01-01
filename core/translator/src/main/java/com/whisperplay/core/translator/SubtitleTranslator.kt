package com.whisperplay.core.translator

import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.languageid.LanguageIdentification
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import com.whisperplay.core.subtitle.SubtitleSegment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

interface SubtitleTranslator {
    /**
     * Translates all [segments] into Korean offline on-device.
     * Returns original segments untouched if already Korean.
     */
    suspend fun translateToKorean(
        segments: List<SubtitleSegment>,
        sourceLanguageHint: String = "auto",
        onProgress: (percent: Int, statusDetail: String) -> Unit = { _, _ -> },
    ): List<SubtitleSegment>
}

class MlKitKoreanTranslator : SubtitleTranslator {

    override suspend fun translateToKorean(
        segments: List<SubtitleSegment>,
        sourceLanguageHint: String,
        onProgress: (percent: Int, statusDetail: String) -> Unit,
    ): List<SubtitleSegment> = withContext(Dispatchers.Default) {
        if (segments.isEmpty()) return@withContext segments

        val normalizedHint = sourceLanguageHint.lowercase().trim()
        if (normalizedHint == "ko") {
            onProgress(100, "한국어 원문")
            return@withContext segments
        }

        val sourceLangTag = resolveSourceLanguage(normalizedHint, segments)
        if (sourceLangTag == TranslateLanguage.KOREAN) {
            onProgress(100, "한국어 감지됨")
            return@withContext segments
        }

        val options = TranslatorOptions.Builder()
            .setSourceLanguage(sourceLangTag)
            .setTargetLanguage(TranslateLanguage.KOREAN)
            .build()

        val translator = Translation.getClient(options)
        try {
            onProgress(0, "한국어 번역 모델 준비 중...")
            val conditions = DownloadConditions.Builder().build()
            translator.downloadModelIfNeeded(conditions).await()

            val translated = ArrayList<SubtitleSegment>(segments.size)
            val total = segments.size
            var lastReportedPct = -1

            for (i in 0 until total) {
                coroutineContext.ensureActive()
                val seg = segments[i]
                val clean = seg.text.trim()
                val koreanText = if (clean.isEmpty()) {
                    clean
                } else {
                    runCatching { translator.translate(clean).await().trim() }
                        .getOrDefault(clean)
                        .ifBlank { clean }
                }

                translated.add(seg.copy(text = koreanText))

                val pct = (((i + 1) * 100) / total).coerceIn(1, 100)
                if (pct != lastReportedPct) {
                    lastReportedPct = pct
                    onProgress(pct, "한국어 번역 중")
                }
            }
            translated
        } finally {
            runCatching { translator.close() }
        }
    }

    private suspend fun resolveSourceLanguage(
        hint: String,
        segments: List<SubtitleSegment>,
    ): String {
        if (hint.isNotEmpty() && hint != "auto") {
            val mapped = mapToMlKitLanguage(hint)
            if (mapped != null) return mapped
        }

        val sampleText = segments
            .asSequence()
            .map { it.text.trim() }
            .filter { it.isNotEmpty() }
            .take(12)
            .joinToString(" ")
            .take(800)

        if (sampleText.isBlank()) return TranslateLanguage.ENGLISH

        val identifier = LanguageIdentification.getClient()
        val identified = try {
            runCatching { identifier.identifyLanguage(sampleText).await() }.getOrNull()
        } finally {
            runCatching { identifier.close() }
        }

        if (!identified.isNullOrBlank() && identified != "und") {
            val mapped = mapToMlKitLanguage(identified)
            if (mapped != null) return mapped
        }

        val heuristic = LanguageHeuristicDetector.guessLanguageFromText(sampleText)
        return mapToMlKitLanguage(heuristic) ?: TranslateLanguage.ENGLISH
    }

    private fun mapToMlKitLanguage(code: String): String? {
        val base = code.lowercase().substringBefore('-').substringBefore('_')
        val normalized = when (base) {
            "fil" -> "tl" // Filipino -> Tagalog in ML Kit
            "yue" -> "zh" // Cantonese -> Chinese in ML Kit
            else -> base
        }
        return TranslateLanguage.fromLanguageTag(normalized)
    }
}
