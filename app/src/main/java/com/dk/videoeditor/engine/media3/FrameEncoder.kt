package com.dk.videoeditor.engine.media3

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.view.Surface
import com.dk.videoeditor.engine.render.MediaFrameCache
import com.dk.videoeditor.model.VideoClip
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.coroutineContext
import kotlin.math.min

/**
 * Encodes a sequence of Bitmaps into an H.264 MP4 using a MediaCodec input Surface.
 * Timestamps are rewritten to exact frame times (Baseline profile = no B-frames).
 */
class FrameEncoder(private val out: File, width: Int, height: Int, private val fps: Int, bitrate: Int = 8_000_000) {
    val width = align16(width)
    val height = align16(height)
    private val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
    private val surface: Surface
    private val muxer = MediaMuxer(out.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    private var track = -1
    private var muxStarted = false
    private var outFrames = 0L
    private val info = MediaCodec.BufferInfo()
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)

    init {
        val f = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, this.width, this.height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
            setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            setInteger(MediaFormat.KEY_PROFILE, MediaCodecInfo.CodecProfileLevel.AVCProfileBaseline)
        }
        codec.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        surface = codec.createInputSurface()
        codec.start()
    }

    /** Draws [bmp] fit-centre on black. */
    fun addFrame(bmp: Bitmap) {
        val c: Canvas = surface.lockHardwareCanvas()
        try {
            c.drawColor(Color.BLACK)
            val s = min(width.toFloat() / bmp.width, height.toFloat() / bmp.height)
            val w = bmp.width * s; val h = bmp.height * s
            c.drawBitmap(bmp, null, RectF((width - w) / 2, (height - h) / 2, (width + w) / 2, (height + h) / 2), paint)
        } finally {
            surface.unlockCanvasAndPost(c)
        }
        drain(false)
    }

    fun finish() {
        codec.signalEndOfInputStream()
        drain(true)
        runCatching { codec.stop() }
        codec.release()
        surface.release()
        if (muxStarted) muxer.stop()
        muxer.release()
    }

    private fun drain(eos: Boolean) {
        while (true) {
            val idx = codec.dequeueOutputBuffer(info, if (eos) 10_000 else 0)
            when {
                idx == MediaCodec.INFO_TRY_AGAIN_LATER -> if (!eos) return
                idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> { track = muxer.addTrack(codec.outputFormat); muxer.start(); muxStarted = true }
                idx >= 0 -> {
                    val buf = codec.getOutputBuffer(idx)!!
                    if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) info.size = 0
                    if (info.size > 0 && muxStarted) {
                        info.presentationTimeUs = outFrames * 1_000_000L / fps
                        outFrames++
                        buf.position(info.offset); buf.limit(info.offset + info.size)
                        muxer.writeSampleData(track, buf, info)
                    }
                    codec.releaseOutputBuffer(idx, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                }
            }
        }
    }

    companion object {
        fun align16(v: Int) = ((v + 15) / 16) * 16
    }
}

/** Pre-processing that turns photos / freeze frames / reversed clips into normal video sources. */
class ClipProcessor(private val context: Context) {

    private fun outFile(prefix: String) = File(File(context.filesDir, "media").apply { mkdirs() }, "${prefix}_${System.currentTimeMillis()}.mp4")

    /** Photo -> silent 30 fps video of [sourceMs] (photo clips can be extended up to this length). */
    suspend fun bitmapToVideo(bmp: Bitmap, sourceMs: Long = 15_000, prefix: String = "photo", progress: (Float) -> Unit = {}): File = withContext(Dispatchers.Default) {
        val b = MediaFrameCache.scaleDown(bmp, 1280)
        val f = outFile(prefix)
        val fps = 30
        val enc = FrameEncoder(f, b.width, b.height, fps, 6_000_000)
        val n = (sourceMs * fps / 1000).toInt()
        try {
            for (i in 0 until n) {
                coroutineContext.ensureActive()
                enc.addFrame(b)
                if (i % 15 == 0) progress(i.toFloat() / n)
            }
        } finally { enc.finish() }
        f
    }

    fun loadBitmap(uri: String): Bitmap? = context.contentResolver.openInputStream(Uri.parse(uri))?.use {
        android.graphics.BitmapFactory.decodeStream(it)
    }?.let { MediaFrameCache.scaleDown(it, 2048) }

    fun frameAt(uri: String, ms: Long): Bitmap? {
        val r = MediaMetadataRetriever()
        return try {
            if (uri.startsWith("/")) r.setDataSource(uri) else r.setDataSource(context, Uri.parse(uri))
            r.getFrameAtTime(ms * 1000, MediaMetadataRetriever.OPTION_CLOSEST)
        } catch (_: Exception) { null } finally { r.release() }
    }

    /** Renders the trimmed range of [clip] backwards into a new MP4 (30 fps). */
    suspend fun reverse(clip: VideoClip, progress: (Float) -> Unit): File = withContext(Dispatchers.Default) {
        val f = outFile("reverse")
        val r = MediaMetadataRetriever()
        r.setDataSource(context, Uri.parse(clip.uri))
        val fps = 30
        val start = clip.trimStartMs
        val end = clip.trimEndMs
        val n = ((end - start) * fps / 1000).toInt().coerceAtLeast(1)
        val maxDim = 1280
        val sw = (r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 1280)
        val sh = (r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 720)
        val rot = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
        var w = if (rot % 180 != 0) sh else sw
        var h = if (rot % 180 != 0) sw else sh
        val s = min(1f, maxDim.toFloat() / maxOf(w, h))
        w = (w * s).toInt(); h = (h * s).toInt()
        val enc = FrameEncoder(f, w, h, fps, 10_000_000)
        try {
            for (i in 0 until n) {
                coroutineContext.ensureActive()
                val t = end - (i * 1000L / fps)
                val us = t.coerceAtLeast(start) * 1000
                val bmp = if (Build.VERSION.SDK_INT >= 27) r.getScaledFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST, w, h)
                else r.getFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST)
                if (bmp != null) enc.addFrame(bmp)
                progress((i + 1f) / n)
            }
        } finally {
            enc.finish(); r.release()
        }
        f
    }
}
