package com.dk.videoeditor

import com.dk.videoeditor.engine.audio.SoundCatalog
import com.dk.videoeditor.engine.audio.TransitionSounds
import com.dk.videoeditor.model.TransitionType
import kotlinx.serialization.json.Json
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Every transition suggests sounds that really exist in the bundled library (no empty / broken suggestion). */
class TransitionSoundsTest {
    private val c = Json { ignoreUnknownKeys = true }.decodeFromString(SoundCatalog.serializer(), File("src/main/assets/sounds_catalog.json").readText())

    @Test fun everyTransitionHasRealSuggestions() {
        val names = c.sfx.map { it.name }.toSet()
        for (t in TransitionType.entries) {
            if (t == TransitionType.NONE) continue
            for (n in TransitionSounds.sfxNames(t)) assertTrue("$t: SFX \"$n\" not in catalog", n in names)
            assertTrue("$t: needs >= 2 SFX", TransitionSounds.sfxFor(c, t).size >= 2)
            for (m in TransitionSounds.musicCats(t)) assertTrue("$t: music section \"$m\"", m in c.musicCategories)
            val music = TransitionSounds.musicFor(c, t, 30_000, t.ordinal)
            assertTrue("$t: needs music", music.size >= 2)
            assertTrue("$t: music unique", music.map { it.id }.toSet().size == music.size)
        }
    }
}
