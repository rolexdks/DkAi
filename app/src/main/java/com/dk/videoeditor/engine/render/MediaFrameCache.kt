package com.dk.videoeditor.engine.render

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.util.LruCache
import com.dk.videoeditor.model.ChromaKey
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * Bitmap source for overlays: photos, video frames (PIP) and cut-out PNG frames.
 * - sync mode (export): blocks until the exact bitmap is ready.
 * - async mode (preview): returns the best cached bitmap and loads in background.
 */
class MediaFrameCache(private val context: Context, maxBytes: Int = (Runtime.getRuntime().maxMemory() / 6).toInt().coerceIn(64 shl 20, 192 shl 20)) {

    private val cache = object : LruCache<String, Bitmap>(maxBytes) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    private val lastForGroup = ConcurrentHashMap<String, String>()
    private val pending = ConcurrentHashMap.newKeySet<String>()
    private val executor = Executors.newFixedThreadPool(2)
    /** Read-ahead for cut-out frames (separate threads, so the frame on screen is never queued behind them). */
    private val ahead = Executors.newFixedThreadPool(2)
    private val retrievers = HashMap<String, MediaMetadataRetriever>()
    var onAsyncLoaded: (() -> Unit)? = null

    fun photo(uri: String, maxSize: Int, chroma: ChromaKey, sync: Boolean): Bitmap? {
        val key = "p|$uri|$maxSize|${chroma.hashCode()}"
        return get(key, uri, sync) { decodeUri(uri, maxSize)?.let { applyChroma(it, chroma) } }
    }

    fun videoFrame(uri: String, timeMs: Long, maxSize: Int, chroma: ChromaKey, sync: Boolean): Bitmap? {
        val q = if (sync) timeMs else (timeMs / 100) * 100
        val key = "v|$uri|$q|$maxSize|${chroma.hashCode()}"
        return get(key, "v|$uri", sync) { extractFrame(uri, q, maxSize)?.let { applyChroma(it, chroma) } }
    }

    fun pngFrame(path: String, chroma: ChromaKey, sync: Boolean, group: String): Bitmap? {
        val key = "f|$path|${chroma.hashCode()}"
        return get(key, group, sync) {
            BitmapFactory.decodeFile(path)?.let { applyChroma(it, chroma) }
        }
    }

    /** Loads cut-out frames that will be needed soon (playback), so the cut-out person never freezes. */
    fun prefetchPng(path: String, chroma: ChromaKey) {
        val key = "f|$path|${chroma.hashCode()}"
        if (cache.get(key) != null || !pending.add(key)) return
        ahead.execute {
            try {
                if (File(path).exists()) BitmapFactory.decodeFile(path)?.let { cache.put(key, applyChroma(it, chroma)) }
            } catch (_: Throwable) {
            } finally { pending.remove(key) }
        }
    }

    private fun get(key: String, group: String, sync: Boolean, load: () -> Bitmap?): Bitmap? {
        cache.get(key)?.let { lastForGroup[group] = key; return it }
        if (sync) {
            val b = try { load() } catch (_: Throwable) { null }
            if (b != null) { cache.put(key, b); lastForGroup[group] = key }
            return b
        }
        if (pending.add(key)) {
            executor.execute {
                try {
                    val b = load()
                    if (b != null) { cache.put(key, b); lastForGroup[group] = key }
                } catch (_: Throwable) {
                } finally {
                    pending.remove(key)
                    onAsyncLoaded?.invoke()
                }
            }
        }
        return lastForGroup[group]?.let { cache.get(it) }
    }

    private fun decodeUri(uri: String, maxSize: Int): Bitmap? {
        val u = Uri.parse(uri)
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(u)?.use { BitmapFactory.decodeStream(it, null, opts) }
        var sample = 1
        while (opts.outWidth / (sample * 2) >= maxSize || opts.outHeight / (sample * 2) >= maxSize) sample *= 2
        val o2 = BitmapFactory.Options().apply { inSampleSize = sample }
        return context.contentResolver.openInputStream(u)?.use { BitmapFactory.decodeStream(it, null, o2) }
    }

    @Synchronized
    private fun retriever(uri: String): MediaMetadataRetriever = retrievers.getOrPut(uri) {
        MediaMetadataRetriever().apply {
            if (uri.startsWith("/")) setDataSource(uri) else setDataSource(context, Uri.parse(uri))
        }
    }

    private fun extractFrame(uri: String, timeMs: Long, maxSize: Int): Bitmap? {
        val r = retriever(uri)
        synchronized(r) {
            val us = timeMs * 1000
            return if (Build.VERSION.SDK_INT >= 27) {
                r.getScaledFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST, maxSize, maxSize)
            } else {
                r.getFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST)?.let { scaleDown(it, maxSize) }
            }
        }
    }

    fun release() {
        executor.shutdownNow()
        synchronized(this) { retrievers.values.forEach { runCatching { it.release() } }; retrievers.clear() }
        cache.evictAll()
    }

    companion object {
        fun scaleDown(b: Bitmap, maxSize: Int): Bitmap {
            val s = maxSize.toFloat() / maxOf(b.width, b.height)
            if (s >= 1f) return b
            return Bitmap.createScaledBitmap(b, (b.width * s).toInt().coerceAtLeast(1), (b.height * s).toInt().coerceAtLeast(1), true)
        }

        /** CPU chroma key for overlay layers (green screen on PIP). */
        fun applyChroma(src: Bitmap, key: ChromaKey): Bitmap {
            if (!key.enabled) return src
            val w = src.width
            val h = src.height
            val px = IntArray(w * h)
            val b = if (src.config == Bitmap.Config.ARGB_8888 && src.isMutable) src else src.copy(Bitmap.Config.ARGB_8888, true)
            b.getPixels(px, 0, w, 0, 0, w, h)
            val kr = Color.red(key.color) / 255f; val kg = Color.green(key.color) / 255f; val kb = Color.blue(key.color) / 255f
            val kcb = -0.169f * kr - 0.331f * kg + 0.5f * kb
            val kcr = 0.5f * kr - 0.419f * kg - 0.081f * kb
            val lo = key.strength * 0.5f
            val hi = lo + key.smoothness * 0.5f + 0.001f
            for (i in px.indices) {
                val c = px[i]
                val r = Color.red(c) / 255f; val g = Color.green(c) / 255f; val bl = Color.blue(c) / 255f
                val cb = -0.169f * r - 0.331f * g + 0.5f * bl
                val cr = 0.5f * r - 0.419f * g - 0.081f * bl
                val d = Math.hypot((cb - kcb).toDouble(), (cr - kcr).toDouble()).toFloat()
                val t = ((d - lo) / (hi - lo)).coerceIn(0f, 1f)
                val a = (t * t * (3 - 2 * t) * Color.alpha(c)).toInt()
                // spill suppression
                val gg = if (a < 255) minOf(g, maxOf(r, bl)) else g
                px[i] = Color.argb(a, Color.red(c), (gg * 255).toInt(), Color.blue(c))
            }
            b.setPixels(px, 0, w, 0, 0, w, h)
            return b
        }

        fun cutoutFramePath(dir: String, index: Int) = File(dir, "frame_%05d.png".format(index)).absolutePath
    }
}
