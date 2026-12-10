package com.savoo.scclient.player

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.bytedeco.ffmpeg.global.avutil
import org.bytedeco.javacv.FFmpegFrameFilter
import org.bytedeco.javacv.FFmpegFrameGrabber
import org.bytedeco.javacv.FrameGrabber
import java.nio.FloatBuffer
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.SourceDataLine
import kotlin.concurrent.thread
import kotlin.math.abs

private const val SAMPLE_RATE = 44100
private const val CHANNELS = 2

/** FFmpeg decodes, the effects run on the raw samples, Java Sound plays them. */
class DesktopAudioPlayer(private val effects: SoundEffects) : AudioPlayer {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val _status = MutableStateFlow(PlaybackStatus())
    override val status: StateFlow<PlaybackStatus> = _status.asStateFlow()

    override var onEnded: (() -> Unit)? = null
    override var onError: ((String) -> Unit)? = null
    override var remoteCommands: RemoteCommandHandler? = null

    @Volatile override var volume: Float = 1f
    @Volatile override var rate: Float = 1f
    @Volatile override var pitch: Float = 1f

    @Volatile private var session: Session? = null

    override fun load(url: String, info: NowPlayingInfo, playWhenReady: Boolean, startPositionMs: Long) {
        session?.cancelled = true
        val next = Session(url, playWhenReady, startPositionMs)
        session = next
        _status.value = PlaybackStatus(isBuffering = true, positionMs = startPositionMs)
        thread(name = "resona-audio", isDaemon = true) { next.run() }
    }

    override fun updateInfo(info: NowPlayingInfo) = Unit

    override fun play() {
        val current = session ?: return
        current.wantsPlay = true
        _status.value = _status.value.copy(isPlaying = true)
    }

    override fun pause() {
        val current = session ?: return
        current.wantsPlay = false
        _status.value = _status.value.copy(isPlaying = false)
    }

    override fun seekTo(positionMs: Long) {
        val current = session ?: return
        current.seekToMs = positionMs
        _status.value = _status.value.copy(positionMs = positionMs)
    }

    override fun stop() {
        session?.cancelled = true
        session = null
        _status.value = PlaybackStatus()
    }

