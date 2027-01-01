package com.whisperplay.core.subtitle

/**
 * Pure, testable cue lookup for synchronizing parsed SRT segments with player position.
 */
object SubtitleTimeline {

    fun findActiveText(
        segments: List<SubtitleSegment>,
        positionMs: Long,
    ): String? {
        if (segments.isEmpty() || positionMs < 0L) return null

        // Collect all overlapping segments active at positionMs (supports slight overlaps cleanly)
        val activeLines = mutableListOf<String>()
        for (segment in segments) {
            if (positionMs in segment.startMs..segment.endMs) {
                val text = segment.text.trim()
                if (text.isNotEmpty()) {
                    activeLines.add(text)
                }
            } else if (segment.startMs > positionMs && activeLines.isNotEmpty()) {
                break
            }
        }
        return if (activeLines.isEmpty()) null else activeLines.joinToString("\n")
    }
}
