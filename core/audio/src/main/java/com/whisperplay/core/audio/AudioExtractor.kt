package com.whisperplay.core.audio

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteOrder
import kotlin.coroutines.coroutineContext

data class AudioExtractResult(
    val wavFile: File,
    val sampleRate: Int = PcmDownmixResampler.WHISPER_SAMPLE_RATE,
    val durationMs: Long,
    val sampleCount: Long,
)

interface AudioExtractor {
    suspend fun extractTo16kMonoWav(
        videoUriString: String,
        outputFile: File,
        onProgress: (Float) -> Unit = {},
    ): AudioExtractResult
}

class MediaCodecAudioExtractor(
    private val context: Context,
) : AudioExtractor {

    override suspend fun extractTo16kMonoWav(
        videoUriString: String,
        outputFile: File,
        onProgress: (Float) -> Unit,
    ): AudioExtractResult = withContext(Dispatchers.IO) {
        val videoUri = Uri.parse(videoUriString)
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null

        try {
            extractor.setDataSource(context, videoUri, null)

            val trackIndex = findAudioTrackIndex(extractor)
            require(trackIndex >= 0) { "동영상에서 오디오 트랙을 찾을 수 없습니다." }

            extractor.selectTrack(trackIndex)
            val inputFormat = extractor.getTrackFormat(trackIndex)
            val mime = inputFormat.getString(MediaFormat.KEY_MIME)
                ?: error("오디오 트랙의 MIME 타입을 확인할 수 없습니다.")

            val durationUs = if (inputFormat.containsKey(MediaFormat.KEY_DURATION)) {
                inputFormat.getLong(MediaFormat.KEY_DURATION)
            } else {
                0L
            }

            var currentSampleRate = inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var currentChannels = inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var currentPcmEncoding = AudioFormat.ENCODING_PCM_16BIT
            var resampler = PcmDownmixResampler(
                inputSampleRate = currentSampleRate,
                channelCount = currentChannels,
            )

            codec = MediaCodec.createDecoderByType(mime).apply {
                configure(inputFormat, null, null, 0)
                start()
            }

            outputFile.parentFile?.mkdirs()

            val bufferInfo = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var writtenSamples = 0L
            var lastReportedPercent = -1
            var pcmScratch = ShortArray(8192)
            var floatScratch = FloatArray(0)

            WavFileWriter(outputFile).use { writer ->
                while (!outputDone) {
                    coroutineContext.ensureActive()

                    // 1. Feed as many input buffers as currently available without blocking
                    var fedAny = false
                    while (!inputDone) {
                        val inputIndex = codec.dequeueInputBuffer(0L)
                        if (inputIndex < 0) break
                        fedAny = true
                        val inputBuffer = codec.getInputBuffer(inputIndex)
                        val sampleSize = if (inputBuffer != null) {
                            extractor.readSampleData(inputBuffer, 0)
                        } else {
                            -1
                        }
                        if (sampleSize < 0) {
                            codec.queueInputBuffer(
                                inputIndex,
                                0,
                                0,
                                0L,
                                MediaCodec.BUFFER_FLAG_END_OF_STREAM,
                            )
                            inputDone = true
                        } else {
                            val ptsUs = extractor.sampleTime.coerceAtLeast(0L)
                            codec.queueInputBuffer(inputIndex, 0, sampleSize, ptsUs, 0)
                            extractor.advance()
                        }
                    }

                    // 2. Drain all currently available output buffers tightly
                    var drainedAny = false
                    var waitUs = if (fedAny) 0L else IDLE_WAIT_US
                    while (!outputDone) {
                        val outputIndex = codec.dequeueOutputBuffer(bufferInfo, waitUs)
                        waitUs = 0L
                        when {
                            outputIndex >= 0 -> {
                                drainedAny = true
                                val outBuf = codec.getOutputBuffer(outputIndex)
                                if (outBuf != null && bufferInfo.size > 0) {
                                    outBuf.position(bufferInfo.offset)
                                    outBuf.limit(bufferInfo.offset + bufferInfo.size)
                                    val ordered = outBuf.slice().order(ByteOrder.LITTLE_ENDIAN)

                                    val decodedCount = if (currentPcmEncoding == AudioFormat.ENCODING_PCM_FLOAT) {
                                        val count = bufferInfo.size / 4
                                        if (floatScratch.size < count) floatScratch = FloatArray(count)
                                        if (pcmScratch.size < count) pcmScratch = ShortArray(count)
                                        ordered.asFloatBuffer().get(floatScratch, 0, count)
                                        for (i in 0 until count) {
                                            pcmScratch[i] = (floatScratch[i].coerceIn(-1.0f, 1.0f) * 32767.0f)
                                                .toInt().toShort()
                                        }
                                        count
                                    } else {
                                        val count = bufferInfo.size / 2
                                        if (pcmScratch.size < count) pcmScratch = ShortArray(count)
                                        ordered.asShortBuffer().get(pcmScratch, 0, count)
                                        count
                                    }

                                    resampler.processTo(pcmScratch, decodedCount) { outBufShorts, outLen ->
                                        writer.writeSamples(outBufShorts, outLen)
                                    }
                                    writtenSamples = writer.writtenSampleCount
                                }

                                // Throttle progress updates strictly to 1% increments (max 100 calls total!)
                                if (durationUs > 0L && bufferInfo.presentationTimeUs > 0L) {
                                    val pct = ((bufferInfo.presentationTimeUs * 100L) / durationUs)
                                        .toInt()
                                        .coerceIn(0, 99)
                                    if (pct != lastReportedPercent) {
                                        lastReportedPercent = pct
                                        onProgress(pct / 100f)
                                    }
                                }

                                codec.releaseOutputBuffer(outputIndex, false)
                                if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                    outputDone = true
                                }
                            }

                            outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                                drainedAny = true
                                val outFormat = codec.outputFormat
                                val newRate = if (outFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                                    outFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                                } else {
                                    currentSampleRate
                                }
                                val newChannels = if (outFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                                    outFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                                } else {
                                    currentChannels
                                }
                                if (outFormat.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                                    currentPcmEncoding = outFormat.getInteger(MediaFormat.KEY_PCM_ENCODING)
                                }
                                if (newRate != currentSampleRate || newChannels != currentChannels) {
                                    currentSampleRate = newRate
                                    currentChannels = newChannels
                                    resampler = PcmDownmixResampler(
                                        inputSampleRate = currentSampleRate,
                                        channelCount = currentChannels,
                                    )
                                }
                            }

                            else -> break
                        }
                    }

                    if (!fedAny && !drainedAny && !outputDone) {
                        // Brief cooperative pause only when codec is neither ready for input nor output
                        Thread.sleep(1L)
                    }
                }
            }

            onProgress(1.0f)
            AudioExtractResult(
                wavFile = outputFile,
                sampleRate = PcmDownmixResampler.WHISPER_SAMPLE_RATE,
                durationMs = if (durationUs > 0L) {
                    durationUs / 1_000L
                } else {
                    (writtenSamples * 1_000L) / PcmDownmixResampler.WHISPER_SAMPLE_RATE
                },
                sampleCount = writtenSamples,
            )
        } catch (t: Throwable) {
            outputFile.delete()
            throw t
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }

    private fun findAudioTrackIndex(extractor: MediaExtractor): Int {
        for (i in 0 until extractor.trackCount) {
            val format = extractor.getTrackFormat(i)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
            if (mime.startsWith("audio/")) {
                return i
            }
        }
        return -1
    }

    companion object {
        private const val IDLE_WAIT_US = 2_000L
    }
}
