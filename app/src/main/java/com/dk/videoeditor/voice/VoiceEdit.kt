package com.dk.videoeditor.voice

import java.util.UUID

/**
 * Editing of the voice track ("काट-छाँट"). Every operation is pure: it takes the clip list and returns a
 * new one. Source WAV files are never touched (the original recording can always be brought back with undo).
 * Positions are timeline frames (48 kHz) of the whole clip list.
 */
object VoiceEdit {
    fun newId(): String = UUID.randomUUID().toString().take(10)

    /** Start frame of every clip on the timeline (size = clips + 1, last = total). */
    fun starts(clips: List<VoiceClip>): LongArray = LongArray(clips.size + 1).also { a -> for (i in clips.indices) a[i + 1] = a[i] + clips[i].lengthFrames }

    /** Index of the clip that plays at [frame] (the last clip for the very end), -1 = empty. */
    fun clipAt(clips: List<VoiceClip>, frame: Long): Int {
        if (clips.isEmpty()) return -1
        val s = starts(clips)
        for (i in clips.indices) if (frame < s[i + 1]) return i
        return clips.lastIndex
    }

    /** "बाँटें": splits the clip under [at] into two (nothing happens on a clip edge). */
    fun split(clips: List<VoiceClip>, at: Long): List<VoiceClip> {
        val s = starts(clips)
        val out = ArrayList<VoiceClip>(clips.size + 1)
        for ((i, c) in clips.withIndex()) {
            val rel = at - s[i]
            if (rel in (MIN_PART until c.lengthFrames - MIN_PART + 1) && rel > 0 && rel < c.lengthFrames) {
                out += c.copy(endFrame = c.startFrame + rel, fadeOutMs = 0)
                out += c.copy(id = newId(), startFrame = c.startFrame + rel, fadeInMs = 0)
            } else out += c
        }
        return out
    }

    /** The audio of [a, b) as new clips (for copy / cut). Fades are not copied. */
    fun range(clips: List<VoiceClip>, a: Long, b: Long): List<VoiceClip> {
        val lo = minOf(a, b); val hi = maxOf(a, b)
        val s = starts(clips)
        val out = ArrayList<VoiceClip>()
        for ((i, c) in clips.withIndex()) {
            val cs = s[i]; val ce = s[i + 1]
            val x0 = maxOf(lo, cs); val x1 = minOf(hi, ce)
            if (x1 - x0 <= 0) continue
            out += VoiceClip(newId(), c.sourceId, c.startFrame + (x0 - cs), c.startFrame + (x1 - cs))
        }
        return out
    }

    /** "हटाएँ" / "काटें": removes [a, b) from the track; the rest closes up. */
    fun delete(clips: List<VoiceClip>, a: Long, b: Long): List<VoiceClip> {
        val lo = minOf(a, b); val hi = maxOf(a, b)
        if (hi <= lo) return clips
        val s = starts(clips)
        val out = ArrayList<VoiceClip>()
        for ((i, c) in clips.withIndex()) {
            val cs = s[i]; val ce = s[i + 1]
            if (hi <= cs || lo >= ce) { out += c; continue }
            if (lo > cs) out += c.copy(endFrame = c.startFrame + (lo - cs), fadeOutMs = 0)
            if (hi < ce) out += c.copy(id = if (lo > cs) newId() else c.id, startFrame = c.startFrame + (hi - cs), fadeInMs = 0)
        }
        return out.filter { it.lengthFrames > 0 }
    }

    /** "चिपकाएँ": inserts [items] at [at] (splitting the clip there). */
    fun insert(clips: List<VoiceClip>, at: Long, items: List<VoiceClip>): List<VoiceClip> {
        if (items.isEmpty()) return clips
        val fresh = items.map { it.copy(id = newId()) }
        val sp = splitExact(clips, at)
        val s = starts(sp)
        var idx = sp.size
        for (i in sp.indices) if (s[i] >= at) { idx = i; break }
        return sp.subList(0, idx) + fresh + sp.subList(idx, sp.size)
    }

