package com.dk.videoeditor

import com.dk.videoeditor.model.ClipAnimation
import com.dk.videoeditor.model.ClipAnimator
import com.dk.videoeditor.model.ClipCombo
import com.dk.videoeditor.model.ClipMotion
import com.dk.videoeditor.model.Transform
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipAnimTest {
    private val base = Transform()

    @Test fun noneLeavesPoseUntouched() {
        val (t, o) = ClipAnimator.apply(ClipAnimation(), base, 0.8f, 500, 3000)
        assertEquals(base, t); assertEquals(0.8f, o, 1e-6f)
    }

    @Test fun everyMotionStartsAwayAndEndsAtRest() {
        for (m in ClipMotion.entries) {
            val rest = ClipAnimator.pose(m, 1f)
            assertEquals("$m dx", 0f, rest[0], 0.02f); assertEquals("$m dy", 0f, rest[1], 0.02f)
            assertEquals("$m scale", 1f, rest[2], 0.03f); assertEquals("$m rot", 0f, rest[3], 1f)
            assertEquals("$m alpha", 1f, rest[4], 0.01f)
            for (i in 0..20) ClipAnimator.pose(m, i / 20f).forEach { assertTrue("$m finite", it.isFinite()) }
        }
    }

    @Test fun fadeInAndOut() {
        val a = ClipAnimation(inMotion = ClipMotion.FADE, inMs = 500, outMotion = ClipMotion.FADE, outMs = 500)
        assertEquals(0f, ClipAnimator.apply(a, base, 1f, 0, 3000).second, 0.01f)
        assertEquals(1f, ClipAnimator.apply(a, base, 1f, 1500, 3000).second, 0.01f)
        assertEquals(0f, ClipAnimator.apply(a, base, 1f, 3000, 3000).second, 0.01f)
    }

    @Test fun slideLeftComesFromOffScreen() {
        val a = ClipAnimation(inMotion = ClipMotion.SLIDE_LEFT, inMs = 600)
        assertTrue(ClipAnimator.apply(a, base, 1f, 0, 3000).first.x < -0.4f)
        assertEquals(0.5f, ClipAnimator.apply(a, base, 1f, 600, 3000).first.x, 0.01f)
    }

    @Test fun inAndOutFitShortClips() {
        val a = ClipAnimation(inMotion = ClipMotion.ZOOM_IN, inMs = 2000, outMotion = ClipMotion.ZOOM_OUT, outMs = 2000)
        for (t in 0..800L step 50) {
            val (tr, o) = ClipAnimator.apply(a, base, 1f, t, 800)
            assertTrue(tr.scale.isFinite() && tr.scale > 0f); assertTrue(o in 0f..1f)
        }
    }

    @Test fun combosStayGentle() {
        for (c in ClipCombo.entries) for (t in 0..5000L step 37) {
            val p = ClipAnimator.combo(c, t, 1200, 1f)
            assertTrue("$c scale", p[2] in 0.95f..1.12f); assertTrue("$c rot", kotlin.math.abs(p[3]) <= 8f)
            assertTrue("$c move", kotlin.math.abs(p[0]) <= 0.05f && kotlin.math.abs(p[1]) <= 0.05f)
        }
    }
}
