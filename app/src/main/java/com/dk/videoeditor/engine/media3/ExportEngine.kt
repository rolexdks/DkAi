package com.dk.videoeditor.engine.media3

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.FrameDropEffect
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.SpeedChangeEffect
import androidx.media3.effect.TextureOverlay
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import com.dk.videoeditor.engine.audio.TimelineMixer
import com.dk.videoeditor.engine.opengl.DkCompositorEffect
import com.dk.videoeditor.engine.opengl.FrameParams
import com.dk.videoeditor.engine.opengl.FrameParamsProvider
import com.dk.videoeditor.engine.render.MediaFrameCache
import com.dk.videoeditor.engine.render.OverlayRenderer
import com.dk.videoeditor.model.Project
import com.google.common.collect.ImmutableList
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Export pipeline:
 *  1. Audio: whole timeline mixed by the DK audio engine (volume, fades, ducking keyframes,
 *     voice enhance, audio FX, speed, reverse) -> WAV.                                   (0-20 %)
 *  2. Video: Media3 Transformer renders the main track with the DK OpenGL compositor
 *     (transform/crop/grade/filters/effects/mask/chroma/adjustment layers) and an OverlayEffect
 *     that draws overlays, cut-outs, stickers, doodles, texts and captions.                (20-90 %)
 *  3. Mux: WAV -> AAC + H.264 video -> MP4, saved to Movies/DK Video Editor.             (90-100 %)
 */
class ExportEngine(private val context: Context) {

    class ExportCancelled : Exception("Export cancelled")

    @Volatile private var cancelled = false
    private var transformer: Transformer? = null

    fun cancel() {
        cancelled = true
        Handler(Looper.getMainLooper()).post { transformer?.cancel() }
    }

    /** Real size / frame rate of the last saved file, read back from the file itself. */
    var lastResult: String? = null; private set
    /** Set when the phone's encoder refused the exact size and a smaller one was written. */
    var lastDownscaled = false; private set

    suspend fun export(project: Project, progress: (Float, String) -> Unit): Uri {
        cancelled = false
        lastDownscaled = false
        require(project.clips.isNotEmpty()) { "Add a video or photo first" }
        run {
            // Never pretend: if this phone's encoder cannot write the chosen size, say so up-front.
            val (w, h) = project.settings.outputSize()
            val fps = if (project.settings.fps > 0) project.settings.fps.toDouble() else (project.clips.maxOfOrNull { it.fps }?.toDouble()?.takeIf { it > 1 } ?: 30.0)
            if (!ExportQuality.canEncode(w, h, fps)) {
                val best = ExportQuality.maxExact(project.settings, fps)
                throw IllegalStateException("this phone's video encoder cannot make ${w}×${h}. " + (best?.let { "Highest real quality on this phone: ${it.label}." } ?: ""))
            }
        }
        val work = File(context.cacheDir, "export").apply { mkdirs() }
        val wav = File(work, "mix.wav")
        val videoOnly = File(work, "video.mp4")
        val final = File(work, "DK_${System.currentTimeMillis()}.mp4")
        listOf(wav, videoOnly, final).forEach { it.delete() }

        progress(0f, "Mixing audio…")
        val videoDur = project.videoDurationMs
        val mixProject = project.copy() // audio rendered for whole timeline, trimmed to video length in mux
        val hasAudio = withContext(Dispatchers.IO) {
            TimelineMixer.segments(mixProject).isNotEmpty() &&
                TimelineMixer.renderMixWav(context, mixProject, wav, { progress(it * 0.2f, "Mixing audio…") }, { cancelled })
        }
        if (cancelled) throw ExportCancelled()

        progress(0.2f, "Rendering video…")
        renderVideo(project, videoOnly) { progress(0.2f + it * 0.7f, "Rendering video…") }
        if (cancelled) throw ExportCancelled()

        progress(0.9f, "Saving…")
        withContext(Dispatchers.IO) { mux(videoOnly, if (hasAudio) wav else null, final, videoDur) }
        lastResult = runCatching { readRealSize(final) }.getOrNull()
        run {
            val (w, h) = project.settings.outputSize()
            if (lastResult != null && lastResult != "${w}×${h}" && lastResult != "${h}×${w}") lastDownscaled = true
        }
        val uri = withContext(Dispatchers.IO) { saveToGallery(final) }
        listOf(wav, videoOnly, final).forEach { it.delete() }
        progress(1f, "Saved")
        return uri
    }

