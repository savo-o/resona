package com.savoo.scclient.ui.screens.settings

import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.Clip

actual object PartyAudio {
    private var clip: Clip? = null

    actual fun play(pcm: ShortArray, sampleRate: Int) {
        stop()
        val bytes = ByteArray(pcm.size * 2)
        pcm.forEachIndexed { i, sample ->
            bytes[i * 2] = sample.toInt().toByte()
            bytes[i * 2 + 1] = (sample.toInt() shr 8).toByte()
        }
        clip = runCatching {
            AudioSystem.getClip().apply {
                open(AudioFormat(sampleRate.toFloat(), 16, 1, true, false), bytes, 0, bytes.size)
                loop(Clip.LOOP_CONTINUOUSLY)
            }
        }.getOrNull()
    }

    actual fun stop() {
        clip?.close()
        clip = null
    }
}
