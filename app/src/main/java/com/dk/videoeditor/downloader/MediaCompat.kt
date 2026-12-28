package com.dk.videoeditor.downloader

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import com.google.common.collect.ImmutableList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Makes every downloaded video a file that the phone's gallery plays (with sound) and that
 * Instagram / WhatsApp / YouTube accept for upload: an MP4 with H.264 (or H.265) video and AAC audio.
 *
 * Sites often give WebM (VP9 + Opus), AV1, MKV or .ts files, or the merge of the separate video and
 * audio streams fails on some phones. Such files did not show in the gallery, had no sound, and
 * Instagram said "something went wrong". They are now converted with Media3 Transformer (hardware
 * encoder), and the result is checked before it is saved.
 */
object MediaCompat {
    data class Probe(val container: String, val videoMime: String?, val audioMime: String?, val durationUs: Long) {
        val hasVideo get() = videoMime != null
        val hasAudio get() = audioMime != null
    }

    private val GOOD_VIDEO = setOf(MimeTypes.VIDEO_H264, MimeTypes.VIDEO_H265)
    private val GOOD_AUDIO = setOf(MimeTypes.AUDIO_AAC)

    /** Real container from the first bytes (the file name can lie: yt-dlp may save .ts as .mp4). */
    fun container(f: File): String {
        val b = ByteArray(12)
        val n = runCatching { f.inputStream().use { it.read(b) } }.getOrDefault(0)
        if (n < 8) return "other"
        return when {
            b[4] == 'f'.code.toByte() && b[5] == 't'.code.toByte() && b[6] == 'y'.code.toByte() && b[7] == 'p'.code.toByte() -> "mp4"
            b[0] == 0x1A.toByte() && b[1] == 0x45.toByte() && b[2] == 0xDF.toByte() && b[3] == 0xA3.toByte() -> "webm"
            b[0] == 0x47.toByte() -> "ts"
            else -> "other"
        }
    }

    fun probe(f: File): Probe {
        var v: String? = null; var a: String? = null; var dur = 0L
        val ex = MediaExtractor()
        try {
            ex.setDataSource(f.absolutePath)
            for (t in 0 until ex.trackCount) {
                val fmt = ex.getTrackFormat(t)
                val mime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("video/") && v == null) v = mime
                if (mime.startsWith("audio/") && a == null) a = mime
                if (fmt.containsKey(MediaFormat.KEY_DURATION)) dur = maxOf(dur, fmt.getLong(MediaFormat.KEY_DURATION))
            }
        } catch (_: Throwable) {
        } finally { runCatching { ex.release() } }
        return Probe(container(f), v, a, dur)
    }

    /** Plays everywhere and uploads to Instagram: MP4 + H.264/H.265 (+ AAC if it has sound). */
    fun shareReady(p: Probe): Boolean =
        p.container == "mp4" && p.videoMime in GOOD_VIDEO && (p.audioMime == null || p.audioMime in GOOD_AUDIO)

    /**
     * Writes [out] as MP4 (H.264/H.265 + AAC) from [video] and an optional separate [audio] stream.
     * Streams that are already H.264/AAC are copied without re-encoding (fast, no quality loss).
     */
    suspend fun toMp4(c: Context, video: File, audio: File?, out: File, cancelled: () -> Boolean, progress: (Float) -> Unit) {
        val pv = probe(video)
        val videoMime = if (pv.videoMime == MimeTypes.VIDEO_H265) MimeTypes.VIDEO_H265 else MimeTypes.VIDEO_H264
        val tmp = File(out.parentFile, out.name + ".conv.mp4")
        tmp.delete()
        val composition = if (audio != null) {
            val v = EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(video))).setRemoveAudio(true).build()
            val a = EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(audio))).setRemoveVideo(true).build()
            Composition.Builder(ImmutableList.of(EditedMediaItemSequence(v), EditedMediaItemSequence(a))).build()
        } else {
            Composition.Builder(ImmutableList.of(EditedMediaItemSequence(EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(video))).build()))).build()
        }
        withContext(Dispatchers.Main) {
            suspendCancellableCoroutine { cont ->
                val handler = Handler(Looper.getMainLooper())
                val holder = ProgressHolder()
                val t = Transformer.Builder(c.applicationContext)
                    .setVideoMimeType(videoMime)
                    .setAudioMimeType(MimeTypes.AUDIO_AAC)
                    .setEncoderFactory(DefaultEncoderFactory.Builder(c.applicationContext).setEnableFallback(true).build())
                    .addListener(object : Transformer.Listener {
                        override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                            handler.removeCallbacksAndMessages(null)
                            if (cont.isActive) cont.resume(Unit)
                        }
                        override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                            handler.removeCallbacksAndMessages(null)
                            if (cont.isActive) cont.resumeWithException(exportException)
                        }
                    })
                    .build()
                t.start(composition, tmp.absolutePath)
                val poll = object : Runnable {
                    override fun run() {
                        if (cancelled()) { t.cancel(); if (cont.isActive) cont.resumeWithException(InterruptedException("cancelled")); return }
                        if (t.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) progress(holder.progress / 100f)
                        handler.postDelayed(this, 300)
                    }
                }
                handler.post(poll)
                cont.invokeOnCancellation { handler.post { t.cancel() } }
            }
        }
        out.delete()
        if (!tmp.renameTo(out)) { tmp.copyTo(out, true); tmp.delete() }
    }
}
