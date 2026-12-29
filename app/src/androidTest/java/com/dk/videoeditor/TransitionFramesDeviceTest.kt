package com.dk.videoeditor

import android.graphics.Bitmap
import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dk.videoeditor.engine.media3.SequentialFrameDecoder
import com.dk.videoeditor.engine.media3.StillFrameSource
import com.dk.videoeditor.engine.media3.TransitionFrameCache
import com.dk.videoeditor.engine.opengl.FrameRef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.abs

/**
 * Transition frames: the one-pass decoder must give the same pictures as the exact per-frame grabber
 * (same time, same orientation) and be much faster, so the frames are ready before the cut.
 */
@RunWith(AndroidJUnit4::class)
class TransitionFramesDeviceTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    private val base = InstrumentationRegistry.getArguments().getString("dkBase") ?: "https://raw.githubusercontent.com/rolexdks/DkAi/main/"

    private fun log(s: String) { Log.i("DKTEST", "TRFRAMES $s") }

    private fun video(): File {
        val f = File(ctx.cacheDir, "raw_street.mp4")
        if (!f.exists() || f.length() < 100_000) {
            val c = URL("${base}test-media/raw_street.mp4").openConnection() as HttpURLConnection
            c.connectTimeout = 20_000; c.readTimeout = 60_000
            try { f.writeBytes(c.inputStream.use { it.readBytes() }) } finally { c.disconnect() }
        }
        return f
    }

    /** Mean absolute luma difference (0..255) of two bitmaps on a small common grid. */
    private fun diff(a: Bitmap, b: Bitmap): Double {
        val w = 48; val h = 27
        val sa = Bitmap.createScaledBitmap(a, w, h, true); val sb = Bitmap.createScaledBitmap(b, w, h, true)
        var d = 0.0
        for (y in 0 until h) for (x in 0 until w) {
            fun l(c: Int) = 0.299 * ((c shr 16) and 255) + 0.587 * ((c shr 8) and 255) + 0.114 * (c and 255)
            d += abs(l(sa.getPixel(x, y)) - l(sb.getPixel(x, y)))
        }
        return d / (w * h)
    }

    @Test fun onePassFramesMatchTheExactGrabberAndAreFast() {
        val f = video()
        val targets = LongArray(30) { 2_000L + it * 40L }
        val dec = SequentialFrameDecoder(ctx)
        val seq = arrayOfNulls<Bitmap>(targets.size)
        val t0 = SystemClock.elapsedRealtime()
        val got = dec.decode(f.absolutePath, targets, 640) { i, b -> seq[i] = b }
        val tSeq = SystemClock.elapsedRealtime() - t0
        dec.release()
        assertEquals(targets.size, got)

        val still = StillFrameSource(ctx, 640)
        val t1 = SystemClock.elapsedRealtime()
        val exact = targets.map { still.grab(f.absolutePath, it, 0, 0, 0, 640)!!.bitmap }
        val tExact = SystemClock.elapsedRealtime() - t1
        still.release()

        val diffs = targets.indices.map { diff(seq[it]!!, exact[it]) }
        // a neighbour frame (one frame off) is still a close match; an upside-down or wrong picture is not
        val flipped = diff(Bitmap.createBitmap(seq[10]!!, 0, 0, seq[10]!!.width, seq[10]!!.height, android.graphics.Matrix().apply { postScale(1f, -1f) }, true), exact[10])
        log("one-pass ${tSeq} ms, exact ${tExact} ms, mean diff ${"%.1f".format(diffs.average())}, max ${"%.1f".format(diffs.max())}, flipped ${"%.1f".format(flipped)}")
        assertTrue("frames differ: $diffs", diffs.average() < 14.0)
        assertTrue("orientation wrong", flipped > diffs.average() * 1.5)
        assertTrue("one-pass ($tSeq ms) not faster than exact ($tExact ms)", tSeq < tExact)
    }

    @Test fun cacheFillsAWholeTransitionInOnePass() {
        val f = video()
        val cache = TransitionFrameCache(ctx, 720, seqEdge = 640)
        val refs = (0 until 40).map { FrameRef(f.absolutePath, 4_000L + it * 40L, 0, 0, seq = true) }
        val t0 = SystemClock.elapsedRealtime()
        assertTrue(cache.loadRun(refs))
        log("cache run of ${refs.size} frames: ${SystemClock.elapsedRealtime() - t0} ms")
        assertTrue(refs.all { cache.peek(it) != null })
        cache.release()
    }
}
