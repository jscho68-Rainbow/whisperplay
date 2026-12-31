package com.whisperplay.core.subtitle

data class SubtitleSegment(
    val index: Int,
    val startMs: Long,
    val endMs: Long,
    val text: String,
)
