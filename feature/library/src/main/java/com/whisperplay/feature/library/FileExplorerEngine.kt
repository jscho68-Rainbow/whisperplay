package com.whisperplay.feature.library

import com.whisperplay.core.subtitle.MediaStoreSubtitleExporter
import com.whisperplay.core.subtitle.SubtitleCache
import java.io.File

enum class ExplorerSortOrder(val label: String) {
    NAME_ASC("이름순"),
    DATE_DESC("최신순"),
    SIZE_DESC("크기순"),
}

data class ExplorerShortcut(
    val label: String,
    val path: String,
)

data class ExplorerFolderItem(
    val path: String,
    val name: String,
    val videoCount: Int,
    val subFolderCount: Int,
)

data class ExplorerVideoItem(
    val key: String,
    val filePath: String,
    val parentDirectoryPath: String,
    val displayName: String,
    val fileSizeBytes: Long,
    val lastModifiedMs: Long,
    val siblingSrtPath: String?,
    val hasSubtitle: Boolean,
)

data class ExplorerDirectoryListing(
    val rootPath: String,
    val currentPath: String,
    val parentPath: String?,
    val folders: List<ExplorerFolderItem>,
    val videos: List<ExplorerVideoItem>,
)

/**
 * Pure filesystem explorer block for browsing local device directories,
 * discovering video files, and detecting sibling .srt subtitle files in the same folder.
 */
object FileExplorerEngine {

    private val VIDEO_EXTENSIONS = setOf("mp4", "mkv", "webm", "mov", "m4v", "avi")
    private val IGNORED_ROOT_FOLDERS = setOf("Android", "LOST.DIR")

    fun buildShortcuts(rootDir: File): List<ExplorerShortcut> {
        val rootPath = rootDir.absolutePath
        val candidates = listOf(
            "내장 메모리" to rootDir,
            "Movies" to File(rootDir, "Movies"),
            "Download" to File(rootDir, "Download"),
            "DCIM" to File(rootDir, "DCIM"),
            "Documents" to File(rootDir, "Documents"),
        )
        return candidates
            .filter { (_, dir) -> dir.exists() && dir.isDirectory }
            .map { (label, dir) -> ExplorerShortcut(label = label, path = dir.absolutePath) }
            .ifEmpty { listOf(ExplorerShortcut("내장 메모리", rootPath)) }
    }

    fun listDirectory(
        rootDir: File,
        currentDir: File,
        subtitleCache: SubtitleCache,
        sortOrder: ExplorerSortOrder = ExplorerSortOrder.NAME_ASC,
        hideSystemFolders: Boolean = true,
    ): ExplorerDirectoryListing {
        val safeRoot = rootDir.canonicalFile
        val safeCurrent = if (currentDir.exists() && currentDir.isDirectory) {
            currentDir.canonicalFile
        } else {
            safeRoot
        }

        val isAtRoot = safeCurrent.path == safeRoot.path
        val parentPath = if (!isAtRoot) {
            safeCurrent.parentFile?.canonicalPath ?: safeRoot.path
        } else {
            null
        }

        val children = safeCurrent.listFiles()?.toList().orEmpty()

        val srtByLowerName = HashMap<String, File>()
        for (child in children) {
            if (child.isFile && child.name.lowercase().endsWith(".srt") && child.length() > 0L) {
                srtByLowerName[child.name.lowercase()] = child
            }
        }

        val folders = children
            .filter { child ->
                child.isDirectory &&
                    !child.name.startsWith(".") &&
                    (!hideSystemFolders || !(isAtRoot && child.name in IGNORED_ROOT_FOLDERS))
            }
            .map { dir ->
                val subChildren = dir.listFiles().orEmpty()
                val directVideos = subChildren.count { it.isFile && isSupportedVideo(it) }
                val directSubDirs = subChildren.count { it.isDirectory && !it.name.startsWith(".") }
                ExplorerFolderItem(
                    path = dir.absolutePath,
                    name = dir.name,
                    videoCount = directVideos,
                    subFolderCount = directSubDirs,
                )
            }
            .sortedBy { it.name.lowercase() }

        val rawVideos = children
            .filter { child -> child.isFile && !child.name.startsWith(".") && isSupportedVideo(child) }
            .map { file ->
                val size = file.length()
                val key = subtitleCache.buildVideoKey(file.absolutePath, size)
                val expectedSrt = MediaStoreSubtitleExporter.buildSrtFileName(file.name).lowercase()
                val siblingSrt = srtByLowerName[expectedSrt]
                ExplorerVideoItem(
                    key = key,
                    filePath = file.absolutePath,
                    parentDirectoryPath = safeCurrent.absolutePath,
                    displayName = file.name,
                    fileSizeBytes = size,
                    lastModifiedMs = file.lastModified(),
                    siblingSrtPath = siblingSrt?.absolutePath,
                    hasSubtitle = siblingSrt != null || subtitleCache.hasSubtitle(key),
                )
            }

        val sortedVideos = when (sortOrder) {
            ExplorerSortOrder.NAME_ASC -> rawVideos.sortedBy { it.displayName.lowercase() }
            ExplorerSortOrder.DATE_DESC -> rawVideos.sortedByDescending { it.lastModifiedMs }
            ExplorerSortOrder.SIZE_DESC -> rawVideos.sortedByDescending { it.fileSizeBytes }
        }

        return ExplorerDirectoryListing(
            rootPath = safeRoot.path,
            currentPath = safeCurrent.path,
            parentPath = parentPath,
            folders = folders,
            videos = sortedVideos,
        )
    }

    fun formatBreadcrumb(rootPath: String, currentPath: String): String {
        val normalizedRoot = rootPath.trimEnd('/', '\\')
        val normalizedCurrent = currentPath.trimEnd('/', '\\')
        if (normalizedCurrent == normalizedRoot) return "내장 메모리"
        val relative = normalizedCurrent
            .removePrefix(normalizedRoot)
            .trimStart('/', '\\')
            .replace('\\', '/')
        return if (relative.isEmpty()) "내장 메모리" else "내장 메모리 / ${relative.replace("/", " / ")}"
    }

    fun isSupportedVideo(file: File): Boolean {
        val ext = file.extension.lowercase()
        return ext in VIDEO_EXTENSIONS
    }
}
