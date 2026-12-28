package com.dk.videoeditor

import com.dk.videoeditor.editor.CloudTemplates
import com.dk.videoeditor.editor.EDIT_TEMPLATES
import com.dk.videoeditor.editor.EditTemplate
import com.dk.videoeditor.editor.TemplateEngine
import com.dk.videoeditor.editor.TemplateOptions
import com.dk.videoeditor.engine.opengl.FilterPresets
import com.dk.videoeditor.model.*
import com.dk.videoeditor.ui.sheets.CINEMATIC_PRESETS
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The Pro Template Factory JSON in the repo (templates/) must load and map onto the app. */
class CloudTemplatesTest {
    private val dir = listOf(File("../templates"), File("templates")).first { File(it, "templates_index.json").exists() }
    private fun read(name: String): String? = File(dir, name).takeIf { it.exists() }?.readText()

    @Test fun allCloudTemplatesLoad() {
        val (cats, list) = CloudTemplates.parse(::read)
        assertEquals(10, cats.size)
        // index: 500 = templates already in the app (only referenced) + new cloud ones
        val index = read("templates_index.json")!!
        assertEquals(500, Regex("\"source\": \"(builtin|cloud)\"").findAll(index).count())
        assertEquals(Regex("\"source\": \"cloud\"").findAll(index).count(), list.size)
        Regex("\"id\": \"([a-z0-9_]+)\",\\s*\"category\": \"[a-z0-9_]+\",\\s*\"source\": \"builtin\"").findAll(index).forEach { m ->
            assertTrue(m.groupValues[1], EDIT_TEMPLATES.any { it.id == m.groupValues[1] })
        }
        assertEquals(list.size, list.map { it.id }.toSet().size)
        assertTrue(list.none { c -> EDIT_TEMPLATES.any { it.id == c.id } })
        val filters = FilterPresets.all.map { it.id }.toSet()
        val presets = CINEMATIC_PRESETS.map { it.id }.toSet()
        list.forEach { t ->
            assertTrue(t.id, t.pro)
            assertTrue(t.id, t.filter in filters)
            assertTrue(t.id, t.category in cats)
            assertTrue(t.id, t.transitions.size >= 2)
            assertTrue(t.id, t.easing == TransitionEasing.EXPO_OUT || t.easing == TransitionEasing.QUART_IN_OUT)
            t.title?.let { assertTrue(t.id, it in presets) }
            t.end?.let { assertTrue(t.id, it in presets) }
            assertTrue(t.id, t.videoPush <= 0.06f + 1e-4f)
        }
        // face categories: retouch + brightness, talking head also ducks the music to 18 %
        val talk = list.filter { it.id.startsWith("pro_talking") }
        assertTrue(talk.isNotEmpty())
        talk.forEach { assertTrue(it.faceRetouch in 0.25f..0.32f); assertEquals(0.08f, it.brightness, 1e-4f); assertEquals(0.18f, it.duckBgm, 1e-4f) }
        assertTrue(list.any { it.rampFast == 2f && it.rampSlow == 0.4f })
    }

    @Test fun cloudTemplateBuildsAProject() {
        val (_, list) = CloudTemplates.parse(::read)
        val v = VideoClip(uri = "a.mp4", sourceDurationMs = 20_000)
        val v2 = VideoClip(uri = "b.mp4", sourceDurationMs = 8_000)
        val m = AudioClip(uri = "s.mp3", name = "song", startMs = 0, sourceDurationMs = 60_000, beats = (1..100).map { it * 500L })
        val base = Project(clips = listOf(v, v2, v.copy(id = "c3")), audio = listOf(m))
        fun build(t: EditTemplate) = TemplateEngine.build(base, t, TemplateOptions(), t.effectIds.toSet(), emptyMap())
        val talk = list.first { it.id.startsWith("pro_talking") }
        val p = build(talk)
        assertTrue(p.adjustments.any { it.effectId == EditTemplate.FACE_FX })
        p.clips.forEach { assertEquals(0.08f, it.grade.brightness, 1e-4f) }
        assertTrue(p.clips.dropLast(1).all { it.transitionEasing == talk.easing })
        val ramp = list.first { it.rampFast > 0f }
        val r = build(ramp)
        assertEquals(2f, r.clips[0].speed, 1e-4f)
        assertEquals(0.4f, r.clips[1].speed, 1e-4f)
    }

    @Test fun cartoonStoryTemplates() {
        val (_, list) = CloudTemplates.parse(::read)
        val toon = list.filter { it.id.startsWith("pro_cartoon") }
        assertEquals(50, toon.size)
        val clean = setOf("toon_2d_clean", "toon_3d_soft", "anime_clean", "storybook_paint", "comic_ink_clean", "crayon_kids", "clay_soft", "paper_cut_clean")
        toon.forEach { t ->
            assertTrue(t.id, t.wholeFx in clean)
            assertTrue(t.id, t.wholeK in 0.8f..1f)
            assertTrue(t.id, t.cardFx)
            assertEquals(t.id, "दृश्य", t.sceneLabel)
            assertEquals(t.id, "notosansdevanagari", t.fontId)
        }
        val v = VideoClip(uri = "a.mp4", sourceDurationMs = 20_000)
        val base = Project(clips = listOf(v, v.copy(id = "c2"), v.copy(id = "c3"), v.copy(id = "c4")))
        val t = toon.first()
        val p = TemplateEngine.build(base, t, TemplateOptions(), t.effectIds.toSet(), emptyMap())
        assertEquals(t.wholeK, p.adjustments.first { it.effectId == t.wholeFx }.intensity, 1e-4f)
        val labels = p.texts.filter { it.text.startsWith("दृश्य ") }
        assertTrue(labels.isNotEmpty())
        assertEquals("दृश्य 2", labels.first().text)
        // labels never sit on top of the end card (the moral)
        val endText = p.texts.first { it.text.startsWith("कहानी की सीख") || it.text.startsWith("शुभ रात्रि") }
        assertTrue(labels.all { it.startMs + it.durationMs <= endText.startMs })
    }

    @Test fun bezierEasing() {
        assertEquals(0f, TransitionEasing.EXPO_OUT.apply(0f), 1e-4f)
        assertEquals(1f, TransitionEasing.EXPO_OUT.apply(1f), 1e-4f)
        // easeOutExpo is far ahead at the start, easeInOutQuart is symmetric
        assertTrue(TransitionEasing.EXPO_OUT.apply(0.2f) > 0.6f)
        assertEquals(0.5f, TransitionEasing.QUART_IN_OUT.apply(0.5f), 0.01f)
        assertTrue(TransitionEasing.QUART_IN_OUT.apply(0.15f) < 0.05f)
        var last = 0f
        for (i in 0..100) { val y = TransitionEasing.QUART_IN_OUT.apply(i / 100f); assertTrue(y >= last - 1e-4f); last = y }
    }
}
