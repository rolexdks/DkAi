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
    private val seqDecoder = SequentialFrameDecoder(context)
    /** Files the one-pass decoder could not read (they use the per-frame grabber). */
    private val seqFailed = HashSet<String>()
    private val map = LinkedHashMap<String, Bitmap>(64, 0.75f, true)
    private var bytes = 0L

    @Synchronized fun peek(ref: FrameRef): Bitmap? = map[ref.key]
    @Synchronized fun size(): Int = map.size
    @Synchronized fun has(ref: FrameRef): Boolean = map.containsKey(ref.key)

    fun load(ref: FrameRef): Bitmap? {
        peek(ref)?.let { return it }
        val f = runCatching { source.grab(ref.uri, ref.srcMs, 0, ref.width, ref.height, if (ref.seq) seqEdge else maxEdge) }.getOrNull() ?: return null
        put(ref, f.bitmap)
        return f.bitmap
    }

    @Synchronized private fun put(ref: FrameRef, bmp: Bitmap) {
        map.put(ref.key, bmp)?.let { if (it !== bmp) bytes -= it.allocationByteCount }
        bytes += bmp.allocationByteCount
        // old bitmaps are left to the GC (a GL thread may still be uploading one)
        while (bytes > budgetBytes && map.size > 1) {
            val k = map.keys.first()
            map.remove(k)?.let { bytes -= it.allocationByteCount }
        }
    }

    /**
     * Decodes all [refs] of one file in a single sequential pass (fast: one seek, no per-frame
     * keyframe decode). Falls back to the per-frame grabber when the file can't be read this way.
     * @return true when every ref is in the cache afterwards.
     */
    fun loadRun(refs: List<FrameRef>, cancelled: () -> Boolean = { false }): Boolean {
        val todo = refs.filter { !has(it) }.distinctBy { it.key }.sortedBy { it.srcMs }
        if (todo.isEmpty()) return true
        val uri = todo[0].uri
        val failed = synchronized(this) { uri in seqFailed }
        if (!failed && todo.all { it.uri == uri }) {
            val got = runCatching {
                seqDecoder.decode(uri, LongArray(todo.size) { todo[it].srcMs }, seqEdge, cancelled) { i, bmp -> put(todo[i], bmp) }
            }.getOrDefault(0)
            if (got > 0) return got == todo.size
            if (!cancelled()) synchronized(this) { seqFailed += uri }
        }
        for (r in todo) { if (cancelled()) return false; load(r) }
        return todo.all { has(it) }
    }

    /**
     * The leading part of [refs] that fits in ~75% of the budget. Asking for more than fits would
     * evict frames while they are still wanted and decode them again forever (memory churn).
     */
    @Synchronized fun affordable(refs: List<FrameRef>): List<FrameRef> {
        val avg = if (map.isEmpty()) (seqEdge.toLong() * seqEdge * 9 / 16 * 4).coerceAtLeast(256L shl 10) else bytes / map.size
        val max = ((budgetBytes * 3 / 4) / avg.coerceAtLeast(1)).toInt().coerceAtLeast(4)
        return if (refs.size <= max) refs else refs.subList(0, max)
    }

    fun prefetch(refs: List<FrameRef>) { refs.distinctBy { it.key }.forEach { load(it) } }

    /** Drops half of the cached frames (after an out-of-memory). */
    @Synchronized fun trim() {
        repeat(map.size / 2) { val k = map.keys.first(); map.remove(k)?.let { bytes -= it.allocationByteCount } }
    }

    fun release() {
        source.release()
        seqDecoder.release()
        synchronized(this) { map.clear(); bytes = 0 }
    }
}
