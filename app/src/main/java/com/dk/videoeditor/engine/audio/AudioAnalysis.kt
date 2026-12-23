package com.dk.videoeditor.engine.audio

import android.content.Context
import java.io.RandomAccessFile
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.sqrt

data class TimeRange(val startMs: Long, val endMs: Long) {
    val durationMs get() = endMs - startMs
}

object AudioAnalysis {

    /** Peak waveform of a source: one value (0..1) per 20 ms of *source* time. */
    fun waveform(context: Context, uri: String, progress: (Float) -> Unit = {}): FloatArray? {
        val pcm = PcmDecoder.decode(context, uri, progress) ?: return null
        val hop = AudioSpec.SR / 50
        val count = (pcm.frames / hop).toInt() + 1
        val peaks = FloatArray(count)
        val buf = ShortArray(hop * 2 * 64)
        RandomAccessFile(pcm.file, "r").use { raf ->
            var f = 0L
            var bin = 0
            while (f < pcm.frames) {
                val n = pcm.read(raf, f, buf, hop * 64)
                if (n <= 0) break
                for (b in 0 until (n + hop - 1) / hop) {
                    var pk = 0
                    val s = b * hop
                    val e = minOf(n, s + hop)
                    for (i in s until e) { pk = max(pk, abs(buf[i * 2].toInt())); pk = max(pk, abs(buf[i * 2 + 1].toInt())) }
                    if (bin < count) peaks[bin++] = pk / 32768f
                }
                f += n
            }
        }
        // perceptual scaling
        for (i in peaks.indices) peaks[i] = sqrt(peaks[i])
        return peaks
    }

    /** Mono float of a source range (44.1k). */
    private fun monoRange(context: Context, uri: String, startMs: Long, endMs: Long): FloatArray? {
        val pcm = PcmDecoder.decode(context, uri) ?: return null
        val s = AudioSpec.msToFrames(startMs).coerceIn(0, pcm.frames)
        val e = AudioSpec.msToFrames(endMs).coerceIn(s, pcm.frames)
        val out = FloatArray((e - s).toInt())
        val buf = ShortArray(8192 * 2)
        RandomAccessFile(pcm.file, "r").use { raf ->
            var f = s
            var o = 0
            while (f < e) {
                val n = pcm.read(raf, f, buf, minOf(8192L, e - f).toInt())
                if (n <= 0) break
                for (i in 0 until n) out[o++] = (buf[i * 2] + buf[i * 2 + 1]) / 65536f
                f += n
            }
        }
        return out
    }

    /**
     * Onset/beat detection (log-energy spectral-flux approximation + adaptive threshold).
     * Returns beat positions in source time (ms).
     */
    fun beats(context: Context, uri: String, startMs: Long, endMs: Long): List<Long> {
        val x = monoRange(context, uri, startMs, endMs) ?: return emptyList()
        val sr = AudioSpec.SR
        val low = Biquad.lowPass(sr, 180.0) // kick / bass emphasis
        val hop = 512
        val n = x.size / hop
        if (n < 4) return emptyList()
        val env = FloatArray(n)
        val envLow = FloatArray(n)
        for (b in 0 until n) {
            var e = 0.0; var el = 0.0
            for (i in b * hop until (b + 1) * hop) { val v = x[i]; e += v * v; val l = low.process(v); el += l * l }
            env[b] = ln(1e-9 + e).toFloat(); envLow[b] = ln(1e-9 + el).toFloat()
        }
        val flux = FloatArray(n)
        for (b in 1 until n) flux[b] = max(0f, env[b] - env[b - 1]) + 1.5f * max(0f, envLow[b] - envLow[b - 1])
        val win = (0.5 * sr / hop).toInt()
        val out = ArrayList<Long>()
        var lastMs = -10_000L
        for (b in 1 until n - 1) {
            var sum = 0f; var cnt = 0
            for (j in max(0, b - win)..minOf(n - 1, b + win)) { sum += flux[j]; cnt++ }
            val mean = sum / cnt
            val thr = mean * 1.6f + 0.35f
            if (flux[b] > thr && flux[b] >= flux[b - 1] && flux[b] >= flux[b + 1]) {
                val ms = startMs + b.toLong() * hop * 1000 / sr
                if (ms - lastMs >= 280) { out += ms; lastMs = ms }
            }
        }
        return out
    }

