package com.dk.videoeditor.engine.effects

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.util.LruCache
import com.dk.videoeditor.engine.render.MediaFrameCache
import com.dk.videoeditor.model.AdjustmentLayer
import com.dk.videoeditor.model.Project
import com.dk.videoeditor.engine.ml.SelfieSeg
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.subject.SubjectSegmentation
import com.google.mlkit.vision.segmentation.subject.SubjectSegmenterOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.coroutines.coroutineContext

/** Person masks for body effects, loaded on the GL thread (small grayscale PNGs, LRU cached). */
object BodyMasks {
    private val cache = object : LruCache<String, Bitmap>(16 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    fun get(dir: String, index: Int): Bitmap? {
        val key = "$dir/$index"
        cache.get(key)?.let { if (!it.isRecycled) return it }
        val f = File(dir, "$index.png")
        if (!f.exists()) return null
        val b = runCatching { BitmapFactory.decodeFile(f.absolutePath, BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 }) }.getOrNull() ?: return null
        cache.put(key, b)
        return b
    }
}

data class TrackResult(val dir: String, val fps: Float, val count: Int, val startMs: Long)

/**
 * Body tracking: finds the person in every frame of the effect's time range and saves the masks,
 * so body effects (outline, glow, clone, background...) follow the person.
 * Main: MediaPipe selfie model on the ONNX engine (downloaded once, ~7 MB, see [SelfieSeg]).
 * Fallback without internet: ML Kit subject segmentation from Google Play services.
 */
class BodyTracker(private val context: Context) {
    private val subject by lazy {
        SubjectSegmentation.getClient(SubjectSegmenterOptions.Builder().enableForegroundConfidenceMask().build())
    }
    private var useSelfie = false

    suspend fun track(project: Project, layer: AdjustmentLayer, progress: (Float) -> Unit): TrackResult = withContext(Dispatchers.Default) {
        val fps = when {
            layer.durationMs > 60_000 -> 5f
            layer.durationMs > 20_000 -> 8f
            else -> 12f
        }
        val start = layer.startMs
        val count = ((layer.durationMs / 1000f) * fps).toInt() + 2
        val dir = File(context.filesDir, "bodymasks/${layer.id}_${System.currentTimeMillis()}").apply { mkdirs() }
        // first time: engine + model download (shown as the first 10 % of the progress)
        useSelfie = SelfieSeg.ensure(context) { progress(it * 0.1f) }
        val retrievers = HashMap<String, MediaMetadataRetriever>()
        val photoMasks = HashMap<String, Bitmap?>()
        try {
            for (i in 0 until count) {
                coroutineContext.ensureActive()
                val t = start + (i * 1000f / fps).toLong()
                val (idx, rel) = project.clipAt(t.coerceAtMost((project.videoDurationMs - 1).coerceAtLeast(0))) ?: (-1 to 0L)
                val clip = project.clips.getOrNull(idx)
                val mask: Bitmap? = when {
                    clip == null -> null
                    clip.isPhoto -> photoMasks.getOrPut(clip.id) {
                        runCatching {
                            val src = context.contentResolver.openInputStream(Uri.parse(clip.uri))?.use { BitmapFactory.decodeStream(it) }
                            src?.let { segment(MediaFrameCache.scaleDown(it, 320)) }
                        }.getOrNull()
                    }
                    else -> runCatching {
                        val r = retrievers.getOrPut(clip.uri) { MediaMetadataRetriever().apply { setDataSource(context, Uri.parse(clip.uri)) } }
                        val ms = clip.sourceTimeAt(rel)
                        val f = if (Build.VERSION.SDK_INT >= 27) r.getScaledFrameAtTime(ms * 1000, MediaMetadataRetriever.OPTION_CLOSEST, 256, 256)
                        else r.getFrameAtTime(ms * 1000, MediaMetadataRetriever.OPTION_CLOSEST)?.let { MediaFrameCache.scaleDown(it, 256) }
                        f?.let { segment(it) }
                    }.getOrNull()
                }
                val out = mask ?: Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLACK) }
                FileOutputStream(File(dir, "$i.png")).use { out.compress(Bitmap.CompressFormat.PNG, 100, it) }
                progress(0.1f + 0.9f * (i + 1f) / count)
            }
        } catch (t: Throwable) {
            dir.deleteRecursively(); throw t
        } finally {
            retrievers.values.forEach { runCatching { it.release() } }
        }
        TrackResult(dir.absolutePath, fps, count, start)
    }

    private suspend fun segment(frame: Bitmap): Bitmap {
        val bmp = if (frame.config == Bitmap.Config.ARGB_8888) frame else frame.copy(Bitmap.Config.ARGB_8888, false)
        if (useSelfie) return SelfieSeg.maskBitmap(bmp)
        // fallback (no internet for the model): Google Play services subject segmentation
        val small = MediaFrameCache.scaleDown(bmp, 256)
        val res = subject.process(InputImage.fromBitmap(small, 0)).await()
        val fb = res.foregroundConfidenceMask ?: error("व्यक्ति नहीं मिला")
        fb.rewind()
        val w = small.width; val h = small.height
        val px = IntArray(w * h)
        for (i in 0 until minOf(w * h, fb.remaining())) {
            val v = (fb.get(i).coerceIn(0f, 1f) * 255).toInt()
            px[i] = (0xFF shl 24) or (v shl 16) or (v shl 8) or v
        }
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
    }

    companion object {
        /** Deletes a mask folder unless another layer still uses it. */
        fun deleteIfUnused(project: Project, dir: String?) {
            if (dir == null || project.adjustments.any { it.maskDir == dir }) return
            runCatching { File(dir).deleteRecursively() }
        }
    }
}
