package com.dk.videoeditor

import com.dk.videoeditor.voice.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/** Voice Studio DSP: the live chain, the music mix and the export are the same audio. */
class VoiceDspTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun speechLike(frames: Int, seed: Int = 1): FloatArray {
        val r = java.util.Random(seed.toLong())
        return FloatArray(frames) { i ->
            val t = i.toDouble() / VoiceFormat.SR
            val talk = if ((t * 1.3).toInt() % 3 == 2) 0.0 else 1.0 // pauses
            (talk * 0.3 * (sin(2 * PI * 180 * t) + 0.5 * sin(2 * PI * 360 * t) + 0.25 * sin(2 * PI * 2700 * t)) + 0.004 * r.nextGaussian()).toFloat()
        }
    }

    private fun writeWav(f: File, x: FloatArray): File { FloatWavWriter(f).use { w -> var o = 0; while (o < x.size) { val n = minOf(4096, x.size - o); w.write(x, o, n); o += n } }; return f }

    private fun project(dir: File, voice: FloatArray, music: FloatArray? = null, fx: VoiceFx = VoiceFx(), bgm: VoiceBgm? = null): VoiceProject {
        writeWav(File(dir, "v.wav"), voice)
        val sources = mutableListOf(VoiceSource("v", "v.wav", voice.size.toLong(), SourceKind.RECORDING, "v", noiseFloorDb = -50f))
        if (music != null) { writeWav(File(dir, "m.wav"), music); sources += VoiceSource("m", "m.wav", music.size.toLong(), SourceKind.BGM, "m") }
        return VoiceProject("p", "p", 0, sources = sources, clips = listOf(VoiceClip("c", "v", 0, voice.size.toLong())), fx = fx, bgm = bgm)
    }

    private fun readAll(p: VoiceProject, dir: File, live: VoiceLive = VoiceLive.of(p), block: Int = 1500): FloatArray {
        val out = ArrayList<Float>()
        MixStream(p, dir, live).use { s ->
            s.seek(0)
            val b = FloatArray(block)
            while (true) { val n = s.read(b, b.size); if (n <= 0) break; for (i in 0 until n) out += b[i] }
        }
        return out.toFloatArray()
    }

    @Test fun flatChainIsTransparentAndAligned() {
        val dir = tmp.newFolder()
        val x = speechLike(VoiceFormat.SR * 2)
        val y = readAll(project(dir, x), dir)
        assertEquals(x.size, y.size)
        // past the first window the STFT reconstructs the input exactly (no delay left after priming)
        var err = 0.0
        for (i in 2048 until x.size - 2048) err = maxOf(err, abs(x[i] - y[i]).toDouble())
        assertTrue("max error $err", err < 1e-3)
    }

    @Test fun exportEqualsPlayback() {
        val dir = tmp.newFolder()
        val fx = VoicePresets.byId("reels")!!.fx.copy(reverb = 20, pitch = 2f)
        val p = project(dir, speechLike(VoiceFormat.SR * 3), speechLike(VoiceFormat.SR * 2, 7), fx, VoiceBgm("m", volume = 60))
        val play = readAll(p, dir, block = 777) // player-sized blocks
        val out = File(dir, "master.wav")
        assertTrue(VoiceRender.renderMixToWav(p, dir, out))
        val exp = WavReader(out).use { r -> FloatArray(r.frames.toInt()).also { r.read(0, it, it.size) } }
        assertEquals(play.size, exp.size)
        for (i in play.indices) assertEquals("frame $i", play[i], exp[i], 0f)
    }

    @Test fun limiterKeepsTruePeakUnderMinusOne() {
        val dir = tmp.newFolder()
        val loud = FloatArray(VoiceFormat.SR * 2) { (0.99 * sin(2 * PI * 220 * it / VoiceFormat.SR)).toFloat() }
        val y = readAll(project(dir, loud, fx = VoiceFx(loudness = 100, eq = listOf(12f, 12f, 12f, 12f, 12f))), dir)
        assertTrue(Loudness.peakDb(y) <= -1.0)
    }

    @Test fun loudnessMovesTowardsMinus14() {
        val dir = tmp.newFolder()
        val quiet = speechLike(VoiceFormat.SR * 12).map { it * 0.08f }.toFloatArray()
        val before = Loudness.integratedLufs(quiet)
        val y = readAll(project(dir, quiet, fx = VoiceFx(loudness = 100)), dir)
        val after = Loudness.integratedLufs(y, y.size)
        assertTrue("before $before after $after", after > before + 6 && after < -8)
    }

    @Test fun autoDuckLowersMusicUnderVoice() {
        val dir = tmp.newFolder()
        val sr = VoiceFormat.SR
        val voice = FloatArray(sr * 4) { i -> if (i in sr..2 * sr) (0.4 * sin(2 * PI * 200 * i / sr)).toFloat() else 0f }
        val music = FloatArray(sr * 4) { i -> (0.3 * sin(2 * PI * 1000 * i / sr)).toFloat() }
        val p = project(dir, voice, music, bgm = VoiceBgm("m", volume = 100, autoDuck = true, fadeInMs = 0, fadeOutMs = 0))
        val muted = p.copy(voiceTrack = TrackFlags(mute = true), bgm = p.bgm!!.copy(autoDuck = true))
        // voice muted = no ducking (music full); voice on = music ducked while speaking
        val y = readAll(p.copy(fx = VoiceFx()), dir)
        fun rms(a: FloatArray, from: Int, to: Int): Double { var e = 0.0; for (i in from until to) e += a[i] * a[i].toDouble(); return kotlin.math.sqrt(e / (to - from)) }
        val musicOnly = readAll(muted, dir)
        val ducked = rms(musicOnly, (1.3 * sr).toInt(), (1.8 * sr).toInt())
        assertTrue(ducked > 0.15) // muted voice: music at full level
        // while speaking the mix is mostly voice: subtract the dry voice to look at the music part
        val mus = FloatArray(y.size) { y[it] - voice[it] }
        val under = rms(mus, (1.3 * sr).toInt(), (1.8 * sr).toInt())
        val free = rms(mus, (3.2 * sr).toInt(), (3.8 * sr).toInt())
        assertTrue("under $under free $free", under < free * 0.4)
    }

    @Test fun bypassGivesTheRawVoice() {
        val dir = tmp.newFolder()
        val x = speechLike(VoiceFormat.SR * 2)
        val p = project(dir, x, fx = VoicePresets.byId("deep")!!.fx)
        val y = readAll(p, dir, VoiceLive.of(p, bypass = true))
        var err = 0.0
        for (i in 4096 until x.size - 4096) err = maxOf(err, abs(x[i] - y[i]).toDouble())
        assertTrue("max error $err", err < 1e-3)
    }

    @Test fun speedChangesLengthOnly() {
        val dir = tmp.newFolder()
        val x = speechLike(VoiceFormat.SR * 4)
        val p = project(dir, x, fx = VoiceFx(speed = 1.5f))
        val y = readAll(p, dir)
        assertEquals(MixStream.outputFrames(p).toDouble(), y.size.toDouble(), VoiceFormat.SR * 0.02)
    }
}