    /** Silent regions (source time) longer than [minSilenceMs] inside a range. */
    fun silences(context: Context, uri: String, startMs: Long, endMs: Long, minSilenceMs: Long = 700): List<TimeRange> {
        val x = monoRange(context, uri, startMs, endMs) ?: return emptyList()
        val sr = AudioSpec.SR
        val frame = sr / 50 // 20ms
        val n = x.size / frame
        if (n == 0) return emptyList()
        val db = FloatArray(n)
        for (b in 0 until n) {
            var e = 0.0
            for (i in b * frame until (b + 1) * frame) e += x[i] * x[i]
            db[b] = (10 * log10(e / frame + 1e-12)).toFloat()
        }
        val sorted = db.sorted()
        val floor = sorted[(n * 0.1).toInt().coerceIn(0, n - 1)]
        val loud = sorted[(n * 0.9).toInt().coerceIn(0, n - 1)]
        val thr = maxOf(-50f, minOf(-30f, floor + (loud - floor) * 0.25f))
        val res = ArrayList<TimeRange>()
        var runStart = -1
        for (b in 0..n) {
            val silent = b < n && db[b] < thr
            if (silent && runStart < 0) runStart = b
            if (!silent && runStart >= 0) {
                val s = startMs + runStart * 20L
                val e = startMs + b * 20L
                if (e - s >= minSilenceMs) res += TimeRange(s, e)
                runStart = -1
            }
        }
        return res
    }

    /**
     * Voice activity detection on a mono signal: RMS energy + speech-band (300-3400 Hz) ratio,
     * adaptive noise floor and hangover smoothing.
     */
    fun detectSpeech(x: FloatArray, sr: Int): List<TimeRange> {
        val frame = sr / 50 // 20 ms
        val n = x.size / frame
        if (n < 5) return emptyList()
        val hp = Biquad.highPass(sr, 300.0)
        val lp = Biquad.lowPass(sr, 3400.0)
        val rms = FloatArray(n)
        val ratio = FloatArray(n)
        val zcr = FloatArray(n)
        for (b in 0 until n) {
            var e = 0.0; var eb = 0.0; var z = 0
            var prev = 0f
            for (i in b * frame until (b + 1) * frame) {
                val v = x[i]
                e += v * v
                val bv = lp.process(hp.process(v))
                eb += bv * bv
                if ((v >= 0f) != (prev >= 0f)) z++
                prev = v
            }
            rms[b] = sqrt(e / frame).toFloat()
            ratio[b] = if (e > 1e-12) (eb / e).toFloat() else 0f
            zcr[b] = z.toFloat() / frame
        }
        val sorted = rms.sorted()
        val floor = maxOf(sorted[(n * 0.1).toInt().coerceIn(0, n - 1)], 1e-4f)
        val thr = maxOf(floor * 3.2f, 0.006f)
        val raw = BooleanArray(n) { rms[it] > thr && ratio[it] > 0.45f && zcr[it] < 0.35f }
        // hangover smoothing: 3 frames to start (60ms), 15 frames to release (300ms)
        val speech = BooleanArray(n)
        var on = false; var cntOn = 0; var cntOff = 0
        for (b in 0 until n) {
            if (raw[b]) { cntOn++; cntOff = 0 } else { cntOff++; cntOn = 0 }
            if (!on && cntOn >= 3) { on = true; for (k in maxOf(0, b - 2)..b) speech[k] = true }
            if (on && cntOff >= 15) on = false
            if (on) speech[b] = true
        }
        val out = ArrayList<TimeRange>()
        var s = -1
        for (b in 0..n) {
            val v = b < n && speech[b]
            if (v && s < 0) s = b
            if (!v && s >= 0) {
                out += TimeRange(s * 20L, b * 20L); s = -1
            }
        }
        // merge gaps < 250ms, drop < 200ms
        val merged = ArrayList<TimeRange>()
        for (r in out) {
            val last = merged.lastOrNull()
            if (last != null && r.startMs - last.endMs < 250) merged[merged.lastIndex] = TimeRange(last.startMs, r.endMs) else merged += r
        }
        return merged.filter { it.durationMs >= 200 }
    }
}
