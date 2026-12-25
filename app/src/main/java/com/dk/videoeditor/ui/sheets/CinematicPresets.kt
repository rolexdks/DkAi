package com.dk.videoeditor.ui.sheets

import com.dk.videoeditor.model.TextBg
import com.dk.videoeditor.model.TextLight
import com.dk.videoeditor.model.TextLoop
import com.dk.videoeditor.model.TextMotion
import com.dk.videoeditor.model.TextStyle

/**
 * 160 ready-made cinematic titles. Each one = a "look" (font, colours, 3D, outline, glow)
 * + a "recipe" (In / Out motion, loop and a light animation). Every look gets 5 different
 * recipes, so no two presets look or move the same. Fonts download on first use.
 */
class CinematicPreset(val id: String, val name: String, val category: String, val previewFont: String, val style: (TextStyle) -> TextStyle)

private class Look(
    val name: String, val font: String, val accent: Int,
    val f: TextStyle.() -> TextStyle,
)

private class Recipe(
    val name: String, val cat: String,
    val inM: TextMotion, val outM: TextMotion, val loop: TextLoop, val light: TextLight,
    val inMs: Int, val outMs: Int, val lightColor: Int? = null, val speed: Float = 1f,
)

/** Category chips of the Cinematic tab (Hindi). */
val CINEMATIC_CATEGORIES = listOf("सभी", "लाइट शाइन", "फ्लेयर / स्पॉट", "ग्लो / नियॉन", "धमाकेदार", "सॉफ्ट / ड्रीमी", "क्लासिक")

private val RECIPES = listOf(
    Recipe("लाइट स्वीप", "लाइट शाइन", TextMotion.FOCUS_PULL, TextMotion.FADE, TextLoop.NONE, TextLight.SWEEP, 1200, 700),
    Recipe("गोल्डन शाइन", "लाइट शाइन", TextMotion.EPIC_RISE, TextMotion.FADE, TextLoop.NONE, TextLight.GOLD_SHINE, 1400, 800, 0xFFFFE08A.toInt()),
    Recipe("लेंस फ्लेयर", "फ्लेयर / स्पॉट", TextMotion.TRACK_IN, TextMotion.BLUR, TextLoop.NONE, TextLight.FLARE, 1500, 700, 0xFFBFE6FF.toInt()),
    Recipe("स्पॉटलाइट", "फ्लेयर / स्पॉट", TextMotion.FADE, TextMotion.FADE, TextLoop.NONE, TextLight.SPOT, 900, 700, 0xFFFFF3D6.toInt()),
    Recipe("नियॉन ऑन", "ग्लो / नियॉन", TextMotion.FLICKER, TextMotion.FLICKER, TextLoop.NONE, TextLight.NEON_ON, 900, 600),
    Recipe("बैकलाइट", "फ्लेयर / स्पॉट", TextMotion.BLOOM, TextMotion.FADE, TextLoop.NONE, TextLight.BACKLIGHT, 1300, 700),
    Recipe("रोशनी की किरणें", "फ्लेयर / स्पॉट", TextMotion.CINEMATIC, TextMotion.FADE, TextLoop.ZOOM, TextLight.RAYS, 1600, 800, 0xFFFFE7B0.toInt()),
    Recipe("लाइट वाइप", "लाइट शाइन", TextMotion.LIGHT_WIPE, TextMotion.LIGHT_WIPE, TextLoop.NONE, TextLight.RIM, 1100, 800),
    Recipe("फ्लैश एंट्री", "धमाकेदार", TextMotion.FLASH_IN, TextMotion.ZOOM_BLUR, TextLoop.NONE, TextLight.GLINT, 700, 500),
    Recipe("हेलो रिंग", "ग्लो / नियॉन", TextMotion.POP, TextMotion.FADE, TextLoop.PULSE, TextLight.HALO, 700, 600),
    Recipe("स्पार्कल", "सॉफ्ट / ड्रीमी", TextMotion.LETTERS, TextMotion.FADE, TextLoop.NONE, TextLight.SPARKLE, 1500, 700, 0xFFFFF6D0.toInt()),
    Recipe("स्कैन लाइन", "लाइट शाइन", TextMotion.CURTAIN, TextMotion.CURTAIN, TextLoop.NONE, TextLight.SCAN, 1000, 700, 0xFF7FF6FF.toInt()),
    Recipe("लाइट लीक", "सॉफ्ट / ड्रीमी", TextMotion.FADE, TextMotion.FADE, TextLoop.FLOAT, TextLight.LEAK, 1500, 900),
    Recipe("ग्लो पल्स", "ग्लो / नियॉन", TextMotion.ZOOM_IN, TextMotion.FADE, TextLoop.BREATHE, TextLight.GLOW_PULSE, 900, 700),
    Recipe("आग की लौ", "ग्लो / नियॉन", TextMotion.RISE, TextMotion.FADE, TextLoop.NONE, TextLight.FIRE, 1000, 700),
    Recipe("बिजली", "धमाकेदार", TextMotion.CHROMA, TextMotion.GLITCH, TextLoop.NONE, TextLight.ELECTRIC, 700, 500, 0xFF4FC3FF.toInt()),
    Recipe("स्लैम", "धमाकेदार", TextMotion.SLAM, TextMotion.ZOOM_OUT, TextLoop.NONE, TextLight.STROBE, 800, 500),
    Recipe("ट्रेलर", "लाइट शाइन", TextMotion.TRACK_IN, TextMotion.CINEMATIC, TextLoop.ZOOM, TextLight.SWEEP, 1800, 900, 0xFFFFFFFF.toInt(), 0.7f),
    Recipe("रिम लाइट", "लाइट शाइन", TextMotion.UNFOLD, TextMotion.FADE, TextLoop.SWING3D, TextLight.RIM, 900, 700),
    Recipe("ड्रीम ब्लूम", "सॉफ्ट / ड्रीमी", TextMotion.BLOOM, TextMotion.BLUR, TextLoop.FLOAT, TextLight.GLOW_PULSE, 1600, 900, 0xFFFFD1F0.toInt(), 0.6f),
)

