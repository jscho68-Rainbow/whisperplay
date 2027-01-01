package com.whisperplay.feature.library

import com.whisperplay.core.subtitle.FileSubtitleCache
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class FileExplorerEngineTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun listsFoldersAndVideosDetectsSiblingSrtAndHidesHiddenAndAndroid() {
        val root = tempFolder.newFolder("storage")
        File(root, "Android").mkdirs()
        File(root, ".hidden").mkdirs()
        val movies = File(root, "Movies").apply { mkdirs() }
        File(movies, "clip1.mp4").writeBytes(ByteArray(100))
        File(movies, "clip1.srt").writeText("1\n00:00:00,000 --> 00:00:02,000\nHello\n")
        File(movies, "clip2.mp4").writeBytes(ByteArray(300))
        File(movies, "notes.txt").writeText("ignore me")

        val cache = FileSubtitleCache(tempFolder.newFolder("cache"))

        val rootListing = FileExplorerEngine.listDirectory(root, root, cache)
        assertNull(rootListing.parentPath)
        assertEquals(1, rootListing.folders.size)
        assertEquals("Movies", rootListing.folders[0].name)
        assertEquals(2, rootListing.folders[0].videoCount)

        val moviesListing = FileExplorerEngine.listDirectory(
            rootDir = root,
            currentDir = movies,
            subtitleCache = cache,
            sortOrder = ExplorerSortOrder.SIZE_DESC,
        )
        assertNotNull(moviesListing.parentPath)
        assertEquals(2, moviesListing.videos.size)
        // Sorted by size descending -> clip2 (300B) first, clip1 (100B) second
        assertEquals("clip2.mp4", moviesListing.videos[0].displayName)
        assertFalse(moviesListing.videos[0].hasSubtitle)
        assertEquals("clip1.mp4", moviesListing.videos[1].displayName)
        assertTrue(moviesListing.videos[1].hasSubtitle)
        assertNotNull(moviesListing.videos[1].siblingSrtPath)
    }

    @Test
    fun formatsBreadcrumbCleanly() {
        assertEquals(
            "내장 메모리",
            FileExplorerEngine.formatBreadcrumb("/storage/emulated/0", "/storage/emulated/0"),
        )
        assertEquals(
            "내장 메모리 / Movies / Japanese",
            FileExplorerEngine.formatBreadcrumb("/storage/emulated/0", "/storage/emulated/0/Movies/Japanese"),
        )
    }
}
