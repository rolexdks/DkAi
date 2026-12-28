package com.dk.videoeditor.engine.audio

import com.dk.videoeditor.model.TransitionType
import com.dk.videoeditor.model.TransitionType.*

/**
 * Which sound fits which transition (names from the bundled sound library), plus a few background
 * music tracks that match the mood of the edit. Shown as a small suggestion row in the Transition panel.
 */
object TransitionSounds {
    /** Exact SFX names (sounds_catalog.json), best first. */
    fun sfxNames(t: TransitionType): List<String> {
        val own = when (t) {
            ZOOM_IN, CROSS_ZOOM, VELOCITY, FLY_THROUGH -> listOf("Zoom In", "Dramatic Zoom")
            ZOOM_OUT -> listOf("Zoom Out", "Reverse Whoosh (suck in)")
            SPIN, SPIN_BLUR, SWIRL, MIRROR_FLIP -> listOf("Spin Transition", "Double Whoosh")
            FLASH, FLASH_ZOOM, OVEREXPOSE, STROBE -> listOf("Flash Cut", "Whoosh + Impact")
            WHIP_LEFT, SLIDE_LEFT, COVER, UNCOVER -> listOf("Swipe Left (stereo)", "Quick Whoosh")
            WHIP_RIGHT, SLIDE_RIGHT -> listOf("Swipe Right (stereo)", "Quick Whoosh")
            WHIP_UP, SLIDE_UP, SWIPE_BOUNCE -> listOf("Slide Whistle Up", "Airy Whoosh")
            SLIDE_DOWN, BOUNCE -> listOf("Slide Whistle Down", "Boing (spring)")
            HEART, HEART_BURST -> listOf("Sparkle", "Fairy Dust")
            STAR, SPARKLE, RAINBOW_LEAK -> listOf("Fantasy Sparkle", "Shimmer")
            BUBBLES -> listOf("Bubble Pops (chain)", "Bubbles Stream")
            PAINT_SPLASH, INK -> listOf("Splat", "Plop")
            CLOUD_PUFF, COMIC_BURST -> listOf("Magic Poof", "Cartoon Punch (pow)")
            POP, SQUARES, HALFTONE -> listOf("Big Pop", "Small Pop")
            STOMP -> listOf("Heavy Stomp", "Body Fall")
            SHAKE_ZOOM -> listOf("Bass Boom (meme)", "Whoosh + Impact")
            OBJECT_PASS -> listOf("Heavy Whoosh", "Slow Whoosh")
            VHS_REWIND -> listOf("Vinyl Rewind", "Tape Stop")
            SIGNAL, DATAMOSH -> listOf("Glitch Transition", "Censor Bleep")
            FILM_ROLL, FILM_BURN -> listOf("Film Projector Roll", "Trailer Boom")
            PAGE_CURL, FLIP, FLIP_3D, FLIP_V, TILES_FLIP -> listOf("Digital Swipe", "Airy Whoosh")
            CUBE, CUBE_V, CAROUSEL_3D, DOOR_3D, SWING_3D -> listOf("Whoom Bass", "Heavy Whoosh")
            STAR_IRIS -> listOf("Cartoon Twinkle", "Zip Away")
            SPEED_LINES -> listOf("Dramatic Zoom", "Whoosh + Impact")
            POLKA_DOTS -> listOf("Bubble Pops (chain)", "Small Pop")
            CARTOON_SMEAR -> listOf("Zip Away", "Quick Whoosh")
            LIGHTNING -> listOf("Thunder Boom", "Thunder Roll")
            ROLL_3D, PANELS_3D, POP_OUT_3D -> listOf("Whoom Bass", "Spin Transition")
            ANAMORPHIC, SUN_BURST -> listOf("Logo Reveal Shimmer", "Short Riser")
            SPOTLIGHT -> listOf("Power Down", "Power Up")
            FIREWORK -> listOf("Fireworks", "Confetti Popper")
            RGB_SHAKE, SCANLINE_GLITCH, GLITCH_ZOOM -> listOf("Glitch Transition", "Laser Shot")
            CRT_OFF -> listOf("Power Down", "Tape Stop")
            CRASH_ZOOM, INFINITE_ZOOM, PERSPECTIVE_ZOOM -> listOf("Dramatic Zoom", "Zoom In")
            CAMERA_IMPACT, CAMERA_SHAKE -> listOf("Whoosh + Impact", "Punch")
            SPIN_CCW, SPIN_180, SPIN_360 -> listOf("Spin Transition", "Double Whoosh")
            WHIP_DOWN, FAST_SLIDE, PUSH, OFFSET_SLIDE -> listOf("Quick Whoosh", "Swipe Left (stereo)")
            FIRE_BURN -> listOf("Campfire Crackle", "Heavy Whoosh")
            PAPER_BURN, TORN_PAPER, ORIGAMI -> listOf("Paper Rustle", "Airy Whoosh")
            SHATTER -> listOf("Glass Break", "Whoosh + Impact")
            SMOKE_WIPE -> listOf("Real Wind", "Slow Whoosh")
            CURTAIN -> listOf("Logo Reveal Shimmer", "Slow Whoosh")
            INK_DROP, BRUSH_STROKE -> listOf("Splat", "Plop")
            COLOR_FLASH, NEON_FLASH, GLARE, SUN_FLARE_CUT -> listOf("Flash Cut", "Shimmer")
            RGB_SPLIT, CHROMATIC_SHIFT, VHS_DISTORT -> listOf("Glitch Transition", "Tape Stop")
            SPEED_RAMP -> listOf("Sub Drop", "Whoosh + Impact")
            SPLIT_OPEN, SPLIT_CLOSE, V_SLICE, H_SLICE, MULTI_PANEL -> listOf("Digital Swipe", "Camera Shutter")
            else -> emptyList()
        }
        val byGroup = when (t.group) {
            "ब्लर" -> listOf("Quick Whoosh", "Airy Whoosh", "Double Whoosh", "Slow Whoosh")
            "ग्लिच" -> listOf("Glitch Transition", "Digital Swipe", "Tape Stop", "Record Scratch")
            "लाइट" -> listOf("Flash Cut", "Logo Reveal Shimmer", "Short Riser", "Shimmer")
            "कार्टून" -> listOf("Magic Poof", "Boing (spring)", "Cartoon Twinkle", "Zip Away")
            "2D" -> listOf("Digital Swipe", "Pop-up Text", "Quick Whoosh", "Small Pop")
            "3D" -> listOf("Spin Transition", "Whoom Bass", "Heavy Whoosh", "Double Whoosh")
            "ट्रेंडिंग" -> listOf("Dramatic Zoom", "Whoosh + Impact", "Sub Drop", "Bass Boom (meme)")
            "कैमरा" -> listOf("Whoosh + Impact", "Dramatic Zoom", "Quick Whoosh", "Heavy Whoosh")
            "सोशल" -> listOf("Digital Swipe", "Camera Shutter", "Quick Whoosh", "Small Pop")
            "सिनेमैटिक" -> listOf("Trailer Boom", "Braam Horn", "Long Tension Riser", "Film Projector Roll")
            else -> listOf("Airy Whoosh", "Quick Whoosh", "Short Riser", "Reverse Cymbal")
        }
        return (own + byGroup).distinct().take(5)
    }

