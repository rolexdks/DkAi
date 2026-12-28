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

/** DK Voice Studio, phase 2: editing (काट-छाँट). */
class VoiceEditTest {
    @get:Rule val tmp = TemporaryFolder()
    private val SR = VoiceFormat.SR.toLong()

    private fun clip(id: String, a: Long, b: Long, src: String = "s") = VoiceClip(id, src, a, b)
    private fun total(c: List<VoiceClip>) = c.sumOf { it.lengthFrames }
    /** Which source frames play, in order (the ground truth of an edit). */
    private fun frames(c: List<VoiceClip>): List<Pair<String, LongRange>> = c.map { it.sourceId to (it.startFrame until it.endFrame) }

    @Test fun splitMakesTwoPartsWithSameSound() {
        val c = listOf(clip("a", 0, 10 * SR))
        val s = VoiceEdit.split(c, 4 * SR)
        assertEquals(2, s.size)
        assertEquals(4 * SR, s[0].lengthFrames); assertEquals(6 * SR, s[1].lengthFrames)
        assertEquals(s[0].endFrame, s[1].startFrame)
        assertNotEquals(s[0].id, s[1].id)
        // on an edge nothing changes
        assertEquals(2, VoiceEdit.split(s, 4 * SR).size)
        assertEquals(1, VoiceEdit.split(c, 0).size)
    }

    @Test fun deleteRangeAcrossParts() {
        val c = listOf(clip("a", 0, 5 * SR, "x"), clip("b", 100 * SR, 105 * SR, "y"))
        val d = VoiceEdit.delete(c, 3 * SR, 7 * SR) // last 2 s of a, first 2 s of b
        assertEquals(6 * SR, total(d))
        assertEquals(listOf("x" to (0 until 3 * SR), "y" to (102 * SR until 105 * SR)), frames(d))
        // reversed arguments mean the same range; whole track
        assertEquals(d, VoiceEdit.delete(c, 7 * SR, 3 * SR).let { r -> r.map { it.copy(id = d[r.indexOf(it)].id) } })
        assertTrue(VoiceEdit.delete(c, 0, 10 * SR).isEmpty())
        // inside one part: it becomes two
        val m = VoiceEdit.delete(listOf(clip("a", 0, 10 * SR)), 2 * SR, 3 * SR)
        assertEquals(listOf("s" to (0 until 2 * SR), "s" to (3 * SR until 10 * SR)), frames(m))
    }

    @Test fun copyPasteDuplicatesAudio() {
        val c = listOf(clip("a", 0, 10 * SR))
        val cb = VoiceEdit.range(c, 2 * SR, 4 * SR)
        assertEquals(listOf("s" to (2 * SR until 4 * SR)), frames(cb))
        val p = VoiceEdit.insert(c, 6 * SR, cb)
        assertEquals(12 * SR, total(p))
        assertEquals(listOf("s" to (0 until 6 * SR), "s" to (2 * SR until 4 * SR), "s" to (6 * SR until 10 * SR)), frames(p))
        // paste at the very end and the very start
        assertEquals("s" to (2 * SR until 4 * SR), frames(VoiceEdit.insert(c, 10 * SR, cb)).last())
        assertEquals("s" to (2 * SR until 4 * SR), frames(VoiceEdit.insert(c, 0, cb)).first())
        // ids are always unique (pasting twice)
        val twice = VoiceEdit.insert(p, 0, cb)
        assertEquals(twice.size, twice.map { it.id }.toSet().size)
    }

    @Test fun moveAndJoin() {
        val c = listOf(clip("a", 0, SR, "x"), clip("b", 0, 2 * SR, "y"), clip("c", 2 * SR, 3 * SR, "y"))
        val m = VoiceEdit.move(c, 0, 1)
        assertEquals(listOf("b", "a", "c"), m.map { it.id })
        assertEquals(c, VoiceEdit.move(c, 0, -1)) // already first
        // neighbours of the same file join exactly
        val j = VoiceEdit.joinNeighbours(c, 1)!!
        assertEquals(2, j.size); assertEquals("y" to (0 until 3 * SR), frames(j)[1])
        // different files need a render
        assertNull(VoiceEdit.joinNeighbours(c, 0)); assertTrue(VoiceEdit.needsRenderToJoin(c, 0))
        // split then join gives the original back
        val s = VoiceEdit.split(listOf(clip("z", 0, 10 * SR)), 3 * SR)
        assertEquals(frames(listOf(clip("z", 0, 10 * SR))), frames(VoiceEdit.joinNeighbours(s, 0)!!))
    }

    @Test fun fadesAreLimitedAndSmooth() {
        val c = listOf(clip("a", 0, 2 * SR))
        val f = VoiceEdit.setFades(c, 0, 1500, 1500)[0]
        assertEquals(1500, f.fadeInMs); assertEquals(500, f.fadeOutMs) // never overlap the part
        assertEquals(0f, ClipStream.fadeCurve(0f), 0f); assertEquals(1f, ClipStream.fadeCurve(1f), 1e-6f)
        assertEquals(0.5f, ClipStream.fadeCurve(0.5f), 1e-6f)
    }

