package com.whisperplay.core.worker

import com.whisperplay.core.audio.AudioEnergyAnalyzer
import com.whisperplay.core.audio.AudioExtractor
import com.whisperplay.core.audio.PcmDownmixResampler
import com.whisperplay.core.audio.WavFileReader
import com.whisperplay.core.model.ModelCatalog
import com.whisperplay.core.model.ModelManager
import com.whisperplay.core.sensevoice.SenseVoiceEngine
import com.whisperplay.core.settings.ResolvedSttEngine
import com.whisperplay.core.settings.SttEngineMode
import com.whisperplay.core.settings.SttEngineRouter
import com.whisperplay.core.subtitle.SrtCodec
import com.whisperplay.core.subtitle.SubtitleCache
import com.whisperplay.core.subtitle.SubtitleExporter
import com.whisperplay.core.subtitle.SubtitleSegment
import com.whisperplay.core.translator.SubtitleTranslator
import com.whisperplay.core.whisper.WhisperEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.coroutineContext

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
        val engineLabel: String = ResolvedSttEngine.WHISPER.shortLabel,
        val queuedCount: Int = 0,
    ) : SubtitleJobState

    data class Translating(
        val videoKey: String,
        val videoTitle: String,
        val progressPercent: Int,
        val statusDetail: String = "한국어 번역 중",
        val queuedCount: Int = 0,
    ) : SubtitleJobState

    data class SavingSrt(
        val videoKey: String,
        val videoTitle: String,
        val queuedCount: Int = 0,
    ) : SubtitleJobState

    data class Completed(
        val videoKey: String,
        val videoTitle: String,
        val srtFile: File,
        val segmentCount: Int,
        val exportedPath: String? = null,
        val engineLabel: String = "",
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
    val engineMode: SttEngineMode = SttEngineMode.AUTO,
    val translateToKorean: Boolean = true,
    val targetDirectoryPath: String? = null,
)

