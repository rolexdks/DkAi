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
class CinematicPreset(
    val id: String, val name: String, val category: String, val previewFont: String,
    val style: (TextStyle) -> TextStyle,
    /** All chips this preset shows under (light category + look group such as wedding / premium). */
    val tags: Set<String> = setOf(category),
)

private class Look(
    val name: String, val font: String, val accent: Int,
    val group: String? = null,
    val f: TextStyle.() -> TextStyle,
)

private class Recipe(
    val name: String, val cat: String,
    val inM: TextMotion, val outM: TextMotion, val loop: TextLoop, val light: TextLight,
    val inMs: Int, val outMs: Int, val lightColor: Int? = null, val speed: Float = 1f,
)

/** Category chips of the Cinematic tab (Hindi). */
val CINEMATIC_CATEGORIES = listOf(
    "सभी", "शादी / वेडिंग", "प्रीमियम / प्रो", "ट्रेलर / मूवी", "लाइटिंग / नियॉन", "देसी / हिंदी",
    "लाइट शाइन", "फ्लेयर / स्पॉट", "ग्लो / नियॉन", "धमाकेदार", "सॉफ्ट / ड्रीमी", "क्लासिक",
)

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

// ---------------------------------------------------------------- more recipes (light + motion)
private val MORE_RECIPES = listOf(
    Recipe("शाही एंट्री", "लाइट शाइन", TextMotion.UNFOLD, TextMotion.FADE, TextLoop.SHIMMER, TextLight.GOLD_SHINE, 1400, 800, 0xFFFFE08A.toInt(), 0.8f),
    Recipe("फूलों सी", "सॉफ्ट / ड्रीमी", TextMotion.BLOOM, TextMotion.FADE, TextLoop.FLOAT, TextLight.SPARKLE, 1500, 900, 0xFFFFD1E8.toInt(), 0.7f),
    Recipe("कैलिग्राफी", "सॉफ्ट / ड्रीमी", TextMotion.WIPE, TextMotion.FADE, TextLoop.NONE, TextLight.GLINT, 1600, 800, 0xFFFFF3D6.toInt()),
    Recipe("दीये की लौ", "ग्लो / नियॉन", TextMotion.FADE, TextMotion.FADE, TextLoop.BREATHE, TextLight.GLOW_PULSE, 1200, 800, 0xFFFFB347.toInt(), 0.6f),
    Recipe("प्रो ट्रैकिंग", "लाइट शाइन", TextMotion.TRACK_IN, TextMotion.FADE, TextLoop.ZOOM, TextLight.SWEEP, 1600, 700, 0xFFFFFFFF.toInt(), 0.8f),
    Recipe("किनेटिक", "धमाकेदार", TextMotion.SLIDE_UP, TextMotion.SLIDE_DOWN, TextLoop.NONE, TextLight.SWEEP, 600, 500),
    Recipe("ग्लिच प्रो", "धमाकेदार", TextMotion.GLITCH, TextMotion.GLITCH, TextLoop.GLITCH, TextLight.SCAN, 700, 500, 0xFF7FF6FF.toInt()),
    Recipe("ट्रेलर हिट", "फ्लेयर / स्पॉट", TextMotion.SLAM, TextMotion.FADE, TextLoop.ZOOM, TextLight.FLARE, 800, 800, 0xFFBFE6FF.toInt()),
    Recipe("इलास्टिक पॉप", "धमाकेदार", TextMotion.ELASTIC, TextMotion.POP, TextLoop.BOUNCE, TextLight.HALO, 800, 500),
    Recipe("3D फ्लिप", "लाइट शाइन", TextMotion.FLIP, TextMotion.FLIP, TextLoop.SWING3D, TextLight.RIM, 900, 700),
    Recipe("शटर", "धमाकेदार", TextMotion.SHUTTER, TextMotion.SHUTTER, TextLoop.NONE, TextLight.STROBE, 700, 500),
    Recipe("लहर", "सॉफ्ट / ड्रीमी", TextMotion.WAVE_IN, TextMotion.FADE, TextLoop.WAVE, TextLight.LEAK, 1300, 800),
    Recipe("एपिक सूर्योदय", "फ्लेयर / स्पॉट", TextMotion.EPIC_RISE, TextMotion.BLUR, TextLoop.NONE, TextLight.RAYS, 1800, 900, 0xFFFFD08A.toInt(), 0.7f),
    Recipe("स्पॉट रिवील", "फ्लेयर / स्पॉट", TextMotion.FOCUS_PULL, TextMotion.FADE, TextLoop.NONE, TextLight.SPOT, 1300, 700, 0xFFFFF3D6.toInt()),
    Recipe("बैकलाइट ड्रीम", "सॉफ्ट / ड्रीमी", TextMotion.BLUR, TextMotion.BLUR, TextLoop.BREATHE, TextLight.BACKLIGHT, 1400, 900, 0xFFFFE0F0.toInt(), 0.7f),
    Recipe("नियॉन फ्लिकर", "ग्लो / नियॉन", TextMotion.FLICKER, TextMotion.FADE, TextLoop.BLINK, TextLight.NEON_ON, 900, 600),
    Recipe("बिजली कड़क", "धमाकेदार", TextMotion.FLASH_IN, TextMotion.CHROMA, TextLoop.SHAKE, TextLight.ELECTRIC, 600, 500, 0xFF8FD8FF.toInt()),
    Recipe("पर्दा", "क्लासिक", TextMotion.CURTAIN, TextMotion.CURTAIN, TextLoop.NONE, TextLight.GLINT, 1000, 700),
    Recipe("आग का टाइटल", "ग्लो / नियॉन", TextMotion.ZOOM_BLUR, TextMotion.FADE, TextLoop.NONE, TextLight.FIRE, 800, 700),
    Recipe("स्ट्रेच", "धमाकेदार", TextMotion.STRETCH, TextMotion.SQUEEZE, TextLoop.PULSE, TextLight.GLINT, 700, 500),
)
private val ALL_RECIPES = RECIPES + MORE_RECIPES
/** Wedding titles: soft, golden, royal motions only (no glitch / strobe). */
private val WEDDING_RECIPES = ALL_RECIPES.filter { it.light in setOf(TextLight.GOLD_SHINE, TextLight.SPARKLE, TextLight.GLINT, TextLight.GLOW_PULSE, TextLight.SWEEP, TextLight.LEAK, TextLight.BACKLIGHT, TextLight.RAYS, TextLight.SPOT, TextLight.HALO, TextLight.RIM) && it.inM !in setOf(TextMotion.GLITCH, TextMotion.SLAM, TextMotion.CHROMA, TextMotion.SHUTTER) }