    /** Like [split] but always cuts exactly at [at] (used by paste / move-range). */
    private fun splitExact(clips: List<VoiceClip>, at: Long): List<VoiceClip> {
        val s = starts(clips)
        val out = ArrayList<VoiceClip>(clips.size + 1)
        for ((i, c) in clips.withIndex()) {
            val rel = at - s[i]
            if (rel > 0 && rel < c.lengthFrames) {
                out += c.copy(endFrame = c.startFrame + rel, fadeOutMs = 0)
                out += c.copy(id = newId(), startFrame = c.startFrame + rel, fadeInMs = 0)
            } else out += c
        }
        return out
    }

    /** "खिसकाएँ": moves clip [index] one place earlier (-1) or later (+1). */
    fun move(clips: List<VoiceClip>, index: Int, delta: Int): List<VoiceClip> {
        val j = index + delta
        if (index !in clips.indices || j !in clips.indices) return clips
        val m = clips.toMutableList()
        val c = m.removeAt(index)
        m.add(j, c)
        return m
    }

    /**
     * "जोड़ें": clip [index] and the next one become one part. When they are neighbours in the same file
     * this is exact; otherwise the caller renders both into a new file (see [needsRenderToJoin]).
     */
    fun joinNeighbours(clips: List<VoiceClip>, index: Int): List<VoiceClip>? {
        if (index !in 0 until clips.lastIndex) return null
        val a = clips[index]; val b = clips[index + 1]
        if (a.sourceId != b.sourceId || a.endFrame != b.startFrame) return null
        val j = a.copy(endFrame = b.endFrame, fadeOutMs = b.fadeOutMs)
        return clips.subList(0, index) + j + clips.subList(index + 2, clips.size)
    }

    fun needsRenderToJoin(clips: List<VoiceClip>, index: Int) = index in 0 until clips.lastIndex && joinNeighbours(clips, index) == null

    /** Replaces clips [index] and [index]+1 with one clip of a newly rendered source. */
    fun replacePair(clips: List<VoiceClip>, index: Int, joined: VoiceClip): List<VoiceClip> =
        clips.subList(0, index) + joined + clips.subList(index + 2, clips.size)

    /** "धीरे शुरू / धीरे खत्म" of one clip, limited so the two fades never overlap. */
    fun setFades(clips: List<VoiceClip>, index: Int, inMs: Int, outMs: Int): List<VoiceClip> {
        if (index !in clips.indices) return clips
        val c = clips[index]
        val lenMs = VoiceFormat.framesToMs(c.lengthFrames).toInt()
        val fi = inMs.coerceIn(0, MAX_FADE_MS).coerceAtMost(lenMs)
        val fo = outMs.coerceIn(0, MAX_FADE_MS).coerceAtMost((lenMs - fi).coerceAtLeast(0))
        return clips.toMutableList().also { it[index] = c.copy(fadeInMs = fi, fadeOutMs = fo) }
    }

    /** Removes many timeline ranges at once (from the end, so earlier positions stay valid). */
    fun deleteAll(clips: List<VoiceClip>, ranges: List<LongArray>): List<VoiceClip> {
        var c = clips
        for (r in ranges.sortedByDescending { it[0] }) c = delete(c, r[0], r[1])
        return c
    }

    /** A part shorter than this (2 ms) is never created by a split. */
    const val MIN_PART = VoiceFormat.SR / 500L
    const val MAX_FADE_MS = 10_000
}

/** Undo / redo of the voice track (snapshots of the small project data, not of the audio). */
class VoiceHistory(private val limit: Int = 100) {
    private val undo = ArrayDeque<VoiceProject>()
    private val redo = ArrayDeque<VoiceProject>()
    val canUndo get() = undo.isNotEmpty()
    val canRedo get() = redo.isNotEmpty()

    fun push(before: VoiceProject) {
        undo.addLast(before)
        while (undo.size > limit) undo.removeFirst()
        redo.clear()
    }

    fun undo(current: VoiceProject): VoiceProject? {
        val p = undo.removeLastOrNull() ?: return null
        redo.addLast(current)
        return p
    }

    fun redo(current: VoiceProject): VoiceProject? {
        val p = redo.removeLastOrNull() ?: return null
        undo.addLast(current)
        return p
    }

    fun clear() { undo.clear(); redo.clear() }
}
