package com.whisperplay.core.subtitle

import java.util.Locale

object SrtCodec {

    private val TIME_LINE_REGEX = Regex(
        """^\s*(\d{2}:\d{2}:\d{2}[,\.]\d{3})\s*-->\s*(\d{2}:\d{2}:\d{2}[,\.]\d{3}).*$""",
    )

    fun encode(segments: List<SubtitleSegment>): String {
        val sb = StringBuilder()
        var sequenceIndex = 1
        for (segment in segments) {
            val cleanedText = segment.text.trim()
            if (cleanedText.isEmpty()) continue

            val safeStart = segment.startMs.coerceAtLeast(0L)
            val safeEnd = segment.endMs.coerceAtLeast(safeStart + 1L)

            sb.append(sequenceIndex++)
            sb.append('\n')
            sb.append(formatTimestamp(safeStart))
            sb.append(" --> ")
            sb.append(formatTimestamp(safeEnd))
            sb.append('\n')
            sb.append(cleanedText)
            sb.append("\n\n")
        }
        return sb.toString()
    }

    fun decode(srtContent: String): List<SubtitleSegment> {
        if (srtContent.isBlank()) return emptyList()

        val normalized = srtContent
            .removePrefix("\uFEFF")
            .replace("\r\n", "\n")
            .replace('\r', '\n')

        val blocks = normalized.split(Regex("\n{2,}"))
        val result = mutableListOf<SubtitleSegment>()

        for (rawBlock in blocks) {
            val lines = rawBlock.lines().map { it.trimEnd() }.filter { it.isNotEmpty() }
            if (lines.size < 2) continue

            val timeLineIndex = lines.indexOfFirst { TIME_LINE_REGEX.matches(it) }
            if (timeLineIndex == -1) continue

            val match = TIME_LINE_REGEX.matchEntire(lines[timeLineIndex]) ?: continue
            val startMs = parseTimestamp(match.groupValues[1]) ?: continue
            val endMs = parseTimestamp(match.groupValues[2]) ?: continue

            val textLines = lines.drop(timeLineIndex + 1)
            val text = textLines.joinToString("\n").trim()
            if (text.isEmpty()) continue

            result.add(
                SubtitleSegment(
                    index = result.size + 1,
                    startMs = startMs,
                    endMs = endMs,
                    text = text,
                ),
            )
        }
        return result
    }

    fun formatTimestamp(ms: Long): String {
        val totalMs = ms.coerceAtLeast(0L)
        val hours = totalMs / 3_600_000L
        val minutes = (totalMs % 3_600_000L) / 60_000L
        val seconds = (totalMs % 60_000L) / 1_000L
        val millis = totalMs % 1_000L
        return String.format(Locale.US, "%02d:%02d:%02d,%03d", hours, minutes, seconds, millis)
    }

    fun parseTimestamp(raw: String): Long? {
        val normalized = raw.trim().replace('.', ',')
        val parts = normalized.split(':', ',')
        if (parts.size != 4) return null

        val hours = parts[0].toLongOrNull() ?: return null
        val minutes = parts[1].toLongOrNull() ?: return null
        val seconds = parts[2].toLongOrNull() ?: return null
        val millis = parts[3].toLongOrNull() ?: return null
        if (hours < 0 || minutes !in 0..59 || seconds !in 0..59 || millis !in 0..999) {
            return null
        }

        return hours * 3_600_000L + minutes * 60_000L + seconds * 1_000L + millis
    }
}