    /** Music sections that fit the mood of this transition, best first. */
    fun musicCats(t: TransitionType): List<String> = when {
        t == HEART || t == HEART_BURST || t == DREAM || t == LUMA -> listOf("Romantic & Wedding", "Calm & Background")
        t.group == "कार्टून" || t.group == "2D" -> listOf("Cartoon & Funny", "Vlog & Happy")
        t.group == "ग्लिच" || t.group == "ट्रेंडिंग" || t.group == "सोशल" -> listOf("Lo-fi & Electronic", "Vlog & Happy")
        t.group == "सिनेमैटिक" || t.group == "3D" || t.group == "लाइट" || t.group == "कैमरा" -> listOf("Cinematic & Epic", "Fact & Documentary")
        else -> listOf("Vlog & Happy", "Calm & Background")
    }

    fun sfxFor(c: SoundCatalog, t: TransitionType): List<SoundInfo> =
        sfxNames(t).mapNotNull { n -> c.sfx.firstOrNull { it.name == n } }

    /**
     * Background music for this edit: tracks of the matching sections, long enough for the video when possible;
     * the pick changes per project (seed) so not every video gets the same song.
     */
    fun musicFor(c: SoundCatalog, t: TransitionType, videoMs: Long, seed: Int, n: Int = 3): List<SoundInfo> {
        val out = ArrayList<SoundInfo>()
        for (cat in musicCats(t)) {
            val pool = c.music.filter { it.inCategory(cat) }
            val long = pool.filter { it.durMs >= videoMs }.ifEmpty { pool }
            val k = if (long.isEmpty()) 0 else Math.floorMod(seed, long.size)
            out += (long.drop(k) + long.take(k)).filter { it !in out }.take(if (out.isEmpty()) 2 else 1)
            if (out.size >= n) break
        }
        return out.take(n)
    }
}
