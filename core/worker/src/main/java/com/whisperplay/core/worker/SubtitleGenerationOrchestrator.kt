package com.whisperplay.core.worker

import com.whisperplay.core.audio.AudioExtractor
import com.whisperplay.core.audio.WavFileReader
import com.whisperplay.core.model.ModelManager
import com.whisperplay.core.subtitle.SubtitleCache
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
    ) : SubtitleJobState

    data class Transcribing(
        val videoKey: String,
        val videoTitle: String,
        val progressPercent: Int,
    ) : SubtitleJobState

    data class Completed(
        val videoKey: String,
        val videoTitle: String,
        val srtFile: File,
        val segmentCount: Int,
    ) : SubtitleJobState

    data class Error(
        val videoKey: String,
        val videoTitle: String,
        val message: String,
    ) : SubtitleJobState
}

data class SubtitleJobRequest(
    val videoUriString: String,
    val videoKey: String,
    val videoTitle: String,
    val modelId: String,
    val languageCode: String,
)

class SubtitleGenerationOrchestrator(
    private val audioExtractor: AudioExtractor,
    private val modelManager: ModelManager,
    private val whisperEngine: WhisperEngine,
    private val subtitleCache: SubtitleCache,
    private val tempDir: File,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val _state = MutableStateFlow<SubtitleJobState>(SubtitleJobState.Idle)
    val state: StateFlow<SubtitleJobState> = _state.asStateFlow()

    private var activeJob: Job? = null

    fun start(request: SubtitleJobRequest) {
        activeJob?.cancel()
        activeJob = scope.launch {
            runPipeline(request)
        }
    }

    fun cancel() {
        activeJob?.cancel()
        activeJob = null
        _state.value = SubtitleJobState.Idle
    }

    fun resetIfFinished() {
        val current = _state.value
        if (current is SubtitleJobState.Completed || current is SubtitleJobState.Error) {
            _state.value = SubtitleJobState.Idle
        }
    }

    private suspend fun runPipeline(request: SubtitleJobRequest) {
        val modelFile = modelManager.getInstalledModelFile(request.modelId)
        if (modelFile == null) {
            _state.value = SubtitleJobState.Error(
                videoKey = request.videoKey,
                videoTitle = request.videoTitle,
                message = "선택한 Whisper 모델(${request.modelId})이 아직 다운로드되지 않았습니다. 설정에서 모델을 먼저 다운로드해 주세요.",
            )
            return
        }

        val tempWav = File(tempDir, "audio_${request.videoKey}_${System.currentTimeMillis()}.wav")
        try {
            _state.value = SubtitleJobState.ExtractingAudio(
                videoKey = request.videoKey,
                videoTitle = request.videoTitle,
                progress = 0f,
            )

            audioExtractor.extractTo16kMonoWav(
                videoUriString = request.videoUriString,
                outputFile = tempWav,
                onProgress = { progress ->
                    _state.value = SubtitleJobState.ExtractingAudio(
                        videoKey = request.videoKey,
                        videoTitle = request.videoTitle,
                        progress = progress,
                    )
                },
            )

            _state.value = SubtitleJobState.Transcribing(
                videoKey = request.videoKey,
                videoTitle = request.videoTitle,
                progressPercent = 0,
            )

            val pcmSamples = withContext(ioDispatcher) {
                WavFileReader.readNormalizedFloatSamples(tempWav)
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
                    )
                },
            )

            val srtFile = withContext(ioDispatcher) {
                subtitleCache.saveSrt(request.videoKey, segments)
            }

            _state.value = SubtitleJobState.Completed(
                videoKey = request.videoKey,
                videoTitle = request.videoTitle,
                srtFile = srtFile,
                segmentCount = segments.size,
            )
        } catch (ce: CancellationException) {
            _state.value = SubtitleJobState.Idle
            throw ce
        } catch (t: Throwable) {
            _state.value = SubtitleJobState.Error(
                videoKey = request.videoKey,
                videoTitle = request.videoTitle,
                message = t.message ?: "자막 생성 중 예기치 못한 오류가 발생했습니다.",
            )
        } finally {
            runCatching { tempWav.delete() }
        }
    }
}
