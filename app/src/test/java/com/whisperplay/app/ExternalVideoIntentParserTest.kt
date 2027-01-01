package com.whisperplay.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ExternalVideoIntentParserTest {

    private val playlist = listOf(
        ExternalVideoMatchCandidate("content://tree/1/ep01.mp4", "ep01.mp4", 120_000_000L),
        ExternalVideoMatchCandidate("content://tree/1/ep02.mp4", "ep02.mp4", 240_000_000L),
        ExternalVideoMatchCandidate("content://tree/2/ep02.mp4", "ep02.mp4", 360_000_000L),
    )

    @Test
    fun matchesExactUriFirst() {
        val incoming = ExternalVideoMatchCandidate("content://tree/1/ep02.mp4", "other.mp4", 1L)
        assertEquals(1, ExternalVideoIntentParser.findMatchingPlaylistIndex(incoming, playlist))
    }

    @Test
    fun matchesByNameAndSizeAcrossDifferentFileProviders() {
        val incoming = ExternalVideoMatchCandidate(
            uriString = "content://com.sec.android.app.myfiles.FileProvider/external/ep02.mp4",
            displayName = "ep02.mp4",
            fileSizeBytes = 360_000_000L,
        )
        assertEquals(2, ExternalVideoIntentParser.findMatchingPlaylistIndex(incoming, playlist))
    }

    @Test
    fun matchesUniqueNameWhenSizeUnavailable() {
        val incoming = ExternalVideoMatchCandidate(
            uriString = "content://com.google.android.apps.nbu.files.provider/ep01.mp4",
            displayName = "EP01.MP4",
            fileSizeBytes = null,
        )
        assertEquals(0, ExternalVideoIntentParser.findMatchingPlaylistIndex(incoming, playlist))
    }

    @Test
    fun returnsNullWhenAmbiguousOrMissing() {
        val ambiguous = ExternalVideoMatchCandidate("content://files/ep02.mp4", "ep02.mp4", null)
        assertNull(ExternalVideoIntentParser.findMatchingPlaylistIndex(ambiguous, playlist))

        val missing = ExternalVideoMatchCandidate("content://files/unknown.mp4", "unknown.mp4", 500L)
        assertNull(ExternalVideoIntentParser.findMatchingPlaylistIndex(missing, playlist))
    }
}
