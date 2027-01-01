package com.whisperplay.core.worker

import com.whisperplay.core.audio.AudioExtractResult
import com.whisperplay.core.audio.AudioExtractor
import com.whisperplay.core.audio.WavFileWriter
import com.whisperplay.core.model.ModelDownloadState
import com.whisperplay.core.model.ModelManager
import com.whisperplay.core.model.WhisperModelSpec
import com.whisperplay.core.subtitle.FileSubtitleCache
import com.whisperplay.core.subtitle.SubtitleExporter
import com.whisperplay.core.subtitle.SubtitleSegment
import com.whisperplay.core.translator.SubtitleTranslator
import com.whisperplay.core.whisper.WhisperEngine
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class SubtitleGenerationOrchestratorTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun reportsErrorWhenModelNotInstalled() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val orchestrator = SubtitleGenerationOrchestrator(
            audioExtractor = FakeAudioExtractor(),
            modelManager = FakeModelManager(installedFile = null),
            whisperEngine = FakeWhisperEngine(),
            subtitleCache = FileSubtitleCache(tempFolder.newFolder("subs")),
            tempDir = tempFolder.newFolder("tmp"),
            scope = TestScope(dispatcher),
            ioDispatcher = dispatcher,
        )

        orchestrator.start(
            SubtitleJobRequest(
                videoUriString = "content://media/video/1",
                videoKey = "video1",
                videoTitle = "sample.mp4",
                modelId = "small-q5_1",
                languageCode = "auto",
            ),
        )
        advanceUntilIdle()

        val state = orchestrator.state.value
        assertTrue("Expected Error state, got $state", state is SubtitleJobState.Error)
    }

    @Test
    fun runsFullPipelineAndCachesSrtFile() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val modelFile = tempFolder.newFile("ggml-small-q5_1.bin").apply { writeBytes(ByteArray(32)) }
        val cacheDir = tempFolder.newFolder("subs2")
        val cache = FileSubtitleCache(cacheDir)
        val tmpDir = tempFolder.newFolder("tmp2")
        val exportedTitles = mutableListOf<String>()
        val fakeExporter = object : SubtitleExporter {
            override fun exportSrt(
                videoTitle: String,
                srtContent: String,
                targetDirectoryPath: String?,
            ): String {
                exportedTitles.add(videoTitle)
                return if (targetDirectoryPath != null) {
                    "Videos/${videoTitle.substringBeforeLast('.')}.srt"
                } else {
                    "Documents/WhisperPlay/${videoTitle.substringBeforeLast('.')}.srt"
                }
            }
        }

        val fakeTranslator = object : SubtitleTranslator {
            override suspend fun translateToKorean(
                segments: List<SubtitleSegment>,
                sourceLanguageHint: String,
                onProgress: (Int, String) -> Unit,
            ): List<SubtitleSegment> {
                onProgress(100, "한국어 번역 완료")
                return segments.map { it.copy(text = "한국어:${it.text}") }
            }
        }

        val orchestrator = SubtitleGenerationOrchestrator(
            audioExtractor = FakeAudioExtractor(),
            modelManager = FakeModelManager(installedFile = modelFile),
            whisperEngine = FakeWhisperEngine(),
            subtitleCache = cache,
            tempDir = tmpDir,
            subtitleTranslator = fakeTranslator,
            subtitleExporter = fakeExporter,
            scope = TestScope(dispatcher),
            ioDispatcher = dispatcher,
        )

        orchestrator.enqueue(
            SubtitleJobRequest(
                videoUriString = "content://media/video/2",
                videoKey = "video2",
                videoTitle = "lesson_ja.mp4",
                modelId = "small-q5_1",
                languageCode = "ja",
            ),
        )
        orchestrator.enqueue(
            SubtitleJobRequest(
                videoUriString = "content://media/video/3",
                videoKey = "video3",
                videoTitle = "lesson_en.mp4",
                modelId = "small-q5_1",
                languageCode = "en",
            ),
        )
        advanceUntilIdle()

        val state = orchestrator.state.value
        assertTrue("Expected Completed state, got $state", state is SubtitleJobState.Completed)
        val completed = state as SubtitleJobState.Completed
        assertEquals(2, completed.segmentCount)
        assertTrue(completed.srtFile.exists())
        assertTrue(completed.srtFile.readText().contains("한국어:Hello world"))
        assertTrue(cache.hasSubtitle("video2"))
        assertTrue(cache.hasSubtitle("video3"))
        assertEquals(listOf("lesson_ja.mp4", "lesson_en.mp4"), exportedTitles)
        assertEquals("Documents/WhisperPlay/lesson_en.srt", completed.exportedPath)
    }

    @Test
    fun cancelQueuedRemovesWaitingItemWithoutCancellingActive() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val modelFile = tempFolder.newFile("ggml-small-q5_1-cancel.bin").apply { writeBytes(ByteArray(32)) }
        val cache = FileSubtitleCache(tempFolder.newFolder("subs3"))
        val orchestrator = SubtitleGenerationOrchestrator(
            audioExtractor = FakeAudioExtractor(),
            modelManager = FakeModelManager(installedFile = modelFile),
            whisperEngine = FakeWhisperEngine(),
            subtitleCache = cache,
            tempDir = tempFolder.newFolder("tmp3"),
            scope = TestScope(dispatcher),
            ioDispatcher = dispatcher,
        )

        orchestrator.enqueue(SubtitleJobRequest("content://1", "v1", "first.mp4", "small-q5_1", "en"))
        orchestrator.enqueue(SubtitleJobRequest("content://2", "v2", "second.mp4", "small-q5_1", "en"))
        assertTrue(orchestrator.cancelQueued("v2"))
        advanceUntilIdle()

        assertTrue(cache.hasSubtitle("v1"))
        assertTrue(!cache.hasSubtitle("v2"))
    }

    private class FakeAudioExtractor : AudioExtractor {
        override suspend fun extractTo16kMonoWav(
            videoUriString: String,
            outputFile: File,
            onProgress: (Float) -> Unit,
        ): AudioExtractResult {
            onProgress(0.5f)
            WavFileWriter(outputFile).use { writer ->
                writer.writeSamples(shortArrayOf(0, 1000, -1000, 500))
            }
            onProgress(1.0f)
            return AudioExtractResult(
                wavFile = outputFile,
                durationMs = 1000L,
                sampleCount = 4L,
            )
        }
    }

    private class FakeModelManager(
        private val installedFile: File?,
    ) : ModelManager {
        override fun getInstalledModelFile(modelId: String): File? = installedFile
        override fun getSenseVoiceModelFiles(modelId: String): Pair<File, File>? = null
        override fun isInstalled(modelId: String): Boolean = installedFile != null
        override fun installedModelIds(): Set<String> =
            if (installedFile != null) setOf("small-q5_1") else emptySet()
        override fun downloadModel(spec: WhisperModelSpec): Flow<ModelDownloadState> = emptyFlow()
        override fun deleteModel(modelId: String): Boolean = true
    }

    private class FakeWhisperEngine : WhisperEngine {
        override suspend fun transcribe(
            modelFile: File,
            audioSamples16kMono: FloatArray,
            languageCode: String,
            onProgress: (Int) -> Unit,
        ): List<SubtitleSegment> {
            onProgress(50)
            onProgress(100)
            return listOf(
                SubtitleSegment(1, 0L, 1200L, "Hello world"),
                SubtitleSegment(2, 1300L, 2800L, "こんにちは"),
            )
        }

        override fun release() = Unit
    }
}
