package com.whisperplay.core.sensevoice

import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineSenseVoiceModelConfig
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import com.whisperplay.core.subtitle.SubtitleSegment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.coroutineContext

interface SenseVoiceEngine {
    suspend fun transcribeChunk(
        modelFile: File,
        tokensFile: File,
        audioSamples16kMono: FloatArray,
        languageCode: String = "auto",
        onProgress: (Int) -> Unit = {},
    ): List<SubtitleSegment>

    fun release()
}

/**
 * Ultra-fast non-autoregressive SenseVoice + Silero VAD engine powered by sherpa-onnx.
 * Runs 5x-10x faster than Whisper Small on mobile CPUs for EN/JA/KO/ZH audio.
 */
class SherpaSenseVoiceEngine(
    private val sileroVadOnnxProvider: () -> File?,
) : SenseVoiceEngine {

    private val mutex = Mutex()
    private var recognizer: OfflineRecognizer? = null
    private var loadedModelKey: String? = null

    override suspend fun transcribeChunk(
        modelFile: File,
        tokensFile: File,
        audioSamples16kMono: FloatArray,
        languageCode: String,
        onProgress: (Int) -> Unit,
    ): List<SubtitleSegment> = withContext(Dispatchers.Default) {
        require(modelFile.exists() && tokensFile.exists()) {
            "SenseVoice 모델 파일이 준비되지 않았습니다."
        }
        if (audioSamples16kMono.isEmpty()) return@withContext emptyList()

        val vadFile = sileroVadOnnxProvider()
        require(vadFile != null && vadFile.exists()) {
            "Silero VAD ONNX 모델이 준비되지 않았습니다."
        }

        val mappedLang = mapSenseVoiceLanguage(languageCode)

        mutex.withLock {
            val activeRecognizer = ensureRecognizerLoaded(modelFile, tokensFile, mappedLang)
            val vadConfig = VadModelConfig(
                sileroVadModelConfig = SileroVadModelConfig(
                    model = vadFile.absolutePath,
                    threshold = 0.45f,
                    minSilenceDuration = 0.35f,
                    minSpeechDuration = 0.25f,
                    windowSize = VAD_WINDOW_SAMPLES,
                    maxSpeechDuration = 8.0f,
                ),
                sampleRate = SAMPLE_RATE,
                numThreads = 2,
                provider = "cpu",
                debug = false,
            )

            val vad = Vad(assetManager = null, config = vadConfig)
            val segments = mutableListOf<SubtitleSegment>()
            val totalSamples = audioSamples16kMono.size

            try {
                var offset = 0
                var lastPct = -1

                while (offset < totalSamples) {
                    coroutineContext.ensureActive()

                    val end = minOf(offset + VAD_WINDOW_SAMPLES, totalSamples)
                    val window = if (end - offset == VAD_WINDOW_SAMPLES) {
                        audioSamples16kMono.copyOfRange(offset, end)
                    } else {
                        val padded = FloatArray(VAD_WINDOW_SAMPLES)
                        audioSamples16kMono.copyInto(padded, 0, offset, end)
                        padded
                    }
                    vad.acceptWaveform(window)
                    offset = end

                    drainVadSegments(vad, activeRecognizer, segments)

                    val pct = ((offset.toLong() * 90L) / totalSamples).toInt().coerceIn(0, 90)
                    if (pct != lastPct) {
                        lastPct = pct
                        onProgress(pct)
                    }
                }

                vad.flush()
                drainVadSegments(vad, activeRecognizer, segments)
                onProgress(100)
                segments.toList()
            } finally {
                runCatching { vad.release() }
            }
        }
    }

    private fun drainVadSegments(
        vad: Vad,
        activeRecognizer: OfflineRecognizer,
        outSegments: MutableList<SubtitleSegment>,
    ) {
        while (!vad.empty()) {
            val speech = vad.front()
            vad.pop()

            val speechSamples = speech.samples
            if (speechSamples.isEmpty()) continue

            val stream = activeRecognizer.createStream()
            val rawText = try {
                stream.acceptWaveform(speechSamples, SAMPLE_RATE)
                activeRecognizer.decode(stream)
                activeRecognizer.getResult(stream).text
            } finally {
                runCatching { stream.release() }
            }

            val cleaned = cleanSenseVoiceText(rawText)
            if (cleaned.isNotEmpty()) {
                val startMs = (speech.start.toLong() * 1_000L) / SAMPLE_RATE
                val durationMs = (speechSamples.size.toLong() * 1_000L) / SAMPLE_RATE
                val endMs = (startMs + durationMs).coerceAtLeast(startMs + 200L)
                outSegments.add(
                    SubtitleSegment(
                        index = outSegments.size + 1,
                        startMs = startMs.coerceAtLeast(0L),
                        endMs = endMs,
                        text = cleaned,
                    ),
                )
            }
        }
    }

    private fun ensureRecognizerLoaded(
        modelFile: File,
        tokensFile: File,
        mappedLang: String,
    ): OfflineRecognizer {
        val key = "${modelFile.absolutePath}|${tokensFile.absolutePath}|$mappedLang"
        val current = recognizer
        if (current != null && loadedModelKey == key) {
            return current
        }

        releaseLocked()

        val cpuCores = Runtime.getRuntime().availableProcessors()
        val threads = if (cpuCores >= 6) 4 else (cpuCores - 1).coerceIn(2, 4)

        val config = OfflineRecognizerConfig(
            featConfig = FeatureConfig(sampleRate = SAMPLE_RATE, featureDim = 80),
            modelConfig = OfflineModelConfig(
                senseVoice = OfflineSenseVoiceModelConfig(
                    model = modelFile.absolutePath,
                    language = mappedLang,
                    useInverseTextNormalization = true,
                ),
                tokens = tokensFile.absolutePath,
                numThreads = threads,
                debug = false,
                provider = "cpu",
            ),
            decodingMethod = "greedy_search",
        )

        val created = OfflineRecognizer(assetManager = null, config = config)
        recognizer = created
        loadedModelKey = key
        return created
    }

    override fun release() {
        releaseLocked()
    }

    private fun releaseLocked() {
        runCatching { recognizer?.release() }
        recognizer = null
        loadedModelKey = null
    }

    companion object {
        private const val SAMPLE_RATE = 16_000
        private const val VAD_WINDOW_SAMPLES = 512
        private val CONTROL_TAG_REGEX = Regex("""<\|[^|>]+\|>""")

        fun mapSenseVoiceLanguage(languageCode: String): String = when (languageCode.lowercase()) {
            "en", "ja", "ko", "zh", "yue" -> languageCode.lowercase()
            else -> "" // empty string triggers SenseVoice automatic language detection
        }

        fun cleanSenseVoiceText(raw: String): String =
            raw.replace(CONTROL_TAG_REGEX, "").replace(Regex("""\s+"""), " ").trim()
    }
}
