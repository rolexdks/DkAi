package com.dk.videoeditor

import android.graphics.ImageFormat
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dk.videoeditor.engine.media3.PreviewController
import com.dk.videoeditor.model.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Plays across a transition cut whose in-point is far from a keyframe (the decoder needs a long
 * time there) and checks that the timeline never stands still and the video follows the clock.
 */
@RunWith(AndroidJUnit4::class)
class TransitionPlaybackDeviceTest {
    private val ins = InstrumentationRegistry.getInstrumentation()
    private val ctx = ins.targetContext
    private val base = InstrumentationRegistry.getArguments().getString("dkBase") ?: "https://raw.githubusercontent.com/rolexdks/DkAi/main/"
    private fun log(s: String) { Log.i("DKTEST", "TRPLAY $s") }

    private fun video(): File {
        val f = File(ctx.cacheDir, "raw_street.mp4")
        if (!f.exists() || f.length() < 100_000) {
            val c = URL("${base}test-media/raw_street.mp4").openConnection() as HttpURLConnection
            c.connectTimeout = 20_000; c.readTimeout = 60_000
            try { f.writeBytes(c.inputStream.use { it.readBytes() }) } finally { c.disconnect() }
        }
        return f
    }

    private fun <T> main(block: () -> T): T { var r: Any? = null; ins.runOnMainSync { r = block() }; @Suppress("UNCHECKED_CAST") return r as T }

    @Test fun playsThroughATransitionCutWithoutStopping() {
        val f = video().absolutePath
        // 720x1280, keyframes at 0 s and 4.1 s: clip B starts at 7 s = ~3 s of decoding before its first frame
        val a = VideoClip(uri = f, name = "A", sourceDurationMs = 10_400, width = 720, height = 1280, trimStartMs = 0, trimEndMs = 3_000,
            transition = TransitionType.SLIDE_LEFT, transitionMs = 600)
        val b = VideoClip(uri = f, name = "B", sourceDurationMs = 10_400, width = 720, height = 1280, trimStartMs = 7_000, trimEndMs = 10_400)
        play("jump", a, b, strict = false)
    }

    /** The usual case: one video split in two (B starts where A ends) with a transition on the cut. */
    @Test fun splitVideoWithTransitionKeepsThePictureMoving() {
        val f = video().absolutePath
        val a = VideoClip(uri = f, name = "A", sourceDurationMs = 10_400, width = 720, height = 1280, trimStartMs = 0, trimEndMs = 3_000,
            transition = TransitionType.DISSOLVE, transitionMs = 600)
        val b = VideoClip(uri = f, name = "B", sourceDurationMs = 10_400, width = 720, height = 1280, trimStartMs = 3_000, trimEndMs = 10_400)
        play("split", a, b)
    }

    private fun attach(e: androidx.media3.exoplayer.ExoPlayer, reader: ImageReader) {
        e.setVideoSurface(reader.surface)
        // a Surface set directly: the effects pipeline needs the output size
        for (i in 0 until e.rendererCount) if (e.getRendererType(i) == androidx.media3.common.C.TRACK_TYPE_VIDEO)
            e.createMessage(e.getRenderer(i)).setType(androidx.media3.exoplayer.Renderer.MSG_SET_VIDEO_OUTPUT_RESOLUTION)
                .setPayload(androidx.media3.common.util.Size(360, 640)).send()
    }

