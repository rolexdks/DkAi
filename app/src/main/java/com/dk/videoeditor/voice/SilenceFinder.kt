package com.dk.videoeditor.voice

import java.io.File
import kotlin.math.log10
import kotlin.math.sqrt

/**
 * "लंबी चुप्पी अपने आप हटाना". Streams the whole track once in 10 ms windows (constant memory, works on
 * hour-long files), finds pauses longer than [Settings.minSilenceMs] and returns the part of each pause
 * that should go, keeping [Settings.keepMs] of natural pause (half before, half after) so speech never
 * sounds chopped. The threshold follows the recording: the room noise level (quietest 10 % of the track)
 * plus 8 dB, between -60 and -32 dBFS.
 */
object SilenceFinder {
    data class Settings(val minSilenceMs: Int = 800, val keepMs: Int = 300, val thresholdDb: Float? = null)
    data class Result(val ranges: List<LongArray>, val removedFrames: Long, val thresholdDb: Float)

    const val WIN = VoiceFormat.SR / 100 // 10 ms

    fun find(project: VoiceProject, srcDir: File, settings: Settings, cancelled: () -> Boolean = { false }, progress: (Float) -> Unit = {}): Result? {
        // pass 1: level of every window (1 byte per 10 ms: 2 h = 720 KB)
        val levels: ByteArray
        ClipStream(project, srcDir).use { s ->
            val total = s.totalFrames
            val n = ((total + WIN - 1) / WIN).toInt()
            levels = ByteArray(n)
            val buf = FloatArray(WIN * 100)
            var wi = 0
            while (true) {
                if (cancelled()) return null
                val got = s.read(buf, buf.size)
                if (got <= 0) break
                var i = 0
                while (i < got && wi < n) {
                    val e = minOf(got, i + WIN)
                    var sum = 0.0
                    for (k in i until e) sum += buf[k] * buf[k]
                    val rms = sqrt(sum / (e - i).coerceAtLeast(1))
                    val db = if (rms <= 1e-9) -120.0 else 20 * log10(rms)
                    levels[wi++] = (-db).coerceIn(0.0, 120.0).toInt().toByte()  // stored as -dB 0..120
                    i = e
                }
                progress(0.9f * s.position / total.coerceAtLeast(1))
            }
        }
        val thr = settings.thresholdDb ?: autoThreshold(levels)
        val ranges = ranges(levels, thr, settings)
        progress(1f)
        return Result(ranges, ranges.sumOf { it[1] - it[0] }, thr)
    }

    /** Room noise = the level that the quietest 10 % of windows stay under, + 8 dB. */
    fun autoThreshold(levels: ByteArray): Float {
        if (levels.isEmpty()) return -45f
        val hist = IntArray(121)
        for (b in levels) hist[b.toInt() and 0xFF]++
        // levels are -dB: large value = quiet. Walk from the quietest end.
        var acc = 0; val want = levels.size / 10
        var noise = -60f
        for (v in 120 downTo 0) { acc += hist[v]; if (acc >= want) { noise = -v.toFloat(); break } }
        return (noise + 8f).coerceIn(-60f, -32f)
    }

    /** Pure part (unit tested): window levels (-dB) -> timeline ranges to delete. */
    fun ranges(levels: ByteArray, thresholdDb: Float, s: Settings): List<LongArray> {
        val minWin = (s.minSilenceMs / 10).coerceAtLeast(1)
        val keepWin = (s.keepMs / 10).coerceAtLeast(0)
        val out = ArrayList<LongArray>()
        var i = 0
        while (i < levels.size) {
            if (-(levels[i].toInt() and 0xFF) >= thresholdDb) { i++; continue }
            var j = i
            while (j < levels.size && -(levels[j].toInt() and 0xFF) < thresholdDb) j++
            val len = j - i
            if (len >= minWin && len > keepWin && !(i == 0 && j == levels.size)) {
                val half = keepWin / 2
                val st = if (i == 0) 0 else i + half                       // leading pause: keep only half
                val en = if (j == levels.size) j else j - (keepWin - half) // trailing pause: cut to the end
                val st2 = if (j == levels.size && i != 0) i + half else st
                if (en > st2) out += longArrayOf(st2.toLong() * WIN, en.toLong() * WIN)
            }
            i = j
        }
        return out
    }

    fun dbLabel(db: Float) = "${db.toInt()} dB"
}
