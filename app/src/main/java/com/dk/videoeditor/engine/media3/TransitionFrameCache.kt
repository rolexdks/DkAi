package com.dk.videoeditor.engine.media3

import android.content.Context
import android.graphics.Bitmap
import com.dk.videoeditor.engine.opengl.FrameRef

/**
 * Decoded neighbour frames for cut transitions (GL y-up bitmaps).
 * Preview: frames are prefetched in the background and only [peek]ed on the GL thread.
 * Export: [load] blocks (decode on the export GL thread is fine).
 */
class TransitionFrameCache(context: Context, maxEdge: Int) {
    private val source = StillFrameSource(context, maxEdge)
    private val map = LinkedHashMap<String, Bitmap>(16, 0.75f, true)

    @Synchronized fun peek(ref: FrameRef): Bitmap? = map[ref.key]

    fun load(ref: FrameRef): Bitmap? {
        peek(ref)?.let { return it }
        val f = runCatching { source.grab(ref.uri, ref.srcMs, 0, ref.width, ref.height) }.getOrNull() ?: return null
        synchronized(this) {
            map[ref.key] = f.bitmap
            // old bitmaps are left to the GC (a GL thread may still be uploading one)
            while (map.size > 24) map.remove(map.keys.first())
        }
        return f.bitmap
    }

    fun prefetch(refs: List<FrameRef>) { refs.distinctBy { it.key }.forEach { load(it) } }

    fun release() {
        source.release()
        synchronized(this) { map.clear() }
    }
}
