package com.whisperplay.core.audio

import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * Stateful streaming downmixer (N channels -> mono) and linear resampler (any Hz -> 16kHz).
 * Designed to process sequential MediaCodec PCM buffers without boundary artifacts.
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
    private var phase: Double = 0.0
    private var prevSample: Float = 0f
    private var hasPrevSample: Boolean = false

    /**
     * Processes interleaved 16-bit PCM samples and returns 16-bit mono samples at [outputSampleRate].
     */
    fun process(interleavedPcm: ShortArray, sampleCount: Int = interleavedPcm.size): ShortArray {
        val frameCount = sampleCount / channelCount
        if (frameCount <= 0) return ShortArray(0)

        val mono = FloatArray(frameCount)
        if (channelCount == 1) {
            for (i in 0 until frameCount) {
                mono[i] = interleavedPcm[i].toFloat()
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
            val direct = ShortArray(frameCount)
            for (i in 0 until frameCount) {
                direct[i] = mono[i].roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
            }
            prevSample = mono[frameCount - 1]
            hasPrevSample = true
            return direct
        }

        val estimatedOut = ((frameCount / step) + 4).toInt().coerceAtLeast(16)
        val out = ArrayList<Short>(estimatedOut)

        while (phase < frameCount) {
            val idx0 = floor(phase).toInt()
            val frac = (phase - idx0).toFloat()

            val s0 = when {
                idx0 < 0 -> if (hasPrevSample) prevSample else mono[0]
                else -> mono[idx0]
            }
            val idx1 = idx0 + 1
            if (idx1 >= frameCount) {
                break
            }
            val s1 = mono[idx1]
            val interpolated = s0 + (s1 - s0) * frac
            val clamped = interpolated.roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            out.add(clamped.toShort())

            phase += step
        }

        phase -= frameCount
        prevSample = mono[frameCount - 1]
        hasPrevSample = true

        return out.toShortArray()
    }

    companion object {
        const val WHISPER_SAMPLE_RATE = 16_000
    }
}
