package com.savoo.scclient.player

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sqrt

internal class BeatTracker(
    private val effects: SoundEffects,
    private val sampleRate: Int,
    private val channels: Int,
) {
    private var lowpass = 0f
    private val lowpassCoef = (1.0 - exp(-2.0 * PI * 150.0 / sampleRate)).toFloat()
    private var sum = 0f
    private var count = 0
    private val chunkFrames = sampleRate / 100
    private var peak = 0f
    private var clockNanos = 0L

    fun track(samples: FloatArray, frames: Int) {
        val now = java.lang.System.nanoTime()
        val chunkNanos = chunkFrames * 1_000_000_000L / sampleRate
        if (clockNanos < now - chunkNanos * 4) clockNanos = now
        for (frame in 0 until frames) {
            val at = frame * channels
            val mono = if (channels >= 2) (samples[at] + samples[at + 1]) / 2f else samples[at]
            lowpass += (mono - lowpass) * lowpassCoef
            sum += lowpass * lowpass
            if (++count >= chunkFrames) {
                val rms = sqrt(sum / count)
                peak = maxOf(rms, peak * 0.997f)
                val level = if (peak < 0.004f) 0f else ((rms / peak - 0.6f) / 0.4f).coerceIn(0f, 1f)
                clockNanos += chunkNanos
                effects.pushBeat(clockNanos, level)
                sum = 0f
                count = 0
            }
        }
    }
}
