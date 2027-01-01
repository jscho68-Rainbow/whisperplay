package com.whisperplay.app

import android.content.Intent
import android.net.Uri
import androidx.core.content.IntentCompat

data class ExternalVideoMatchCandidate(
    val uriString: String,
    val displayName: String,
    val fileSizeBytes: Long?,
)

object ExternalVideoIntentParser {

    fun extractVideoUri(intent: Intent?): Uri? {
        if (intent == null) return null
        return when (intent.action) {
            Intent.ACTION_VIEW -> intent.data
            Intent.ACTION_SEND -> IntentCompat.getParcelableExtra(
                intent,
                Intent.EXTRA_STREAM,
                Uri::class.java,
            )
            else -> null
        }
    }

    /**
     * Matches an externally opened video (from My Files / Google Files content URI)
     * against the app's linked-folder playlist so sibling .srt files and swipe prev/next work.
     */
    fun findMatchingPlaylistIndex(
        incoming: ExternalVideoMatchCandidate,
        playlist: List<ExternalVideoMatchCandidate>,
    ): Int? {
        // 1. Exact URI match
        val exactUriIdx = playlist.indexOfFirst { it.uriString == incoming.uriString }
        if (exactUriIdx >= 0) return exactUriIdx

        val targetName = incoming.displayName.trim()
        if (targetName.isEmpty()) return null

        // 2. Exact displayName + fileSize match (different FileProvider URI pointing to same file)
        if (incoming.fileSizeBytes != null && incoming.fileSizeBytes > 0L) {
            val nameAndSizeIdx = playlist.indexOfFirst { candidate ->
                candidate.displayName.equals(targetName, ignoreCase = true) &&
                    candidate.fileSizeBytes == incoming.fileSizeBytes
            }
            if (nameAndSizeIdx >= 0) return nameAndSizeIdx
        }

        // 3. Unique displayName match fallback when provider omitted file size
        val nameMatches = playlist.indices.filter { idx ->
            playlist[idx].displayName.equals(targetName, ignoreCase = true)
        }
        return if (nameMatches.size == 1) nameMatches.first() else null
    }
}