    private inner class Session(
        private val url: String,
        @Volatile var wantsPlay: Boolean,
        startPositionMs: Long,
    ) {
        @Volatile var cancelled = false
        @Volatile var seekToMs: Long = if (startPositionMs > 0) startPositionMs else -1L

        private var positionMs = startPositionMs
        private var durationMs = 0L
        private var tempo: FFmpegFrameFilter? = null
        private var tempoValue = 1f

        fun run() {
            var grabber: FFmpegFrameGrabber? = null
            var line: SourceDataLine? = null
            try {
                grabber = FFmpegFrameGrabber(url).apply {
                    sampleMode = FrameGrabber.SampleMode.FLOAT
                    sampleFormat = avutil.AV_SAMPLE_FMT_FLT
                    sampleRate = SAMPLE_RATE
                    audioChannels = CHANNELS
                    if (url.startsWith("http")) {
                        setOption("reconnect", "1")
                        setOption("reconnect_streamed", "1")
                        setOption("rw_timeout", "20000000")
                    }
                    start()
                }
                durationMs = grabber.lengthInTime / 1000
                val format = AudioFormat(SAMPLE_RATE.toFloat(), 16, CHANNELS, true, false)
                line = AudioSystem.getSourceDataLine(format).apply {
                    open(format, SAMPLE_RATE * CHANNELS * 2 / 5)
                }
                val processor = SoundEffectsProcessor(effects, SAMPLE_RATE, CHANNELS)
                val beats = BeatTracker(effects, SAMPLE_RATE, CHANNELS)
                publish(ready = true)
                var lastPublish = 0L

                while (!cancelled) {
                    val seek = seekToMs
                    if (seek >= 0) {
                        seekToMs = -1L
                        grabber.timestamp = seek * 1000
                        line.flush()
                        positionMs = seek
                        publish(ready = true)
                    }
                    if (!wantsPlay) {
                        if (line.isRunning) line.stop()
                        java.lang.Thread.sleep(20)
                        continue
                    }
                    if (!line.isRunning) line.start()

                    val frame = grabber.grabSamples()
                    if (frame == null) {
                        line.drain()
                        if (!cancelled) finish()
                        return
                    }
                    val buffer = frame.samples?.firstOrNull() as? FloatBuffer ?: continue
                    val source = FloatArray(buffer.remaining()).also { buffer.duplicate().get(it) }
                    // Pitch is applied by resampling (this is what makes "slowed" sound lower),
                    // any speed change beyond that is time-stretched.
                    var samples = resample(source, pitch)
                    samples = stretch(samples, rate / pitch)
                    if (samples.isEmpty()) continue
                    val frames = samples.size / CHANNELS
                    effects.outputRate = 1f
                    beats.track(samples, frames)
                    processor.process(samples, frames)
                    write(line, samples)
                    positionMs = frame.timestamp / 1000

                    val now = java.lang.System.currentTimeMillis()
                    if (now - lastPublish >= 200) {
                        lastPublish = now
                        publish(ready = true)
                    }
                }
            } catch (e: Throwable) {
                if (!cancelled) fail(e.message ?: "playback failed")
            } finally {
                runCatching { tempo?.close() }
                runCatching { line?.close() }
                runCatching { grabber?.close() }
            }
        }

        private fun resample(input: FloatArray, step: Float): FloatArray {
            if (abs(step - 1f) < 0.001f) return input
            val inFrames = input.size / CHANNELS
            val outFrames = (inFrames / step).toInt()
            return FloatArray(outFrames * CHANNELS) { i ->
                val at = (i / CHANNELS) * step.toDouble()
                val first = at.toInt().coerceAtMost(inFrames - 1)
                val second = (first + 1).coerceAtMost(inFrames - 1)
                val mix = (at - first).toFloat()
                val a = input[first * CHANNELS + i % CHANNELS]
                val b = input[second * CHANNELS + i % CHANNELS]
                a + (b - a) * mix
            }
        }

        private fun stretch(input: FloatArray, factor: Float): FloatArray {
            val value = factor.coerceIn(0.5f, 2f)
            if (abs(value - 1f) < 0.001f) {
                tempo?.close()
                tempo = null
                tempoValue = 1f
                return input
            }
            if (tempo == null || abs(value - tempoValue) > 0.001f) {
                tempo?.close()
                tempoValue = value
                tempo = FFmpegFrameFilter("atempo=$value", CHANNELS).apply {
                    sampleFormat = avutil.AV_SAMPLE_FMT_FLT
                    sampleRate = SAMPLE_RATE
                    start()
                }
            }
            val filter = tempo!!
            filter.pushSamples(0, CHANNELS, SAMPLE_RATE, avutil.AV_SAMPLE_FMT_FLT, FloatBuffer.wrap(input))
            val chunks = ArrayList<FloatArray>()
            while (true) {
                val out = filter.pullSamples()?.samples?.firstOrNull() as? FloatBuffer ?: break
                chunks += FloatArray(out.remaining()).also { out.duplicate().get(it) }
            }
            val result = FloatArray(chunks.sumOf { it.size })
            var offset = 0
            for (chunk in chunks) {
                chunk.copyInto(result, offset)
                offset += chunk.size
            }
            return result
        }

        private fun write(line: SourceDataLine, samples: FloatArray) {
            val gain = volume
            val bytes = ByteArray(samples.size * 2)
            for (i in samples.indices) {
                val value = ((samples[i] * gain).coerceIn(-1f, 1f) * 32767f).toInt()
                bytes[i * 2] = value.toByte()
                bytes[i * 2 + 1] = (value shr 8).toByte()
            }
            var written = 0
            while (written < bytes.size && !cancelled && seekToMs < 0) {
                if (!wantsPlay) {
                    line.stop()
                    java.lang.Thread.sleep(20)
                    continue
                }
                if (!line.isRunning) line.start()
                val chunk = minOf(bytes.size - written, 4096)
                written += line.write(bytes, written, chunk)
            }
        }

        private fun publish(ready: Boolean) = onMain {
            _status.value = PlaybackStatus(
                isPlaying = wantsPlay,
                isBuffering = false,
                isReady = ready,
                positionMs = positionMs,
                durationMs = durationMs,
            )
        }

        private fun finish() = onMain {
            wantsPlay = false
            _status.value = _status.value.copy(isPlaying = false, positionMs = durationMs)
            onEnded?.invoke()
        }

        private fun fail(message: String) = onMain {
            _status.value = _status.value.copy(isPlaying = false, isBuffering = false, isReady = false)
            onError?.invoke(message)
        }

        private fun onMain(block: () -> Unit) {
            scope.launch { if (session === this@Session) block() }
        }
    }
}
