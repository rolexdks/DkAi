package com.dk.videoeditor

import com.dk.videoeditor.engine.opengl.AutoGrade
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.random.Random

class AutoGradeTest {
    /** A scene: random textures with brightness [lo]..[hi] and colour cast (cr, cg, cb). */
    private fun scene(lo: Float, hi: Float, cr: Float, cg: Float, cb: Float, satK: Float = 1f, seed: Int = 1): FloatArray {
        val rnd = Random(seed)
        val out = FloatArray(6000 * 3)
        for (i in 0 until 6000) {
            val l = lo + (hi - lo) * rnd.nextFloat()
            val hue = rnd.nextFloat()
            val s = rnd.nextFloat() * 0.5f * satK
            fun ch(k: Float): Float { val p = abs(((hue + k) % 1f) * 6f - 3f); return l * (1f + ((p - 1f).coerceIn(0f, 1f) - 1f) * s) }
            out[i * 3] = (ch(1f) * cr).coerceIn(0f, 1f); out[i * 3 + 1] = (ch(2f / 3f) * cg).coerceIn(0f, 1f); out[i * 3 + 2] = (ch(1f / 3f) * cb).coerceIn(0f, 1f)
        }
        return out
    }

    @Test fun darkFlatBlueVideoGetsBrighterWarmerAndPunchier() {
        val px = scene(0.08f, 0.38f, 0.85f, 0.95f, 1.15f, 0.5f)
        val before = AutoGrade.stats(px)
        val g = AutoGrade.compute(px)
        val after = AutoGrade.stats(AutoGrade.graded(g, px))
        println("dark: $g\n before=$before\n after=$after")
        assertTrue("exposure up", g.exposure > 5)
        assertTrue("warmer", g.temperature > 3)
        assertTrue("brighter median", after.p50 > before.p50 + 0.05f)
        assertTrue("more spread", after.std > before.std)
        assertTrue("cast reduced", abs(after.castRB) < abs(before.castRB))
        assertTrue("more colour", after.sat > before.sat)
        assertTrue("no heavy clipping", after.clip < 0.05f)
    }

    @Test fun overexposedWarmVideoIsPulledBack() {
        val px = scene(0.45f, 1.0f, 1.12f, 1.0f, 0.82f)
        val before = AutoGrade.stats(px)
        val g = AutoGrade.compute(px)
        val after = AutoGrade.stats(AutoGrade.graded(g, px))
        println("bright: $g\n before=$before\n after=$after")
        assertTrue("exposure down", g.exposure < 0 || g.highlights < 0)
        assertTrue("cooler", g.temperature < -3)
        assertTrue("less clipping", after.clip <= before.clip)
        assertTrue("median lower", after.p50 < before.p50)
    }

    @Test fun balancedVideoChangesLittle() {
        val px = scene(0.02f, 0.97f, 1f, 1f, 1f)
        val g = AutoGrade.compute(px)
        println("balanced: $g")
        assertTrue(abs(g.exposure) < 12 && abs(g.temperature) < 6 && abs(g.tint) < 6 && abs(g.contrast) < 15)
    }
}
