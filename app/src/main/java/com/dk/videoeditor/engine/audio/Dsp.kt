package com.dk.videoeditor.engine.audio

import com.dk.videoeditor.model.AudioFx
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

/** RBJ cookbook biquad, one instance per channel. */
class Biquad private constructor(private val b0: Float, private val b1: Float, private val b2: Float, private val a1: Float, private val a2: Float) {
    private var x1 = 0f; private var x2 = 0f; private var y1 = 0f; private var y2 = 0f

    fun process(x: Float): Float {
        val y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
        x2 = x1; x1 = x; y2 = y1; y1 = y
        return y
    }

    companion object {
        private fun make(b0: Double, b1: Double, b2: Double, a0: Double, a1: Double, a2: Double) =
            Biquad((b0 / a0).toFloat(), (b1 / a0).toFloat(), (b2 / a0).toFloat(), (a1 / a0).toFloat(), (a2 / a0).toFloat())

        fun lowPass(sr: Int, f: Double, q: Double = 0.707): Biquad {
            val w = 2 * PI * f / sr; val a = sin(w) / (2 * q); val c = cos(w)
            return make((1 - c) / 2, 1 - c, (1 - c) / 2, 1 + a, -2 * c, 1 - a)
        }
        fun highPass(sr: Int, f: Double, q: Double = 0.707): Biquad {
            val w = 2 * PI * f / sr; val a = sin(w) / (2 * q); val c = cos(w)
            return make((1 + c) / 2, -(1 + c), (1 + c) / 2, 1 + a, -2 * c, 1 - a)
        }
        fun peaking(sr: Int, f: Double, q: Double, gainDb: Double): Biquad {
            val A = 10.0.pow(gainDb / 40); val w = 2 * PI * f / sr; val a = sin(w) / (2 * q); val c = cos(w)
            return make(1 + a * A, -2 * c, 1 - a * A, 1 + a / A, -2 * c, 1 - a / A)
        }
        fun highShelf(sr: Int, f: Double, gainDb: Double): Biquad {
            val A = 10.0.pow(gainDb / 40); val w = 2 * PI * f / sr; val c = cos(w); val s = sin(w)
            val a = s / 2 * sqrt(2.0); val sq = 2 * sqrt(A) * a
            return make(A * ((A + 1) + (A - 1) * c + sq), -2 * A * ((A - 1) + (A + 1) * c), A * ((A + 1) + (A - 1) * c - sq),
                (A + 1) - (A - 1) * c + sq, 2 * ((A - 1) - (A + 1) * c), (A + 1) - (A - 1) * c - sq)
        }
        fun lowShelf(sr: Int, f: Double, gainDb: Double): Biquad {
            val A = 10.0.pow(gainDb / 40); val w = 2 * PI * f / sr; val c = cos(w); val s = sin(w)
            val a = s / 2 * sqrt(2.0); val sq = 2 * sqrt(A) * a
            return make(A * ((A + 1) - (A - 1) * c + sq), 2 * A * ((A - 1) - (A + 1) * c), A * ((A + 1) - (A - 1) * c - sq),
                (A + 1) + (A - 1) * c + sq, -2 * ((A - 1) + (A + 1) * c), (A + 1) + (A - 1) * c - sq)
        }
    }
}

class StereoBiquad(factory: () -> Biquad) {
    private val l = factory(); private val r = factory()
    fun process(io: FloatArray) { io[0] = l.process(io[0]); io[1] = r.process(io[1]) }
}

private class Delay(size: Int) {
    private val buf = FloatArray(size.coerceAtLeast(1)); private var i = 0
    fun read(): Float = buf[i]
    fun write(v: Float) { buf[i] = v; i = (i + 1) % buf.size }
}

private class Comb(size: Int, private val fb: Float, private val damp: Float) {
    private val d = Delay(size); private var store = 0f
    fun process(x: Float): Float {
        val y = d.read()
        store = y * (1 - damp) + store * damp
        d.write(x + store * fb)
        return y
    }
}

private class AllPass(size: Int) {
    private val d = Delay(size)
    fun process(x: Float): Float { val b = d.read(); val y = -x + b; d.write(x + b * 0.5f); return y }
}

/**
 * Speech clarity + noise reduction:
 * high-pass, mud cut, presence boost, adaptive downward expander (noise gate) and a gentle compressor.
 */
class VoiceEnhancer(sr: Int) {
    private val chain = listOf(
        StereoBiquad { Biquad.highPass(sr, 90.0) },
        StereoBiquad { Biquad.peaking(sr, 300.0, 1.0, -3.0) },
        StereoBiquad { Biquad.peaking(sr, 3000.0, 0.9, 4.5) },
        StereoBiquad { Biquad.highShelf(sr, 8000.0, 2.0) },
    )
    private var env = 0f
    private var noiseFloor = 0.003f
    private var gateGain = 1f
    private var compGain = 1f
    private val envA = exp(-1.0 / (0.005 * sr)).toFloat()
    private val envR = exp(-1.0 / (0.08 * sr)).toFloat()
    private val gateAtk = exp(-1.0 / (0.004 * sr)).toFloat()
    private val gateRel = exp(-1.0 / (0.12 * sr)).toFloat()
    private val floorUp = exp(-1.0 / (3.0 * sr)).toFloat()

