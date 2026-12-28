package com.dk.videoeditor

import com.dk.videoeditor.engine.audio.SoundCatalog
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SoundCatalogTest {
    private val c = Json { ignoreUnknownKeys = true }.decodeFromString(SoundCatalog.serializer(), File("src/main/assets/sounds_catalog.json").readText())

    @Test fun bigAndUnique() {
        assertTrue(c.sfx.size >= 250); assertTrue(c.music.size >= 200)
        val all = c.sfx + c.music
        assertEquals(all.size, all.map { it.id }.toSet().size)
        assertEquals("duplicate SFX names", c.sfx.size, c.sfx.map { it.name.lowercase() }.toSet().size)
        assertEquals("duplicate music names", c.music.size, c.music.map { it.name.lowercase() + it.cat }.toSet().size)
    }

    @Test fun onlyFreeLicencesAndDirectLinks() {
        for (s in c.sfx + c.music) {
            assertTrue("${s.id} licence ${s.license}", s.license.startsWith("CC0") || s.license.startsWith("Public domain"))
            assertTrue("${s.id} no query in url", '?' !in s.url)
            if (s.id.startsWith("fpd_")) assertTrue(s.url.startsWith("https://archive.org/download/freepd/"))
            if (s.id.startsWith("dk_")) assertTrue(File("../sounds/sfx/${s.id}.m4a").exists())
            assertTrue("${s.id} duration", s.durMs > 0)
        }
        for (cat in c.sfxCategories) assertTrue(cat, c.sfx.any { it.inCategory(cat) })
    }
}
