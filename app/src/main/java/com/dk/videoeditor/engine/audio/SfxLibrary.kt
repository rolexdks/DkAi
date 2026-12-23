package com.dk.videoeditor.engine.audio

import android.content.Context
import java.io.File
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

data class Sfx(val id: String, val name: String, val category: String, val durationMs: Long)

/**
 * Bundled offline sound-effects library. Effects are synthesised on-device (no downloads, no licences)
 * and cached as WAV files in app storage.
 */
object SfxLibrary {
    val categories = listOf("Transitions", "Cinematic", "Whoosh", "Pop", "UI", "Funny")

    val all = listOf(
        Sfx("whoosh_fast", "Fast whoosh", "Whoosh", 600),
        Sfx("whoosh_long", "Long whoosh", "Whoosh", 1400),
        Sfx("swoosh", "Swoosh", "Whoosh", 450),
        Sfx("riser", "Riser", "Transitions", 2500),
        Sfx("downlifter", "Downlifter", "Transitions", 2000),
        Sfx("glitch", "Glitch", "Transitions", 700),
        Sfx("swipe", "Swipe", "Transitions", 350),
        Sfx("boom", "Cinematic boom", "Cinematic", 2500),
        Sfx("impact", "Impact hit", "Cinematic", 1500),
        Sfx("drone", "Dark drone", "Cinematic", 4000),
        Sfx("braam", "Braam", "Cinematic", 3000),
        Sfx("pop", "Pop", "Pop", 180),
        Sfx("bubble", "Bubble", "Pop", 250),
        Sfx("click", "Click", "UI", 60),
        Sfx("ding", "Ding", "UI", 1500),
        Sfx("notification", "Notification", "UI", 700),
        Sfx("shutter", "Camera shutter", "UI", 300),
        Sfx("boing", "Boing", "Funny", 800),
        Sfx("drum_roll", "Drum roll", "Funny", 2000),
        Sfx("tada", "Ta-da", "Funny", 1500),
    )

    fun file(context: Context, id: String): File {
        val dir = File(context.filesDir, "sfx").apply { mkdirs() }
        val f = File(dir, "$id.wav")
        if (!f.exists() || f.length() < 100) synth(id, f)
        return f
    }

