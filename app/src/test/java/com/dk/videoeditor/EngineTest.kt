package com.dk.videoeditor

import com.dk.videoeditor.engine.audio.TimeRange
import com.dk.videoeditor.engine.audio_ducking.DuckingEngine
import com.dk.videoeditor.engine.opengl.CurveLut
import com.dk.videoeditor.model.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EngineTest {

    @Test fun outputSizeMatchesAspectAndResolution() {
        assertEquals(720 to 1280, ExportSettings(Resolution.HD, 0, AspectRatio.R9_16).outputSize())
        assertEquals(1920 to 1080, ExportSettings(Resolution.FHD, 30, AspectRatio.R16_9).outputSize())
        assertEquals(2160 to 3840, ExportSettings(Resolution.K4, 60, AspectRatio.R9_16).outputSize())
        assertEquals(1080 to 1080, ExportSettings(Resolution.FHD, 30, AspectRatio.R1_1).outputSize())
        val (w, h) = ExportSettings(Resolution.K2, 0, AspectRatio.R3_4).outputSize()
        assertEquals(0, w % 2); assertEquals(0, h % 2)
    }

    @Test fun fpsOptionsIncludeAutoAndHighRates() {
        assertTrue(ExportSettings.FPS_OPTIONS.containsAll(listOf(0, 20, 30, 60, 90)))
        assertEquals("Auto", ExportSettings.fpsLabel(0))
    }

    @Test fun duckingDipsDuringSpeechAndRecovers() {
        val keys = DuckingEngine.buildKeys(listOf(TimeRange(2000, 4000)), clipStartMs = 0, clipDurationMs = 10_000, level = 0.25f)
        assertEquals(1f, gainAt(keys, 500), 1e-3f)
        assertEquals(0.25f, gainAt(keys, 3000), 1e-3f)
        assertEquals(1f, gainAt(keys, 6000), 1e-3f)
        // attack 150 ms before speech, release 400 ms after
        assertEquals(1f, gainAt(keys, 2000 - DuckingEngine.ATTACK_MS), 1e-3f)
        assertEquals(1f, gainAt(keys, 4000 + DuckingEngine.RELEASE_MS), 1e-3f)
    }

    @Test fun duckingMergesCloseSpeech() {
        val keys = DuckingEngine.buildKeys(listOf(TimeRange(1000, 2000), TimeRange(2200, 3000)), 0, 8000, 0.3f)
        assertEquals(0.3f, gainAt(keys, 2100), 1e-3f)
    }

    @Test fun identityCurveIsLinear() {
        for (i in 0..10) assertEquals(i / 10f, CurveLut.eval(DEFAULT_CURVE, i / 10f), 1e-3f)
    }

    @Test fun keyframeInterpolation() {
        val keys = listOf(Keyframe(0, Transform(x = 0f), 1f), Keyframe(1000, Transform(x = 1f), 0f))
        val (tr, op) = interpolate(keys, Transform(), 1f, 500)
        assertTrue(tr.x in 0.2f..0.8f)
        assertTrue(op in 0.2f..0.8f)
    }

    @Test fun clipDurationRespectsSpeedAndTrim() {
        val c = VideoClip(uri = "x", sourceDurationMs = 10_000, trimStartMs = 1000, trimEndMs = 5000, speed = 2f)
        assertEquals(2000L, c.durationMs)
        val p = Project(clips = listOf(c, c.copy(id = "b")))
        assertEquals(4000L, p.videoDurationMs)
        assertEquals(1 to 500L, p.clipAt(2500)?.let { it.first to it.second })
    }

    @Test fun canvasAspectMatchesSourceVideo() {
        assertEquals(AspectRatio.R16_9, AspectRatio.closestTo(1920, 1080))
        assertEquals(AspectRatio.R9_16, AspectRatio.closestTo(1080, 1920))
        assertEquals(AspectRatio.R1_1, AspectRatio.closestTo(1080, 1080))
        assertEquals(AspectRatio.R3_4, AspectRatio.closestTo(1080, 1440))
    }

    @Test fun longVideoKeepsFullDuration() {
        val fiftyMin = 50L * 60_000
        val c = VideoClip(uri = "x", sourceDurationMs = fiftyMin)
        val p = Project(clips = listOf(c))
        assertEquals(fiftyMin, p.videoDurationMs)
        assertEquals(0 to 45L * 60_000, p.clipAt(45L * 60_000)?.let { it.first to it.second })
    }

    @Test fun duckingSwitchKeepsKeys() {
        val a = AudioClip(uri = "m", name = "m", startMs = 0, sourceDurationMs = 10_000, gainKeys = listOf(GainKey(0, 1f), GainKey(1000, 0.25f)))
        assertTrue(a.duckActive)
        val off = a.copy(duckOn = false)
        assertTrue(!off.duckActive && off.gainKeys.size == 2)
    }

    @Test fun transitionSplitsAroundCut() {
        val a = VideoClip(uri = "a", sourceDurationMs = 10_000, transition = TransitionType.SLIDE_LEFT, transitionMs = 1000)
        val b = VideoClip(uri = "b", sourceDurationMs = 8_000)
        val p = Project(clips = listOf(a, b))
        assertEquals(null, com.dk.videoeditor.engine.opengl.FrameParams.transitionAt(p, 0, 9_000))
        val out = com.dk.videoeditor.engine.opengl.FrameParams.transitionAt(p, 0, 9_750)!!
        assertTrue(out.liveIsFrom && kotlin.math.abs(out.progress - TransitionEasing.SMOOTH.apply(0.25f)) < 0.01f && out.other.uri == "b")
        val inc = com.dk.videoeditor.engine.opengl.FrameParams.transitionAt(p, 1, 250)!!
        assertTrue(!inc.liveIsFrom && kotlin.math.abs(inc.progress - TransitionEasing.SMOOTH.apply(0.75f)) < 0.01f && inc.other.uri == "a")
        assertEquals(null, com.dk.videoeditor.engine.opengl.FrameParams.transitionAt(p, 1, 600))
        assertEquals(2, com.dk.videoeditor.engine.opengl.FrameParams.transitionFrames(p).size)
        // last clip's transition is ignored, and it is clamped to short clips
        val short = p.copy(clips = listOf(a, b.copy(sourceDurationMs = 400, trimEndMs = 400)))
        assertEquals(400L, com.dk.videoeditor.engine.opengl.FrameParams.transitionLength(short, 0))
        assertEquals(0L, com.dk.videoeditor.engine.opengl.FrameParams.transitionLength(p, 1))
    }

    @Test fun cropResizeKeepsLockedRatio() {
        val k = (9f / 16f) * 1080f / 1920f   // Shorts 9:16 on a 16:9 source, normalized
        val r = com.dk.videoeditor.ui.sheets.cropResize(com.dk.videoeditor.model.CropRect(0.3f, 0f, 0.6164f, 1f), 3, -0.1f, -0.2f, k)
        assertTrue(kotlin.math.abs((r.right - r.left) / (r.bottom - r.top) - k) < 0.001f)
        assertTrue(r.left >= 0f && r.top >= 0f && r.right <= 1f && r.bottom <= 1f)
        val free = com.dk.videoeditor.ui.sheets.cropResize(com.dk.videoeditor.model.CropRect(), 0, 0.2f, 0.1f, null)
        assertEquals(0.2f, free.left, 0.001f); assertEquals(0.1f, free.top, 0.001f)
    }

    @Test fun easingIsPerCut() {
        val a = VideoClip(uri = "a", sourceDurationMs = 10_000, transition = TransitionType.WIPE, transitionMs = 1000, transitionEasing = TransitionEasing.LINEAR)
        val b = VideoClip(uri = "b", sourceDurationMs = 10_000, transition = TransitionType.WIPE, transitionMs = 2000, transitionEasing = TransitionEasing.EASE_IN)
        val c = VideoClip(uri = "c", sourceDurationMs = 10_000)
        val p = Project(clips = listOf(a, b, c))
        val first = com.dk.videoeditor.engine.opengl.FrameParams.transitionAt(p, 0, 9_750)!!
        assertEquals(0.25f, first.progress, 0.01f)                       // linear
        val second = com.dk.videoeditor.engine.opengl.FrameParams.transitionAt(p, 1, 9_500)!!
        assertEquals(TransitionEasing.EASE_IN.apply(0.25f), second.progress, 0.001f)  // own duration + easing
        assertEquals(2000L, com.dk.videoeditor.engine.opengl.FrameParams.transitionLength(p, 1))
        TransitionEasing.entries.forEach { assertEquals(0f, it.apply(0f), 1e-4f); assertEquals(1f, it.apply(1f), 1e-4f) }
    }

    @Test fun textMotionInOutAndLegacy() {
        val R = com.dk.videoeditor.engine.render.TextRenderer
        val tx = TextItem(text = "Hi", startMs = 0, durationMs = 4000,
            style = TextStyle(animIn = TextMotion.FADE, inMs = 1000, animOut = TextMotion.ZOOM_IN, outMs = 500))
        assertEquals(0f, R.motionAt(tx, 0, 1080, 1920).alpha, 1e-3f)          // hidden at the start
        assertEquals(1f, R.motionAt(tx, 2000, 1080, 1920).alpha, 1e-3f)       // fully shown in the middle
        assertTrue(R.motionAt(tx, 3950, 1080, 1920).scale < 0.6f)            // zooming away at the end
        // every motion: hidden-ish at k=0 and exactly normal at k=1
        TextMotion.entries.forEach { mo ->
            val m = com.dk.videoeditor.engine.render.TextRenderer.Motion()
            R.apply(m, mo, 1f, false, 1080, 1920, 5000)
            assertEquals("$mo alpha", 1f, m.alpha, 1e-3f); assertEquals("$mo scale", 1f, m.scale, 1e-3f)
            assertEquals("$mo dx", 0f, m.dx, 1e-2f); assertEquals("$mo dy", 0f, m.dy, 1e-2f)
        }
        // short text: in + out are squeezed to fit
        val (kin, _) = R.phase(tx.style, 100, 600)
        assertTrue(kin != null && kin > 0.1f)
        // old projects keep their animation
        assertEquals(TextMotion.POP, TextStyle(anim = TextAnim.POP).inMotion)
        assertTrue(TextStyle(loop = TextLoop.PULSE).isAnimated)
    }

    @Test fun duckedRangesForFlow() {
        val r = com.dk.videoeditor.ui.timeline.duckedRanges(listOf(GainKey(0, 1f), GainKey(4000, 1f), GainKey(4150, 0.25f), GainKey(9000, 0.25f), GainKey(9400, 1f)))
        assertEquals(listOf(4150L to 9400L), r)
    }

    @Test fun exportBitrateKeepsQuality() {
        val q = com.dk.videoeditor.engine.media3.ExportQuality
        val fhd30 = q.bitrateFor(Resolution.FHD, 1920, 1080, 30.0)
        assertEquals(Resolution.FHD.bitrate, fhd30)
        assertTrue(q.bitrateFor(Resolution.FHD, 1920, 1080, 60.0) > fhd30)
        assertTrue(q.bitrateFor(Resolution.K4, 3840, 2160, 30.0) >= Resolution.K4.bitrate)
    }
}
