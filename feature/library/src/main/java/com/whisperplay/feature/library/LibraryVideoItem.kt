package com.whisperplay.feature.library

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.documentfile.provider.DocumentFile
import com.whisperplay.core.subtitle.MediaStoreSubtitleExporter
import com.whisperplay.core.subtitle.SubtitleCache

data class LinkedFolder(
    val treeUri: Uri,
    val displayName: String,
)

data class LibraryVideoItem(
    val key: String,
    val uri: Uri,
    val displayName: String,
    val fileSizeBytes: Long?,
    val hasSubtitle: Boolean,
    val parentTreeUri: Uri? = null,
    val folderDisplayName: String? = null,
    val siblingSrtUri: Uri? = null,
)

object VideoMetadataResolver {
    private val VIDEO_EXTENSIONS = setOf("mp4", "mkv", "webm", "mov", "m4v")

    fun resolveFolder(context: Context, treeUri: Uri): LinkedFolder {
        val name = runCatching {
            DocumentFile.fromTreeUri(context, treeUri)?.name
        }.getOrNull()?.takeIf { it.isNotBlank() }
            ?: treeUri.lastPathSegment?.substringAfterLast(':')?.substringAfterLast('/')
            ?: "동영상 폴더"
        return LinkedFolder(treeUri = treeUri, displayName = name)
    }

    fun scanFolder(
        context: Context,
        treeUri: Uri,
        subtitleCache: SubtitleCache,
    ): List<LibraryVideoItem> {
        val dir = runCatching { DocumentFile.fromTreeUri(context, treeUri) }.getOrNull()
            ?: return emptyList()
        if (!dir.exists() || !dir.isDirectory) return emptyList()

        val folderName = dir.name?.takeIf { it.isNotBlank() } ?: "동영상 폴더"
        val children = runCatching { dir.listFiles().toList() }.getOrDefault(emptyList())

        val srtByLowerName = HashMap<String, Uri>()
        for (doc in children) {
            val name = doc.name ?: continue
            if (doc.isFile && name.lowercase().endsWith(".srt")) {
                srtByLowerName[name.lowercase()] = doc.uri
            }
        }

        return children
            .filter { doc -> doc.isFile && isSupportedVideo(doc) }
            .sortedBy { it.name?.lowercase().orEmpty() }
            .map { doc ->
                val name = doc.name ?: "video.mp4"
                val size = doc.length().takeIf { it > 0L }
                val key = subtitleCache.buildVideoKey(doc.uri.toString(), size)
                val expectedSrtName = MediaStoreSubtitleExporter.buildSrtFileName(name).lowercase()
                val siblingSrtUri = srtByLowerName[expectedSrtName]
                LibraryVideoItem(
                    key = key,
                    uri = doc.uri,
                    displayName = name,
                    fileSizeBytes = size,
                    hasSubtitle = subtitleCache.hasSubtitle(key) || siblingSrtUri != null,
                    parentTreeUri = treeUri,
                    folderDisplayName = folderName,
                    siblingSrtUri = siblingSrtUri,
                )
            }
    }

    fun fromUri(
        context: Context,
        uri: Uri,
        subtitleCache: SubtitleCache,
    ): LibraryVideoItem {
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
        return LibraryVideoItem(
            key = key,
            uri = uri,
            displayName = displayName,
            fileSizeBytes = fileSize,
            hasSubtitle = subtitleCache.hasSubtitle(key),
        )
    }

    private fun isSupportedVideo(doc: DocumentFile): Boolean {
        val mime = doc.type
        if (mime != null && mime.startsWith("video/")) return true
        val ext = doc.name?.substringAfterLast('.', "")?.lowercase().orEmpty()
        return ext in VIDEO_EXTENSIONS
    }
}
