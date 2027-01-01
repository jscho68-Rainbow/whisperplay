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
 * Memory-efficient streaming reader for 16-bit PCM WAV files written by [WavFileWriter].
 * Avoids loading the raw file byte array alongside the output float array for long (1GB+) videos.
 */
object WavFileReader {
    private const val READ_CHUNK_BYTES = 64 * 1024

    fun readNormalizedFloatSamples(file: File): FloatArray {
        val fileSize = file.length()
        require(fileSize >= WavFileWriter.WAV_HEADER_SIZE) {
            "WAV file is too small: $fileSize bytes"
        }

        val dataOffset = findDataChunkOffset(file)
        val dataBytes = (fileSize - dataOffset).coerceAtLeast(0L)
        val sampleCount = (dataBytes / 2L).toInt()
        val result = FloatArray(sampleCount)

        BufferedInputStream(FileInputStream(file), READ_CHUNK_BYTES).use { input ->
            var skipped = 0L
            while (skipped < dataOffset) {
                val n = input.skip(dataOffset - skipped)
                if (n <= 0L) break
                skipped += n
            }

            val buffer = ByteArray(READ_CHUNK_BYTES)
            var outIndex = 0
            var carryByte: Int = -1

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

        var offset = 12 // Skip RIFF + size + WAVE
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
