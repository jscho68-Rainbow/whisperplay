package com.whisperplay.core.model

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlin.coroutines.coroutineContext

sealed interface ModelDownloadState {
    data object Idle : ModelDownloadState
    data class Downloading(
        val modelId: String,
        val progress: Float,
        val downloadedBytes: Long,
        val totalBytes: Long,
    ) : ModelDownloadState

    data class Completed(
        val modelId: String,
        val file: File,
    ) : ModelDownloadState

    data class Error(
        val modelId: String,
        val message: String,
    ) : ModelDownloadState
}

interface ModelManager {
    fun getInstalledModelFile(modelId: String): File?
    fun getSenseVoiceModelFiles(modelId: String = ModelCatalog.SENSE_VOICE_ID): Pair<File, File>?
    fun isInstalled(modelId: String): Boolean
    fun installedModelIds(): Set<String>
    fun downloadModel(spec: WhisperModelSpec): Flow<ModelDownloadState>
    fun deleteModel(modelId: String): Boolean
}

class HttpModelManager(
    private val modelsDir: File,
) : ModelManager {

    private fun dirFor(spec: WhisperModelSpec): File =
        if (spec.subDirectory.isNullOrBlank()) modelsDir else File(modelsDir, spec.subDirectory)

    override fun getInstalledModelFile(modelId: String): File? {
        val spec = ModelCatalog.findById(modelId)
        val baseDir = dirFor(spec)
        val primary = File(baseDir, spec.fileName)
        if (!primary.exists() || !primary.isFile || primary.length() < spec.minValidBytes) {
            return null
        }
        for (extra in spec.extraFiles) {
            val extraFile = File(baseDir, extra.fileName)
            if (!extraFile.exists() || !extraFile.isFile || extraFile.length() < extra.minValidBytes) {
                return null
            }
        }
        return primary
    }

    override fun getSenseVoiceModelFiles(modelId: String): Pair<File, File>? {
        val spec = ModelCatalog.findById(modelId)
        if (spec.family != SttModelFamily.SENSE_VOICE) return null
        val modelFile = getInstalledModelFile(modelId) ?: return null
        val tokensName = spec.extraFiles.firstOrNull()?.fileName ?: return null
        val tokensFile = File(dirFor(spec), tokensName)
        return if (tokensFile.exists()) modelFile to tokensFile else null
    }

    override fun isInstalled(modelId: String): Boolean = getInstalledModelFile(modelId) != null

    override fun installedModelIds(): Set<String> =
        ModelCatalog.all.filter { isInstalled(it.id) }.map { it.id }.toSet()

    override fun downloadModel(spec: WhisperModelSpec): Flow<ModelDownloadState> = flow {
        val existing = getInstalledModelFile(spec.id)
        if (existing != null) {
            emit(ModelDownloadState.Completed(spec.id, existing))
            return@flow
        }

        val targetDir = dirFor(spec)
        if (!targetDir.exists()) {
            targetDir.mkdirs()
        }

        try {
            // 1. Download any small companion files first (e.g. tokens.txt)
            for (extra in spec.extraFiles) {
                val extraTarget = File(targetDir, extra.fileName)
                if (!extraTarget.exists() || extraTarget.length() < extra.minValidBytes) {
                    downloadSingleFile(
                        url = extra.downloadUrl,
                        targetFile = extraTarget,
                        minValidBytes = extra.minValidBytes,
                        approxBytes = extra.minValidBytes * 2,
                        onProgress = null,
                    )
                }
            }

            // 2. Download main model binary with progress reporting
            val primaryTarget = File(targetDir, spec.fileName)
            emit(ModelDownloadState.Downloading(spec.id, 0f, 0L, spec.approxSizeMb * 1024L * 1024L))
            downloadSingleFile(
                url = spec.downloadUrl,
                targetFile = primaryTarget,
                minValidBytes = spec.minValidBytes,
                approxBytes = spec.approxSizeMb * 1024L * 1024L,
                onProgress = { progress, downloaded, total ->
                    emit(
                        ModelDownloadState.Downloading(
                            modelId = spec.id,
                            progress = progress,
                            downloadedBytes = downloaded,
                            totalBytes = total,
                        ),
                    )
                },
            )

            emit(ModelDownloadState.Completed(spec.id, primaryTarget))
        } catch (t: Throwable) {
            emit(ModelDownloadState.Error(spec.id, t.message ?: "모델 다운로드 중 오류가 발생했습니다."))
        }
    }.flowOn(Dispatchers.IO)

    override fun deleteModel(modelId: String): Boolean {
        val spec = ModelCatalog.findById(modelId)
        val baseDir = dirFor(spec)
        return if (!spec.subDirectory.isNullOrBlank()) {
            baseDir.deleteRecursively()
        } else {
            val file = File(baseDir, spec.fileName)
            if (file.exists()) file.delete() else false
        }
    }

    private suspend fun downloadSingleFile(
        url: String,
        targetFile: File,
        minValidBytes: Long,
        approxBytes: Long,
        onProgress: (suspend (Float, Long, Long) -> Unit)?,
    ) {
        val tempFile = File(targetFile.parentFile, "${targetFile.name}.part")
        if (tempFile.exists()) tempFile.delete()

        var connection: HttpURLConnection? = null
        try {
            connection = openFollowingRedirects(url)
            val statusCode = connection.responseCode
            if (statusCode !in 200..299) {
                error("모델 다운로드 실패 (HTTP $statusCode)")
            }

            val totalBytes = connection.contentLengthLong
            var downloaded = 0L
            var lastEmittedPercent = -1

            BufferedInputStream(connection.inputStream, BUFFER_SIZE).use { input ->
                FileOutputStream(tempFile).use { output ->
                    val buffer = ByteArray(BUFFER_SIZE)
                    while (true) {
                        coroutineContext.ensureActive()
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        downloaded += read

                        if (onProgress != null) {
                            val denom = if (totalBytes > 0L) totalBytes.toFloat() else approxBytes.toFloat().coerceAtLeast(1f)
                            val progress = (downloaded.toFloat() / denom).coerceIn(0f, 0.99f)
                            val percent = (progress * 100).toInt()
                            if (percent != lastEmittedPercent) {
                                lastEmittedPercent = percent
                                onProgress(progress, downloaded, totalBytes)
                            }
                        }
                    }
                    output.flush()
                }
            }

            if (tempFile.length() < minValidBytes) {
                tempFile.delete()
                error("다운로드된 모델 파일 크기가 비정상입니다.")
            }

            if (targetFile.exists()) targetFile.delete()
            if (!tempFile.renameTo(targetFile)) {
                tempFile.copyTo(targetFile, overwrite = true)
                tempFile.delete()
            }
        } catch (t: Throwable) {
            tempFile.delete()
            throw t
        } finally {
            connection?.disconnect()
        }
    }

    private fun openFollowingRedirects(urlString: String, maxRedirects: Int = 5): HttpURLConnection {
        var currentUrl = urlString
        repeat(maxRedirects) {
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 20_000
                readTimeout = 30_000
                setRequestProperty("User-Agent", "WhisperPlay-Android/1.6")
            }
            val code = conn.responseCode
            if (code in 300..399) {
                val location = conn.getHeaderField("Location")
                conn.disconnect()
                if (location.isNullOrBlank()) {
                    throw IllegalStateException("Redirect missing Location header")
                }
                currentUrl = URL(URL(currentUrl), location).toString()
            } else {
                return conn
            }
        }
        throw IllegalStateException("Too many redirects while downloading model")
    }

    companion object {
        private const val BUFFER_SIZE = 64 * 1024
    }
}
