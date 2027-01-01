package com.whisperplay.feature.library

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.whisperplay.core.subtitle.SubtitleCache

data class ExternalVideoFallback(
    val key: String,
    val uri: Uri,
    val displayName: String,
    val fileSizeBytes: Long?,
    val hasSubtitle: Boolean,
)

object VideoMetadataResolver {
    fun fromUri(
        context: Context,
        uri: Uri,
        subtitleCache: SubtitleCache,
    ): ExternalVideoFallback {
        var displayName = uri.lastPathSegment?.substringAfterLast('/') ?: "video.mp4"
        var fileSize: Long? = null

        runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0 && !cursor.isNull(nameIdx)) {
                        displayName = cursor.getString(nameIdx)
                    }
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                        fileSize = cursor.getLong(sizeIdx)
                    }
                }
            }
        }

        val key = subtitleCache.buildVideoKey(uri.toString(), fileSize)
        return ExternalVideoFallback(
            key = key,
            uri = uri,
            displayName = displayName,
            fileSizeBytes = fileSize,
            hasSubtitle = subtitleCache.hasSubtitle(key),
        )
    }
}
