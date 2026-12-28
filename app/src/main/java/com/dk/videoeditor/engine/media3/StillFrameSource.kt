package com.dk.videoeditor.engine.media3

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import java.io.File

/** One decoded frame for the paused preview (already flipped to GL y-up orientation). */
class StillFrame(val bitmap: Bitmap, val uri: String, val srcMs: Long, val timelineMs: Long)

/**
 * Exact-frame grabber used while the editor is paused. Keeps a few retrievers open so
 * repeated grabs from the same file are fast, and scales frames to preview size.
 */
class StillFrameSource(private val context: Context, private val maxEdge: Int) {
    private val retrievers = LinkedHashMap<String, MediaMetadataRetriever>(4, 0.75f, true)

    private fun retriever(uri: String): MediaMetadataRetriever? {
        retrievers[uri]?.let { return it }
        val r = MediaMetadataRetriever()
        return try {
            if (uri.startsWith("/")) r.setDataSource(File(uri).absolutePath) else r.setDataSource(context, Uri.parse(uri))
            retrievers[uri] = r
            while (retrievers.size > 3) {
                val k = retrievers.keys.first()
                runCatching { retrievers.remove(k)?.release() }
            }
            r
        } catch (t: Throwable) {
            runCatching { r.release() }; null
        }
    }

    @Synchronized
    fun grab(uri: String, srcMs: Long, timelineMs: Long, srcW: Int, srcH: Int, edge: Int = maxEdge): StillFrame? {
        val maxEdge = edge
        val r = retriever(uri) ?: return null
        val us = srcMs.coerceAtLeast(0) * 1000
        val w0 = if (srcW > 0) srcW else 1280
        val h0 = if (srcH > 0) srcH else 720
        val s = minOf(1f, maxEdge.toFloat() / maxOf(w0, h0))
        val tw = (w0 * s).toInt().coerceAtLeast(2)
        val th = (h0 * s).toInt().coerceAtLeast(2)
        val raw = runCatching {
            if (Build.VERSION.SDK_INT >= 27) r.getScaledFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST, tw, th)
            else r.getFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST)
        }.getOrNull() ?: runCatching { r.getFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) }.getOrNull() ?: return null
        // Flip vertically: GL textures are y-up like the frames Media3 hands to the compositor.
        val sc = minOf(1f, maxEdge.toFloat() / maxOf(raw.width, raw.height))
        val m = Matrix().apply { postScale(sc, -sc) }
        val flipped = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true)
        if (flipped !== raw) raw.recycle()
        return StillFrame(flipped, uri, srcMs, timelineMs)
    }

    @Synchronized
    fun release() {
        retrievers.values.forEach { runCatching { it.release() } }
        retrievers.clear()
    }
}
