package com.whisperplay.core.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class PcmResamplerAndWavTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun stereo48kResamplesToMono16kWithExpectedLength() {
        val inputFrames = 48_000 // 1 second at 48kHz
        val stereo = ShortArray(inputFrames * 2)
        for (i in 0 until inputFrames) {
            val sample = (sin(2.0 * PI * 440.0 * i / 48_000.0) * 16_000).toInt().toShort()
            stereo[i * 2] = sample
            stereo[i * 2 + 1] = sample
        }

        val resampler = PcmDownmixResampler(inputSampleRate = 48_000, channelCount = 2)
        val out = resampler.process(stereo)

        // Should be ~16,000 samples (within a couple samples due to interpolation tail)
        assertTrue("Expected ~16000 samples, got ${out.size}", abs(out.size - 16_000) <= 5)
    }

    @Test
    fun wavWriterAndReaderRoundTripNormalizedSamples() {
        val wavFile = tempFolder.newFile("test.wav")
        val input = shortArrayOf(0, 16384, -16384, 32767, -32768)

        WavFileWriter(wavFile).use { writer ->
            writer.writeSamples(input)
        }

        val decoded = WavFileReader.readNormalizedFloatSamples(wavFile)
        assertEquals(input.size, decoded.size)
        assertEquals(0.0f, decoded[0], 0.001f)
        assertEquals(0.5f, decoded[1], 0.001f)
        assertEquals(-0.5f, decoded[2], 0.001f)
        assertTrue(decoded[3] > 0.99f)
        assertEquals(-1.0f, decoded[4], 0.001f)

        val meta = WavFileReader.readMetadata(wavFile)
        assertEquals(5L, meta.totalSamples)
        val chunk = WavFileReader.readChunkNormalized(wavFile, meta, startSample = 1L, maxSamples = 2)
        assertEquals(2, chunk.size)
        assertEquals(0.5f, chunk[0], 0.001f)
        assertEquals(-0.5f, chunk[1], 0.001f)

        assertTrue(AudioEnergyAnalyzer.isMostlySilent(FloatArray(1600) { 0.0005f }))
        assertTrue(!AudioEnergyAnalyzer.isMostlySilent(FloatArray(1600) { 0.2f }))
    }
}
