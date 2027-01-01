package com.whisperplay.core.subtitle

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SrtCodecTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun encodeAndDecodeRoundTripPreservesMultilingualText() {
        val input = listOf(
            SubtitleSegment(1, 0L, 1_500L, "Hello, welcome to WhisperPlay!"),
            SubtitleSegment(2, 2_000L, 4_250L, "こんにちは、字幕テストです。"),
            SubtitleSegment(3, 5_000L, 7_100L, "Kumusta ka?\nสวัสดีครับ"),
        )

        val srt = SrtCodec.encode(input)
        val decoded = SrtCodec.decode(srt)

        assertEquals(3, decoded.size)
        assertEquals(input[0].text, decoded[0].text)
        assertEquals(input[1].startMs, decoded[1].startMs)
        assertEquals(input[1].endMs, decoded[1].endMs)
        assertEquals(input[2].text, decoded[2].text)
    }

    @Test
    fun encodeSkipsBlankSegmentsAndReindexes() {
        val input = listOf(
            SubtitleSegment(1, 0L, 1000L, "   "),
            SubtitleSegment(2, 1000L, 2000L, "Valid cue"),
        )

        val decoded = SrtCodec.decode(SrtCodec.encode(input))
        assertEquals(1, decoded.size)
        assertEquals(1, decoded[0].index)
        assertEquals("Valid cue", decoded[0].text)
    }

    @Test
    fun fileSubtitleCacheSavesReadsAndDeletes() {
        val cache = FileSubtitleCache(tempFolder.newFolder("subtitles"))
        val key = cache.buildVideoKey("content://media/video/42", 123456L)

        assertFalse(cache.hasSubtitle(key))
        assertNull(cache.getCachedSrt(key))

        val saved = cache.saveSrt(
            key,
            listOf(SubtitleSegment(1, 500L, 2500L, "Sample subtitle")),
        )
        assertTrue(saved.exists())
        assertTrue(cache.hasSubtitle(key))
        assertNotNull(cache.getCachedSrt(key))

        assertTrue(cache.deleteSubtitle(key))
        assertFalse(cache.hasSubtitle(key))
    }

    @Test
    fun subtitleTimelineFindsActiveCueAndHandlesGaps() {
        val segments = listOf(
            SubtitleSegment(1, 1_000L, 3_000L, "First line"),
            SubtitleSegment(2, 4_000L, 6_000L, "Second line"),
        )
        assertNull(SubtitleTimeline.findActiveText(segments, 500L))
        assertEquals("First line", SubtitleTimeline.findActiveText(segments, 1_500L))
        assertNull(SubtitleTimeline.findActiveText(segments, 3_500L))
        assertEquals("Second line", SubtitleTimeline.findActiveText(segments, 5_000L))
        assertEquals("my_movie.srt", MediaStoreSubtitleExporter.buildSrtFileName("my:movie.mp4"))
    }
}