private const val GOLD = 0xFFE8C66A.toInt()
private const val GOLD2 = 0xFFB8862B.toInt()
private const val CREAM = 0xFFFFF4DE.toInt()
private const val MAROON = 0xFF5A0A1E.toInt()
private const val ROSE = 0xFFFFB6C9.toInt()

private const val WED = "शादी / वेडिंग"
private const val PRO = "प्रीमियम / प्रो"
private const val MOVIE = "ट्रेलर / मूवी"
private const val LIT = "लाइटिंग / नियॉन"
private const val DESI = "देसी / हिंदी"

private fun c(v: Long) = v.toInt()

// ---------------------------------------------------------------- 80 more looks
private val MORE_LOOKS = listOf(
    // ---- शादी / वेडिंग (gold script, royal serif, floral pinks, haldi, mehndi, sangeet)
    Look("शुभ विवाह गोल्ड", "greatvibes", GOLD, WED) { copy(color = c(0xFFFFE9A8), gradientColor = GOLD2, shadowAlpha = 0.6f, shadowColor = c(0xFF3A2400), shadowBlur = 0.6f, shadowDistance = 0.04f) },
    Look("रॉयल वेडिंग", "cinzeldeco", GOLD, WED) { copy(bg = TextBg.GOLD, caps = true, letterSpacing = 0.14f, shadowAlpha = 0.5f) },
    Look("आइवरी स्क्रिप्ट", "allura", CREAM, WED) { copy(color = CREAM, shadowAlpha = 0.55f, shadowBlur = 0.7f, shadowDistance = 0.03f) },
    Look("एलेक्स ब्रश गोल्ड", "alexbrush", GOLD, WED) { copy(color = c(0xFFFFE08A), gradientColor = c(0xFFC48A2C), strokeWidth = 0.01f, strokeColor = c(0xFF5A3A00), shadowAlpha = 0.4f) },
    Look("पेरिसियन रोज़", "parisienne", ROSE, WED) { copy(color = c(0xFFFFE3EC), bg = TextBg.GLOW, bgColor = c(0xFFFF7EA8)) },
    Look("टैंजरीन लव", "tangerine", c(0xFFFFD6E0), WED) { copy(color = WHITE, bold = true, shadowAlpha = 0.7f, shadowColor = c(0xFFB0004A), shadowBlur = 0.8f, shadowDistance = 0f) },
    Look("सैक्रामेंटो गोल्ड", "sacramento", GOLD, WED) { copy(color = GOLD, bold = true, shadowAlpha = 0.6f, shadowColor = BLACK, shadowBlur = 0.5f) },
    Look("गारामॉन्ड क्लासिक", "cormorantgaramond", CREAM, WED) { copy(color = CREAM, caps = true, letterSpacing = 0.35f, shadowAlpha = 0.5f) },
    Look("सिंज़ेल इनविटेशन", "cinzel", GOLD, WED) { copy(color = c(0xFFFFEBB5), gradientColor = c(0xFFC9973B), caps = true, letterSpacing = 0.25f, outline2Width = 0.012f, outline2Color = c(0xFF4A2E00)) },
    Look("प्लेफ़ेयर इटैलिक", "playfair", c(0xFFFFE3C2), WED) { copy(color = c(0xFFFFF1E0), italic = true, gradientColor = c(0xFFE9B97A), shadowAlpha = 0.5f) },
    Look("मार्सेलस मोती", "marcellus", c(0xFFF3F0FF), WED) { copy(color = c(0xFFF7F4FF), caps = true, letterSpacing = 0.3f, bg = TextBg.LINES, bgColor = GOLD) },
    Look("DM सेरिफ़ लव", "dmserifdisplay", ROSE, WED) { copy(color = c(0xFFFFE6EE), gradientColor = c(0xFFFF8FB0), shadowAlpha = 0.5f, shadowColor = MAROON) },
    Look("EB गारामॉन्ड", "ebgaramond", CREAM, WED) { copy(color = CREAM, italic = true, letterSpacing = 0.08f, shadowAlpha = 0.6f, shadowBlur = 0.6f) },
    Look("लोरा प्रेम", "lora", c(0xFFFFD1DC), WED) { copy(color = c(0xFFFFEFF4), italic = true, bold = true, bg = TextBg.GLOW, bgColor = c(0xFFE05C8A)) },
    Look("सतिस्फ़ाई गुलाबी", "satisfy", c(0xFFFF9EC4), WED) { copy(color = c(0xFFFFC9DE), strokeWidth = 0.015f, strokeColor = MAROON, shadowAlpha = 0.5f) },
    Look("कुकी मीठा", "cookie", c(0xFFFFE08A), WED) { copy(color = c(0xFFFFE9B0), gradientColor = c(0xFFFF9E5E), shadowAlpha = 0.6f, shadowColor = c(0xFF5A1E00)) },
    Look("कौशन स्क्रिप्ट", "kaushanscript", WHITE, WED) { copy(color = WHITE, shadowAlpha = 0.8f, shadowColor = c(0xFF7A2E00), shadowBlur = 0.4f, shadowDistance = 0.06f) },
    Look("डांसिंग हार्ट", "dancing", c(0xFFFF6B9A), WED) { copy(color = c(0xFFFF8FB3), bold = true, outline2Width = 0.02f, outline2Color = WHITE) },
    Look("अमिता शुभ", "amita", GOLD, WED) { copy(color = c(0xFFFFD970), gradientColor = c(0xFFE07A00), bold = true, shadowAlpha = 0.7f, shadowColor = MAROON) },
    Look("तिल्लाना मेहंदी", "tillana", c(0xFF9BD770), WED) { copy(color = c(0xFFD8F5A2), gradientColor = c(0xFF4C8C2B), bold = true, strokeWidth = 0.015f, strokeColor = c(0xFF1F3A0C)) },
    Look("हल्दी पीला", "kalnia", c(0xFFFFD23F), WED) { copy(color = c(0xFFFFE066), gradientColor = c(0xFFFF9F1C), bold = true, shadowAlpha = 0.6f, shadowColor = c(0xFF6A3A00)) },
    Look("संगीत नाइट", "yatra", c(0xFFFF5FA2), WED) { copy(color = c(0xFFFFE6F2), bg = TextBg.NEON, bgColor = c(0xFFFF3FA4)) },
    Look("मरून मखमल", "rozha", c(0xFFFFC2C2), WED) { copy(color = c(0xFFFFE3E3), gradientColor = c(0xFFFF8080), outline2Width = 0.02f, outline2Color = MAROON, shadowAlpha = 0.6f) },
    Look("शाही 3D सोना", "eczar", GOLD, WED) { copy(color = c(0xFFFFE9A0), gradientColor = c(0xFFD09A2E), bold = true, depth3d = 0.3f, depthColor = c(0xFF6A4300)) },
    Look("राजसी क्रोम", "cinzel", c(0xFFEDE7FF), WED) { copy(bg = TextBg.CHROME, caps = true, letterSpacing = 0.2f) },
    Look("सिल्वर मोती", "marcellus", c(0xFFE6EEF5), WED) { copy(color = c(0xFFF4F8FC), gradientColor = c(0xFF9AA8B8), caps = true, letterSpacing = 0.22f, shadowAlpha = 0.5f) },

    // ---- प्रीमियम / प्रो (Premiere / After Effects style titles)
    Look("प्रो मिनिमल वाइड", "montserrat", WHITE, PRO) { copy(color = WHITE, caps = true, letterSpacing = 0.55f) },
    Look("इंटर क्लीन", "inter", WHITE, PRO) { copy(color = WHITE, bold = true, letterSpacing = 0.02f, shadowAlpha = 0.45f) },
    Look("सोरा मॉडर्न", "sora", c(0xFF9EE7FF), PRO) { copy(color = WHITE, gradientColor = c(0xFF9EE7FF), bold = true, caps = true, letterSpacing = 0.12f) },
    Look("स्पेस ग्रोटेस्क", "spacegrotesk", c(0xFFB6FF3B), PRO) { copy(color = c(0xFFB6FF3B), bold = true, caps = true, letterSpacing = 0.05f) },
    Look("अनबाउंडेड", "unbounded", WHITE, PRO) { copy(color = WHITE, bold = true, caps = true, strokeWidth = 0.02f, strokeColor = BLACK, shadowAlpha = 0.4f) },
    Look("ब्रिकोलाज", "bricolagegrotesque", c(0xFFFFD60A), PRO) { copy(color = c(0xFFFFD60A), bold = true, shadowAlpha = 0.6f) },
    Look("आर्चिवो ब्लैक बार", "archivoblack", c(0xFFFFFFFF), PRO) { copy(color = BLACK, bg = TextBg.BAR, bgColor = WHITE, caps = true, letterSpacing = 0.12f) },
    Look("DM सैंस पिल", "dmsans", c(0xFF7C4DFF), PRO) { copy(color = WHITE, bg = TextBg.PILL, bgColor = c(0xFF7C4DFF), bold = true) },
    Look("वर्क सैंस लाइन", "worksans", WHITE, PRO) { copy(color = WHITE, caps = true, letterSpacing = 0.4f, bg = TextBg.LINES, bgColor = WHITE) },
    Look("ओस्वाल्ड लोअर थर्ड", "oswald", c(0xFFFF3B30), PRO) { copy(color = WHITE, bg = TextBg.BAR, bgColor = c(0xFFE5282E), caps = true, letterSpacing = 0.08f) },
    Look("टेको स्पोर्ट", "teko", c(0xFF00E676), PRO) { copy(color = WHITE, gradientColor = c(0xFF00E676), caps = true, italic = true, depth3d = 0.2f, depthColor = c(0xFF00391B)) },
    Look("स्टैटलिचेस", "staatliches", WHITE, PRO) { copy(color = WHITE, letterSpacing = 0.18f, shadowAlpha = 0.8f, shadowBlur = 0.1f, shadowDistance = 0.08f) },
    Look("बार्लो कंडेंस्ड", "barlowcond", c(0xFFFFB347), PRO) { copy(color = c(0xFFFFE2B8), caps = true, bold = true, letterSpacing = 0.25f, shadowAlpha = 0.5f) },
    Look("फ़जल्ला वन", "fjalla", c(0xFF4FC3FF), PRO) { copy(color = WHITE, caps = true, strokeWidth = 0.02f, strokeColor = c(0xFF0277BD), letterSpacing = 0.1f) },
    Look("एक्सो फ्यूचर", "exo2", c(0xFF7FF6FF), PRO) { copy(color = c(0xFFE6FDFF), gradientColor = c(0xFF00B8D4), caps = true, bold = true, italic = true) },
    Look("माइक्रोमा टेक", "michroma", WHITE, PRO) { copy(color = WHITE, caps = true, letterSpacing = 0.35f, shadowAlpha = 0.6f, shadowColor = c(0xFF00B8D4), shadowBlur = 0.8f, shadowDistance = 0f) },
    Look("बीबास ड्यूओ", "bebas", c(0xFFFF2D95), PRO) { copy(bg = TextBg.SPLIT, caps = true, letterSpacing = 0.08f) },
    Look("लॉन्ग शैडो प्रो", "russo", c(0xFFFFD60A), PRO) { copy(color = c(0xFFFFD60A), bg = TextBg.LONG_SHADOW, caps = true) },

    // ---- ट्रेलर / मूवी
    Look("गोथिक एपिक", "unifraktur", c(0xFFE0E0E0), MOVIE) { copy(color = c(0xFFEDEDED), gradientColor = c(0xFF8D8D8D), shadowAlpha = 0.85f, shadowBlur = 0.7f, shadowDistance = 0f) },
    Look("मेटल मेनिया", "metalmania", c(0xFFD7DEE6), MOVIE) { copy(bg = TextBg.CHROME, letterSpacing = 0.06f) },
    Look("समुद्री डाकू", "pirataone", c(0xFFFFC46B), MOVIE) { copy(color = c(0xFFFFD9A0), gradientColor = c(0xFF8A4B12), depth3d = 0.3f, depthColor = c(0xFF2A1400)) },
    Look("न्यू रॉकर", "newrocker", c(0xFFFF6B3D), MOVIE) { copy(bg = TextBg.FIRE) },
    Look("हॉरर ड्रिप", "eater", c(0xFFB00020), MOVIE) { copy(color = c(0xFFE0001B), shadowAlpha = 0.9f, shadowColor = BLACK, shadowBlur = 0.3f, shadowDistance = 0.06f) },
    Look("ज़ॉम्बी", "butcherman", c(0xFF8BC34A), MOVIE) { copy(color = c(0xFFB5E86B), strokeWidth = 0.02f, strokeColor = c(0xFF1B2A00), shadowAlpha = 0.8f) },
    Look("क्रीपी", "creepster", c(0xFFFF7A00), MOVIE) { copy(color = c(0xFFFF9A1F), bg = TextBg.GLOW, bgColor = c(0xFF5A1E00)) },
    Look("एक्शन ब्लैक", "blackhansans", WHITE, MOVIE) { copy(color = WHITE, caps = true, depth3d = 0.4f, depthColor = c(0xFF1A1A1A), depthAngle = 70f) },
    Look("अल्ट्रा हीरो", "ultra", c(0xFFFF3B30), MOVIE) { copy(color = c(0xFFFF3B30), caps = true, outline2Width = 0.03f, outline2Color = WHITE, depth3d = 0.25f, depthColor = c(0xFF4A0000)) },
    Look("अबरिल शीर्षक", "abril", CREAM, MOVIE) { copy(color = CREAM, letterSpacing = 0.05f, shadowAlpha = 0.7f) },
    Look("स्लैब वेस्टर्न", "alfaslab", c(0xFFF4C27A), MOVIE) { copy(color = c(0xFFF4C27A), gradientColor = c(0xFF9A5A1E), caps = true, depth3d = 0.3f, depthColor = c(0xFF3A1E06)) },
    Look("बोल्बी बैटल", "bowlby", c(0xFFFFD60A), MOVIE) { copy(color = c(0xFFFFD60A), gradientColor = c(0xFFFF6D00), caps = true, strokeWidth = 0.025f, strokeColor = BLACK) },
    Look("टाइटन वन", "titanone", c(0xFF4FC3FF), MOVIE) { copy(bg = TextBg.ICE) },
    Look("नॉयर रेड लाइन", "bodoni", c(0xFFE53935), MOVIE) { copy(color = WHITE, caps = true, letterSpacing = 0.5f, bg = TextBg.LINES, bgColor = c(0xFFE53935)) },

    // ---- लाइटिंग / नियॉन
    Look("मोनोटोन नियॉन", "monoton", c(0xFFFF3FA4), LIT) { copy(color = c(0xFFFFE6F4), bg = TextBg.NEON, bgColor = c(0xFFFF3FA4)) },
    Look("कोडी स्टार", "codystar", c(0xFFFFE08A), LIT) { copy(color = c(0xFFFFF2C0), bg = TextBg.GLOW, bgColor = c(0xFFFFB300)) },
    Look("बंजी शेड", "bungeeshade", c(0xFF00E5FF), LIT) { copy(color = c(0xFF00E5FF), bg = TextBg.GLOW, bgColor = c(0xFF0091EA)) },
    Look("टिल्ट प्रिज़्म", "tiltprism", c(0xFFB388FF), LIT) { copy(color = c(0xFFE9D7FF), bg = TextBg.RAINBOW) },
    Look("टिल्ट वार्प", "tiltwarp", c(0xFF39FF14), LIT) { copy(color = c(0xFFCCFFC0), bg = TextBg.NEON, bgColor = c(0xFF39FF14)) },
    Look("ऑर्बिट नीला", "orbitron", c(0xFF4FC3FF), LIT) { copy(color = c(0xFFE6F7FF), bg = TextBg.NEON, bgColor = c(0xFF2979FF), caps = true, letterSpacing = 0.18f) },
    Look("VT323 टर्मिनल", "vt323", c(0xFF39FF14), LIT) { copy(color = c(0xFFB9FFB0), shadowAlpha = 0.9f, shadowColor = c(0xFF39FF14), shadowBlur = 0.9f, shadowDistance = 0f) },
    Look("सिक्सटी फ़ोर", "sixtyfour", c(0xFFFFD60A), LIT) { copy(color = c(0xFFFFF59D), bg = TextBg.NEON, bgColor = c(0xFFFFAB00)) },
    Look("वॉल पोएट", "wallpoet", c(0xFFFF1744), LIT) { copy(color = c(0xFFFFE0E6), bg = TextBg.NEON, bgColor = c(0xFFFF1744), caps = true) },
    Look("ऑडियो वाइड रेनबो", "audiowide", WHITE, LIT) { copy(color = WHITE, bg = TextBg.RAINBOW, caps = true) },
    Look("सनसेट नियॉन", "kanit", c(0xFFFF8A65), LIT) { copy(color = c(0xFFFFE0B2), gradientColor = c(0xFFFF4081), bg = TextBg.GLOW, bgColor = c(0xFFFF6D00)) },
    Look("आइस ग्लो", "electrolize", c(0xFF9BE7FF), LIT) { copy(bg = TextBg.ICE, caps = true, letterSpacing = 0.12f) },

    // ---- देसी / हिंदी
    Look("देसी धमाका", "baloo", c(0xFFFFD60A), DESI) { copy(color = c(0xFFFFE066), gradientColor = c(0xFFFF5722), bold = true, strokeWidth = 0.03f, strokeColor = c(0xFF3E0A00), depth3d = 0.25f, depthColor = c(0xFF5A1A00)) },
    Look("मुक्ता क्लीन", "mukta", WHITE, DESI) { copy(color = WHITE, bold = true, shadowAlpha = 0.6f) },
    Look("खंड न्यूज़", "khand", c(0xFFFFD60A), DESI) { copy(color = BLACK, bg = TextBg.BAR, bgColor = c(0xFFFFD60A), bold = true) },
    Look("सरपंच", "sarpanch", c(0xFFFF9933), DESI) { copy(color = c(0xFFFFB366), gradientColor = c(0xFF138808), bold = true, caps = true, outline2Width = 0.02f, outline2Color = WHITE) },
    Look("मोदक मस्ती", "modak", c(0xFFFF3FA4), DESI) { copy(color = c(0xFFFFE0F0), bg = TextBg.STICKER, bgColor = c(0xFFFF3FA4)) },
    Look("सुरा शास्त्रीय", "sura", GOLD, DESI) { copy(color = c(0xFFFFE9A0), gradientColor = c(0xFFD09A2E), shadowAlpha = 0.6f, shadowColor = MAROON) },
    Look("बिरयानी बोल्ड", "biryani", c(0xFFFFB300), DESI) { copy(color = c(0xFFFFC107), bold = true, depth3d = 0.35f, depthColor = c(0xFF5A2E00)) },
    Look("भक्ति केसरिया", "notoserifdevanagari", c(0xFFFF9933), DESI) { copy(color = c(0xFFFFD08A), gradientColor = c(0xFFFF6F00), bold = true, bg = TextBg.GLOW, bgColor = c(0xFFFF6F00)) },
    Look("अक्षर पॉप", "akshar", c(0xFF00E5FF), DESI) { copy(color = WHITE, bold = true, strokeWidth = 0.03f, strokeColor = c(0xFF0091EA), outline2Width = 0.02f, outline2Color = WHITE) },
    Look("ग्लेगू पोस्टर", "glegoo", c(0xFFFF5252), DESI) { copy(color = c(0xFFFFE0E0), gradientColor = c(0xFFFF1744), bold = true, shadowAlpha = 0.7f) },
)

