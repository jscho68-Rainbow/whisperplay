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

            WavFileWriter(outputFile).use { writer ->
                while (!outputDone) {
                    coroutineContext.ensureActive()

                    if (!inputDone) {
                        val inputIndex = codec.dequeueInputBuffer(TIMEOUT_US)
                        if (inputIndex >= 0) {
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
                    }

                    val outputIndex = codec.dequeueOutputBuffer(bufferInfo, TIMEOUT_US)
                    when {
                        outputIndex >= 0 -> {
                            val outBuf = codec.getOutputBuffer(outputIndex)
                            if (outBuf != null && bufferInfo.size > 0) {
                                outBuf.position(bufferInfo.offset)
                                outBuf.limit(bufferInfo.offset + bufferInfo.size)
                                val pcmShorts = decodePcmShorts(outBuf, bufferInfo.size, currentPcmEncoding)
                                val resampled = resampler.process(pcmShorts, pcmShorts.size)
                                writer.writeSamples(resampled)
                                writtenSamples = writer.writtenSampleCount
                            }

                            if (durationUs > 0L && bufferInfo.presentationTimeUs > 0L) {
                                val progress = (bufferInfo.presentationTimeUs.toFloat() / durationUs.toFloat())
                                    .coerceIn(0f, 0.99f)
                                onProgress(progress)
                            }

                            codec.releaseOutputBuffer(outputIndex, false)
                            if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                outputDone = true
                            }
                        }

                        outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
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

    private fun decodePcmShorts(
        outBuf: java.nio.ByteBuffer,
        byteCount: Int,
        pcmEncoding: Int,
    ): ShortArray {
        val ordered = outBuf.slice().order(ByteOrder.LITTLE_ENDIAN)
        return if (pcmEncoding == AudioFormat.ENCODING_PCM_FLOAT) {
            val floatCount = byteCount / 4
            val floats = FloatArray(floatCount)
            ordered.asFloatBuffer().get(floats)
            ShortArray(floatCount) { i ->
                (floats[i].coerceIn(-1.0f, 1.0f) * 32767.0f).toInt().toShort()
            }
        } else {
            val shortCount = byteCount / 2
            val shorts = ShortArray(shortCount)
            ordered.asShortBuffer().get(shorts)
            shorts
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
        private const val TIMEOUT_US = 10_000L
    }
}
