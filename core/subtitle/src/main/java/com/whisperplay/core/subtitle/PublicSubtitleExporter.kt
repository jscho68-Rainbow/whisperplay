package com.whisperplay.core.subtitle

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File

interface SubtitleExporter {
    /**
     * Exports [srtContent] to a user-visible location (e.g. Documents/WhisperPlay/<name>.srt).
     * Returns a human-readable relative path on success, or null if export fails.
     */
    fun exportSrt(videoTitle: String, srtContent: String): String?
}

class MediaStoreSubtitleExporter(
    private val context: Context,
) : SubtitleExporter {

    override fun exportSrt(videoTitle: String, srtContent: String): String? {
        val fileName = buildSrtFileName(videoTitle)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            exportViaMediaStore(fileName, srtContent)
        } else {
            exportViaAppExternalDocs(fileName, srtContent)
        }
    }

    private fun exportViaMediaStore(fileName: String, srtContent: String): String? {
        val resolver = context.contentResolver
        val relativePath = "${Environment.DIRECTORY_DOCUMENTS}/$EXPORT_SUBFOLDER/"
        val collection = MediaStore.Files.getContentUri("external")

        // Remove previous export with the same filename owned by this app so re-generation overwrites cleanly
        runCatching {
            resolver.delete(
                collection,
                "${MediaStore.MediaColumns.DISPLAY_NAME} = ? AND ${MediaStore.MediaColumns.RELATIVE_PATH} = ?",
                arrayOf(fileName, relativePath),
            )
        }

        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
            put(MediaStore.MediaColumns.MIME_TYPE, "application/x-subrip")
            put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }

        val uri = runCatching { resolver.insert(collection, values) }.getOrNull() ?: return null
        return try {
            resolver.openOutputStream(uri)?.use { out ->
                out.write(srtContent.toByteArray(Charsets.UTF_8))
                out.flush()
            } ?: return null

            val doneValues = ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
            }
            resolver.update(uri, doneValues, null, null)
            "Documents/$EXPORT_SUBFOLDER/$fileName"
        } catch (_: Throwable) {
            runCatching { resolver.delete(uri, null, null) }
            null
        }
    }

    private fun exportViaAppExternalDocs(fileName: String, srtContent: String): String? {
        val baseDir = context.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS) ?: return null
        val targetDir = File(baseDir, EXPORT_SUBFOLDER).apply { mkdirs() }
        val outFile = File(targetDir, fileName)
        return runCatching {
            outFile.writeText(srtContent, Charsets.UTF_8)
            outFile.absolutePath
        }.getOrNull()
    }

    companion object {
        const val EXPORT_SUBFOLDER = "WhisperPlay"

        fun buildSrtFileName(videoTitle: String): String {
            val withoutExt = videoTitle.substringBeforeLast('.', videoTitle).trim()
            val sanitized = withoutExt
                .replace(Regex("""[\\/:*?"<>|]"""), "_")
                .ifBlank { "subtitle" }
            return "$sanitized.srt"
        }
    }
}