private fun preset(id: String, look: Look, r: Recipe): CinematicPreset =
    CinematicPreset(id, "${look.name} · ${r.name}", r.cat, look.font, { base ->
        look.f(base.copy(
            fontId = look.font, bg = TextBg.NONE, gradientColor = 0, caps = false, bold = false, italic = false,
            letterSpacing = 0f, shadowAlpha = 0f, outline2Width = 0f, depth3d = 0f, depthColor = 0, strokeWidth = 0f,
            shadowColor = BLACK, shadowBlur = 0.25f, shadowDistance = 0.12f, depthAngle = 45f,
        )).copy(
            animIn = r.inM, animOut = r.outM, inMs = r.inMs, outMs = r.outMs, loop = r.loop,
            light = r.light, lightColor = r.lightColor ?: look.accent, lightSpeed = r.speed,
            anim = com.dk.videoeditor.model.TextAnim.NONE,
        )
    }, tags = setOfNotNull(r.cat, look.group))

/** 32 original looks x 5 recipes (ids c0_0 .. c31_4 unchanged) + 80 new looks x 5 recipes = 560 titles. */
val CINEMATIC_PRESETS: List<CinematicPreset> = buildList {
    LOOKS.forEachIndexed { i, look ->
        for (j in 0 until 5) add(preset("c${i}_$j", look, RECIPES[(i * 7 + j * 4) % RECIPES.size]))
    }
    MORE_LOOKS.forEachIndexed { k, look ->
        val i = LOOKS.size + k
        val pool = if (look.group == WED) WEDDING_RECIPES else ALL_RECIPES
        val used = HashSet<Int>()
        for (j in 0 until 5) {
            var r = (k * 11 + j * 7) % pool.size
            while (!used.add(r)) r = (r + 1) % pool.size
            add(preset("c${i}_$j", look, pool[r]))
        }
    }
}
