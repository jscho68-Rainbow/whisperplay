package com.whisperplay.core.subtitle

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File

interface SubtitleExporter {
    /**
     * Exports [srtContent] directly into [targetDirectoryPath] (same folder as the video)
     * when available, otherwise falls back to public Documents/WhisperPlay.
     * Returns a human-readable destination label on success, or null if export fails.
     */
    fun exportSrt(
        videoTitle: String,
        srtContent: String,
        targetDirectoryPath: String? = null,
    ): String?
}

class MediaStoreSubtitleExporter(
    private val context: Context,
) : SubtitleExporter {

    override fun exportSrt(
        videoTitle: String,
        srtContent: String,
        targetDirectoryPath: String?,
    ): String? {
        val fileName = buildSrtFileName(videoTitle)

        // 1. Write directly into the video's exact filesystem folder (same folder as MP4)
        if (!targetDirectoryPath.isNullOrBlank()) {
            val savedDirectly = exportIntoDirectory(File(targetDirectoryPath), fileName, srtContent)
            if (savedDirectly != null) {
                return savedDirectly
            }
        }

        // 2. Fallback when opened via opaque external URI without direct directory access
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            exportViaMediaStore(fileName, srtContent)
        } else {
            exportViaAppExternalDocs(fileName, srtContent)
        }
    }

    private fun exportIntoDirectory(
        directory: File,
        fileName: String,
        srtContent: String,
    ): String? {
        if (!directory.exists() || !directory.isDirectory) return null
        val targetFile = File(directory, fileName)
        return runCatching {
            targetFile.writeText(srtContent, Charsets.UTF_8)
            val folderLabel = directory.name.ifBlank { "동영상 폴더" }
            "$folderLabel/$fileName"
        }.getOrNull()
    }

    private fun exportViaMediaStore(fileName: String, srtContent: String): String? {
        val resolver = context.contentResolver
        val relativePath = "${Environment.DIRECTORY_DOCUMENTS}/$EXPORT_SUBFOLDER/"
        val collection = MediaStore.Files.getContentUri("external")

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
