package com.dk.videoeditor

import com.dk.videoeditor.voice.NoiseProfile
import com.dk.videoeditor.voice.VoiceChain
import com.dk.videoeditor.voice.VoiceFormat
import com.dk.videoeditor.voice.VoiceFx
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt

/** "शोर हटाएँ" must really remove fan / hiss noise and keep the voice. */
class NoiseRemovalTest {
    private val sr = VoiceFormat.SR

    /** 3 s room noise, 2 s "voice" (harmonic tone with syllables), 2 s noise again. */
    private fun signal(): Pair<FloatArray, FloatArray> {
        val rnd = java.util.Random(7)
        val n = sr * 7
        val noise = FloatArray(n); val voice = FloatArray(n)
        var lp = 0.0
        for (i in 0 until n) {
            // fan-like: white + low rumble, about -42 dBFS RMS
            lp = 0.97 * lp + 0.03 * rnd.nextGaussian()
            noise[i] = (0.006 * rnd.nextGaussian() + 0.04 * lp).toFloat()
            if (i in sr * 3 until sr * 5) {
                val t = i.toDouble() / sr
                val syl = 0.5 + 0.5 * sin(2 * PI * 4 * t)
                var v = 0.0
                for (h in 1..8) v += sin(2 * PI * 160 * h * t) / h
                voice[i] = (0.12 * syl * v).toFloat()
            }
        }
        return noise to voice
    }

    private fun db(x: FloatArray, from: Int, to: Int): Double {
        var s = 0.0; for (i in from until to) s += x[i] * x[i].toDouble()
        return 10 * log10(s / (to - from) + 1e-20)
    }

    private fun run(input: FloatArray, fx: VoiceFx, profile: DoubleArray?): FloatArray {
        val c = VoiceChain(); c.configure(fx); c.setNoiseProfile(profile)
        val out = FloatArray(input.size)
        val lat = VoiceChain.LATENCY
        for (i in 0 until input.size + lat) {
            val y = c.process(if (i < input.size) input[i] else 0f)
            if (i >= lat) out[i - lat] = y
        }
        return out
    }

    @Test fun removesNoiseKeepsVoice() {
        val (noise, voice) = signal()
        val mix = FloatArray(noise.size) { noise[it] + voice[it] }
        val prof = NoiseProfile.measure(mix.size.toLong(), false) { pos, dst ->
            val m = minOf(dst.size.toLong(), mix.size - pos).toInt(); System.arraycopy(mix, pos.toInt(), dst, 0, m); m
        }
        assertTrue("no profile measured", prof != null)
        for (profile in listOf(prof, null)) {
            val out = run(mix, VoiceFx(denoise = 70), profile)
            val noiseIn = db(mix, sr * 1, sr * 3); val noiseOut = db(out, sr * 1, sr * 3)
            val tailIn = db(mix, (sr * 5.5).toInt(), sr * 7); val tailOut = db(out, (sr * 5.5).toInt(), sr * 7)
            val vIn = db(mix, (sr * 3.2).toInt(), (sr * 4.8).toInt()); val vOut = db(out, (sr * 3.2).toInt(), (sr * 4.8).toInt())
            println("NOISE profile=${profile != null}: pause ${"%.1f".format(noiseIn)} -> ${"%.1f".format(noiseOut)} dB, tail ${"%.1f".format(tailIn)} -> ${"%.1f".format(tailOut)} dB, voice ${"%.1f".format(vIn)} -> ${"%.1f".format(vOut)} dB")
            val need = if (profile != null) 18.0 else 10.0
            assertTrue("pause noise only down ${noiseIn - noiseOut} dB", noiseIn - noiseOut > need)
            assertTrue("tail noise only down ${tailIn - tailOut} dB", tailIn - tailOut > need)
            assertTrue("voice changed ${vOut - vIn} dB", kotlin.math.abs(vOut - vIn) < 3.0)
        }
    }

    @Test fun zeroIsUntouched() {
        val (noise, voice) = signal()
        val mix = FloatArray(noise.size) { noise[it] + voice[it] }
        val out = run(mix, VoiceFx(), null)
        var err = 0.0; for (i in sr until sr * 6) err += (out[i] - mix[i]).toDouble().let { it * it }
        assertTrue("not transparent: ${sqrt(err / (sr * 5))}", sqrt(err / (sr * 5)) < 1e-3)
    }
}