class SubtitleGenerationOrchestrator(
    private val audioExtractor: AudioExtractor,
    private val modelManager: ModelManager,
    private val whisperEngine: WhisperEngine,
    private val subtitleCache: SubtitleCache,
    private val tempDir: File,
    private val senseVoiceEngine: SenseVoiceEngine? = null,
    private val subtitleTranslator: SubtitleTranslator? = null,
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

    fun cancelQueued(videoKey: String): Boolean {
        val removed = synchronized(queueLock) {
            val didRemove = pendingQueue.removeAll { it.videoKey == videoKey }
            if (didRemove) {
                _queuedVideoKeys.value = pendingQueue.map { it.videoKey }.toSet()
            }
            didRemove
        }
        if (removed) {
            refreshQueuedCountInState()
        }
        return removed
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
            is SubtitleJobState.Translating -> cur.copy(queuedCount = q)
            is SubtitleJobState.SavingSrt -> cur.copy(queuedCount = q)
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
        val senseVoiceFiles = if (senseVoiceEngine != null) {
            modelManager.getSenseVoiceModelFiles(ModelCatalog.SENSE_VOICE_ID)
        } else {
            null
        }
        val whisperModelFile = modelManager.getInstalledModelFile(request.modelId)

        val resolvedEngine = SttEngineRouter.resolveEngine(
            mode = request.engineMode,
            languageCode = request.languageCode,
            senseVoiceInstalled = senseVoiceFiles != null,
            whisperInstalled = whisperModelFile != null,
        )

        // Validate the resolved engine has its required model installed
        if (resolvedEngine == ResolvedSttEngine.SENSE_VOICE && (senseVoiceEngine == null || senseVoiceFiles == null)) {
            _state.value = SubtitleJobState.Error(
                videoKey = request.videoKey,
                videoTitle = request.videoTitle,
                message = "SenseVoice 초고속 모델이 아직 다운로드되지 않았습니다. 설정에서 SenseVoice 모델을 다운로드하거나 Whisper 모델을 설치해 주세요.",
                queuedCount = currentQueuedCount(),
            )
            return
        }
        if (resolvedEngine == ResolvedSttEngine.WHISPER && whisperModelFile == null) {
            _state.value = SubtitleJobState.Error(
                videoKey = request.videoKey,
                videoTitle = request.videoTitle,
                message = "선택한 Whisper 모델(${request.modelId})이 아직 다운로드되지 않았습니다. 설정에서 모델을 먼저 다운로드해 주세요.",
                queuedCount = currentQueuedCount(),
            )
            return
        }

        val engineLabel = resolvedEngine.shortLabel
        val tempWav = File(tempDir, "audio_${request.videoKey}_${System.currentTimeMillis()}.wav")

        try {
            // Stage 1/3: Audio extraction (16kHz Mono WAV)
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

            // Stage 2/3: Memory-safe 60-second chunked STT (SenseVoice or Whisper + Silero VAD)
            val wavMeta = withContext(ioDispatcher) {
                WavFileReader.readMetadata(tempWav)
            }
            if (wavMeta.totalSamples <= 0L) {
                _state.value = SubtitleJobState.Error(
                    videoKey = request.videoKey,
                    videoTitle = request.videoTitle,
                    message = "동영상에서 추출된 오디오 데이터가 비어 있습니다.",
                    queuedCount = currentQueuedCount(),
                )
                return
            }

            _state.value = SubtitleJobState.Transcribing(
                videoKey = request.videoKey,
                videoTitle = request.videoTitle,
                progressPercent = 0,
                engineLabel = engineLabel,
                queuedCount = currentQueuedCount(),
            )

            val allSegments = mutableListOf<SubtitleSegment>()
            var offsetSample = 0L
            var lastReportedPct = 0

            while (offsetSample < wavMeta.totalSamples) {
                coroutineContext.ensureActive()

                val chunkSamples = withContext(ioDispatcher) {
                    WavFileReader.readChunkNormalized(
                        file = tempWav,
                        metadata = wavMeta,
                        startSample = offsetSample,
                        maxSamples = CHUNK_SAMPLES,
                    )
                }
                if (chunkSamples.isEmpty()) break

                val chunkStartMs = (offsetSample * 1_000L) / PcmDownmixResampler.WHISPER_SAMPLE_RATE
                val chunkEndSample = offsetSample + chunkSamples.size

                if (!AudioEnergyAnalyzer.isMostlySilent(chunkSamples)) {
                    val onChunkProgress: (Int) -> Unit = { chunkPct ->
                        val processedSamples = offsetSample + (chunkSamples.size.toLong() * chunkPct / 100L)
                        val overallPct = ((processedSamples * 100L) / wavMeta.totalSamples)
                            .toInt()
                            .coerceIn(0, 99)
                        if (overallPct > lastReportedPct) {
                            lastReportedPct = overallPct
                            _state.value = SubtitleJobState.Transcribing(
                                videoKey = request.videoKey,
                                videoTitle = request.videoTitle,
                                progressPercent = overallPct,
                                engineLabel = engineLabel,
                                queuedCount = currentQueuedCount(),
                            )
                        }
                    }

                    val chunkSegments = if (resolvedEngine == ResolvedSttEngine.SENSE_VOICE &&
                        senseVoiceEngine != null &&
                        senseVoiceFiles != null
                    ) {
                        senseVoiceEngine.transcribeChunk(
                            modelFile = senseVoiceFiles.first,
                            tokensFile = senseVoiceFiles.second,
                            audioSamples16kMono = chunkSamples,
                            languageCode = request.languageCode,
                            onProgress = onChunkProgress,
                        )
                    } else {
                        whisperEngine.transcribe(
                            modelFile = whisperModelFile!!,
                            audioSamples16kMono = chunkSamples,
                            languageCode = request.languageCode,
                            onProgress = onChunkProgress,
                        )
                    }

                    for (seg in chunkSegments) {
                        allSegments.add(
                            SubtitleSegment(
                                index = allSegments.size + 1,
                                startMs = seg.startMs + chunkStartMs,
                                endMs = seg.endMs + chunkStartMs,
                                text = seg.text,
                            ),
                        )
                    }
                }

                offsetSample = chunkEndSample
                val overallPct = ((offsetSample * 100L) / wavMeta.totalSamples).toInt().coerceIn(0, 99)
                if (overallPct > lastReportedPct) {
                    lastReportedPct = overallPct
                    _state.value = SubtitleJobState.Transcribing(
                        videoKey = request.videoKey,
                        videoTitle = request.videoTitle,
                        progressPercent = overallPct,
                        engineLabel = engineLabel,
                        queuedCount = currentQueuedCount(),
                    )
                }
            }

            if (allSegments.isEmpty()) {
                _state.value = SubtitleJobState.Error(
                    videoKey = request.videoKey,
                    videoTitle = request.videoTitle,
                    message = "음성을 인식하지 못했습니다 (0개 구간). 영상 소리나 설정된 언어를 확인해 주세요.",
                    queuedCount = currentQueuedCount(),
                )
                return
            }

            // Stage 3a: Optional offline translation to Korean
            val finalSegments = if (request.translateToKorean && subtitleTranslator != null) {
                _state.value = SubtitleJobState.Translating(
                    videoKey = request.videoKey,
                    videoTitle = request.videoTitle,
                    progressPercent = 0,
                    statusDetail = "한국어 번역 준비 중...",
                    queuedCount = currentQueuedCount(),
                )
                subtitleTranslator.translateToKorean(
                    segments = allSegments,
                    sourceLanguageHint = request.languageCode,
                    onProgress = { pct, detail ->
                        _state.value = SubtitleJobState.Translating(
                            videoKey = request.videoKey,
                            videoTitle = request.videoTitle,
                            progressPercent = pct,
                            statusDetail = detail,
                            queuedCount = currentQueuedCount(),
                        )
                    },
                )
            } else {
                allSegments
            }

            // Stage 3b: Save .srt to cache & target video folder
            _state.value = SubtitleJobState.SavingSrt(
                videoKey = request.videoKey,
                videoTitle = request.videoTitle,
                queuedCount = currentQueuedCount(),
            )

            val srtFile = withContext(ioDispatcher) {
                subtitleCache.saveSrt(request.videoKey, finalSegments)
            }
            val exportedPath = withContext(ioDispatcher) {
                val srtText = SrtCodec.encode(finalSegments)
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
                segmentCount = finalSegments.size,
                exportedPath = exportedPath,
                engineLabel = engineLabel,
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

    companion object {
        const val CHUNK_SECONDS = 60
        const val CHUNK_SAMPLES = CHUNK_SECONDS * PcmDownmixResampler.WHISPER_SAMPLE_RATE
    }
}
