package com.whisperplay.core.subtitle

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.documentfile.provider.DocumentFile
import java.io.File

interface SubtitleExporter {
    /**
     * Exports [srtContent] alongside the source video when [parentTreeUriString] is provided,
     * otherwise falls back to a public Documents/WhisperPlay folder.
     * Returns a human-readable destination label on success, or null if export fails.
     */
    fun exportSrt(
        videoTitle: String,
        srtContent: String,
        parentTreeUriString: String? = null,
    ): String?
}

class MediaStoreSubtitleExporter(
    private val context: Context,
) : SubtitleExporter {

    override fun exportSrt(
        videoTitle: String,
        srtContent: String,
        parentTreeUriString: String?,
    ): String? {
        val fileName = buildSrtFileName(videoTitle)

        // 1. Prefer writing directly into the video's own SAF folder when tree permission exists
        if (!parentTreeUriString.isNullOrBlank()) {
            val savedInSameFolder = exportIntoDocumentTree(
                treeUri = Uri.parse(parentTreeUriString),
                fileName = fileName,
                srtContent = srtContent,
            )
            if (savedInSameFolder != null) {
                return savedInSameFolder
            }
        }

        // 2. Fallback for single-file picks without parent directory write access
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            exportViaMediaStore(fileName, srtContent)
        } else {
            exportViaAppExternalDocs(fileName, srtContent)
        }
    }

    private fun exportIntoDocumentTree(
        treeUri: Uri,
        fileName: String,
        srtContent: String,
    ): String? {
        val dir = DocumentFile.fromTreeUri(context, treeUri) ?: return null
        if (!dir.exists() || !dir.isDirectory || !dir.canWrite()) return null

        // Overwrite existing .srt with the exact same name in the video folder
        dir.findFile(fileName)?.delete()

        // Use application/octet-stream so ExternalStorageProvider preserves exact ".srt" extension
        val created = dir.createFile("application/octet-stream", fileName) ?: return null
        return try {
            context.contentResolver.openOutputStream(created.uri, "wt")?.use { out ->
                out.write(srtContent.toByteArray(Charsets.UTF_8))
                out.flush()
            } ?: return null

            val folderLabel = dir.name?.takeIf { it.isNotBlank() } ?: "동영상 폴더"
            "$folderLabel/$fileName"
        } catch (_: Throwable) {
            runCatching { created.delete() }
            null
        }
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
