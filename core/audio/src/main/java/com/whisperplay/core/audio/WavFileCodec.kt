package com.whisperplay.core.audio

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.Closeable
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

data class WavMetadata(
    val dataOffset: Long,
    val totalSamples: Long,
    val sampleRate: Int = PcmDownmixResampler.WHISPER_SAMPLE_RATE,
) {
    val durationMs: Long
        get() = if (sampleRate > 0) (totalSamples * 1_000L) / sampleRate else 0L
}

/**
 * Streaming 16-bit mono PCM WAV writer with reusable byte buffer to minimize GC pressure.
 */
class WavFileWriter(
    private val file: File,
    private val sampleRate: Int = PcmDownmixResampler.WHISPER_SAMPLE_RATE,
    private val channels: Int = 1,
) : Closeable {

    private val output = BufferedOutputStream(FileOutputStream(file), 64 * 1024)
    private var byteScratch = ByteArray(16 * 1024)
    private var totalDataBytes: Long = 0L
    private var closed = false

    init {
        output.write(ByteArray(WAV_HEADER_SIZE))
    }

    fun writeSamples(samples: ShortArray, count: Int = samples.size) {
        if (count <= 0) return
        val byteLen = count * 2
        if (byteScratch.size < byteLen) {
            byteScratch = ByteArray(byteLen)
        }
        val bytes = byteScratch
        for (i in 0 until count) {
            val s = samples[i].toInt()
            val pos = i shl 1
            bytes[pos] = (s and 0xFF).toByte()
            bytes[pos + 1] = ((s ushr 8) and 0xFF).toByte()
        }
        output.write(bytes, 0, byteLen)
        totalDataBytes += byteLen.toLong()
    }

    val writtenSampleCount: Long
        get() = totalDataBytes / 2L

    override fun close() {
        if (closed) return
        closed = true
        output.flush()
        output.close()
        writeHeader()
    }

    private fun writeHeader() {
        val bitsPerSample = 16
        val byteRate = sampleRate * channels * (bitsPerSample / 8)
        val blockAlign = channels * (bitsPerSample / 8)
        val dataSize = totalDataBytes.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        val chunkSize = 36 + dataSize

        val header = ByteBuffer.allocate(WAV_HEADER_SIZE).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(chunkSize)
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16)
            putShort(1)
            putShort(channels.toShort())
            putInt(sampleRate)
            putInt(byteRate)
            putShort(blockAlign.toShort())
            putShort(bitsPerSample.toShort())
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(dataSize)
        }

        RandomAccessFile(file, "rw").use { raf ->
            raf.seek(0)
            raf.write(header.array())
        }
    }

    companion object {
        const val WAV_HEADER_SIZE = 44
    }
}

/**
 * Memory-safe WAV reader supporting chunked random-access reads so multi-hour videos
 * never allocate giant heap FloatArrays (avoiding OutOfMemoryError on Android).
 */
object WavFileReader {
    private const val READ_CHUNK_BYTES = 64 * 1024

    fun readMetadata(file: File): WavMetadata {
        val fileSize = file.length()
        require(fileSize >= WavFileWriter.WAV_HEADER_SIZE) {
            "WAV file is too small: $fileSize bytes"
        }
        val dataOffset = findDataChunkOffset(file)
        val dataBytes = (fileSize - dataOffset).coerceAtLeast(0L)
        return WavMetadata(
            dataOffset = dataOffset,
            totalSamples = dataBytes / 2L,
        )
    }

    /**
     * Reads at most [maxSamples] 16-bit PCM samples starting at [startSample] into normalized [-1.0, 1.0] floats.
     * Peak heap usage is strictly bounded by `maxSamples * 4` bytes (e.g., 60s @ 16kHz = ~3.6 MB).
     */
    fun readChunkNormalized(
        file: File,
        metadata: WavMetadata,
        startSample: Long,
        maxSamples: Int,
    ): FloatArray {
        val remaining = (metadata.totalSamples - startSample).coerceAtLeast(0L)
        val count = minOf(remaining, maxSamples.toLong()).toInt()
        if (count <= 0) return FloatArray(0)

        val result = FloatArray(count)
        val startByte = metadata.dataOffset + startSample * 2L
        val buffer = ByteArray(READ_CHUNK_BYTES)

        RandomAccessFile(file, "r").use { raf ->
            raf.seek(startByte)
            var outIndex = 0
            while (outIndex < count) {
                val samplesLeft = count - outIndex
                val bytesToRead = minOf(buffer.size, samplesLeft * 2)
                val read = raf.read(buffer, 0, bytesToRead)
                if (read <= 0) break

                val completePairs = read / 2
                for (i in 0 until completePairs) {
                    val pos = i shl 1
                    val low = buffer[pos].toInt() and 0xFF
                    val high = buffer[pos + 1].toInt()
                    val sample = ((high shl 8) or low).toShort()
                    result[outIndex++] = (sample.toFloat() / 32768.0f).coerceIn(-1.0f, 1.0f)
                }
            }
            return if (outIndex == count) result else result.copyOf(outIndex)
        }
    }

    /**
     * Convenience helper for short WAV files (used in tests and short clips).
     */
    fun readNormalizedFloatSamples(file: File): FloatArray {
        val metadata = readMetadata(file)
        val sampleCount = metadata.totalSamples.toInt()
        val result = FloatArray(sampleCount)

        BufferedInputStream(FileInputStream(file), READ_CHUNK_BYTES).use { input ->
            var skipped = 0L
            while (skipped < metadata.dataOffset) {
                val n = input.skip(metadata.dataOffset - skipped)
                if (n <= 0L) break
                skipped += n
            }

            val buffer = ByteArray(READ_CHUNK_BYTES)
            var outIndex = 0
            var carryByte = -1

            while (outIndex < sampleCount) {
                val read = input.read(buffer)
                if (read <= 0) break

                var pos = 0
                if (carryByte >= 0) {
                    val low = carryByte
                    val high = buffer[0].toInt()
                    val sample = ((high shl 8) or (low and 0xFF)).toShort()
                    result[outIndex++] = (sample.toFloat() / 32768.0f).coerceIn(-1.0f, 1.0f)
                    carryByte = -1
                    pos = 1
                }

                while (pos + 1 < read && outIndex < sampleCount) {
                    val low = buffer[pos].toInt() and 0xFF
                    val high = buffer[pos + 1].toInt()
                    val sample = ((high shl 8) or low).toShort()
                    result[outIndex++] = (sample.toFloat() / 32768.0f).coerceIn(-1.0f, 1.0f)
                    pos += 2
                }

                if (pos < read && outIndex < sampleCount) {
                    carryByte = buffer[pos].toInt() and 0xFF
                }
            }
        }
        return result
    }

    private fun findDataChunkOffset(file: File): Long {
        val probeLen = minOf(file.length(), 4096L).toInt()
        val header = ByteArray(probeLen)
        FileInputStream(file).use { it.read(header) }

        var offset = 12
        val bb = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
        while (offset + 8 <= probeLen) {
            val id = String(header, offset, 4, Charsets.US_ASCII)
            val chunkSize = bb.getInt(offset + 4)
            if (id == "data") {
                return (offset + 8).toLong()
            }
            if (chunkSize < 0) break
            offset += 8 + chunkSize + (chunkSize and 1)
        }
        return WavFileWriter.WAV_HEADER_SIZE.toLong()
    }
}
