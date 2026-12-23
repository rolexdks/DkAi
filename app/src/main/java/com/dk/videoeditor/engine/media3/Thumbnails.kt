package com.dk.videoeditor.engine.media3

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Filmstrip thumbnails (small, cached, decoded off the main thread). */
class Thumbnails(private val context: Context, maxBytes: Int = 16 * 1024 * 1024) {
    private val cache = object : LruCache<String, Bitmap>(maxBytes) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    private val retrievers = HashMap<String, MediaMetadataRetriever>()
    private val mutex = Mutex()

    fun cached(uri: String, ms: Long, h: Int): Bitmap? = cache.get(key(uri, ms, h))

    /** Times that have a thumbnail, per file + height (for the nearest-frame placeholder). */
    private val index = HashMap<String, java.util.TreeSet<Long>>()

    /**
     * Nearest already-decoded thumbnail (any time) - so every part of a long clip shows a picture
     * immediately while its exact frame is still loading.
     */
    fun nearest(uri: String, ms: Long, h: Int): Bitmap? {
        val set = synchronized(index) { index["$uri|$h"]?.let { java.util.TreeSet(it) } } ?: return null
        val a = set.floor(ms); val b = set.ceiling(ms)
        val order = listOfNotNull(a, b).sortedBy { kotlin.math.abs(it - ms) }
        for (t in order) cache.get(key(uri, t, h))?.let { return it }
        // evicted: drop stale entries lazily
        synchronized(index) { order.forEach { index["$uri|$h"]?.remove(it) } }
        return null
    }

    /**
     * Fills the whole filmstrip of a clip in the background: [count] evenly spaced frames from the
     * start to the end, so the full video is visible on the timeline right after import.
     */
    suspend fun prefetch(uri: String, fromMs: Long, toMs: Long, h: Int, count: Int = 40) {
        if (toMs <= fromMs) return
        val n = count.coerceAtLeast(2)
        // coarse pass first (every 4th), then fill in, so the strip is complete early
        val order = (0 until n).sortedBy { if (it % 4 == 0) 0 else 1 }
        for (i in order) {
            val ms = fromMs + (toMs - fromMs) * i / (n - 1)
            get(uri, ms, h)
        }
    }

    private fun key(uri: String, ms: Long, h: Int) = "$uri|${ms / 250}|$h"

    suspend fun get(uri: String, ms: Long, h: Int): Bitmap? {
        cache.get(key(uri, ms, h))?.let { return it }
        // while the preview plays, the hardware decoder belongs to the player (phones have only a few)
        while (playbackActive) kotlinx.coroutines.delay(150)
        return withContext(Dispatchers.IO) {
            mutex.withLock {
                cache.get(key(uri, ms, h))?.let { return@withLock it }
                val r = retrievers.getOrPut(uri) {
                    MediaMetadataRetriever().apply { if (uri.startsWith("/")) setDataSource(uri) else setDataSource(context, Uri.parse(uri)) }
                }
                val b = try {
                    if (Build.VERSION.SDK_INT >= 27) r.getScaledFrameAtTime(ms * 1000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, h * 2, h)
                    else r.getFrameAtTime(ms * 1000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)?.let {
                        Bitmap.createScaledBitmap(it, (it.width * h / it.height.toFloat()).toInt().coerceAtLeast(1), h, true)
                    }
                } catch (_: Exception) { null }
                if (b != null) {
                    cache.put(key(uri, ms, h), b)
                    synchronized(index) { index.getOrPut("$uri|$h") { java.util.TreeSet() }.add(ms) }
                }
                b
            }
        }
    }

    companion object { @Volatile var playbackActive = false }

    fun release() { retrievers.values.forEach { runCatching { it.release() } }; retrievers.clear(); cache.evictAll() }
}
