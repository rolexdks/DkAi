package com.dk.videoeditor

import com.dk.videoeditor.voice.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/** DK Voice Studio, phase 1: recording files, punch-in, clip joints, meter, project store, FFmpeg import / export. */
class VoiceStudioTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun sine(frames: Int, amp: Float = 0.5f, hz: Double = 440.0) = FloatArray(frames) { (amp * sin(2 * PI * hz * it / VoiceFormat.SR)).toFloat() }

    private fun writeWav(f: File, x: FloatArray): File { FloatWavWriter(f).use { w -> var o = 0; while (o < x.size) { val n = minOf(4096, x.size - o); w.write(x, o, n); o += n } }; return f }

    @Test fun wavRoundTripIsExact() {
        val x = sine(VoiceFormat.SR * 3 + 17)
        val f = writeWav(tmp.newFile("a.wav"), x)
        WavReader(f).use { r ->
            assertEquals(48000, r.sampleRate); assertTrue(r.isFloat); assertEquals(32, r.bits)
            assertEquals(x.size.toLong(), r.frames)
            val y = FloatArray(1000)
            assertEquals(1000, r.read(70000, y, 1000))
            for (i in 0 until 1000) assertEquals(x[70000 + i], y[i], 0f)
        }
    }

    @Test fun cutOffRecordingStillOpens() {
        // phone died while recording: the header was not finalised, frames must come from the file length
        val x = sine(VoiceFormat.SR * 2)
        val f = tmp.newFile("cut.wav")
        val w = FloatWavWriter(f); w.write(x, 0, x.size) // not closed
        java.io.RandomAccessFile(f, "rw").use { it.seek(4); it.write(ByteArray(4)); it.seek(54); it.write(ByteArray(4)) }
        WavReader(f).use { assertEquals(x.size.toLong(), it.frames) }
    }

    @Test fun punchInDropsTheWrongPart() {
        val t = TakeList()
        t.startAt(0); t.pauseAt(480_000)            // 10 s spoken
        assertEquals(480_000L, t.keptFrames(480_000))
        assertEquals(240_000L, t.rewindTo(240_000)) // back 5 s
        t.startAt(600_000); t.pauseAt(700_000)      // spoke again later in the file
        val r = t.ranges
        assertEquals(2, r.size)
        assertArrayEquals(longArrayOf(0, 240_000), r[0])
        assertArrayEquals(longArrayOf(600_000, 700_000), r[1])
        assertEquals(340_000L, t.keptFrames(700_000))
        assertEquals(600_010L, t.fileFrameOf(240_010))
        // rewinding across a range boundary
        assertEquals(100_000L, t.rewindTo(100_000))
        assertEquals(1, t.ranges.size)
    }

    @Test fun clipStreamJoinsWithoutClicks() {
        val dir = tmp.newFolder("src")
        val x = FloatArray(VoiceFormat.SR) { 0.5f }
        writeWav(File(dir, "s.wav"), x)
        val src = VoiceSource("s", "s.wav", x.size.toLong(), SourceKind.RECORDING, "r")
        val p = VoiceProject("p", "p", 0, sources = listOf(src), clips = listOf(VoiceClip("a", "s", 0, 24000), VoiceClip("b", "s", 24000, 48000)))
        ClipStream(p, dir).use { s ->
            assertEquals(48000L, s.totalFrames)
            val y = FloatArray(48000)
            var got = 0
            val odd = FloatArray(777)
            while (true) { val n = s.read(odd, odd.size); if (n == 0) break; got += n }
            assertEquals(48000, got)
            s.seek(0)
            var o = 0
            val b = FloatArray(1000)
            while (true) { val n = s.read(b, b.size); if (n == 0) break; System.arraycopy(b, 0, y, o, n); o += n }
            assertEquals(0.5f, y[0], 0f)              // first clip starts at full level
            assertEquals(0.5f, y[12000], 0f)          // middle untouched
            assertTrue(abs(y[23999]) < 0.01f)          // fade out into the joint
            assertTrue(abs(y[24000]) < 0.01f)          // fade in after the joint
            assertEquals(0.5f, y[47999], 0f)          // last clip ends at full level
            for (i in 1 until 48000) assertTrue("step at $i", abs(y[i] - y[i - 1]) < 0.01f)
        }
    }

    @Test fun meterWarnsWhenTooLoud() {
        val m = LevelMeter()
        val quiet = m.process(sine(960, 0.1f), 960)
        assertFalse(quiet.tooLoud); assertEquals(-20f, quiet.peakDb, 0.5f)
        val loud = m.process(sine(960, 1.0f), 960)
        assertTrue(loud.tooLoud); assertEquals(1, loud.clips)
        // the warning stays for a moment, then goes
        assertTrue(m.process(sine(960, 0.1f), 960).tooLoud)
        repeat(150) { m.process(sine(960, 0.1f), 960) }
        assertFalse(m.process(sine(960, 0.1f), 960).tooLoud)
        assertEquals("बहुत शांत कमरा", RoomNoise.verdict(-70f))
        assertEquals(-26f, RoomNoise.rmsDb(sine(VoiceFormat.SR * 3, 0.07f), VoiceFormat.SR * 3), 0.5f)
    }

    @Test fun storeSavesAndLoadsProjects() {
        val st = VoiceStore(tmp.newFolder("voice"))
        val p = VoiceProject("abc", "मेरी आवाज़", 1, 2, listOf(VoiceSource("s", "rec_1.wav", 100, SourceKind.RECORDING, "रिकॉर्डिंग 1", noiseFloorDb = -55f)), listOf(VoiceClip("c", "s", 0, 100)))
        st.save(p)
        assertEquals(p, st.load("abc"))
        assertEquals(listOf(p), st.list())
        st.delete("abc")
        assertTrue(st.list().isEmpty())
    }

    @Test fun peaksAreSmallAndRight() {
        val f = writeWav(tmp.newFile("p.wav"), sine(VoiceFormat.SR * 2, 0.8f))
        val pk = VoiceRender.peaks(f)
        assertEquals(200, pk.size) // 10 ms each
        assertEquals(0.8f, pk[100], 0.01f)
    }

    // ---------------------------------------------------------------- real FFmpeg (CI host build)
    private fun ffmpeg(): FfmpegRunner? {
        val bin = System.getenv("DK_FFMPEG")?.takeIf { File(it).canExecute() } ?: return null
        return FfmpegRunner(bin)
    }

    @Test fun ffmpegExportsAllFormats() {
        val ff = ffmpeg(); assumeTrue("DK_FFMPEG not set", ff != null)
        val dir = tmp.newFolder("exp")
        val x = sine(VoiceFormat.SR * 4, 0.5f)
        writeWav(File(dir, "s.wav"), x)
        val p = VoiceProject("p", "टेस्ट", 0, sources = listOf(VoiceSource("s", "s.wav", x.size.toLong(), SourceKind.RECORDING, "r")),
            clips = listOf(VoiceClip("a", "s", 0, x.size.toLong())))
        val master = File(dir, "master.wav")
        assertTrue(VoiceRender.renderToWav(p, dir, master))
        for (f in ExportFormat.values()) {
            val out = File(dir, "o.${f.ext}")
            var last = 0f
            val r = ff!!.run(VoiceArgs.exportArgs(master, out, f, title = p.name), p.durationMs) { last = it }
            assertTrue("${f.name}: ${r.log.takeLast(600)}", r.ok)
            assertTrue(f.name, out.length() > 1000)
            // decode back and check the length (MP3 / AAC add a little padding)
            val back = File(dir, "back_${f.ext}.wav")
            assertTrue(ff.run(VoiceArgs.importArgs(out, back)).ok)
            val frames = WavReader(back).use { it.frames }
            assertTrue("${f.name} frames $frames", abs(frames - x.size) < VoiceFormat.SR / 10)
            assertTrue(last >= 0f)
        }
        // WAV export is really 24-bit
        WavReader(File(dir, "o.wav")).use { assertEquals(24, it.bits); assertEquals(48000, it.sampleRate) }
    }

    @Test fun ffmpegImportsStereo44kAndCancels() {
        val ff = ffmpeg(); assumeTrue("DK_FFMPEG not set", ff != null)
        val dir = tmp.newFolder("imp")
        // a 16-bit stereo 44.1 kHz WAV, like a song or a phone video's sound
        val f = File(dir, "in.wav")
        val sr = 44100; val n = sr * 3
        val bb = java.nio.ByteBuffer.allocate(44 + n * 4).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        bb.put("RIFF".toByteArray()).putInt(36 + n * 4).put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(2).putInt(sr).putInt(sr * 4).putShort(4).putShort(16)
        bb.put("data".toByteArray()).putInt(n * 4)
        for (i in 0 until n) { val s = (12000 * sin(2 * PI * 300 * i / sr)).toInt().toShort(); bb.putShort(s); bb.putShort(s) }
        f.writeBytes(bb.array())
        val out = File(dir, "out.wav")
        assertTrue(ff!!.run(VoiceArgs.importArgs(f, out), 3000).ok)
        WavReader(out).use { r ->
            assertEquals(48000, r.sampleRate); assertEquals(1, r.channels); assertTrue(r.isFloat)
            assertTrue(abs(r.frames - 48000L * 3) < 200)
        }
        // cancel works at once
        val job = FfmpegRunner.Job().also { it.cancel() }
        val r = ff.run(VoiceArgs.importArgs(f, File(dir, "x.wav")), 3000, job)
        assertTrue(r.cancelled); assertFalse(r.ok)
        // a broken file gives a Hindi message, not a crash
        val bad = File(dir, "bad.mp3").apply { writeText("not audio") }
        val rb = ff.run(VoiceArgs.importArgs(bad, File(dir, "y.wav")))
        assertFalse(rb.ok)
        assertTrue(FfmpegRunner.friendlyError(rb.log).isNotBlank())
    }
}