    private fun synth(id: String, out: File) {
        val sfx = all.first { it.id == id }
        val sr = AudioSpec.SR
        val n = (sfx.durationMs * sr / 1000).toInt()
        val x = FloatArray(n)
        val rnd = Random(id.hashCode())
        fun noise() = rnd.nextFloat() * 2 - 1
        fun env(t: Float, a: Float, d: Float) = if (t < a) t / a else exp(-(t - a) / d)
        var ph = 0.0
        var ph2 = 0.0
        when (id) {
            "whoosh_fast", "whoosh_long", "swoosh", "swipe" -> {
                val dur = n.toFloat() / sr
                var lp = 0f; var bp = 0f
                for (i in 0 until n) {
                    val t = i.toFloat() / sr
                    val k = t / dur
                    val fc = 300 + 4000 * sin(PI * k).toFloat()
                    val g = (2 * sin(PI * fc / sr)).toFloat()
                    val hp = noise() - lp - 0.6f * bp
                    bp += g * hp; lp += g * bp
                    x[i] = bp * sin(PI * k).toFloat() * 0.9f
                }
            }
            "riser" -> for (i in 0 until n) {
                val t = i.toFloat() / sr; val k = t * 1000 / sfx.durationMs
                ph += 2 * PI * (120 + 900 * k * k) / sr
                x[i] = (sin(ph).toFloat() * 0.4f + noise() * 0.25f * k) * k
            }
            "downlifter" -> for (i in 0 until n) {
                val t = i.toFloat() / sr; val k = t * 1000 / sfx.durationMs
                ph += 2 * PI * (900 * (1 - k) + 60) / sr
                x[i] = (sin(ph).toFloat() * 0.45f + noise() * 0.2f * (1 - k)) * (1 - k)
            }
            "glitch" -> for (i in 0 until n) {
                val seg = (i / (sr / 40)) % 4
                x[i] = when (seg) { 0 -> noise() * 0.5f; 1 -> if ((i / 30) % 2 == 0) 0.4f else -0.4f; 2 -> 0f; else -> sin(i * 0.3f) * 0.5f }
            }
            "boom", "impact" -> for (i in 0 until n) {
                val t = i.toFloat() / sr
                ph += 2 * PI * (40 + 80 * exp(-t * 6)) / sr
                x[i] = (sin(ph).toFloat() * env(t, 0.005f, if (id == "boom") 0.8f else 0.35f) + noise() * env(t, 0.001f, 0.06f) * 0.6f) * 0.9f
            }
            "drone" -> for (i in 0 until n) {
                val t = i.toFloat() / sr
                ph += 2 * PI * 55 / sr; ph2 += 2 * PI * 82.4 / sr
                val e = minOf(1f, t / 1f) * minOf(1f, (n - i).toFloat() / sr)
                x[i] = ((sin(ph) + 0.6 * sin(ph2) + 0.3 * sin(ph * 2.01)).toFloat() * 0.3f + noise() * 0.03f) * e
            }
            "braam" -> for (i in 0 until n) {
                val t = i.toFloat() / sr
                ph += 2 * PI * 49 / sr
                var v = 0f
                for (h in 1..8) v += (sin(ph * h) / h).toFloat()
                x[i] = (v * 0.35f).coerceIn(-0.8f, 0.8f) * env(t, 0.08f, 1.2f)
            }
            "pop" -> for (i in 0 until n) {
                val t = i.toFloat() / sr
                ph += 2 * PI * (900 * exp(-t * 30) + 300) / sr
                x[i] = sin(ph).toFloat() * env(t, 0.002f, 0.04f) * 0.9f
            }
            "bubble" -> for (i in 0 until n) {
                val t = i.toFloat() / sr
                ph += 2 * PI * (400 + 1600 * t * 4) / sr
                x[i] = sin(ph).toFloat() * env(t, 0.005f, 0.06f) * 0.8f
            }
            "click" -> for (i in 0 until n) { val t = i.toFloat() / sr; x[i] = noise() * env(t, 0.0005f, 0.006f) * 0.8f }
            "ding", "notification" -> for (i in 0 until n) {
                val t = i.toFloat() / sr
                val f0 = if (id == "ding") 1318.5 else if (t < 0.15f) 880.0 else 1318.5
                val v = sin(2 * PI * f0 * t) + 0.4 * sin(2 * PI * f0 * 2.76 * t) + 0.2 * sin(2 * PI * f0 * 5.4 * t)
                x[i] = v.toFloat() * env(t % (if (id == "ding") 10f else 0.15f), 0.002f, if (id == "ding") 0.5f else 0.12f) * 0.35f
            }
            "shutter" -> for (i in 0 until n) {
                val t = i.toFloat() / sr
                x[i] = noise() * (env(t, 0.001f, 0.015f) + env((t - 0.12f).coerceAtLeast(0f), 0.001f, 0.02f) * if (t > 0.12f) 1f else 0f) * 0.7f
            }
            "boing" -> for (i in 0 until n) {
                val t = i.toFloat() / sr
                ph += 2 * PI * (220 + 120 * sin(2 * PI * 9 * t) * exp(-t * 3)) / sr
                x[i] = sin(ph).toFloat() * env(t, 0.005f, 0.35f) * 0.7f
            }
            "drum_roll" -> for (i in 0 until n) {
                val t = i.toFloat() / sr
                val hit = (t * 28f) % 1f
                x[i] = noise() * exp(-hit * 18f) * (0.3f + 0.5f * t / 2f) * minOf(1f, (n - i).toFloat() / (sr * 0.2f))
            }
            "tada" -> for (i in 0 until n) {
                val t = i.toFloat() / sr
                val notes = if (t < 0.15f) doubleArrayOf(523.3, 659.3) else doubleArrayOf(523.3, 659.3, 784.0, 1046.5)
                var v = 0.0
                for (f in notes) v += sin(2 * PI * f * t) + 0.3 * sin(4 * PI * f * t)
                x[i] = (v / notes.size).toFloat() * env(if (t < 0.15f) t else t - 0.15f, 0.01f, 0.5f) * 0.5f
            }
        }
        val w = WavWriter(out, sr, 1)
        val s = ShortArray(n) { (x[it].coerceIn(-1f, 1f) * 32767).toInt().toShort() }
        w.writeShorts(s, n)
        w.close()
    }
}
