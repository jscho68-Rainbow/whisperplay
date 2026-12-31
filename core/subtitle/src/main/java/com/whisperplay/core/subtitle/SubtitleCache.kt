package com.whisperplay.core.subtitle

import java.io.File
import java.security.MessageDigest

interface SubtitleCache {
    fun buildVideoKey(uriString: String, fileSizeBytes: Long? = null): String
    fun getCachedSrt(videoKey: String): File?
    fun saveSrt(videoKey: String, segments: List<SubtitleSegment>): File
    fun hasSubtitle(videoKey: String): Boolean
    fun deleteSubtitle(videoKey: String): Boolean
}

class FileSubtitleCache(
    private val rootDir: File,
) : SubtitleCache {

    override fun buildVideoKey(uriString: String, fileSizeBytes: Long?): String {
        val seed = if (fileSizeBytes != null && fileSizeBytes >= 0L) {
            "$uriString|$fileSizeBytes"
        } else {
            uriString
        }
        val digest = MessageDigest.getInstance("SHA-256").digest(seed.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(24)
    }

    override fun getCachedSrt(videoKey: String): File? {
        val file = srtFileFor(videoKey)
        return if (file.exists() && file.isFile && file.length() > 0L) file else null
    }

    override fun saveSrt(videoKey: String, segments: List<SubtitleSegment>): File {
        if (!rootDir.exists()) {
            rootDir.mkdirs()
        }
        val target = srtFileFor(videoKey)
        val encoded = SrtCodec.encode(segments)
        target.writeText(encoded, Charsets.UTF_8)
        return target
    }

    override fun hasSubtitle(videoKey: String): Boolean = getCachedSrt(videoKey) != null

    override fun deleteSubtitle(videoKey: String): Boolean {
        val file = srtFileFor(videoKey)
        return if (file.exists()) file.delete() else false
    }

    private fun srtFileFor(videoKey: String): File {
        val safeKey = videoKey.replace(Regex("[^a-zA-Z0-9_-]"), "_")
        return File(rootDir, "$safeKey.srt")
    }
}
