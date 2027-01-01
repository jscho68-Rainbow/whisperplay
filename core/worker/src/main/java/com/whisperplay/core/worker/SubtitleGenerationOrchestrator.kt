package com.whisperplay.core.worker

import com.whisperplay.core.audio.AudioExtractor
import com.whisperplay.core.audio.WavFileReader
import com.whisperplay.core.model.ModelManager
import com.whisperplay.core.subtitle.SrtCodec
import com.whisperplay.core.subtitle.SubtitleCache
import com.whisperplay.core.subtitle.SubtitleExporter
import com.whisperplay.core.whisper.WhisperEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

sealed interface SubtitleJobState {
    data object Idle : SubtitleJobState

    data class ExtractingAudio(
        val videoKey: String,
        val videoTitle: String,
        val progress: Float,
        val queuedCount: Int = 0,
    ) : SubtitleJobState

    data class Transcribing(
        val videoKey: String,
        val videoTitle: String,
        val progressPercent: Int,
        val queuedCount: Int = 0,
    ) : SubtitleJobState

    data class Completed(
        val videoKey: String,
        val videoTitle: String,
        val srtFile: File,
        val segmentCount: Int,
        val exportedPath: String? = null,
        val queuedCount: Int = 0,
    ) : SubtitleJobState

    data class Error(
        val videoKey: String,
        val videoTitle: String,
        val message: String,
        val queuedCount: Int = 0,
    ) : SubtitleJobState
}

data class SubtitleJobRequest(
    val videoUriString: String,
    val videoKey: String,
    val videoTitle: String,
    val modelId: String,
    val languageCode: String,
    val targetDirectoryPath: String? = null,
)

