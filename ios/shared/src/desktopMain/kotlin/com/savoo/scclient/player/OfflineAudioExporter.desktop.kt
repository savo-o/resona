package com.savoo.scclient.player

import com.savoo.scclient.compat.File
import com.savoo.scclient.compat.IOException
import com.savoo.scclient.data.model.OfflineTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.bytedeco.ffmpeg.global.avcodec
import org.bytedeco.javacv.FFmpegFrameGrabber
import org.bytedeco.javacv.FFmpegFrameRecorder

/** Writes an AAC .m4a with title, artist and genre tags. Cover art is not embedded yet. */
internal actual suspend fun exportOfflineAudio(
    track: OfflineTrack,
    source: File,
    destination: File,
    onProgress: (Float) -> Unit,
) = withContext(Dispatchers.IO) {
    FFmpegFrameGrabber(source.path).use { grabber ->
        grabber.start()
        FFmpegFrameRecorder(destination.path, grabber.audioChannels).use { recorder ->
            recorder.format = "ipod"
            recorder.audioCodec = avcodec.AV_CODEC_ID_AAC
            recorder.sampleRate = grabber.sampleRate
            recorder.audioBitrate = 192_000
            recorder.setMetadata("title", track.title)
            recorder.setMetadata("artist", track.username)
            track.genre?.let { recorder.setMetadata("genre", it) }
            track.permalinkUrl?.let { recorder.setMetadata("comment", it) }
            recorder.start()
            val total = grabber.lengthInTime
            while (true) {
                ensureActive()
                val frame = grabber.grabSamples() ?: break
                recorder.recordSamples(frame.sampleRate, frame.audioChannels, *frame.samples)
                if (total > 0) onProgress((frame.timestamp.toFloat() / total).coerceIn(0f, 1f))
            }
        }
    }
    if (destination.length() == 0L) throw IOException("Exported audio is empty")
    onProgress(1f)
}