    @Test fun fadeIsHeardInTheStream() {
        val src = tmp.newFolder("src")
        val x = FloatArray(VoiceFormat.SR * 2) { 0.5f }
        FloatWavWriter(File(src, "a.wav")).use { it.write(x, 0, x.size) }
        val s = VoiceSource("s", "a.wav", x.size.toLong(), SourceKind.RECORDING, "a")
        val p = VoiceProject("p", "p", 0, sources = listOf(s), clips = VoiceEdit.setFades(listOf(clip("a", 0, x.size.toLong())), 0, 1000, 500))
        val y = FloatArray(x.size)
        ClipStream(p, src).use { assertEquals(x.size, it.read(y, y.size)) }
        assertEquals(0f, y[0], 1e-6f)
        assertEquals(0.25f, y[VoiceFormat.SR / 2], 0.01f)        // half way through the 1 s fade-in
        assertEquals(0.5f, y[VoiceFormat.SR + 100], 1e-6f)       // full level between the fades
        assertTrue(y.last() < 0.01f)                             // faded out at the end
        for (i in 1 until VoiceFormat.SR) assertTrue(y[i] >= y[i - 1] - 1e-6f) // no steps
        assertTrue(File(src, "a.wav").length() > 0)
        WavReader(File(src, "a.wav")).use { r -> val z = FloatArray(10); r.read(0, z, 10); assertEquals(0.5f, z[0], 0f) } // original untouched
    }

    @Test fun undoRedoGoesBackAndForth() {
        val h = VoiceHistory(3)
        val p0 = VoiceProject("p", "p", 0, clips = listOf(clip("a", 0, 10 * SR)))
        val p1 = p0.copy(clips = VoiceEdit.split(p0.clips, SR))
        val p2 = p1.copy(clips = VoiceEdit.delete(p1.clips, 0, SR))
        h.push(p0); h.push(p1)
        assertEquals(p1, h.undo(p2)); assertEquals(p0, h.undo(p1)); assertNull(h.undo(p0))
        assertEquals(p1, h.redo(p0)); assertEquals(p2, h.redo(p1)); assertFalse(h.canRedo)
        // a new edit clears redo; the limit keeps memory small
        h.undo(p2); h.push(p1); assertFalse(h.canRedo)
        repeat(10) { h.push(p0) }
        var n = 0; var cur = p0; while (true) { cur = h.undo(cur) ?: break; n++ }
        assertEquals(3, n)
    }

    @Test fun silenceRangesKeepNaturalPause() {
        val speech = 10.toByte(); val quiet = 70.toByte() // -10 dB / -70 dB windows
        // 1 s speech, 2 s silence, 1 s speech, 0.3 s short pause, 1 s speech, 1.5 s silence at the end
        val lv = ByteArray(100) { speech } + ByteArray(200) { quiet } + ByteArray(100) { speech } + ByteArray(30) { quiet } + ByteArray(100) { speech } + ByteArray(150) { quiet }
        val r = SilenceFinder.ranges(lv, -45f, SilenceFinder.Settings(800, 300))
        assertEquals(2, r.size)
        val w = SilenceFinder.WIN.toLong()
        assertArrayEquals(longArrayOf((100 + 15) * w, (300 - 15) * w), r[0]) // 0.15 s kept on both sides
        assertArrayEquals(longArrayOf((530 + 15) * w, 680 * w), r[1])       // trailing pause cut to the end
        // the short 0.3 s breath pause is not touched; leading silence keeps only half of the pause
        val lead = SilenceFinder.ranges(ByteArray(120) { quiet } + ByteArray(50) { speech }, -45f, SilenceFinder.Settings(800, 300))
        assertArrayEquals(longArrayOf(0, (120 - 15) * w), lead[0])
        // all silent: nothing is deleted
        assertTrue(SilenceFinder.ranges(ByteArray(500) { quiet }, -45f, SilenceFinder.Settings()).isEmpty())
    }

    @Test fun removeSilenceOnRealAudio() {
        val src = tmp.newFolder("src")
        val sr = VoiceFormat.SR
        val rnd = java.util.Random(1)
        fun tone(sec: Double) = FloatArray((sec * sr).toInt()) { (0.4 * sin(2 * PI * 220 * it / sr)).toFloat() }
        fun hiss(sec: Double) = FloatArray((sec * sr).toInt()) { (rnd.nextGaussian() * 0.002).toFloat() } // -54 dBFS room
        val x = tone(1.0) + hiss(2.5) + tone(1.0) + hiss(0.3) + tone(1.0)
        FloatWavWriter(File(src, "a.wav")).use { it.write(x, 0, x.size) }
        val s = VoiceSource("s", "a.wav", x.size.toLong(), SourceKind.RECORDING, "a")
        // two parts so the analysis runs across a joint too
        val p = VoiceProject("p", "p", 0, sources = listOf(s), clips = listOf(clip("a", 0, 2L * sr, "s"), clip("b", 2L * sr, x.size.toLong(), "s")))
        val res = SilenceFinder.find(p, src, SilenceFinder.Settings(800, 300))!!
        assertTrue("threshold ${res.thresholdDb}", res.thresholdDb in -60f..-38f)
        assertEquals(1, res.ranges.size)
        assertEquals(2.2, res.removedFrames.toDouble() / sr, 0.05)
        val edited = VoiceEdit.deleteAll(p.clips, res.ranges)
        assertEquals(x.size - res.removedFrames, total(edited))
        // the speech itself is fully kept: every tone sample is still in the edited track
        val y = FloatArray(total(edited).toInt())
        ClipStream(p.copy(clips = edited), src).use { it.read(y, y.size) }
        assertEquals(0.4f, y.maxOf { abs(it) }, 0.01f)
        assertEquals(x.size.toLong(), WavReader(File(src, "a.wav")).use { it.frames }) // original file unchanged
        // cancel stops at once
        assertNull(SilenceFinder.find(p, src, SilenceFinder.Settings(), cancelled = { true }))
    }

    @Test fun oldProjectsStillLoad() {
        val json = """{"id":"p","name":"n","createdAt":1,"clips":[{"id":"c","sourceId":"s","startFrame":0,"endFrame":48000}]}"""
        val p = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }.decodeFromString(VoiceProject.serializer(), json)
        assertEquals(0, p.clips[0].fadeInMs); assertEquals(0, p.clips[0].fadeOutMs)
    }
}
