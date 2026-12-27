package com.savoo.scclient.player

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** Reverb and bass boost on interleaved float PCM, one or two channels. */
internal class SoundEffectsProcessor(
    private val effects: SoundEffects,
    private val sampleRate: Int,
    private val channels: Int,
) {
    private val reverbs = Array(channels.coerceIn(1, 2)) { Freeverb(sampleRate, stereoSpread = if (it == 1) 23 else 0) }
    private val shelves = Array(channels.coerceIn(1, 2)) { LowShelf() }
    private var appliedBass = -1f

    fun process(samples: FloatArray, frames: Int) {
        if (channels !in 1..2) return
        val stereo = channels == 2

        val reverb = effects.reverb
        val bass = effects.bass
        if ((reverb <= 0f && bass <= 0f) || channels > 2) return

        if (bass != appliedBass) {
            shelves.forEach { it.configure(sampleRate, BASS_FREQUENCY_HZ, bass * MAX_BASS_DB) }
            appliedBass = bass
        }
        val headroom = if (bass > 0f) 10f.pow(-(bass * MAX_BASS_DB) / 40f) else 1f
        val roomSize = 0.72f + 0.26f * reverb
        val wet = reverb * 0.9f
        val dry = 1f - reverb * 0.35f
        reverbs.forEach { it.setRoom(roomSize, damping = 0.45f) }

        for (frame in 0 until frames) {
            val li = frame * channels
            val ri = li + 1
            val inLeft = samples[li]
            val inRight = if (stereo) samples[ri] else inLeft

            var l = if (bass > 0f) shelves[0].process(inLeft) * headroom else inLeft
            var r = if (stereo) {
                if (bass > 0f) shelves[1].process(inRight) * headroom else inRight
            } else {
                l
            }

            if (reverb > 0f) {
                val mono = (l + r) * FREEVERB_GAIN
                val wetL = reverbs[0].process(mono)
                if (stereo) {
                    val wetR = reverbs[1].process(mono)
                    l = l * dry + (wetL * 0.8f + wetR * 0.2f) * wet
                    r = r * dry + (wetR * 0.8f + wetL * 0.2f) * wet
                } else {
                    l = l * dry + wetL * wet
                }
            }

            samples[li] = l.coerceIn(-1f, 1f)
            if (stereo) samples[ri] = r.coerceIn(-1f, 1f)
        }
    }

    private companion object {
        const val BASS_FREQUENCY_HZ = 100.0
        const val MAX_BASS_DB = 9.0f
        const val FREEVERB_GAIN = 0.015f
    }
}

private class Freeverb(sampleRate: Int, stereoSpread: Int) {
    private val scale = sampleRate / 44100.0
    private val combs = intArrayOf(1116, 1188, 1277, 1356, 1422, 1491, 1557, 1617)
        .map { Comb(((it + stereoSpread) * scale).roundToInt().coerceAtLeast(1)) }
    private val allpasses = intArrayOf(556, 441, 341, 225)
        .map { Allpass(((it + stereoSpread) * scale).roundToInt().coerceAtLeast(1)) }

    fun setRoom(roomSize: Float, damping: Float) {
        combs.forEach {
            it.feedback = roomSize
            it.damp = damping
        }
    }

    fun process(input: Float): Float {
        var out = 0f
        for (comb in combs) out += comb.process(input)
        for (allpass in allpasses) out = allpass.process(out)
        return out * 3f
    }

    private class Comb(size: Int) {
        private val buffer = FloatArray(size)
        private var index = 0
        private var store = 0f
        var feedback = 0.8f
        var damp = 0.5f

        fun process(input: Float): Float {
            val output = buffer[index]
            store = output * (1f - damp) + store * damp
            buffer[index] = input + store * feedback
            if (++index >= buffer.size) index = 0
            return output
        }
    }

    private class Allpass(size: Int) {
        private val buffer = FloatArray(size)
        private var index = 0

        fun process(input: Float): Float {
            val buffered = buffer[index]
            buffer[index] = input + buffered * 0.5f
            if (++index >= buffer.size) index = 0
            return buffered - input
        }
    }
}

private class LowShelf {
    private var b0 = 1.0
    private var b1 = 0.0
    private var b2 = 0.0
    private var a1 = 0.0
    private var a2 = 0.0
    private var x1 = 0.0
    private var x2 = 0.0
    private var y1 = 0.0
    private var y2 = 0.0

    fun configure(sampleRate: Int, frequency: Double, gainDb: Float) {
        val a = 10.0.pow(gainDb / 40.0)
        val w0 = 2 * PI * frequency / sampleRate
        val cosW = cos(w0)
        val alpha = sin(w0) / 2 * sqrt(2.0)
        val sqrtA2Alpha = 2 * sqrt(a) * alpha
        val a0 = (a + 1) + (a - 1) * cosW + sqrtA2Alpha
        b0 = a * ((a + 1) - (a - 1) * cosW + sqrtA2Alpha) / a0
        b1 = 2 * a * ((a - 1) - (a + 1) * cosW) / a0
        b2 = a * ((a + 1) - (a - 1) * cosW - sqrtA2Alpha) / a0
        a1 = -2 * ((a - 1) + (a + 1) * cosW) / a0
        a2 = ((a + 1) + (a - 1) * cosW - sqrtA2Alpha) / a0
    }

    fun process(input: Float): Float {
        val x = input.toDouble()
        val y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
        x2 = x1
        x1 = x
        y2 = y1
        y1 = y
        return y.toFloat()
    }
}
