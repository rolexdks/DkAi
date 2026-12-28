package com.dk.videoeditor.voice

import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.sqrt

/** Level of the last block: peak and RMS in dBFS, peak-hold for the meter, and clip count. */
data class Level(
    val peakDb: Float = -90f,
    val rmsDb: Float = -90f,
    val holdDb: Float = -90f,
    /** The voice is too loud (close to 0 dBFS): show the warning. */
    val tooLoud: Boolean = false,
    /** Number of clipped blocks so far (actually hit full scale). */
    val clips: Int = 0,
)

/** Meter maths for the recorder (pure, unit tested). */
class LevelMeter(private val sampleRate: Int = VoiceFormat.SR) {
    private var hold = -90f
    private var holdLeft = 0
    private var loudLeft = 0
    var clips = 0
        private set

    fun process(x: FloatArray, n: Int): Level {
        if (n <= 0) return Level(holdDb = hold, clips = clips)
        var pk = 0f; var sum = 0.0
        var hitFull = false
        for (i in 0 until n) {
            val a = abs(x[i])
            if (a > pk) pk = a
            if (a >= CLIP_LINEAR) hitFull = true
            sum += a * a
        }
        if (hitFull) clips++
        val peakDb = db(pk)
        val rmsDb = db(sqrt(sum / n).toFloat())
        // hold the highest peak ~1.5 s, then fall
        if (peakDb >= hold) { hold = peakDb; holdLeft = (sampleRate * 1.5f / n).toInt() }
        else if (holdLeft > 0) holdLeft-- else hold = max(peakDb, hold - 1.5f)
        // the "too loud" warning stays on ~2 s after the last loud block, so the user can read it
        if (peakDb >= LOUD_DB) loudLeft = (sampleRate * 2f / n).toInt() else if (loudLeft > 0) loudLeft--
        return Level(peakDb, rmsDb, hold, loudLeft > 0, clips)
    }

    companion object {
        /** -1 dBFS and above: "बहुत तेज़". */
        const val LOUD_DB = -1f
        /** -0.1 dBFS: really clipped. */
        const val CLIP_LINEAR = 0.9886f
        fun db(linear: Float): Float = if (linear <= 1e-5f) -100f else (20 * log10(linear)).coerceAtLeast(-100f)
    }
}

/** Room noise (the 3 s before speaking): RMS in dBFS and a Hindi verdict. */
object RoomNoise {
    fun rmsDb(x: FloatArray, n: Int): Float {
        if (n <= 0) return -100f
        // ignore the first 300 ms (button tap / handling noise)
        val from = minOf(n - 1, VoiceFormat.SR * 3 / 10)
        var s = 0.0
        for (i in from until n) s += x[i].toDouble() * x[i]
        return LevelMeter.db(sqrt(s / (n - from)).toFloat())
    }

    fun verdict(db: Float): String = when {
        db < -60f -> "बहुत शांत कमरा"
        db < -50f -> "अच्छा, हल्का शोर"
        db < -40f -> "थोड़ा शोर है, शोर हटाना चालू रखें"
        else -> "बहुत शोर है, शांत जगह बेहतर रहेगी"
    }
}
