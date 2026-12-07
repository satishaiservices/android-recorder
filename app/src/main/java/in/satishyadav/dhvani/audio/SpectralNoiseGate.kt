package `in`.satishyadav.dhvani.audio

import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Lightweight real-time RMS spectral noise-gate fallback with a first-order DC/rumble
 * high-pass filter, activated automatically when hardware NoiseSuppressor is unavailable.
 */
class SpectralNoiseGate(
    private val sampleRate: Int
) {
    private var prevInput = 0f
    private var prevOutput = 0f
    private var noiseFloorRms = 180f
    private var smoothedGain = 1f

    // ~80 Hz gentle rumble high-pass coefficient
    private val hpAlpha: Float = run {
        val rc = 1f / (2f * Math.PI.toFloat() * 80f)
        val dt = 1f / sampleRate.coerceAtLeast(8000)
        rc / (rc + dt)
    }

    fun processInPlace(pcm: ShortArray, sampleCount: Int) {
        if (sampleCount <= 0) return

        // 1. High-pass filter + frame RMS estimation
        var sumSq = 0.0
        for (i in 0 until sampleCount) {
            val x = pcm[i].toFloat()
            val y = hpAlpha * (prevOutput + x - prevInput)
            prevInput = x
            prevOutput = y
            pcm[i] = min(Short.MAX_VALUE.toInt(), max(Short.MIN_VALUE.toInt(), y.toInt())).toShort()
            sumSq += y.toDouble() * y.toDouble()
        }
        val frameRms = sqrt(sumSq / sampleCount).toFloat()

        // 2. Adaptive noise-floor tracking
        noiseFloorRms = if (frameRms < noiseFloorRms) {
            noiseFloorRms * 0.90f + frameRms * 0.10f
        } else if (frameRms < noiseFloorRms * 2.2f) {
            noiseFloorRms * 0.992f + frameRms * 0.008f
        } else {
            noiseFloorRms
        }
        val clampedFloor = noiseFloorRms.coerceIn(60f, 1800f)

        // 3. Soft-knee RMS noise gate target gain
        val openThreshold = clampedFloor * 2.1f
        val closeThreshold = clampedFloor * 1.15f
        val targetGain = when {
            frameRms >= openThreshold -> 1.0f
            frameRms <= closeThreshold -> 0.12f
            else -> {
                val ratio = (frameRms - closeThreshold) / (openThreshold - closeThreshold)
                0.12f + ratio * 0.88f
            }
        }

        // Fast attack when voice opens, smooth release when falling into silence
        val coeff = if (targetGain > smoothedGain) 0.45f else 0.12f
        val startGain = smoothedGain
        smoothedGain += (targetGain - smoothedGain) * coeff

        // 4. Apply smoothly interpolated gain across the buffer
        val invCount = 1f / sampleCount
        for (i in 0 until sampleCount) {
            val g = startGain + (smoothedGain - startGain) * (i * invCount)
            val scaled = (pcm[i] * g).toInt()
            pcm[i] = min(Short.MAX_VALUE.toInt(), max(Short.MIN_VALUE.toInt(), scaled)).toShort()
        }
    }
}
