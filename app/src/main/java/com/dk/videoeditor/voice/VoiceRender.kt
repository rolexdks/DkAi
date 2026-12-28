package com.dk.videoeditor.voice

import java.io.File
import kotlin.math.abs
import kotlin.math.max

/**
 * Plays out the clip list of a [VoiceProject] as one stream of mono floats, block by block
 * (used by the player, the exporter and the peak builder). Every joint between two clips gets a
 * 5 ms fade so cuts and punch-ins never click.
 */
class ClipStream(private val project: VoiceProject, private val srcDir: File) : AutoCloseable {
    private val readers = HashMap<String, WavReader>()
    private val clips = project.clips.filter { it.lengthFrames > 0 && project.source(it.sourceId) != null }
    private val starts = LongArray(clips.size + 1).also { a -> for (i in clips.indices) a[i + 1] = a[i] + clips[i].lengthFrames }
    val totalFrames: Long get() = starts.last()
    var position = 0L
        private set

    fun seek(frame: Long) { position = frame.coerceIn(0, totalFrames) }

    private fun reader(id: String): WavReader = readers.getOrPut(id) { WavReader(File(srcDir, project.source(id)!!.file)) }

    /** Fills [dst] with up to [n] frames; returns frames written (0 = end). */
    fun read(dst: FloatArray, n: Int): Int {
        var done = 0
        while (done < n && position < totalFrames) {
            var ci = starts.binarySearch(position).let { if (it >= 0) it else -it - 2 }
            while (ci < clips.size - 1 && starts[ci + 1] <= position) ci++
            val c = clips[ci]
            val inClip = position - starts[ci]
            val want = minOf((n - done).toLong(), c.lengthFrames - inClip).toInt()
            val got = reader(c.sourceId).read(c.startFrame + inClip, dst, want, done)
            if (got < want) java.util.Arrays.fill(dst, done + got, done + want, 0f) // source shorter than expected
            // joints: fade in at a clip start (not the first), fade out at a clip end (not the last)
            // plus the user's fades ("धीरे शुरू / धीरे खत्म", smooth S-curve, no audible step)
            val fi = c.fadeInFrames
            val fo = c.fadeOutFrames
            for (k in 0 until want) {
                val f = inClip + k
                var g = 1f
                if (ci > 0 && f < JOINT) g = f.toFloat() / JOINT
                val toEnd = c.lengthFrames - 1 - f
                if (ci < clips.size - 1 && toEnd < JOINT) g = minOf(g, toEnd.toFloat() / JOINT)
                if (fi > 0 && f < fi) g *= fadeCurve(f.toFloat() / fi)
                if (fo > 0 && toEnd < fo) g *= fadeCurve(toEnd.toFloat() / fo)
                if (g < 1f) dst[done + k] *= g
            }
            done += want; position += want
        }
        return done
    }

    override fun close() { readers.values.forEach { runCatching { it.close() } }; readers.clear() }

    companion object {
        const val JOINT = VoiceFormat.SR / 200 // 5 ms
        /** Smooth fade shape 0..1 (sine S-curve): starts and ends softly, sounds natural for voice. */
        fun fadeCurve(t: Float): Float { val x = t.coerceIn(0f, 1f); return (0.5f - 0.5f * kotlin.math.cos(Math.PI * x).toFloat()) }
    }
}

object VoiceRender {
    /**
     * Writes the final studio mix (voice chain + music + ducking) into one float WAV: exactly the blocks
     * the player plays, so the export sounds like the preview.
     */
    fun renderMixToWav(project: VoiceProject, srcDir: File, out: File, cancelled: () -> Boolean = { false }, progress: (Float) -> Unit = {}): Boolean {
        MixStream(project, srcDir, VoiceLive.of(project)).use { s ->
            s.seek(0)
            FloatWavWriter(out).use { w ->
                val buf = FloatArray(16384)
                val total = s.totalFrames.coerceAtLeast(1)
                var last = 0L
                while (true) {
                    if (cancelled()) return false
                    val n = s.read(buf, buf.size)
                    if (n <= 0) break
                    w.write(buf, 0, n)
                    if (s.inputPosition - last > VoiceFormat.SR * 5L) { last = s.inputPosition; progress(s.inputPosition.toFloat() / total) }
                }
            }
        }
        progress(1f)
        return true
    }

    /** Writes the whole clip list into one float WAV (the input of every export / FFmpeg chain). */
    fun renderToWav(project: VoiceProject, srcDir: File, out: File, cancelled: () -> Boolean = { false }, progress: (Float) -> Unit = {}): Boolean {
        ClipStream(project, srcDir).use { s ->
            FloatWavWriter(out).use { w ->
                val buf = FloatArray(16384)
                val total = s.totalFrames.coerceAtLeast(1)
                var last = 0L
                while (true) {
                    if (cancelled()) return false
                    val n = s.read(buf, buf.size)
                    if (n <= 0) break
                    w.write(buf, 0, n)
                    if (s.position - last > VoiceFormat.SR * 5L) { last = s.position; progress(s.position.toFloat() / total) }
                }
            }
        }
        progress(1f)
        return true
    }

    /**
     * Peak overview of a whole source file: one max-|x| value per [framesPerPeak] frames. Streaming
     * (one small buffer), so a 2-hour file takes the same memory as a 2-second one.
     */
    fun peaks(file: File, framesPerPeak: Int = PEAK_FRAMES): FloatArray {
        WavReader(file).use { r ->
            val n = ((r.frames + framesPerPeak - 1) / framesPerPeak).toInt()
            val out = FloatArray(n)
            val buf = FloatArray(framesPerPeak * 64)
            var f = 0L; var pi = 0
            while (f < r.frames) {
                val got = r.read(f, buf, buf.size)
                if (got <= 0) break
                var i = 0
                while (i < got && pi < n) {
                    val e = minOf(got, i + framesPerPeak)
                    var m = 0f
                    for (k in i until e) m = max(m, abs(buf[k]))
                    out[pi++] = m
                    i = e
                }
                f += got
            }
            return out
        }
    }

    /** 10 ms per peak value. */
    const val PEAK_FRAMES = VoiceFormat.SR / 100
}
