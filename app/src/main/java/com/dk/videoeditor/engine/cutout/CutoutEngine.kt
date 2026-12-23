package com.dk.videoeditor.engine.cutout

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import com.dk.videoeditor.engine.render.MediaFrameCache
import com.dk.videoeditor.model.VideoClip
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.Segmentation
import com.google.mlkit.vision.segmentation.selfie.SelfieSegmenterOptions
import com.google.mlkit.vision.segmentation.subject.SubjectSegmentation
import com.google.mlkit.vision.segmentation.subject.SubjectSegmenterOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteOrder
import kotlin.coroutines.coroutineContext

data class CutoutFrames(val dir: String, val fps: Float, val count: Int, val width: Int, val height: Int)

/**
 * On-device background removal.
 * Auto HD: RMBG-1.4 model downloaded once (see [HdSegmenter]), best quality.
 * Auto: ML Kit Subject Segmentation (Google Play services, free, on-device) with a fully bundled
 * Selfie Segmentation fallback when the subject model is not available yet.
 * Custom: a user-painted brush mask.
 */
class CutoutEngine(private val context: Context) {

    private val subject by lazy {
        SubjectSegmentation.getClient(SubjectSegmenterOptions.Builder().enableForegroundBitmap().build())
    }
    private val selfie by lazy {
        Segmentation.getClient(SelfieSegmenterOptions.Builder().setDetectorMode(SelfieSegmenterOptions.SINGLE_IMAGE_MODE).build())
    }
    private var subjectFailed = false

    /** Returns the frame with transparent background. */
    suspend fun autoCut(src: Bitmap, hd: Boolean = HdSegmenter.isReady): Bitmap {
        val bmp = if (src.config == Bitmap.Config.ARGB_8888) src else src.copy(Bitmap.Config.ARGB_8888, false)
        // HD model (downloaded once from the internet): best edges, hair and objects
        if (hd && HdSegmenter.isReady) {
            try {
                return withContext(Dispatchers.Default) { HdSegmenter.cut(context, bmp) }.also { HdSegmenter.lastError = null }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (t: Throwable) {
                HdSegmenter.lastError = if (t is OutOfMemoryError) "HD needs more free memory, basic cut used" else "HD failed (${t.javaClass.simpleName}), basic cut used"
                // out of memory / broken model file -> basic ML Kit cut below
            }
        }
        if (!subjectFailed) {
            try {
                val res = subject.process(InputImage.fromBitmap(bmp, 0)).await()
                res.foregroundBitmap?.let { return it }
            } catch (_: Exception) {
                subjectFailed = true // model still downloading or unsupported -> bundled fallback
            }
        }
        val mask = selfie.process(InputImage.fromBitmap(bmp, 0)).await()
        val buf = mask.buffer.order(ByteOrder.nativeOrder())
        buf.rewind()
        val mw = mask.width
        val mh = mask.height
        val px = IntArray(bmp.width * bmp.height)
        bmp.getPixels(px, 0, bmp.width, 0, 0, bmp.width, bmp.height)
        val fb = buf.asFloatBuffer()
        for (y in 0 until bmp.height) {
            val my = (y * mh / bmp.height).coerceIn(0, mh - 1)
            for (x in 0 until bmp.width) {
                val mx = (x * mw / bmp.width).coerceIn(0, mw - 1)
                val conf = fb.get(my * mw + mx)
                val a = (((conf - 0.35f) / 0.3f).coerceIn(0f, 1f) * 255).toInt()
                val i = y * bmp.width + x
                px[i] = (px[i] and 0x00FFFFFF) or (a shl 24)
            }
        }
        val out = Bitmap.createBitmap(bmp.width, bmp.height, Bitmap.Config.ARGB_8888)
        out.setPixels(px, 0, bmp.width, 0, 0, bmp.width, bmp.height)
        return out
    }

    /** Applies a user brush mask (white = keep). */
    fun customCut(src: Bitmap, mask: Bitmap): Bitmap {
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawBitmap(src, 0f, 0f, null)
        val p = Paint(Paint.FILTER_BITMAP_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) }
        c.drawBitmap(Bitmap.createScaledBitmap(mask, src.width, src.height, true), 0f, 0f, p)
        return out
    }

    fun loadPhoto(uri: String, max: Int = 1280): Bitmap? {
        val r = context.contentResolver.openInputStream(Uri.parse(uri))?.use { android.graphics.BitmapFactory.decodeStream(it) } ?: return null
        return MediaFrameCache.scaleDown(r, max)
    }

    fun savePng(b: Bitmap, name: String): File {
        val dir = File(context.filesDir, "cutouts").apply { mkdirs() }
        val f = File(dir, "$name.png")
        FileOutputStream(f).use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return f
    }

    /** First frame of a clip (used as the canvas for the custom brush). */
    fun clipFrame(clip: VideoClip, relMs: Long, max: Int = 720): Bitmap? {
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(context, Uri.parse(clip.uri))
            frameAt(r, clip.sourceTimeAt(relMs), max)
        } catch (_: Exception) { null } finally { r.release() }
    }

    private fun frameAt(r: MediaMetadataRetriever, ms: Long, max: Int): Bitmap? =
        if (Build.VERSION.SDK_INT >= 27) r.getScaledFrameAtTime(ms * 1000, MediaMetadataRetriever.OPTION_CLOSEST, max, max)
        else r.getFrameAtTime(ms * 1000, MediaMetadataRetriever.OPTION_CLOSEST)?.let { MediaFrameCache.scaleDown(it, max) }

    /** Cuts out every frame of a video clip (timeline-relative, [fps] frames/s) into PNG frames. */
    suspend fun cutVideo(clip: VideoClip, fps: Float, customMask: Bitmap?, hd: Boolean = HdSegmenter.isReady, progress: (Float) -> Unit): CutoutFrames = withContext(Dispatchers.Default) {
        val dir = File(context.filesDir, "cutout_${clip.id}_${System.currentTimeMillis()}").apply { mkdirs() }
        val count = ((clip.durationMs / 1000f) * fps).toInt().coerceAtLeast(1)
        val r = MediaMetadataRetriever()
        r.setDataSource(context, Uri.parse(clip.uri))
        var w = 0; var h = 0
        try {
            for (i in 0 until count) {
                coroutineContext.ensureActive()
                val rel = (i * 1000f / fps).toLong()
                val frame = frameAt(r, clip.sourceTimeAt(rel), 720) ?: continue
                val cut = if (customMask != null) customCut(frame, customMask) else autoCut(frame, hd)
                w = cut.width; h = cut.height
                FileOutputStream(MediaFrameCache.cutoutFramePath(dir.absolutePath, i)).use { cut.compress(Bitmap.CompressFormat.PNG, 90, it) }
                progress((i + 1f) / count)
            }
        } finally { r.release() }
        CutoutFrames(dir.absolutePath, fps, count, w, h)
    }
}