    fun process(io: FloatArray) {
        chain.forEach { it.process(io) }
        val lvl = maxOf(abs(io[0]), abs(io[1]))
        env = if (lvl > env) envA * env + (1 - envA) * lvl else envR * env + (1 - envR) * lvl
        // track noise floor: falls fast, rises very slowly
        noiseFloor = if (env < noiseFloor) env.coerceAtLeast(1e-5f) else floorUp * noiseFloor + (1 - floorUp) * env
        val target = if (env < noiseFloor * 2.5f) 0.12f else 1f
        gateGain = if (target > gateGain) gateAtk * gateGain + (1 - gateAtk) * target else gateRel * gateGain + (1 - gateRel) * target
        // compressor (-18 dB, 3:1) + makeup
        val db = 20 * log10(env.coerceAtLeast(1e-6f))
        val over = db + 18f
        val cg = if (over > 0) 10f.pow(-(over - over / 3f) / 20f) else 1f
        compGain = 0.999f * compGain + 0.001f * cg
        val g = gateGain * compGain * 1.6f
        io[0] *= g; io[1] *= g
    }
}

/** Creative audio effects (offline). Pitch effects are handled by Sonic in the mixer. */
class AudioFxProcessor(private val fx: AudioFx, private val sr: Int) {
    private val filters = when (fx) {
        AudioFx.TELEPHONE -> listOf(StereoBiquad { Biquad.highPass(sr, 400.0) }, StereoBiquad { Biquad.lowPass(sr, 3200.0) })
        AudioFx.RADIO -> listOf(StereoBiquad { Biquad.highPass(sr, 250.0) }, StereoBiquad { Biquad.lowPass(sr, 4500.0) })
        AudioFx.UNDERWATER -> listOf(StereoBiquad { Biquad.lowPass(sr, 550.0, 0.9) }, StereoBiquad { Biquad.lowPass(sr, 700.0) })
        AudioFx.MEGAPHONE -> listOf(StereoBiquad { Biquad.highPass(sr, 600.0) }, StereoBiquad { Biquad.lowPass(sr, 3500.0) })
        AudioFx.DEEP -> listOf(StereoBiquad { Biquad.lowShelf(sr, 200.0, 3.0) })
        else -> emptyList()
    }
    private val echoL = Delay((0.28 * sr).toInt()); private val echoR = Delay((0.31 * sr).toInt())
    private val combsL = intArrayOf(1116, 1188, 1277, 1356).map { Comb(it, 0.82f, 0.25f) }
    private val combsR = intArrayOf(1139, 1211, 1300, 1379).map { Comb(it, 0.82f, 0.25f) }
    private val apL = listOf(AllPass(556), AllPass(441)); private val apR = listOf(AllPass(579), AllPass(464))
    private val robotDelayL = Delay((0.008 * sr).toInt()); private val robotDelayR = Delay((0.008 * sr).toInt())
    private var phase = 0.0
    private var noiseSeed = 1234567

    fun process(io: FloatArray) {
        when (fx) {
            AudioFx.NONE, AudioFx.CHIPMUNK -> return
            AudioFx.ECHO -> {
                val dl = echoL.read(); val dr = echoR.read()
                echoL.write(io[0] + dl * 0.38f); echoR.write(io[1] + dr * 0.38f)
                io[0] += dl * 0.45f; io[1] += dr * 0.45f
            }
            AudioFx.REVERB -> {
                var wl = 0f; var wr = 0f
                val inp = (io[0] + io[1]) * 0.015f
                combsL.forEach { wl += it.process(inp) }; combsR.forEach { wr += it.process(inp) }
                apL.forEach { wl = it.process(wl) }; apR.forEach { wr = it.process(wr) }
                io[0] = io[0] * 0.8f + wl * 0.9f; io[1] = io[1] * 0.8f + wr * 0.9f
            }
            AudioFx.ROBOT -> {
                phase += 2 * PI * 55.0 / sr
                val m = sin(phase).toFloat()
                val dl = robotDelayL.read(); val dr = robotDelayR.read()
                robotDelayL.write(io[0] * m + dl * 0.55f); robotDelayR.write(io[1] * m + dr * 0.55f)
                io[0] = (io[0] * m + dl) * 0.9f; io[1] = (io[1] * m + dr) * 0.9f
            }
            AudioFx.TELEPHONE -> { filters.forEach { it.process(io) }; io[0] = tanh(io[0] * 2.2f) * 0.6f; io[1] = tanh(io[1] * 2.2f) * 0.6f }
            AudioFx.RADIO -> {
                filters.forEach { it.process(io) }
                noiseSeed = noiseSeed * 1103515245 + 12345
                val n = ((noiseSeed shr 16) and 0x7fff) / 32768f - 0.5f
                io[0] = tanh(io[0] * 2f) * 0.6f + n * 0.01f; io[1] = tanh(io[1] * 2f) * 0.6f + n * 0.01f
            }
            AudioFx.MEGAPHONE -> { filters.forEach { it.process(io) }; io[0] = tanh(io[0] * 4f) * 0.55f; io[1] = tanh(io[1] * 4f) * 0.55f }
            AudioFx.UNDERWATER -> {
                filters.forEach { it.process(io) }
                phase += 2 * PI * 0.7 / sr
                val g = 1.1f + 0.25f * sin(phase).toFloat()
                io[0] *= g; io[1] *= g
            }
            AudioFx.DEEP -> filters.forEach { it.process(io) }
        }
    }

    companion object {
        fun pitchFor(fx: AudioFx): Float = when (fx) { AudioFx.DEEP -> 0.75f; AudioFx.CHIPMUNK -> 1.5f; else -> 1f }
    }
}
