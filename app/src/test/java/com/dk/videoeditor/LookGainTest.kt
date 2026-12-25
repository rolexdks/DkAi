package com.dk.videoeditor

import com.dk.videoeditor.engine.opengl.FilterPresets
import com.dk.videoeditor.engine.opengl.LookGain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LookGainTest {
    @Test fun everyFilterIsClearlyVisible() {
        val rows = ArrayList<String>()
        FilterPresets.all.filter { it.id != "none" }.forEach { f ->
            val before = LookGain.strength(f.grade)
            val g = LookGain.gain(f.grade)
            val after = LookGain.strength(LookGain.look(f.grade, 1f))
            rows += "%-18s %.3f x%.2f -> %.3f".format(f.id, before, g, after)
            assertTrue("${f.id} gain $g", g in 1f..LookGain.MAX_GAIN)
            // boosted to the target (or as far as the cap allows); never weaker than before
            assertTrue("${f.id} $before -> $after", after >= before - 1e-3f)
            if (g < LookGain.MAX_GAIN - 0.01f && g > 1.01f) assertTrue("${f.id} reached $after", after > LookGain.TARGET * 0.6f)
            assertTrue("${f.id} too strong: $after", after < 0.3f)
        }
        println(rows.joinToString("\n"))
    }

    @Test fun halfStrengthIsWeakerThanFull() {
        val f = FilterPresets.byId("warm").grade
        assertTrue(LookGain.strength(LookGain.look(f, 0.5f)) < LookGain.strength(LookGain.look(f, 1f)))
        assertTrue(LookGain.look(f, 0f).isIdentity)
    }

    @Test fun hdCategory() {
        val hd = FilterPresets.inCategory("hd").filter { it.id != "none" }
        assertTrue(hd.size >= 15)
        assertEquals(FilterPresets.all.size, FilterPresets.all.map { it.id }.toSet().size)
        assertTrue(FilterPresets.categories.any { it.first == "hd" })
    }
}
