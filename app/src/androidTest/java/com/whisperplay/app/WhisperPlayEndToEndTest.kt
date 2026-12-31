package com.whisperplay.app

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.whisperplay.core.audio.MediaCodecAudioExtractor
import com.whisperplay.core.audio.WavFileReader
import com.whisperplay.core.model.HttpModelManager
import com.whisperplay.core.model.ModelCatalog
import com.whisperplay.core.model.ModelDownloadState
import com.whisperplay.core.subtitle.FileSubtitleCache
import com.whisperplay.core.subtitle.SrtCodec
import com.whisperplay.core.whisper.WhisperCppEngine
import com.whisperplay.core.worker.SubtitleGenerationOrchestrator
import com.whisperplay.core.worker.SubtitleJobRequest
import com.whisperplay.core.worker.SubtitleJobState
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

@RunWith(AndroidJUnit4::class)
class WhisperPlayEndToEndTest {

    @Test
    fun extractsMp4AudioRunsWhisperJniAndGeneratesValidSrt() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val workDir = File(context.cacheDir, "e2e_test").apply {
            deleteRecursively()
            mkdirs()
        }

        // 1. Load pre-staged JFK 16kHz speech WAV and mux into a real AAC MP4 container
        val jfkWav = File("/data/local/tmp/jfk.wav")
        assertTrue("Expected /data/local/tmp/jfk.wav to be pushed before test", jfkWav.exists())

        val mp4File = File(workDir, "jfk_speech.mp4")
        encodeWavToAacMp4(jfkWav, mp4File)
        assertTrue("Encoded MP4 should exist and be non-empty", mp4File.exists() && mp4File.length() > 10_000L)

        // 2. Prepare Whisper tiny-q5_1 model (either pre-staged or downloaded via HttpModelManager)
        val modelsDir = File(workDir, "models").apply { mkdirs() }
        val tinySpec = ModelCatalog.findById("tiny-q5_1")
        val stagedModel = File("/data/local/tmp/${tinySpec.fileName}")
        val modelManager = HttpModelManager(modelsDir)
        if (stagedModel.exists() && stagedModel.length() >= tinySpec.minValidBytes) {
            stagedModel.copyTo(File(modelsDir, tinySpec.fileName), overwrite = true)
        } else {
            val finalState = modelManager.downloadModel(tinySpec).first {
                it is ModelDownloadState.Completed || it is ModelDownloadState.Error
            }
            assertTrue("Model download failed: $finalState", finalState is ModelDownloadState.Completed)
        }
        assertTrue("Model should be installed", modelManager.isInstalled(tinySpec.id))

        // 3. Run full offline pipeline: MediaCodecAudioExtractor -> WhisperCppEngine (JNI) -> FileSubtitleCache
        val subtitleCache = FileSubtitleCache(File(workDir, "subtitles"))
        val whisperEngine = WhisperCppEngine()
        val orchestrator = SubtitleGenerationOrchestrator(
            audioExtractor = MediaCodecAudioExtractor(context),
            modelManager = modelManager,
            whisperEngine = whisperEngine,
            subtitleCache = subtitleCache,
            tempDir = File(workDir, "tmp"),
        )

        try {
            orchestrator.start(
                SubtitleJobRequest(
                    videoUriString = Uri.fromFile(mp4File).toString(),
                    videoKey = "e2e_jfk",
                    videoTitle = "jfk_speech.mp4",
                    modelId = tinySpec.id,
                    languageCode = "en",
                ),
            )

            val terminal = orchestrator.state.first {
                it is SubtitleJobState.Completed || it is SubtitleJobState.Error
            }
            assertTrue("Pipeline failed: $terminal", terminal is SubtitleJobState.Completed)
            val completed = terminal as SubtitleJobState.Completed

            val srtText = completed.srtFile.readText(Charsets.UTF_8)
            Log.i("WhisperPlayE2E", "Generated SRT (${completed.segmentCount} segments):\n$srtText")

            val parsed = SrtCodec.decode(srtText)
            assertTrue("Expected at least 1 subtitle segment", parsed.isNotEmpty())
            val fullTranscript = parsed.joinToString(" ") { it.text }.lowercase()
            Log.i("WhisperPlayE2E", "Full transcript: $fullTranscript")

            assertTrue(
                "Expected JFK speech keywords in transcript, got: $fullTranscript",
                fullTranscript.contains("country") || fullTranscript.contains("american"),
            )
        } finally {
            whisperEngine.release()
        }
    }

    private fun encodeWavToAacMp4(wavFile: File, outputMp4: File) {
        val samples = WavFileReader.readNormalizedFloatSamples(wavFile)
        val pcmBytes = ByteArray(samples.size * 2)
        val pcmBuf = ByteBuffer.wrap(pcmBytes).order(ByteOrder.LITTLE_ENDIAN)
        for (s in samples) {
            val v = (s * 32767f).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            pcmBuf.putShort(v.toShort())
        }

        val sampleRate = 16_000
        val channelCount = 1
        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, channelCount).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, 64_000)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16_384)
        }

        val encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        encoder.start()

        val muxer = MediaMuxer(outputMp4.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var trackIndex = -1
        var muxerStarted = false

        val bufferInfo = MediaCodec.BufferInfo()
        var inputOffset = 0
        var inputDone = false
        var outputDone = false
        var totalFramesFed = 0L

        try {
            while (!outputDone) {
                if (!inputDone) {
                    val inIdx = encoder.dequeueInputBuffer(10_000L)
                    if (inIdx >= 0) {
                        val inBuf = encoder.getInputBuffer(inIdx)!!
                        inBuf.clear()
                        val remaining = pcmBytes.size - inputOffset
                        if (remaining <= 0) {
                            encoder.queueInputBuffer(
                                inIdx,
                                0,
                                0,
                                (totalFramesFed * 1_000_000L) / sampleRate,
                                MediaCodec.BUFFER_FLAG_END_OF_STREAM,
                            )
                            inputDone = true
                        } else {
                            val chunk = minOf(remaining, inBuf.capacity())
                            inBuf.put(pcmBytes, inputOffset, chunk)
                            val ptsUs = (totalFramesFed * 1_000_000L) / sampleRate
                            encoder.queueInputBuffer(inIdx, 0, chunk, ptsUs, 0)
                            inputOffset += chunk
                            totalFramesFed += (chunk / 2)
                        }
                    }
                }

                val outIdx = encoder.dequeueOutputBuffer(bufferInfo, 10_000L)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        trackIndex = muxer.addTrack(encoder.outputFormat)
                        muxer.start()
                        muxerStarted = true
                    }

                    outIdx >= 0 -> {
                        val outBuf = encoder.getOutputBuffer(outIdx)!!
                        val isCodecConfig = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                        if (!isCodecConfig && bufferInfo.size > 0 && muxerStarted) {
                            outBuf.position(bufferInfo.offset)
                            outBuf.limit(bufferInfo.offset + bufferInfo.size)
                            muxer.writeSampleData(trackIndex, outBuf, bufferInfo)
                        }
                        encoder.releaseOutputBuffer(outIdx, false)
                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            outputDone = true
                        }
                    }
                }
            }
        } finally {
            runCatching { encoder.stop() }
            runCatching { encoder.release() }
            if (muxerStarted) runCatching { muxer.stop() }
            runCatching { muxer.release() }
        }
    }
}