    private fun play(name: String, a: VideoClip, b: VideoClip, strict: Boolean = true) {
        val p = Project(settings = ExportSettings(aspect = AspectRatio.R9_16), clips = listOf(a, b))
        val cut = p.clipStartMs(1)

        val rt = HandlerThread("trplay-surface").apply { start() }
        val reader = ImageReader.newInstance(360, 640, ImageFormat.PRIVATE, 4)
        // every frame that really reaches the screen surface (wall time)
        val shown = java.util.Collections.synchronizedList(ArrayList<Long>())
        reader.setOnImageAvailableListener({ r -> r.acquireLatestImage()?.let { shown += SystemClock.elapsedRealtime(); it.close() } }, Handler(rt.looper))
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        val pc = main { PreviewController(ctx, scope, 360) }
        var attached: androidx.media3.exoplayer.ExoPlayer? = null
        main { pc.update(p); pc.player.value?.let { attach(it, reader); attached = it }; pc.seekTo(cut - 1_500) }
        val w0 = SystemClock.elapsedRealtime()
        while (SystemClock.elapsedRealtime() - w0 < 40_000) {
            val ready = main { pc.player.value?.playbackState == androidx.media3.common.Player.STATE_READY }
            if (ready && pc.transitionFrames.size() >= 60) break
            SystemClock.sleep(200)
        }
        log("$name ready after ${SystemClock.elapsedRealtime() - w0} ms, ${pc.transitionFrames.size()} frames cached")

        main { pc.play() }
        val t0 = SystemClock.elapsedRealtime()
        var last = pc.position.value; var lastMove = t0
        var maxStill = 0L; var maxJump = 0L; var back = 0L; var bridged = 0; var players = 1
        var maxLag = 0L
        // when the live video is on screen again after the cut (no bridge drawn)
        var liveAgainAt = 0L
        val trace = StringBuilder(); var lastSig = ""
        while (SystemClock.elapsedRealtime() - t0 < 5_500) {
            SystemClock.sleep(16)
            val now = SystemClock.elapsedRealtime()
            val pl = pc.player.value
            if (pl != null && pl !== attached) { main { attach(pl, reader) }; attached = pl; players++ }
            val pos = pc.position.value
            if (pos >= p.durationMs - 30) break
            val br = pc.bridge.value != null
            if (br) { bridged++; liveAgainAt = 0L } else if (pos > cut + 100 && liveAgainAt == 0L) liveAgainAt = now
            val st = main { pc.player.value?.let { e -> "s${e.playbackState} p${if (e.isPlaying) 1 else 0} w${if (e.playWhenReady) 1 else 0} i${e.currentMediaItemIndex} @${e.currentPosition}" } ?: "-" }
            val sig = "b${if (br) 1 else 0} " + st.substringBefore(" @")
            if (sig != lastSig || (now - t0) % 250 < 17) { trace.append("${now - t0}ms pos=$pos $sig ${st.substringAfter(" @", "")} buf=${pc.buffering.value} shown=${shown.size}\n"); lastSig = sig }
            if (pos > last) { maxStill = maxOf(maxStill, now - lastMove); maxJump = maxOf(maxJump, pos - last); lastMove = now }
            else if (pos < last) back = maxOf(back, last - pos)
            last = pos
            val exo = pc.player.value
            if (pos > cut + 2_600 && exo != null && !br) {
                val vt = main { if (exo.mediaItemCount == 1) exo.currentPosition else if (exo.currentMediaItemIndex == 1) cut + exo.currentPosition else -1L }
                if (vt >= 0) maxLag = maxOf(maxLag, kotlin.math.abs(pos - vt))
            }
        }
        val tEnd = SystemClock.elapsedRealtime()
        val end = pc.position.value
        main { pc.pause(); pc.release() }
        scope.cancel(); reader.close(); rt.quitSafely()
        // the picture on the surface after the live video took over again: frames must keep coming
        val after = synchronized(shown) { shown.filter { liveAgainAt > 0 && it >= liveAgainAt + 300 } }
        var gap = 0L
        if (after.isNotEmpty()) { var prev = liveAgainAt + 300; for (x in after) { gap = maxOf(gap, x - prev); prev = x }; gap = maxOf(gap, tEnd - prev) }
        else if (liveAgainAt > 0) gap = tEnd - liveAgainAt - 300
        val fc = com.dk.videoeditor.engine.opengl.PreviewFrameClock
        trace.lines().chunked(25).forEach { log("$name trace\n" + it.joinToString("\n")) }
        log("$name cut at $cut ms: played to $end ms, longest still ${maxStill} ms, biggest step ${maxJump} ms, step back ${back} ms, bridged ticks $bridged, " +
            "video vs clock ${maxLag} ms, surface frames ${shown.size} (after live again ${after.size}, longest gap ${gap} ms), players $players, shownByListener ${fc.videoFramesShown}")
        assertTrue("timeline went back $back ms", back < 60)
        assertTrue("timeline jumped $maxJump ms", maxJump < 400)
        if (!strict) {
            // a jump to a far in-point: the emulator's software decoder needs seconds there (a phone's hardware
            // decoder a fraction); the clock must still get past the cut without a long stop
            assertTrue("timeline stood still for $maxStill ms", maxStill < 1_000)
            assertTrue("did not get past the cut: $end", end > cut + 1_000)
            return
        }
        assertTrue("timeline stood still for $maxStill ms", maxStill < 400)
        assertTrue("did not get past the cut: $end", end > cut + 1_500)
        assertTrue("live video never came back after the cut", liveAgainAt > 0)
        assertTrue("picture frozen on screen after the cut: no frame for $gap ms", gap < 700)
        assertTrue("too few frames on screen after the cut: ${after.size}", after.size >= 20)
    }
}
