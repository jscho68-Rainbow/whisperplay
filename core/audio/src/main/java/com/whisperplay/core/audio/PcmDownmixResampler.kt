package com.whisperplay.core.audio

import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * High-speed, zero-boxing streaming downmixer (N channels -> mono) and resampler (any Hz -> 16kHz).
 * Avoids ArrayList<Short> boxing to eliminate GC stalls on long (1-2 hour) videos.
 */
class PcmDownmixResampler(
    private val inputSampleRate: Int,
    private val channelCount: Int,
    private val outputSampleRate: Int = WHISPER_SAMPLE_RATE,
) {
    init {
        require(inputSampleRate > 0) { "inputSampleRate must be positive" }
        require(channelCount > 0) { "channelCount must be positive" }
        require(outputSampleRate > 0) { "outputSampleRate must be positive" }
    }

    private val step: Double = inputSampleRate.toDouble() / outputSampleRate.toDouble()
    private val exactIntegerRatio: Int =
        if (inputSampleRate >= outputSampleRate && inputSampleRate % outputSampleRate == 0) {
            inputSampleRate / outputSampleRate
        } else {
            -1
        }
    private var phase: Double = 0.0
    private var prevSample: Float = 0f
    private var hasPrevSample: Boolean = false
    private var monoScratch = FloatArray(0)
    private var outScratch = ShortArray(0)

    /**
     * Processes interleaved 16-bit PCM samples and returns 16-bit mono samples at [outputSampleRate].
     */
    fun process(interleavedPcm: ShortArray, sampleCount: Int = interleavedPcm.size): ShortArray {
        val written = processIntoScratch(interleavedPcm, sampleCount)
        return if (written <= 0) ShortArray(0) else outScratch.copyOf(written)
    }

    /**
     * Zero-allocation hot path: writes resampled mono samples into internal scratch buffer and
     * invokes [consumer] with `(buffer, count)`.
     */
    fun processTo(
        interleavedPcm: ShortArray,
        sampleCount: Int = interleavedPcm.size,
        consumer: (ShortArray, Int) -> Unit,
    ) {
        val written = processIntoScratch(interleavedPcm, sampleCount)
        if (written > 0) {
            consumer(outScratch, written)
        }
    }

    private fun processIntoScratch(interleavedPcm: ShortArray, sampleCount: Int): Int {
        val frameCount = sampleCount / channelCount
        if (frameCount <= 0) return 0

        if (monoScratch.size < frameCount) {
            monoScratch = FloatArray(frameCount)
        }
        val mono = monoScratch

        if (channelCount == 1) {
            for (i in 0 until frameCount) {
                mono[i] = interleavedPcm[i].toFloat()
            }
        } else if (channelCount == 2) {
            for (frame in 0 until frameCount) {
                val base = frame shl 1
                mono[frame] = (interleavedPcm[base].toFloat() + interleavedPcm[base + 1].toFloat()) * 0.5f
            }
        } else {
            val invChannels = 1.0f / channelCount.toFloat()
            for (frame in 0 until frameCount) {
                var sum = 0f
                val base = frame * channelCount
                for (ch in 0 until channelCount) {
                    sum += interleavedPcm[base + ch].toFloat()
                }
                mono[frame] = sum * invChannels
            }
        }

        if (inputSampleRate == outputSampleRate) {
            ensureOutCapacity(frameCount)
            for (i in 0 until frameCount) {
                outScratch[i] = clampToShort(mono[i])
            }
            prevSample = mono[frameCount - 1]
            hasPrevSample = true
            return frameCount
        }

        // Fast box-average path for exact integer ratios like 48kHz -> 16kHz (3:1) or 32kHz -> 16kHz (2:1)
        if (exactIntegerRatio > 1 && phase == 0.0 && frameCount >= exactIntegerRatio) {
            val outCount = frameCount / exactIntegerRatio
            val consumedFrames = outCount * exactIntegerRatio
            if (consumedFrames == frameCount) {
                ensureOutCapacity(outCount)
                val invRatio = 1.0f / exactIntegerRatio.toFloat()
                for (o in 0 until outCount) {
                    var sum = 0f
                    val base = o * exactIntegerRatio
                    for (k in 0 until exactIntegerRatio) {
                        sum += mono[base + k]
                    }
                    outScratch[o] = clampToShort(sum * invRatio)
                }
                prevSample = mono[frameCount - 1]
                hasPrevSample = true
                return outCount
            }
        }

        val maxOut = ((frameCount / step) + 8).toInt().coerceAtLeast(16)
        ensureOutCapacity(maxOut)
        var outIndex = 0

        while (phase < frameCount) {
            val idx0 = floor(phase).toInt()
            val frac = (phase - idx0).toFloat()

            val s0 = if (idx0 < 0) {
                if (hasPrevSample) prevSample else mono[0]
            } else {
                mono[idx0]
            }
            val idx1 = idx0 + 1
            if (idx1 >= frameCount) {
                break
            }
            val s1 = mono[idx1]
            val interpolated = s0 + (s1 - s0) * frac
            if (outIndex >= outScratch.size) {
                outScratch = outScratch.copyOf(outScratch.size * 2)
            }
            outScratch[outIndex++] = clampToShort(interpolated)
            phase += step
        }

        phase -= frameCount
        prevSample = mono[frameCount - 1]
        hasPrevSample = true
        return outIndex
    }

    private fun ensureOutCapacity(needed: Int) {
        if (outScratch.size < needed) {
            outScratch = ShortArray(needed)
        }
    }

    private fun clampToShort(value: Float): Short {
        val rounded = value.roundToInt()
        return when {
            rounded < Short.MIN_VALUE -> Short.MIN_VALUE
            rounded > Short.MAX_VALUE -> Short.MAX_VALUE
            else -> rounded.toShort()
        }
    }

    companion object {
        const val WHISPER_SAMPLE_RATE = 16_000
    }
}
