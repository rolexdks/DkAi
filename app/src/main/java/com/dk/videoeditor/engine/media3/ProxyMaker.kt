package com.dk.videoeditor.engine.media3

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.effect.FrameDropEffect
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import com.dk.videoeditor.model.VideoClip
import com.google.common.collect.ImmutableList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * "Optimize for editing": makes a light editing copy (proxy) of a video - smaller size, max 30 fps,
 * a keyframe every 0.5 s - so playback, scrubbing and grading are smooth on any phone.
 * The proxy has exactly the same duration, so trims / keyframes are identical.
 * Export ALWAYS reads the original file, so the final quality is not reduced.
 */
object ProxyMaker {

    /** Videos that benefit from a proxy (big, high frame rate or long). */
    fun worthOptimizing(c: VideoClip, previewEdge: Int): Boolean =
        !c.isPhoto && c.proxyUri == null && (minOf(c.width, c.height) > previewEdge || c.fps > 31f || c.sourceDurationMs > 10 * 60_000L)

    fun proxyFile(context: Context, c: VideoClip, edge: Int): File {
        val dir = File(context.filesDir, "proxies").apply { mkdirs() }
        return File(dir, "p_${(c.uri + edge).hashCode().toUInt()}_${c.sourceDurationMs}.mp4")
    }

    suspend fun make(context: Context, c: VideoClip, edge: Int, fpsCap: Int, cancelled: () -> Boolean, progress: (Float) -> Unit): File {
        val out = proxyFile(context, c, edge)
        if (out.exists() && out.length() > 1024) return out
        val tmp = File(out.parentFile, out.name + ".part")
        tmp.delete()
        val uri = if (c.uri.startsWith("/")) Uri.fromFile(File(c.uri)) else Uri.parse(c.uri)
        val fx = ArrayList<androidx.media3.common.Effect>()
        // short edge = edge (keeps the aspect, also for portrait videos)
        val portrait = c.height > c.width
        fx += if (portrait) Presentation.createForWidthAndHeight(edge, (edge * c.height.toFloat() / c.width).toInt() / 2 * 2, Presentation.LAYOUT_SCALE_TO_FIT)
        else Presentation.createForHeight(edge)
        if (c.fps > fpsCap + 1) fx += FrameDropEffect.createDefaultFrameDropEffect(fpsCap.toFloat())
        val item = EditedMediaItem.Builder(MediaItem.fromUri(uri))
            .setEffects(Effects(ImmutableList.of<AudioProcessor>(), ImmutableList.copyOf(fx)))
            .build()
        val bitrate = (edge * edge * 16 / 9 * 4).coerceIn(1_000_000, 6_000_000)
        withContext(Dispatchers.Main) {
            suspendCancellableCoroutine { cont ->
                val handler = Handler(Looper.getMainLooper())
                val holder = ProgressHolder()
                val t = Transformer.Builder(context)
                    .setVideoMimeType(MimeTypes.VIDEO_H264)
                    .setEncoderFactory(
                        DefaultEncoderFactory.Builder(context)
                            .setRequestedVideoEncoderSettings(
                                VideoEncoderSettings.Builder().setBitrate(bitrate).setiFrameIntervalSeconds(0.5f).build(),
                            )
                            .setEnableFallback(true)
                            .build(),
                    )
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
                t.start(item, tmp.absolutePath)
                val poll = object : Runnable {
                    override fun run() {
                        if (cancelled()) { t.cancel(); if (cont.isActive) cont.resumeWithException(kotlinx.coroutines.CancellationException("cancelled")); return }
                        if (t.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) progress(holder.progress / 100f)
                        handler.postDelayed(this, 250)
                    }
                }
                handler.post(poll)
                cont.invokeOnCancellation { handler.post { t.cancel() } }
            }
        }
        if (!tmp.renameTo(out)) { tmp.copyTo(out, true); tmp.delete() }
        return out
    }
}
