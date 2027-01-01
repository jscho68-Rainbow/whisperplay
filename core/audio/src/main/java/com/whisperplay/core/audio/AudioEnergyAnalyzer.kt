package com.whisperplay.core.audio

import kotlin.math.sqrt

/**
 * Lightweight, conservative energy-based silence detector to skip pure-silence audio chunks
 * before running Whisper inference, speeding up movies/dramas with quiet stretches.
 */
object AudioEnergyAnalyzer {
    // Very conservative threshold (~-50 dBFS) so quiet voices/whispers are never skipped
    private const val SILENCE_RMS_THRESHOLD = 0.0025f
    private const val SILENCE_PEAK_THRESHOLD = 0.012f

    fun isMostlySilent(samples: FloatArray): Boolean {
        if (samples.isEmpty()) return true

        val stride = if (samples.size < 16_000) 1 else 4
        var sumSquares = 0.0
        var maxAbs = 0f
        var count = 0
        var i = 0
        while (i < samples.size) {
            val v = samples[i]
            val absV = if (v < 0f) -v else v
            if (absV > maxAbs) maxAbs = absV
            sumSquares += (v * v).toDouble()
            count++
            i += stride
        }
        if (count == 0) return true
        val rms = sqrt(sumSquares / count.toDouble()).toFloat()
        return rms < SILENCE_RMS_THRESHOLD && maxAbs < SILENCE_PEAK_THRESHOLD
    }
}
