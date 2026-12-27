package com.savoo.scclient.player

import com.savoo.scclient.compat.File
import com.savoo.scclient.compat.IOException
import com.savoo.scclient.compat.Platform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.bytedeco.ffmpeg.global.avutil
import org.bytedeco.javacv.FFmpegFrameGrabber
import org.bytedeco.javacv.FFmpegFrameRecorder

/** Copies the stream's packets, without re-encoding, into one local Matroska file. */
internal actual suspend fun downloadHlsAsset(url: String, title: String, onProgress: ((Float) -> Unit)?): File =
    withContext(Dispatchers.IO) {
        val dir = File(Platform.filesDirPath, "offline_hls").apply { mkdirs() }
        val target = File(dir, "${java.util.UUID.randomUUID()}.mka")
        var complete = false
        try {
            FFmpegFrameGrabber(url).use { grabber ->
                grabber.start()
                FFmpegFrameRecorder(target.path, grabber.audioChannels).use { recorder ->
                    recorder.format = "matroska"
                    recorder.start(grabber.formatContext)
                    val total = grabber.lengthInTime / 1_000_000.0
                    onProgress?.invoke(0f)
                    while (true) {
                        ensureActive()
                        val packet = grabber.grabPacket() ?: break
                        val timeBase = grabber.formatContext.streams(packet.stream_index()).time_base()
                        val seconds = packet.pts() * avutil.av_q2d(timeBase)
                        recorder.recordPacket(packet)
                        if (total > 0) onProgress?.invoke((seconds / total).toFloat().coerceIn(0f, 1f))
                    }
                }
            }
            if (target.length() == 0L) throw IOException("HLS download is incomplete")
            complete = true
            onProgress?.invoke(1f)
            target
        } catch (e: org.bytedeco.javacv.FFmpegFrameGrabber.Exception) {
            if (e.message?.contains("429") == true) throw RateLimitedException("Download rate limited: 429")
            throw IOException(e.message ?: "HLS download failed")
        } finally {
            if (!complete) target.delete()
        }
    }
