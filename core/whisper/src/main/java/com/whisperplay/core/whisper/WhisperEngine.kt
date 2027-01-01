package com.whisperplay.core.whisper

import com.whisperplay.core.subtitle.SubtitleSegment
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.coroutineContext

interface WhisperEngine {
    suspend fun transcribe(
        modelFile: File,
        audioSamples16kMono: FloatArray,
        languageCode: String = "auto",
        onProgress: (Int) -> Unit = {},
    ): List<SubtitleSegment>

    fun release()
}

internal interface WhisperNativeCallback {
    fun onProgress(percent: Int)
    fun onSegment(startMs: Long, endMs: Long, utf8Text: ByteArray)
    fun isCancelled(): Boolean
}

internal object WhisperNative {
    init {
        System.loadLibrary("whisper_jni")
    }

    external fun initContext(modelPath: String): Long
    external fun freeContext(contextPtr: Long)
    external fun transcribe(
        contextPtr: Long,
        samples: FloatArray,
        language: String,
        vadModelPath: String?,
        numThreads: Int,
        callback: WhisperNativeCallback,
    ): Int
}

class WhisperCppEngine(
    private val vadModelFileProvider: () -> File? = { null },
) : WhisperEngine {

    private val mutex = Mutex()
    private var loadedModelPath: String? = null
    private var contextPtr: Long = 0L

    override suspend fun transcribe(
        modelFile: File,
        audioSamples16kMono: FloatArray,
        languageCode: String,
        onProgress: (Int) -> Unit,
    ): List<SubtitleSegment> = withContext(Dispatchers.Default) {
        require(modelFile.exists() && modelFile.isFile) {
            "Whisper 모델 파일이 존재하지 않습니다: ${modelFile.absolutePath}"
        }

        val currentJobContext = coroutineContext

        mutex.withLock {
            ensureContextLoaded(modelFile)

            val segments = mutableListOf<SubtitleSegment>()
            // Target performance cores on big.LITTLE mobile CPUs (4 threads avoids LITTLE-core stalls)
            val cpuCores = Runtime.getRuntime().availableProcessors()
            val threads = if (cpuCores >= 6) 4 else (cpuCores - 1).coerceIn(2, 4)

            val callback = object : WhisperNativeCallback {
                override fun onProgress(percent: Int) {
                    onProgress(percent.coerceIn(0, 100))
                }

                override fun onSegment(startMs: Long, endMs: Long, utf8Text: ByteArray) {
                    val text = String(utf8Text, Charsets.UTF_8).trim()
                    if (text.isNotEmpty()) {
                        segments.add(
                            SubtitleSegment(
                                index = segments.size + 1,
                                startMs = startMs.coerceAtLeast(0L),
                                endMs = endMs.coerceAtLeast(startMs + 100L),
                                text = text,
                            ),
                        )
                    }
                }

                override fun isCancelled(): Boolean = !currentJobContext.isActive
            }

            val vadPath = vadModelFileProvider()
                ?.takeIf { it.exists() && it.isFile && it.length() > 10_000L }
                ?.absolutePath

            val code = WhisperNative.transcribe(
                contextPtr = contextPtr,
                samples = audioSamples16kMono,
                language = languageCode,
                vadModelPath = vadPath,
                numThreads = threads,
                callback = callback,
            )

            if (code == -100 || !currentJobContext.isActive) {
                throw CancellationException("자막 생성이 취소되었습니다.")
            }
            if (code != 0) {
                error("Whisper 음성 인식에 실패했습니다 (오류 코드: $code)")
            }

            onProgress(100)
            segments.toList()
        }
    }

    private fun ensureContextLoaded(modelFile: File) {
        val path = modelFile.absolutePath
        if (contextPtr != 0L && loadedModelPath == path) {
            return
        }
        releaseLocked()
        val ptr = WhisperNative.initContext(path)
        if (ptr == 0L) {
            error("Whisper 모델을 메모리에 불러오지 못했습니다. 기기 RAM이 부족하거나 모델 파일이 손상되었을 수 있습니다.")
        }
        contextPtr = ptr
        loadedModelPath = path
    }

    override fun release() {
        releaseLocked()
    }

    private fun releaseLocked() {
        if (contextPtr != 0L) {
            WhisperNative.freeContext(contextPtr)
            contextPtr = 0L
            loadedModelPath = null
        }
    }
}