    // ------------------------------------------------------------------ video (Transformer)

    private suspend fun renderVideo(project: Project, out: File, progress: (Float) -> Unit) {
        val (w, h) = project.settings.outputSize()
        val renderer = OverlayRenderer(context, MediaFrameCache(context))
        // full-quality frames of the original files; the moving frames are decoded when the encoder reaches them
        val trFrames = TransitionFrameCache(context, maxOf(w, h), budgetBytes = 160L shl 20)
        withContext(Dispatchers.IO) { trFrames.prefetch(FrameParams.transitionFrames(project, export = true, moving = false).take(8)) }
        val items = project.clips.mapIndexed { i, clip ->
            val clipStart = project.clipStartMs(i)
            val media = MediaItem.Builder()
                .setUri(Uri.parse(clip.exportUri).let { if (clip.exportUri.startsWith("/")) Uri.fromFile(File(clip.exportUri)) else it })
                .setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs(clip.playClipStartMs())
                        .setEndPositionMs(clip.playClipEndMs())
                        .build(),
                ).build()
            val fx = ArrayList<Effect>()
            if (kotlin.math.abs(clip.speed - 1f) > 0.001f) fx += SpeedChangeEffect(clip.speed)
            fx += DkCompositorEffect(w, h, FrameParamsProvider { relUs -> FrameParams.buildAt(project, i, relUs / 1000, export = true) }) { trFrames.load(it) }
            if (hasOverlaysDuring(project, clipStart, clipStart + clip.durationMs)) {
                fx += OverlayEffect(ImmutableList.of<TextureOverlay>(TimelineOverlay(renderer, project, clipStart, w, h)))
            }
            if (project.settings.fps > 0) fx += FrameDropEffect.createDefaultFrameDropEffect(project.settings.fps.toFloat())
            EditedMediaItem.Builder(media)
                .setRemoveAudio(true)
                .setEffects(Effects(ImmutableList.of<AudioProcessor>(), ImmutableList.copyOf(fx)))
                .build()
        }
        val fpsOut = if (project.settings.fps > 0) project.settings.fps.toDouble() else (project.clips.maxOfOrNull { it.fps }?.toDouble()?.takeIf { it > 1 } ?: 30.0)
        val bitrate = ExportQuality.bitrateFor(project.settings.resolution, w, h, fpsOut)
        val pick = ExportQuality.pickEncoder(w, h, fpsOut)
        val composition = Composition.Builder(ImmutableList.of(EditedMediaItemSequence(items))).build()
        try {
            // Exact size + exact bitrate. No silent downscale.
            if (pick != null) {
                runTransformer(composition, out, pick.first, pick.second, bitrate, fallback = false, progress)
            } else {
                // Size not in the encoder's table (e.g. 4K on MediaTek tablets) but the encoder really
                // opened at it on this phone: drive that encoder directly, like VN / CapCut do.
                val forced = ExportQuality.probedEncoders(w, h, fpsOut)
                var last: Exception? = null
                var done = false
                for ((mime, name) in forced) {
                    try {
                        runTransformer(composition, out, mime, null, bitrate, fallback = false, progress, forcedCodec = name, fps = fpsOut)
                        done = true; break
                    } catch (e: ExportCancelled) { throw e } catch (e: Exception) {
                        if (cancelled) throw ExportCancelled()
                        out.delete(); last = e
                    }
                }
                if (!done) throw last ?: IllegalStateException("no encoder for ${w}x$h")
            }
        } catch (e: ExportCancelled) {
            throw e
        } catch (e: Exception) {
            if (cancelled) throw ExportCancelled()
            // The phone's encoder refused the exact settings: last resort keeps the export working
            // and the result dialog tells the user the real size that was written.
            out.delete()
            lastDownscaled = true
            runTransformer(composition, out, MimeTypes.VIDEO_H264, null, bitrate, fallback = true, progress)
        }
        renderer.frames.release()
        runCatching { trFrames.release() }
    }

    private suspend fun runTransformer(
        composition: Composition, out: File, mime: String, encoder: android.media.MediaCodecInfo?,
        bitrate: Int, fallback: Boolean, progress: (Float) -> Unit,
        forcedCodec: String? = null, fps: Double = 30.0,
    ) {
        withContext(Dispatchers.Main) {
            suspendCancellableCoroutine { cont: CancellableContinuation<Unit> ->
                val handler = Handler(Looper.getMainLooper())
                val holder = ProgressHolder()
                val t = Transformer.Builder(context)
                    .setVideoMimeType(mime)
                    // heavy effects on a slow phone can take a while per frame: don't abort the export
                    // after a few seconds without output (Media3's default watchdog), only if really stuck
                    .setMaxDelayBetweenMuxerSamplesMs(180_000)
                    .setEncoderFactory(
                        forcedCodec?.let { name ->
                            ForcedSizeEncoderFactory(context, name, mime, bitrate, Math.round(fps).toInt().coerceIn(1, 120), DefaultEncoderFactory.Builder(context).build())
                        } ?: DefaultEncoderFactory.Builder(context)
                            .setRequestedVideoEncoderSettings(
                                VideoEncoderSettings.Builder()
                                    .setBitrate(bitrate)
                                    .setBitrateMode(android.media.MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR)
                                    .build(),
                            )
                            .apply {
                                if (encoder != null) setVideoEncoderSelector { m ->
                                    if (m == mime) ImmutableList.of(encoder) else androidx.media3.transformer.EncoderSelector.DEFAULT.selectEncoderInfos(m)
                                }
                            }
                            .setEnableFallback(fallback)
                            .build(),
                    )
                    .addListener(object : Transformer.Listener {
                        override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                            handler.removeCallbacksAndMessages(null)
                            if (cont.isActive) cont.resume(Unit)
                        }

                        override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                            handler.removeCallbacksAndMessages(null)
                            if (cont.isActive) cont.resumeWithException(if (cancelled) ExportCancelled() else exportException)
                        }
                    })
                    .build()
                transformer = t
                t.start(composition, out.absolutePath)
                val poll = object : Runnable {
                    override fun run() {
                        if (cancelled) {
                            t.cancel()
                            if (cont.isActive) cont.resumeWithException(ExportCancelled())
                            return
                        }
                        if (t.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) progress(holder.progress / 100f)
                        handler.postDelayed(this, 200)
                    }
                }
                handler.post(poll)
                cont.invokeOnCancellation { handler.post { t.cancel() } }
            }
        }
    }

    private fun readRealSize(f: File): String {
        val r = android.media.MediaMetadataRetriever()
        try {
            r.setDataSource(f.absolutePath)
            var w = r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            var h = r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            val rot = r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            if (rot == 90 || rot == 270) { val t = w; w = h; h = t }
            return "${w}×${h}"
        } finally { r.release() }
    }

    private fun hasOverlaysDuring(p: Project, s: Long, e: Long): Boolean =
        p.overlays.any { it.startMs < e && it.endMs > s } || p.texts.any { it.startMs < e && it.endMs > s } ||
            p.captions.segments.any { it.startMs < e && it.endMs > s }

    /** Media3 BitmapOverlay drawing the DK overlay layers for each output frame (double-buffered). */
    private class TimelineOverlay(
        private val renderer: OverlayRenderer,
        private val project: Project,
        private val clipStartMs: Long,
        private val w: Int,
        private val h: Int,
    ) : BitmapOverlay() {
        private val bufs = arrayOf(Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888), Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888))
        private val blank = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        private var cur = 0
        private var firstPts = Long.MIN_VALUE
        private var lastKey: Any? = null
        private var last: Bitmap = blank

        override fun getBitmap(presentationTimeUs: Long): Bitmap {
            if (firstPts == Long.MIN_VALUE) firstPts = presentationTimeUs
            val t = clipStartMs + (presentationTimeUs - firstPts) / 1000
            if (!renderer.hasContentAt(project, t)) { lastKey = null; last = blank; return blank }
            val animated = renderer.isAnimatedAt(project, t)
            // static content: re-use the last bitmap while the set of visible items is unchanged
            val key: Any = if (animated) t else visibleKey(t)
            if (key == lastKey) return last
            cur = 1 - cur
            val b = bufs[cur]
            b.eraseColor(Color.TRANSPARENT)
            renderer.draw(Canvas(b), project, t, w, h, sync = true)
            lastKey = key
            last = b
            return b
        }

        private fun visibleKey(t: Long): List<String> =
            project.overlays.filter { t >= it.startMs && t < it.endMs }.map { it.id } +
                project.texts.filter { t >= it.startMs && t < it.endMs }.map { it.id } +
                project.captions.segments.filter { t >= it.startMs && t < it.endMs }.map { it.id }
    }

    // ------------------------------------------------------------------ audio encode + mux

    private fun mux(video: File, wav: File?, out: File, durationMs: Long) {
        val muxer = MediaMuxer(out.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        val vex = MediaExtractor().apply { setDataSource(video.absolutePath) }
        var vTrackIn = -1
        for (i in 0 until vex.trackCount) if (vex.getTrackFormat(i).getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true) vTrackIn = i
        require(vTrackIn >= 0) { "Rendered video has no video track" }
        vex.selectTrack(vTrackIn)
        val vFormat = vex.getTrackFormat(vTrackIn)
        if (vFormat.containsKey(MediaFormat.KEY_ROTATION)) runCatching { muxer.setOrientationHint(vFormat.getInteger(MediaFormat.KEY_ROTATION)) }
        val vTrack = muxer.addTrack(vFormat)

        // AAC encoder
        var aTrack = -1
        var enc: MediaCodec? = null
        if (wav != null && wav.length() > 44) {
            val af = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, 44100, 2).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, 192_000)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
            }
            enc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC).apply { configure(af, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE); start() }
            // obtain output format before starting the muxer
        }

        val pendingAudio = ArrayList<Pair<ByteBuffer, MediaCodec.BufferInfo>>()
        if (enc != null) {
            val totalBytes = minOf(wav!!.length() - 44, durationMs * 44100 / 1000 * 4)
            FileInputStream(wav).use { fis ->
                fis.skip(44)
                val info = MediaCodec.BufferInfo()
                var read = 0L
                var inDone = false
                var outDone = false
                val chunk = ByteArray(8192)
                while (!outDone) {
                    if (!inDone) {
                        val ii = enc.dequeueInputBuffer(10_000)
                        if (ii >= 0) {
                            val ib = enc.getInputBuffer(ii)!!
                            ib.clear()
                            val want = minOf(minOf(chunk.size.toLong(), ib.capacity().toLong()), totalBytes - read).toInt()
                            val n = if (want > 0) fis.read(chunk, 0, want) else -1
                            val pts = read / 4 * 1_000_000L / 44100
                            if (n <= 0) {
                                enc.queueInputBuffer(ii, 0, 0, pts, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inDone = true
                            } else {
                                ib.put(chunk, 0, n); enc.queueInputBuffer(ii, 0, n, pts, 0); read += n
                            }
                        }
                    }
                    val oi = enc.dequeueOutputBuffer(info, 10_000)
                    if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        aTrack = muxer.addTrack(enc.outputFormat)
                    } else if (oi >= 0) {
                        val ob = enc.getOutputBuffer(oi)!!
                        if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                            val copy = ByteBuffer.allocateDirect(info.size).order(ByteOrder.nativeOrder())
                            ob.position(info.offset); ob.limit(info.offset + info.size)
                            copy.put(ob); copy.flip()
                            val ci = MediaCodec.BufferInfo().apply { set(0, info.size, info.presentationTimeUs, info.flags) }
                            pendingAudio += copy to ci
                        }
                        enc.releaseOutputBuffer(oi, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outDone = true
                    }
                }
            }
            enc.stop(); enc.release()
        }

        muxer.start()
        // video samples
        val buf = ByteBuffer.allocateDirect(4 * 1024 * 1024)
        val vi = MediaCodec.BufferInfo()
        while (true) {
            buf.clear()
            val n = vex.readSampleData(buf, 0)
            if (n < 0) break
            vi.set(0, n, vex.sampleTime, if (vex.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
            muxer.writeSampleData(vTrack, buf, vi)
            vex.advance()
        }
        vex.release()
        if (aTrack >= 0) for ((b, i) in pendingAudio) muxer.writeSampleData(aTrack, b, i)
        muxer.stop()
        muxer.release()
    }

    private fun saveToGallery(file: File): Uri {
        val name = "DK_${System.currentTimeMillis()}.mp4"
        val resolver = context.contentResolver
        return if (Build.VERSION.SDK_INT >= 29) {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, name)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/DK Video Editor")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values)!!
            resolver.openOutputStream(uri)!!.use { os -> file.inputStream().use { it.copyTo(os) } }
            values.clear(); values.put(MediaStore.Video.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            uri
        } else {
            @Suppress("DEPRECATION")
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "DK Video Editor").apply { mkdirs() }
            val dst = File(dir, name)
            file.copyTo(dst, overwrite = true)
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, name)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                @Suppress("DEPRECATION") put(MediaStore.Video.Media.DATA, dst.absolutePath)
            }
            resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: Uri.fromFile(dst)
        }
    }
}
