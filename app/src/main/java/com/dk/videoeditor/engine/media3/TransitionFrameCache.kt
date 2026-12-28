package com.dk.videoeditor.engine.media3

import android.content.Context
import android.graphics.Bitmap
import com.dk.videoeditor.engine.opengl.FrameRef

/**
 * Decoded frames of the other clip for cut transitions (GL y-up bitmaps).
 * - End frames (first frame of B / last frame of A) at [maxEdge]: always there, the safe fallback.
 * - Moving frames (B's head before its in-point, A's tail after its out-point, every 40 ms) at
 *   [seqEdge]: they make both clips move through the transition instead of one side freezing.
 * Preview: frames are prefetched in the background and only [peek]ed on the GL thread (never waits).
 * Export: [load] blocks (decode on the export GL thread is fine).
 * Memory is limited by bytes, not by count (4K exports used to keep hundreds of MB).
 */
class TransitionFrameCache(context: Context, private val maxEdge: Int, private val seqEdge: Int = maxEdge, private val budgetBytes: Long = 96L shl 20) {
    private val source = StillFrameSource(context, maxEdge)
    private val map = LinkedHashMap<String, Bitmap>(64, 0.75f, true)
    private var bytes = 0L

    @Synchronized fun peek(ref: FrameRef): Bitmap? = map[ref.key]
    @Synchronized fun has(ref: FrameRef): Boolean = map.containsKey(ref.key)

    fun load(ref: FrameRef): Bitmap? {
        peek(ref)?.let { return it }
        val f = runCatching { source.grab(ref.uri, ref.srcMs, 0, ref.width, ref.height, if (ref.seq) seqEdge else maxEdge) }.getOrNull() ?: return null
        synchronized(this) {
            map.put(ref.key, f.bitmap)?.let { bytes -= it.allocationByteCount }
            bytes += f.bitmap.allocationByteCount
            // old bitmaps are left to the GC (a GL thread may still be uploading one)
            while (bytes > budgetBytes && map.size > 1) {
                val k = map.keys.first()
                map.remove(k)?.let { bytes -= it.allocationByteCount }
            }
        }
        return f.bitmap
    }

    fun prefetch(refs: List<FrameRef>) { refs.distinctBy { it.key }.forEach { load(it) } }

    fun release() {
        source.release()
        synchronized(this) { map.clear(); bytes = 0 }
    }
}
