package com.whisperplay.core.audio

import java.io.BufferedOutputStream
import java.io.Closeable
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Streaming 16-bit mono PCM WAV writer. Writes placeholder header and patches sizes on [close].
 */
class WavFileWriter(
    private val file: File,
    private val sampleRate: Int = PcmDownmixResampler.WHISPER_SAMPLE_RATE,
    private val channels: Int = 1,
) : Closeable {

    private val output = BufferedOutputStream(FileOutputStream(file), 32 * 1024)
    private var totalDataBytes: Long = 0L
    private var closed = false

    init {
        output.write(ByteArray(WAV_HEADER_SIZE))
    }

    fun writeSamples(samples: ShortArray, count: Int = samples.size) {
        if (count <= 0) return
        val bytes = ByteArray(count * 2)
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until count) {
            bb.putShort(samples[i])
        }
        output.write(bytes)
        totalDataBytes += bytes.size.toLong()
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
            putInt(16) // PCM fmt chunk size
            putShort(1) // PCM format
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
 * Reads a standard 16-bit PCM WAV file written by [WavFileWriter] into normalized [-1.0, 1.0] floats.
 */
object WavFileReader {
    fun readNormalizedFloatSamples(file: File): FloatArray {
        val allBytes = file.readBytes()
        require(allBytes.size >= WavFileWriter.WAV_HEADER_SIZE) {
            "WAV file is too small: ${allBytes.size} bytes"
        }

        val dataOffset = findDataChunkOffset(allBytes)
        val dataBytes = allBytes.size - dataOffset
        val sampleCount = dataBytes / 2
        val result = FloatArray(sampleCount)

        val bb = ByteBuffer.wrap(allBytes, dataOffset, sampleCount * 2)
            .order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until sampleCount) {
            result[i] = (bb.short.toFloat() / 32768.0f).coerceIn(-1.0f, 1.0f)
        }
        return result
    }

    private fun findDataChunkOffset(bytes: ByteArray): Int {
        var offset = 12 // Skip RIFF + size + WAVE
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        while (offset + 8 <= bytes.size) {
            val id = String(bytes, offset, 4, Charsets.US_ASCII)
            val chunkSize = bb.getInt(offset + 4)
            if (id == "data") {
                return offset + 8
            }
            if (chunkSize < 0) break
            offset += 8 + chunkSize + (chunkSize and 1)
        }
        return WavFileWriter.WAV_HEADER_SIZE
    }
}
