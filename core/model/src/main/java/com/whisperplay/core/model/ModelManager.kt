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
    fun isInstalled(modelId: String): Boolean
    fun installedModelIds(): Set<String>
    fun downloadModel(spec: WhisperModelSpec): Flow<ModelDownloadState>
    fun deleteModel(modelId: String): Boolean
}

class HttpModelManager(
    private val modelsDir: File,
) : ModelManager {

    override fun getInstalledModelFile(modelId: String): File? {
        val spec = ModelCatalog.findById(modelId)
        val file = File(modelsDir, spec.fileName)
        return if (file.exists() && file.isFile && file.length() >= spec.minValidBytes) {
            file
        } else {
            null
        }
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

        if (!modelsDir.exists()) {
            modelsDir.mkdirs()
        }

        val targetFile = File(modelsDir, spec.fileName)
        val tempFile = File(modelsDir, "${spec.fileName}.part")
        if (tempFile.exists()) tempFile.delete()

        var connection: HttpURLConnection? = null
        try {
            connection = openFollowingRedirects(spec.downloadUrl)
            val statusCode = connection.responseCode
            if (statusCode !in 200..299) {
                emit(ModelDownloadState.Error(spec.id, "모델 다운로드 실패 (HTTP $statusCode)"))
                return@flow
            }

            val totalBytes = connection.contentLengthLong
            var downloaded = 0L
            var lastEmittedPercent = -1

            emit(ModelDownloadState.Downloading(spec.id, 0f, 0L, totalBytes))

            BufferedInputStream(connection.inputStream, BUFFER_SIZE).use { input ->
                FileOutputStream(tempFile).use { output ->
                    val buffer = ByteArray(BUFFER_SIZE)
                    while (true) {
                        coroutineContext.ensureActive()
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        downloaded += read

                        val progress = if (totalBytes > 0L) {
                            (downloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 0.99f)
                        } else {
                            (downloaded.toFloat() / (spec.approxSizeMb * 1024f * 1024f)).coerceIn(0f, 0.99f)
                        }
                        val percent = (progress * 100).toInt()
                        if (percent != lastEmittedPercent) {
                            lastEmittedPercent = percent
                            emit(
                                ModelDownloadState.Downloading(
                                    modelId = spec.id,
                                    progress = progress,
                                    downloadedBytes = downloaded,
                                    totalBytes = totalBytes,
                                ),
                            )
                        }
                    }
                    output.flush()
                }
            }

            if (tempFile.length() < spec.minValidBytes) {
                tempFile.delete()
                emit(ModelDownloadState.Error(spec.id, "다운로드된 모델 파일 크기가 비정상입니다."))
                return@flow
            }

            if (targetFile.exists()) targetFile.delete()
            if (!tempFile.renameTo(targetFile)) {
                tempFile.copyTo(targetFile, overwrite = true)
                tempFile.delete()
            }

            emit(ModelDownloadState.Completed(spec.id, targetFile))
        } catch (t: Throwable) {
            tempFile.delete()
            emit(ModelDownloadState.Error(spec.id, t.message ?: "모델 다운로드 중 오류가 발생했습니다."))
        } finally {
            connection?.disconnect()
        }
    }.flowOn(Dispatchers.IO)

    override fun deleteModel(modelId: String): Boolean {
        val spec = ModelCatalog.findById(modelId)
        val file = File(modelsDir, spec.fileName)
        return if (file.exists()) file.delete() else false
    }

    private fun openFollowingRedirects(urlString: String, maxRedirects: Int = 5): HttpURLConnection {
        var currentUrl = urlString
        repeat(maxRedirects) {
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 20_000
                readTimeout = 30_000
                setRequestProperty("User-Agent", "WhisperPlay-Android/1.0")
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