class SubtitleGenerationOrchestrator(
    private val audioExtractor: AudioExtractor,
    private val modelManager: ModelManager,
    private val whisperEngine: WhisperEngine,
    private val subtitleCache: SubtitleCache,
    private val tempDir: File,
    private val subtitleExporter: SubtitleExporter? = null,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val queueLock = Any()
    private val pendingQueue = ArrayDeque<SubtitleJobRequest>()
    private var activeVideoKey: String? = null
    private var runnerJob: Job? = null

    private val _state = MutableStateFlow<SubtitleJobState>(SubtitleJobState.Idle)
    val state: StateFlow<SubtitleJobState> = _state.asStateFlow()

    private val _queuedVideoKeys = MutableStateFlow<Set<String>>(emptySet())
    val queuedVideoKeys: StateFlow<Set<String>> = _queuedVideoKeys.asStateFlow()

    fun start(request: SubtitleJobRequest) {
        enqueue(request)
    }

    fun enqueue(request: SubtitleJobRequest): Boolean {
        val shouldStartRunner: Boolean
        synchronized(queueLock) {
            if (activeVideoKey == request.videoKey || pendingQueue.any { it.videoKey == request.videoKey }) {
                return false
            }
            pendingQueue.addLast(request)
            _queuedVideoKeys.value = pendingQueue.map { it.videoKey }.toSet()
            shouldStartRunner = runnerJob == null || runnerJob?.isActive != true
        }

        if (shouldStartRunner) {
            runnerJob = scope.launch { drainQueue() }
        } else {
            refreshQueuedCountInState()
        }
        return true
    }

    fun cancel() {
        synchronized(queueLock) {
            pendingQueue.clear()
            activeVideoKey = null
            _queuedVideoKeys.value = emptySet()
        }
        runnerJob?.cancel()
        runnerJob = null
        _state.value = SubtitleJobState.Idle
    }

    fun resetIfFinished() {
        val current = _state.value
        if (current is SubtitleJobState.Completed || current is SubtitleJobState.Error) {
            _state.value = SubtitleJobState.Idle
        }
    }

    fun isBusy(): Boolean = synchronized(queueLock) {
        activeVideoKey != null || pendingQueue.isNotEmpty()
    }

    private fun currentQueuedCount(): Int = synchronized(queueLock) { pendingQueue.size }

    private fun refreshQueuedCountInState() {
        val q = currentQueuedCount()
        _state.value = when (val cur = _state.value) {
            is SubtitleJobState.ExtractingAudio -> cur.copy(queuedCount = q)
            is SubtitleJobState.Transcribing -> cur.copy(queuedCount = q)
            is SubtitleJobState.Completed -> cur.copy(queuedCount = q)
            is SubtitleJobState.Error -> cur.copy(queuedCount = q)
            SubtitleJobState.Idle -> SubtitleJobState.Idle
        }
    }

    private suspend fun drainQueue() {
        while (true) {
            val next = synchronized(queueLock) {
                val polled = pendingQueue.removeFirstOrNull()
                activeVideoKey = polled?.videoKey
                _queuedVideoKeys.value = pendingQueue.map { it.videoKey }.toSet()
                polled
            } ?: break

            runPipeline(next)
        }
        synchronized(queueLock) {
            activeVideoKey = null
            _queuedVideoKeys.value = emptySet()
        }
    }

    private suspend fun runPipeline(request: SubtitleJobRequest) {
        val modelFile = modelManager.getInstalledModelFile(request.modelId)
        if (modelFile == null) {
            _state.value = SubtitleJobState.Error(
                videoKey = request.videoKey,
                videoTitle = request.videoTitle,
                message = "선택한 Whisper 모델(${request.modelId})이 아직 다운로드되지 않았습니다. 설정에서 모델을 먼저 다운로드해 주세요.",
                queuedCount = currentQueuedCount(),
            )
            return
        }

        val tempWav = File(tempDir, "audio_${request.videoKey}_${System.currentTimeMillis()}.wav")
        try {
            _state.value = SubtitleJobState.ExtractingAudio(
                videoKey = request.videoKey,
                videoTitle = request.videoTitle,
                progress = 0f,
                queuedCount = currentQueuedCount(),
            )

            audioExtractor.extractTo16kMonoWav(
                videoUriString = request.videoUriString,
                outputFile = tempWav,
                onProgress = { progress ->
                    _state.value = SubtitleJobState.ExtractingAudio(
                        videoKey = request.videoKey,
                        videoTitle = request.videoTitle,
                        progress = progress,
                        queuedCount = currentQueuedCount(),
                    )
                },
            )

            _state.value = SubtitleJobState.Transcribing(
                videoKey = request.videoKey,
                videoTitle = request.videoTitle,
                progressPercent = 0,
                queuedCount = currentQueuedCount(),
            )

            val pcmSamples = withContext(ioDispatcher) {
                WavFileReader.readNormalizedFloatSamples(tempWav)
            }

            if (pcmSamples.isEmpty()) {
                _state.value = SubtitleJobState.Error(
                    videoKey = request.videoKey,
                    videoTitle = request.videoTitle,
                    message = "동영상에서 추출된 오디오 데이터가 비어 있습니다.",
                    queuedCount = currentQueuedCount(),
                )
                return
            }

            val segments = whisperEngine.transcribe(
                modelFile = modelFile,
                audioSamples16kMono = pcmSamples,
                languageCode = request.languageCode,
                onProgress = { percent ->
                    _state.value = SubtitleJobState.Transcribing(
                        videoKey = request.videoKey,
                        videoTitle = request.videoTitle,
                        progressPercent = percent,
                        queuedCount = currentQueuedCount(),
                    )
                },
            )

            if (segments.isEmpty()) {
                _state.value = SubtitleJobState.Error(
                    videoKey = request.videoKey,
                    videoTitle = request.videoTitle,
                    message = "음성을 인식하지 못했습니다 (0개 구간). 영상 소리나 설정된 언어를 확인해 주세요.",
                    queuedCount = currentQueuedCount(),
                )
                return
            }

            val srtFile = withContext(ioDispatcher) {
                subtitleCache.saveSrt(request.videoKey, segments)
            }
            val exportedPath = withContext(ioDispatcher) {
                val srtText = SrtCodec.encode(segments)
                runCatching {
                    subtitleExporter?.exportSrt(
                        videoTitle = request.videoTitle,
                        srtContent = srtText,
                        targetDirectoryPath = request.targetDirectoryPath,
                    )
                }.getOrNull()
            }

            _state.value = SubtitleJobState.Completed(
                videoKey = request.videoKey,
                videoTitle = request.videoTitle,
                srtFile = srtFile,
                segmentCount = segments.size,
                exportedPath = exportedPath,
                queuedCount = currentQueuedCount(),
            )
        } catch (ce: CancellationException) {
            _state.value = SubtitleJobState.Idle
            throw ce
        } catch (t: Throwable) {
            _state.value = SubtitleJobState.Error(
                videoKey = request.videoKey,
                videoTitle = request.videoTitle,
                message = t.message ?: "자막 생성 중 예기치 못한 오류가 발생했습니다.",
                queuedCount = currentQueuedCount(),
            )
        } finally {
            runCatching { tempWav.delete() }
        }
    }
}