private const val WHITE = 0xFFFFFFFF.toInt()
private const val BLACK = 0xFF000000.toInt()

private val LOOKS = listOf(
    Look("हॉलीवुड", "cinzel", WHITE) { copy(color = WHITE, caps = true, bold = true, letterSpacing = 0.3f, shadowAlpha = 0.6f, shadowBlur = 0.5f, shadowDistance = 0.05f) },
    Look("गोल्ड एपिक", "cinzeldeco", 0xFFFFE08A.toInt()) { copy(bg = TextBg.GOLD, caps = true, letterSpacing = 0.12f) },
    Look("क्रोम मेटल", "orbitron", 0xFFDDEBFF.toInt()) { copy(bg = TextBg.CHROME, caps = true, letterSpacing = 0.1f) },
    Look("ट्रेलर सिल्वर", "anton", WHITE) { copy(color = WHITE, gradientColor = 0xFF9AA4AE.toInt(), caps = true, letterSpacing = 0.12f, shadowAlpha = 0.7f) },
    Look("नियॉन पिंक", "righteous", 0xFFFF3FA4.toInt()) { copy(color = 0xFFFFE6F4.toInt(), bg = TextBg.NEON, bgColor = 0xFFFF3FA4.toInt()) },
    Look("नियॉन ब्लू", "audiowide", 0xFF00E5FF.toInt()) { copy(color = 0xFFE6FDFF.toInt(), bg = TextBg.NEON, bgColor = 0xFF00E5FF.toInt(), caps = true) },
    Look("बॉलीवुड", "yatra", 0xFFFFB347.toInt()) { copy(color = 0xFFFFD54F.toInt(), gradientColor = 0xFFE53935.toInt(), strokeWidth = 0.03f, strokeColor = 0xFF3E0A00.toInt(), shadowAlpha = 0.7f) },
    Look("रॉयल", "playfair", 0xFFE8C66A.toInt()) { copy(color = 0xFFE8C66A.toInt(), italic = true, letterSpacing = 0.04f, shadowAlpha = 0.5f) },
    Look("हीरो 3D", "bebas", 0xFFFF5252.toInt()) { copy(color = 0xFFE50914.toInt(), caps = true, depth3d = 0.45f, depthAngle = 60f, letterSpacing = 0.05f) },
    Look("आइस", "michroma", 0xFF9BE7FF.toInt()) { copy(bg = TextBg.ICE, caps = true, letterSpacing = 0.08f) },
    Look("फायर", "blackops", 0xFFFF8A1E.toInt()) { copy(bg = TextBg.FIRE, caps = true) },
    Look("डार्क थ्रिलर", "bodoni", 0xFFFF3B3B.toInt()) { copy(color = 0xFFE0E0E0.toInt(), caps = true, letterSpacing = 0.45f, shadowAlpha = 0.9f, shadowColor = 0xFF7A0000.toInt(), shadowBlur = 0.8f, shadowDistance = 0f) },
    Look("साइ-फाई", "orbitron", 0xFF7FF6FF.toInt()) { copy(color = 0xFF7FF6FF.toInt(), bg = TextBg.LINES, caps = true, letterSpacing = 0.25f) },
    Look("हॉरर", "nosifer", 0xFFFF1A1A.toInt()) { copy(color = 0xFFD0021B.toInt(), bg = TextBg.GLOW, bgColor = 0xFF5A0000.toInt()) },
    Look("रोमांटिक", "greatvibes", 0xFFFFB6D9.toInt()) { copy(color = 0xFFFFE3F1.toInt(), bg = TextBg.GLOW, bgColor = 0xFFFF69B4.toInt()) },
    Look("देसी टाइटल", "rozha", 0xFFFFB300.toInt()) { copy(color = 0xFFFFC107.toInt(), gradientColor = 0xFFFF5722.toInt(), shadowAlpha = 0.8f, outline2Width = 0.02f, outline2Color = 0xFF2B1200.toInt()) },
    Look("स्टील 3D", "russo", 0xFFE3EAF2.toInt()) { copy(color = 0xFFF2F6FA.toInt(), gradientColor = 0xFF7D8894.toInt(), caps = true, depth3d = 0.35f, depthColor = 0xFF2C3238.toInt()) },
    Look("सनसेट", "kanit", 0xFFFFB86B.toInt()) { copy(color = 0xFFFFE259.toInt(), gradientColor = 0xFFFF2D95.toInt(), bold = true, caps = true, shadowAlpha = 0.5f) },
    Look("मिनिमल", "raleway", WHITE) { copy(color = WHITE, caps = true, letterSpacing = 0.6f) },
    Look("न्यूज़ बार", "oswald", 0xFFFFD60A.toInt()) { copy(color = BLACK, bg = TextBg.BAR, bgColor = 0xFFFFD60A.toInt(), caps = true, letterSpacing = 0.1f) },
    Look("मैट्रिक्स", "sharetechmono", 0xFF39FF14.toInt()) { copy(color = 0xFFB9FFB0.toInt(), bg = TextBg.NEON, bgColor = 0xFF39FF14.toInt()) },
    Look("रेट्रो 80s", "bungee", 0xFFFF2D95.toInt()) { copy(bg = TextBg.RETRO, caps = true) },
    Look("वेस्टर्न", "rye", 0xFFFFC46B.toInt()) { copy(color = 0xFFF4C27A.toInt(), gradientColor = 0xFF8A4B12.toInt(), depth3d = 0.25f, depthColor = 0xFF3A1E06.toInt()) },
    Look("कॉमिक", "bangers", 0xFFFFEB3B.toInt()) { copy(color = 0xFFFFEB3B.toInt(), bg = TextBg.COMIC, bgColor = 0xFFE53935.toInt(), letterSpacing = 0.05f) },
    Look("एलिगेंट", "dmserifdisplay", 0xFFFFF1D6.toInt()) { copy(color = 0xFFFFF1D6.toInt(), letterSpacing = 0.06f, shadowAlpha = 0.45f) },
    Look("हिंदी गोल्ड", "eczar", 0xFFFFE08A.toInt()) { copy(bg = TextBg.GOLD, bold = true) },
    Look("टेक लाइन", "rajdhani", 0xFF00E5FF.toInt()) { copy(color = WHITE, bold = true, caps = true, strokeWidth = 0.025f, strokeColor = 0xFF00B8D4.toInt(), letterSpacing = 0.2f) },
    Look("बर्फ़ीला", "marcellus", 0xFFBDE8FF.toInt()) { copy(color = WHITE, bg = TextBg.GLOW, bgColor = 0xFF4FC3F7.toInt(), caps = true, letterSpacing = 0.2f) },
    Look("रेड कार्पेट", "cormorantgaramond", 0xFFFF6B6B.toInt()) { copy(color = 0xFFFFE0E0.toInt(), gradientColor = 0xFFE53935.toInt(), bold = true, italic = true, shadowAlpha = 0.6f) },
    Look("रेसिंग", "racing", 0xFFFFE600.toInt()) { copy(color = 0xFFFFE600.toInt(), italic = true, caps = true, depth3d = 0.3f, depthAngle = 30f, depthColor = 0xFF8A2E00.toInt()) },
    Look("स्पेस", "syne", 0xFFB388FF.toInt()) { copy(color = 0xFFE9D7FF.toInt(), gradientColor = 0xFF7C4DFF.toInt(), bg = TextBg.GLOW, bgColor = 0xFF651FFF.toInt(), caps = true, letterSpacing = 0.15f) },
    Look("ग्रैफ़िटी", "sedgwickave", 0xFFB6FF3B.toInt()) { copy(color = 0xFFB6FF3B.toInt(), strokeWidth = 0.05f, strokeColor = BLACK, outline2Width = 0.03f, outline2Color = WHITE) },
)

val CINEMATIC_PRESETS: List<CinematicPreset> = buildList {
    LOOKS.forEachIndexed { i, look ->
        for (j in 0 until 5) {
            val r = RECIPES[(i * 7 + j * 4) % RECIPES.size]
            add(CinematicPreset("c${i}_$j", "${look.name} · ${r.name}", r.cat, look.font) { base ->
                look.f(base.copy(
                    fontId = look.font, bg = TextBg.NONE, gradientColor = 0, caps = false, bold = false, italic = false,
                    letterSpacing = 0f, shadowAlpha = 0f, outline2Width = 0f, depth3d = 0f, depthColor = 0, strokeWidth = 0f,
                    shadowColor = BLACK, shadowBlur = 0.25f, shadowDistance = 0.12f, depthAngle = 45f,
                )).copy(
                    animIn = r.inM, animOut = r.outM, inMs = r.inMs, outMs = r.outMs, loop = r.loop,
                    light = r.light, lightColor = r.lightColor ?: look.accent, lightSpeed = r.speed,
                    anim = com.dk.videoeditor.model.TextAnim.NONE,
                )
            })
        }
    }
}
