package com.dk.videoeditor

import com.dk.videoeditor.editor.EDIT_TEMPLATES
import com.dk.videoeditor.editor.TemplateEngine
import com.dk.videoeditor.editor.TemplateOptions
import com.dk.videoeditor.model.AudioClip
import com.dk.videoeditor.model.Project
import com.dk.videoeditor.model.VideoClip
import com.dk.videoeditor.ui.sheets.CINEMATIC_CATEGORIES
import com.dk.videoeditor.ui.sheets.CINEMATIC_PRESETS
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class TrendingContentTest {
    private fun catalogIds(): Set<String> {
        val f = listOf(File("../effects/catalog.json"), File("effects/catalog.json")).first { it.exists() }
        return Regex("\"id\": \"([a-z0-9_]+)\"").findAll(f.readText()).map { it.groupValues[1] }.toSet()
    }

    @Test fun cinematicTitlesAreMoreThan500AndUnique() {
        assertTrue("${CINEMATIC_PRESETS.size}", CINEMATIC_PRESETS.size >= 500)
        assertEquals(CINEMATIC_PRESETS.size, CINEMATIC_PRESETS.map { it.id }.toSet().size)
        // every chip has titles, wedding has plenty
        CINEMATIC_CATEGORIES.filter { it != "सभी" && it != "क्लासिक" }.forEach { c -> assertTrue(c, CINEMATIC_PRESETS.any { c in it.tags }) }
        assertTrue(CINEMATIC_PRESETS.count { "शादी / वेडिंग" in it.tags } >= 100)
        // no two presets of one look share the same recipe name
        CINEMATIC_PRESETS.groupBy { it.name.substringBefore(" · ") }.values.forEach { g -> assertEquals(g.size, g.map { it.name }.toSet().size) }
        // old ids used by templates still exist
        listOf("c0_0", "c3_4", "c31_4", "c32_0", "c111_4").forEach { id -> assertTrue(id, CINEMATIC_PRESETS.any { it.id == id }) }
    }

    @Test fun templateEffectsExistInTheDownloadCatalog() {
        val ids = catalogIds()
        assertTrue(ids.size >= 300)
        listOf("dslr_portrait", "lens_blur", "bokeh_night", "tilt_shift_dslr", "rack_focus", "body_dslr", "pro_mist", "heavy_hd").forEach { assertTrue(it, it in ids) }
        EDIT_TEMPLATES.forEach { t -> t.effectIds.forEach { assertTrue("${t.id}: $it", it in ids) } }
    }

    @Test fun slowMoTemplatesSlowVideoButNotPhotos() {
        val t = TemplateEngine.byId("sm_viral")!!
        val base = Project(
            clips = listOf(VideoClip(uri = "a.mp4", sourceDurationMs = 20_000), VideoClip(uri = "p.jpg", isPhoto = true, hasAudio = false, sourceDurationMs = 3000)),
            audio = listOf(AudioClip(uri = "s.mp3", name = "song", startMs = 0, sourceDurationMs = 60_000)),
        )
        val p = TemplateEngine.build(base, t, TemplateOptions(), t.effectIds.toSet(), emptyMap())
        assertEquals(0.5f, p.clips[0].speed, 0.001f)
        assertEquals(1f, p.clips[1].speed, 0.001f)
        assertTrue(EDIT_TEMPLATES.size >= 80)
    }
}
