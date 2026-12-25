package com.dk.videoeditor

import com.dk.videoeditor.editor.EDIT_TEMPLATES
import com.dk.videoeditor.editor.TEMPLATE_CATEGORIES
import com.dk.videoeditor.editor.TemplateEngine
import com.dk.videoeditor.editor.TemplateOptions
import com.dk.videoeditor.engine.opengl.FilterPresets
import com.dk.videoeditor.model.*
import com.dk.videoeditor.ui.sheets.CINEMATIC_PRESETS
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TemplateEngineTest {
    private fun project(): Project {
        val v = VideoClip(uri = "a.mp4", sourceDurationMs = 20_000)
        val v2 = VideoClip(uri = "b.mp4", sourceDurationMs = 8_000)
        val ph = VideoClip(uri = "p.jpg", isPhoto = true, hasAudio = false, sourceDurationMs = 3000)
        val m = AudioClip(uri = "s.mp3", name = "song", startMs = 0, sourceDurationMs = 60_000, beats = (1..100).map { it * 500L })
        return Project(clips = listOf(v, v2, ph), audio = listOf(m))
    }

    @Test fun everyTemplateIsValid() {
        assertTrue(EDIT_TEMPLATES.size >= 50)
        assertEquals(EDIT_TEMPLATES.size, EDIT_TEMPLATES.map { it.id }.toSet().size)
        val filters = FilterPresets.all.map { it.id }.toSet()
        val presets = CINEMATIC_PRESETS.map { it.id }.toSet()
        EDIT_TEMPLATES.forEach { t ->
            assertTrue(t.id, t.filter in filters)
            assertTrue(t.id, t.category in TEMPLATE_CATEGORIES)
            assertTrue(t.id, t.transitions.isNotEmpty())
            t.title?.let { assertTrue(t.id, it in presets) }
            t.end?.let { assertTrue(t.id, it in presets) }
        }
    }

    @Test fun buildCutsOnBeatsAndAddsEverything() {
        val base = project()
        val t = TemplateEngine.byId("c_blockbuster")!!
        val p = TemplateEngine.build(base, t, TemplateOptions(), t.effectIds.toSet(), t.sfxIds.associateWith { "$it.wav" })
        assertEquals(3, p.clips.size)
        p.clips.forEach { assertEquals(t.filter, it.filterId) }
        // shots shortened to the pace and every cut lands on a beat (500 ms grid)
        var at = 0L
        p.clips.dropLast(1).forEach { c ->
            at += c.durationMs
            assertTrue("cut $at", at % 500 == 0L)
            assertTrue(c.durationMs in 1500..4500)
            assertTrue(c.transition != TransitionType.NONE)
            assertTrue(c.transitionMs * 2 <= c.durationMs)
        }
        assertEquals(TransitionType.NONE, p.clips.last().transition)
        assertTrue(p.texts.isNotEmpty())
        assertEquals("THE BEGINNING", p.texts[0].text)
        assertNotNull(p.adjustments.firstOrNull { it.effectId == "cinematic_bars" })
        assertTrue(p.audio.any { it.isSfx })
        // the photo gets Ken Burns motion
        assertEquals(2, p.clips[2].keyframes.size)
    }

    @Test fun optionsAndOfflineAreRespected() {
        val base = project()
        val t = TemplateEngine.byId("t_reel_beat")!!
        val p = TemplateEngine.build(base, t, TemplateOptions(titleText = "मेरी रील", autoCut = false, sound = false), emptySet(), emptyMap())
        assertEquals(base.clips[0].durationMs, p.clips[0].durationMs)
        assertEquals("मेरी रील", p.texts[0].text)
        assertTrue(p.audio.none { it.isSfx })
        assertTrue(p.adjustments.isEmpty())
    }
}
