package com.dk.videoeditor.editor

import com.dk.videoeditor.model.AdjustmentLayer
import com.dk.videoeditor.model.AudioClip
import com.dk.videoeditor.model.ClipCombo
import com.dk.videoeditor.model.ClipMotion
import com.dk.videoeditor.model.Keyframe
import com.dk.videoeditor.model.Project
import com.dk.videoeditor.model.TextBg
import com.dk.videoeditor.model.TextItem
import com.dk.videoeditor.model.TextMotion
import com.dk.videoeditor.model.TextStyle
import com.dk.videoeditor.model.Transform
import com.dk.videoeditor.model.TransitionEasing
import com.dk.videoeditor.model.TransitionType
import com.dk.videoeditor.model.TransitionType.*
import com.dk.videoeditor.model.VideoClip
import com.dk.videoeditor.ui.sheets.CINEMATIC_PRESETS

/**
 * One-tap edit template: a complete look for the whole video in one tap
 * (colour filter, cut pace synced to the music beat, transitions at every cut, a cinematic
 * title + end card, intro / outro / beat effects and whoosh sounds).
 * Only small numbers live in the APK; effects and fonts download on first use.
 */
class EditTemplate(
    val id: String,
    val name: String,
    val category: String,
    /** Short Hindi line: what this template does. */
    val desc: String,
    val filter: String,
    val filterK: Float = 0.85f,
    val transitions: List<TransitionType>,
    val trMs: Long = 500,
    val easing: TransitionEasing = TransitionEasing.SMOOTH,
    /** Wanted length of every shot (0 = keep the clip lengths). */
    val paceMs: Long = 2500,
    /** Cut on the music beats (when the project has music). */
    val beatSync: Boolean = true,
    /** Cinematic title preset id (see CinematicPresets) and its default text. */
    val title: String? = null,
    val titleText: String = "",
    val end: String? = null,
    val endText: String = "",
    /** Downloadable effects: on the first second, last second, the whole video, every cut. */
    val introFx: String? = null,
    val outroFx: String? = null,
    val wholeFx: String? = null,
    val cutFx: String? = null,
    /** Sound effects (bundled synth): at every cut and at the start. */
    val cutSfx: String? = null,
    val introSfx: String? = null,
    /** Ken Burns zoom / pan on photos. */
    val photoMotion: Boolean = true,
    /** Gentle push-in on video shots (feels like a moving camera). */
    val videoPush: Float = 0f,
    val accent: Long = 0xFFFFD60A,
    /** Playback speed for video shots (0.5 = slow motion like the viral SlowMo edits), photos stay as they are. */
    val speed: Float = 1f,
    /** Clip "In" animation on every shot (see ClipAnimator), NONE = off. */
    val clipIn: ClipMotion = ClipMotion.NONE,
    val clipInMs: Long = 450,
    /** Loop animation over every shot, NONE = off. */
    val clipCombo: ClipCombo = ClipCombo.NONE,
    // ---- Pro Template Factory (cloud templates, see templates/ in the repo)
    /** Skin smoothing on faces (face_retouch effect), 0 = off, pro range 0.22..0.35. */
    val faceRetouch: Float = 0f,
    /** Added to every shot's brightness (e.g. +0.08 for portrait / vlog / talking head). */
    val brightness: Float = 0f,
    /** Auto audio ducking: the music drops to this level while people talk (0.18 = 18 %), 0 = off. */
    val duckBgm: Float = 0f,
    /** Speed ramp: shots alternate between [rampFast] and [rampSlow] (e.g. 2.0x -> 0.4x), 0 = off. */
    val rampFast: Float = 0f,
    val rampSlow: Float = 0f,
    /** Film LUT id (luts/catalog.json) and strength; null = [TEMPLATE_LUTS] / filter only. */
    val lutId: String? = null,
    val lutK: Float = 0.85f,
    /** Title / end card font (FontLibrary id) instead of the preset font. */
    val fontId: String? = null,
    /** L / J cut feel: clip sound fades in / out over this time at every cut (0 = hard audio cut). */
    val audioBlendMs: Long = 0,
    /** Cloud template (shows the "Pro" tag). */
    val pro: Boolean = false,
    /** Strength of [wholeFx] over the whole video (cartoon looks run near full strength). */
    val wholeK: Float = 0.7f,
    /** Small "दृश्य 2", "दृश्य 3" .. label at the start of every shot (story templates), null = off. */
    val sceneLabel: String? = null,
    /** The template card shows the [wholeFx] preview (the real look) instead of the colour only. */
    val cardFx: Boolean = false,
) {
    val tags: List<String> get() = buildList {
        if (pro) add("PRO")
        if (faceRetouch > 0f) add("फ़ेस स्मूद")
        if (rampFast > 0f) add("स्पीड रैंप")
        if (speed < 0.99f) add("स्लो-मो")
        if (beatSync) add("बीट-सिंक")
        if (transitions.any { it in THREE_D }) add("3D")
        if (lut != null) add("फ़िल्म रंग")
        if (title != null) add("टाइटल")
        if (cutSfx != null || introSfx != null) add("साउंड")
    }

    /** Cinematic 3D LUT used instead of [filter] when it is on the phone (see LutLibrary), null = filter only. */
    val lut: String? get() = lutId ?: TEMPLATE_LUTS[id]

    val effectIds: List<String> get() = listOfNotNull(introFx, outroFx, wholeFx, cutFx, if (faceRetouch > 0f) FACE_FX else null).distinct()
    val sfxIds: List<String> get() = listOfNotNull(cutSfx, introSfx).distinct()

    companion object {
        val THREE_D = setOf(CUBE, FLIP_3D, DOOR_3D, SWING_3D, TILT_ZOOM, FLIP)
        const val FACE_FX = "face_retouch"
    }
}

/** Templates that use a real film / cinema colour grade (3D LUT id from luts/catalog.json). */
val TEMPLATE_LUTS = mapOf(
    "c_blockbuster" to "cine_blockbuster", "c_hollywood" to "cine_golden", "c_nolan" to "cine_nolan", "c_dune" to "cine_dune",
    "c_scifi" to "cine_bladerunner", "c_romance_film" to "desi_romance", "c_thriller" to "cine_fincher",
    "t_neon_night" to "ni_neon", "v_travel" to "tr_vivid", "v_roadtrip" to "cine_mexico", "v_mountains" to "tr_mountain",
    "v_beach" to "tr_ocean", "w_royal" to "wed_royal", "w_sangeet" to "wed_sangeet", "w_prewed" to "wed_ivory", "w_love" to "wed_pastel",
    "f_bhakti" to "desi_bhakti", "r_oldfilm" to "film_polaroid", "r_bolly_retro" to "desi_retro", "m_sad" to "mo_sad",
    "m_dark" to "mo_teal", "m_bw" to "bw_classic", "n_green" to "film_velvia", "n_sunset" to "tr_sunset", "n_rain" to "mo_rain",
)

/** What the user can change before / after tapping a template. */
data class TemplateOptions(
    val titleText: String? = null,
    val endText: String? = null,
    val autoCut: Boolean = true,
    val sound: Boolean = true,
)

val TEMPLATE_CATEGORIES = listOf(
    "सभी", "ट्रेंडिंग", "स्लो-मो", "सिनेमैटिक", "व्लॉग / ट्रैवल", "शादी / प्यार", "त्योहार / भक्ति", "बर्थडे / पार्टी",
    "एक्शन / स्पोर्ट्स", "3D", "विंटेज / रेट्रो", "मूडी / सैड", "नेचर", "बिज़नेस / न्यूज़",
    "स्टेटस / लिरिकल", "यूट्यूब", "एजुकेशन",
)

private val S = TransitionEasing.SMOOTH
private val STRONG = TransitionEasing.STRONG
private val EIN = TransitionEasing.EASE_IN

val EDIT_TEMPLATES: List<EditTemplate> = listOf(
    // ---------------- ट्रेंडिंग
    EditTemplate("t_reel_beat", "रील बीट", "ट्रेंडिंग", "तेज़ कट हर बीट पर, फ्लैश और ज़ूम - इंस्टा रील जैसा",
        "viv_reel", 0.9f, listOf(WHIP_LEFT, CROSS_ZOOM, WHIP_RIGHT, FLASH), 300, STRONG, 1200,
        title = "c4_2", titleText = "VIBES", cutFx = "zoom_punch", cutSfx = "swipe", videoPush = 0.06f, accent = 0xFFFF3FA4),
    EditTemplate("t_velocity", "वेलोसिटी", "ट्रेंडिंग", "स्पीड वाला लुक: मोशन ब्लर, व्हिप पैन और बीट पर झटका",
        "cine_blockbuster", 0.8f, listOf(WHIP_UP, SPIN_BLUR, WHIP_LEFT), 350, STRONG, 1500,
        title = "c8_0", titleText = "VELOCITY", cutFx = "velocity_flash", cutSfx = "whoosh_fast", accent = 0xFFFF5252),
    EditTemplate("t_glow_up", "ग्लो अप", "ट्रेंडिंग", "चमकदार चेहरा, सॉफ्ट ग्लो और ड्रीमी ट्रांज़िशन",
        "por_glow", 0.9f, listOf(BOKEH, DISSOLVE, OVEREXPOSE), 600, S, 2200,
        title = "c14_3", titleText = "Glow Up", introFx = "glow_up", cutSfx = "swoosh", accent = 0xFFFFB6D9),
    EditTemplate("t_trend_flash", "फ्लैश कट", "ट्रेंडिंग", "हर कट पर सफ़ेद फ्लैश, पंची कलर",
        "viv_punch", 0.85f, listOf(FLASH, OVEREXPOSE, ZOOM_IN), 300, STRONG, 1400,
        title = "c0_2", titleText = "MY DAY", cutFx = "flash_white", cutSfx = "swipe", accent = 0xFFFFFFFF),
    EditTemplate("t_insta_clean", "क्लीन इंस्टा", "ट्रेंडिंग", "साफ़, चमकीले रंग और स्मूद स्लाइड",
        "viv_insta", 0.8f, listOf(SLIDE_LEFT, CROSS_ZOOM, SLIDE_UP), 450, S, 2000,
        title = "c18_1", titleText = "today", accent = 0xFF7FF6FF),
    EditTemplate("t_neon_night", "नियॉन नाइट", "ट्रेंडिंग", "रात की नियॉन रोशनी, ग्लिच और प्रिज़्म",
        "night_cyber", 0.9f, listOf(CHROMA, PRISM, GLITCH), 400, STRONG, 1500,
        title = "c5_0", titleText = "NIGHT OUT", wholeFx = "neon_glow", cutSfx = "glitch", accent = 0xFF00E5FF),

    // ---------------- सिनेमैटिक
    EditTemplate("c_blockbuster", "ब्लॉकबस्टर ट्रेलर", "सिनेमैटिक", "फ़िल्म ट्रेलर: ब्लैक बार, टील-ऑरेंज कलर, बूम साउंड",
        "teal_orange", 0.9f, listOf(FADE_BLACK, LENS_FLARE, CROSS_ZOOM), 700, S, 2600,
        title = "c3_4", titleText = "THE BEGINNING", end = "c0_0", endText = "COMING SOON",
        introFx = "letterbox_open", wholeFx = "cinematic_bars", introSfx = "braam", cutSfx = "whoosh_fast", videoPush = 0.05f, accent = 0xFFFFB347),
    EditTemplate("c_hollywood", "हॉलीवुड एपिक", "सिनेमैटिक", "सुनहरी रोशनी की किरणें, धीमे ज़ूम और लेंस फ्लेयर",
        "cine_hollywood", 0.85f, listOf(GOD_RAYS, DISSOLVE, LENS_FLARE), 900, S, 3200,
        title = "c1_0", titleText = "LEGEND", end = "c3_0", endText = "THE END",
        introFx = "god_rays", wholeFx = "cinematic_bars", introSfx = "boom", videoPush = 0.07f, accent = 0xFFFFE08A),
    EditTemplate("c_nolan", "डार्क नॉयर", "सिनेमैटिक", "ठंडा, गहरा लुक - थ्रिलर फ़िल्म जैसा",
        "cine_nolan", 0.9f, listOf(FADE_BLACK, LUMA, DISSOLVE), 800, S, 3000,
        title = "c11_0", titleText = "SILENCE", wholeFx = "cinematic_bars", introSfx = "drone", videoPush = 0.05f, accent = 0xFFB0BEC5),
    EditTemplate("c_dune", "डेज़र्ट एपिक", "सिनेमैटिक", "रेगिस्तानी गर्म रंग, फ़िल्म बर्न और धीमे कट",
        "cine_dune", 0.85f, listOf(FILM_BURN, DISSOLVE, LIGHT_LEAK), 900, S, 3200,
        title = "c22_2", titleText = "HORIZON", wholeFx = "cinematic_bars", introSfx = "braam", accent = 0xFFFFB86B),
    EditTemplate("c_scifi", "साइ-फाई", "सिनेमैटिक", "भविष्य वाला नीला रंग, स्कैन और प्रिज़्म",
        "cine_scifi", 0.9f, listOf(PRISM, CHROMA, LUMA), 600, STRONG, 2400,
        title = "c12_4", titleText = "SYSTEM ONLINE", introFx = "hologram", cutSfx = "glitch", introSfx = "riser", accent = 0xFF7FF6FF),
    EditTemplate("c_romance_film", "फ़िल्मी रोमांस", "सिनेमैटिक", "हल्की रोशनी, सॉफ्ट फोकस और लाइट लीक",
        "cine_romance", 0.85f, listOf(LIGHT_LEAK, DISSOLVE, BOKEH), 900, S, 3000,
        title = "c24_3", titleText = "Forever", wholeFx = "cinematic_bars", accent = 0xFFFFC0CB),
    EditTemplate("c_thriller", "थ्रिलर", "सिनेमैटिक", "लाल-काला लुक, तेज़ झटके और भारी साउंड",
        "cine_thriller", 0.9f, listOf(FADE_BLACK, GLITCH, FLASH), 400, STRONG, 1800,
        title = "c11_2", titleText = "NO ESCAPE", cutFx = "black_flash", cutSfx = "impact", introSfx = "drone", accent = 0xFFFF3B3B),

    // ---------------- व्लॉग / ट्रैवल
    EditTemplate("v_travel", "ट्रैवल डायरी", "व्लॉग / ट्रैवल", "घूमने का वीडियो: चमकीले रंग, व्हिप पैन, बड़ा टाइटल",
        "nat_hdr", 0.8f, listOf(WHIP_LEFT, WHIP_RIGHT, CROSS_ZOOM, SLIDE_UP), 400, S, 2000,
        title = "c17_2", titleText = "TRAVEL DIARY", end = "c18_0", endText = "See you soon", cutSfx = "whoosh_fast", accent = 0xFFFFE259),
    EditTemplate("v_daily", "डेली व्लॉग", "व्लॉग / ट्रैवल", "रोज़ का व्लॉग: नेचुरल रंग और हल्के ट्रांज़िशन",
        "por_natural", 0.7f, listOf(DISSOLVE, SLIDE_LEFT, ZOOM_IN), 450, S, 3000,
        title = "c18_3", titleText = "Daily Vlog", end = "c19_1", endText = "Like & Subscribe", accent = 0xFFFFFFFF),
    EditTemplate("v_roadtrip", "रोड ट्रिप", "व्लॉग / ट्रैवल", "सड़क का सफ़र: गर्म रंग, फ़िल्म रोल और लाइट लीक",
        "warm_honey", 0.85f, listOf(FILM_ROLL, LIGHT_LEAK, WHIP_UP), 500, S, 2200,
        title = "c22_0", titleText = "ROAD TRIP", cutSfx = "swoosh", accent = 0xFFFFC46B),
    EditTemplate("v_mountains", "पहाड़", "व्लॉग / ट्रैवल", "पहाड़ और बादल: साफ़ नीला आसमान, धीमी रफ़्तार",
        "nat_mountain", 0.85f, listOf(DISSOLVE, TILT_ZOOM, CROSS_ZOOM), 800, S, 3200,
        title = "c27_3", titleText = "MOUNTAINS", introFx = "fog", videoPush = 0.06f, accent = 0xFFBDE8FF),
    EditTemplate("v_beach", "बीच वाइब्स", "व्लॉग / ट्रैवल", "समंदर: ट्रॉपिकल रंग, बोकेह और स्लाइड",
        "nat_tropical", 0.85f, listOf(BOKEH, SLIDE_RIGHT, RIPPLE), 600, S, 2400,
        title = "c17_0", titleText = "Beach Vibes", accent = 0xFF4FC3FF),
    EditTemplate("v_food", "फ़ूड व्लॉग", "व्लॉग / ट्रैवल", "खाने का वीडियो: स्वादिष्ट रंग और पॉप ज़ूम",
        "food_tasty", 0.9f, listOf(ZOOM_IN, SLIDE_UP, CROSS_ZOOM), 350, STRONG, 1600,
        title = "c15_1", titleText = "स्वाद", cutSfx = "pop", accent = 0xFFFF8A1E),

    // ---------------- शादी / प्यार
    EditTemplate("w_royal", "रॉयल वेडिंग", "शादी / प्यार", "शाही शादी: सुनहरा रंग, लाइट लीक और गोल्डन टाइटल",
        "wed_royal", 0.85f, listOf(LIGHT_LEAK, DISSOLVE, GOD_RAYS), 1000, S, 3400,
        title = "c7_3", titleText = "शुभ विवाह", end = "c25_1", endText = "धन्यवाद", introFx = "golden_hour", introSfx = "ding", videoPush = 0.06f, accent = 0xFFE8C66A),
    EditTemplate("w_haldi", "हल्दी", "शादी / प्यार", "हल्दी की रस्म: पीला-गर्म रंग, खुशी वाले कट",
        "wed_haldi", 0.9f, listOf(LIGHT_LEAK, BOKEH, WHIP_LEFT), 500, S, 2200,
        title = "c15_4", titleText = "हल्दी", cutFx = "sparkle_stars", accent = 0xFFFFD54F),
    EditTemplate("w_mehndi", "मेहंदी", "शादी / प्यार", "मेहंदी: हरे-सुनहरे रंग और स्पार्कल",
        "wed_mehndi", 0.85f, listOf(DISSOLVE, BOKEH, LIGHT_LEAK), 700, S, 2600,
        title = "c25_1", titleText = "मेहंदी", wholeFx = "fairy_dust", accent = 0xFF8BC34A),
    EditTemplate("w_sangeet", "संगीत नाइट", "शादी / प्यार", "संगीत की रात: पार्टी लाइट, बीट पर कट",
        "wed_sangeet", 0.9f, listOf(FLASH, CROSS_ZOOM, SPIN_BLUR, BOKEH), 350, STRONG, 1300,
        title = "c4_4", titleText = "SANGEET", cutFx = "disco_lights", cutSfx = "swipe", accent = 0xFFB388FF),
    EditTemplate("w_love", "लव स्टोरी", "शादी / प्यार", "प्यार की कहानी: गुलाबी सॉफ्ट रंग, दिल और धीमे ट्रांज़िशन",
        "wed_dreamy", 0.85f, listOf(HEART, DISSOLVE, BOKEH), 900, S, 3000,
        title = "c14_0", titleText = "Love Story", end = "c14_3", endText = "Forever", wholeFx = "love_hearts", accent = 0xFFFF69B4),
    EditTemplate("w_prewed", "प्री-वेडिंग", "शादी / प्यार", "प्री-वेडिंग शूट: फ़िल्मी लुक, ब्लैक बार और लेंस फ्लेयर",
        "film_portra", 0.85f, listOf(LENS_FLARE, DISSOLVE, LIGHT_LEAK), 1000, S, 3400,
        title = "c24_3", titleText = "Two Hearts", wholeFx = "cinematic_bars", videoPush = 0.06f, accent = 0xFFFFF1D6),

    // ---------------- त्योहार / भक्ति
    EditTemplate("f_diwali", "दिवाली", "त्योहार / भक्ति", "दीयों की रोशनी: गर्म सुनहरा रंग, स्पार्कल और बोकेह",
        "warm_candle", 0.9f, listOf(BOKEH, LIGHT_LEAK, DISSOLVE), 700, S, 2600,
        title = "c25_2", titleText = "शुभ दीपावली", wholeFx = "sparkle_stars", introSfx = "ding", accent = 0xFFFFB300),
    EditTemplate("f_holi", "होली", "त्योहार / भक्ति", "रंगों का त्योहार: बहुत चटक रंग, तेज़ कट",
        "bolly_holi", 0.95f, listOf(COLOR_SWIPE, WHIP_LEFT, INK, CROSS_ZOOM), 400, STRONG, 1600,
        title = "c6_2", titleText = "हैप्पी होली", cutFx = "color_pop", cutSfx = "swoosh", accent = 0xFFFF3FA4),
    EditTemplate("f_bhakti", "भक्ति", "त्योहार / भक्ति", "पूजा / मंदिर: दिव्य रोशनी की किरणें, धीमे ट्रांज़िशन",
        "golden", 0.85f, listOf(GOD_RAYS, DISSOLVE, LIGHT_LEAK), 1100, S, 3600,
        title = "c15_1", titleText = "जय श्री राम", introFx = "god_rays", introSfx = "ding", videoPush = 0.05f, accent = 0xFFFFC107),
    EditTemplate("f_festival", "त्योहार", "त्योहार / भक्ति", "किसी भी त्योहार के लिए: देसी रंग और खुशी वाले कट",
        "bolly_festival", 0.9f, listOf(LIGHT_LEAK, ZOOM_IN, BOKEH, SLIDE_UP), 500, S, 2200,
        title = "c6_1", titleText = "शुभकामनाएँ", cutFx = "sparkle_stars", accent = 0xFFFF9800),
    EditTemplate("f_eid", "ईद मुबारक", "त्योहार / भक्ति", "चाँद-रात जैसी ठंडी-सुनहरी रोशनी और सॉफ्ट ग्लो",
        "night_moon", 0.85f, listOf(DISSOLVE, BOKEH, GOD_RAYS), 900, S, 3000,
        title = "c7_0", titleText = "ईद मुबारक", wholeFx = "glow_soft", accent = 0xFFE8C66A),
    EditTemplate("f_independence", "देशभक्ति", "त्योहार / भक्ति", "15 अगस्त / 26 जनवरी: गर्व वाला बड़ा टाइटल और एपिक साउंड",
        "cine_epic", 0.8f, listOf(GOD_RAYS, CROSS_ZOOM, LIGHT_LEAK), 800, S, 2800,
        title = "c16_2", titleText = "जय हिंद", introSfx = "boom", videoPush = 0.05f, accent = 0xFFFF9933),

    // ---------------- बर्थडे / पार्टी
    EditTemplate("b_birthday", "हैप्पी बर्थडे", "बर्थडे / पार्टी", "जन्मदिन: कॉन्फ़ेटी, पॉप ज़ूम और ता-डा साउंड",
        "viv_candy", 0.85f, listOf(ZOOM_IN, BOUNCE, STAR, SLIDE_UP), 450, STRONG, 1800,
        title = "c23_2", titleText = "Happy Birthday", wholeFx = "confetti", introSfx = "tada", cutSfx = "pop", accent = 0xFFFFEB3B),
    EditTemplate("b_party", "पार्टी नाइट", "बर्थडे / पार्टी", "डिस्को लाइट, स्ट्रोब और हर बीट पर कट",
        "night_party", 0.9f, listOf(FLASH, SPIN_BLUR, CHROMA, CROSS_ZOOM), 300, STRONG, 1100,
        title = "c21_2", titleText = "PARTY", cutFx = "club_strobe", cutSfx = "swipe", accent = 0xFFB388FF),
    EditTemplate("b_kids", "बच्चों की मस्ती", "बर्थडे / पार्टी", "प्यारे चटक रंग, उछलते ट्रांज़िशन",
        "viv_pop", 0.85f, listOf(BOUNCE, HEART, STAR, SQUEEZE), 500, STRONG, 2000,
        title = "c23_3", titleText = "Fun Time", cutSfx = "boing", accent = 0xFF4FC3FF),
    EditTemplate("b_friends", "दोस्ती", "बर्थडे / पार्टी", "दोस्तों के साथ: गर्म फ़िल्म लुक, फ़िल्म रोल",
        "film_kodak", 0.85f, listOf(FILM_ROLL, WHIP_RIGHT, LIGHT_LEAK), 450, S, 1900,
        title = "c31_4", titleText = "FRIENDS", cutSfx = "swoosh", accent = 0xFFB6FF3B),

    // ---------------- एक्शन / स्पोर्ट्स
    EditTemplate("a_action", "एक्शन हीरो", "एक्शन / स्पोर्ट्स", "हीरो एंट्री: 3D टाइटल, शेक, इम्पैक्ट साउंड",
        "bolly_action", 0.9f, listOf(FLASH, WHIP_LEFT, CROSS_ZOOM, SPIN_BLUR), 300, STRONG, 1400,
        title = "c8_0", titleText = "HERO", cutFx = "shake_zoom", cutSfx = "impact", introSfx = "braam", accent = 0xFFE50914),
    EditTemplate("a_gym", "जिम / फ़िटनेस", "एक्शन / स्पोर्ट्स", "वर्कआउट: हाई कॉन्ट्रास्ट, बीट पल्स",
        "dramatic", 0.85f, listOf(ZOOM_IN, FLASH, WHIP_UP), 300, STRONG, 1200,
        title = "c16_1", titleText = "NO LIMITS", cutFx = "beat_pulse", cutSfx = "impact", accent = 0xFFFF6B3D),
    EditTemplate("a_cricket", "क्रिकेट हाईलाइट", "एक्शन / स्पोर्ट्स", "खेल की हाईलाइट: चमकीला रंग, व्हिप पैन, स्कोर बार टाइटल",
        "nat_green", 0.8f, listOf(WHIP_RIGHT, CROSS_ZOOM, WIPE), 350, STRONG, 1800,
        title = "c19_1", titleText = "HIGHLIGHTS", cutSfx = "whoosh_fast", accent = 0xFF8BC34A),
    EditTemplate("a_bike", "बाइक / कार", "एक्शन / स्पोर्ट्स", "गाड़ी का वीडियो: रेसिंग टाइटल, स्पीड ब्लर",
        "mo_teal", 0.85f, listOf(WHIP_LEFT, STRETCH, SPIN_BLUR), 300, STRONG, 1400,
        title = "c29_2", titleText = "FULL SPEED", cutFx = "velocity_flash", cutSfx = "whoosh_fast", accent = 0xFFFFE600),
    EditTemplate("a_gaming", "गेमिंग", "एक्शन / स्पोर्ट्स", "गेमिंग क्लिप: RGB ग्लिच, नियॉन और तेज़ कट",
        "night_neon", 0.9f, listOf(GLITCH, CHROMA, PIXELATE), 300, STRONG, 1300,
        title = "c20_1", titleText = "GAME ON", cutFx = "rgb_shake", cutSfx = "glitch", accent = 0xFF39FF14),

    // ---------------- 3D
    EditTemplate("d_cube", "3D क्यूब", "3D", "हर कट पर 3D क्यूब घूमता है, ऊपर 3D स्टील टाइटल",
        "crisp", 0.7f, listOf(CUBE), 700, S, 2200,
        title = "c16_3", titleText = "3D", cutSfx = "whoosh_fast", accent = 0xFFE3EAF2),
    EditTemplate("d_doors", "3D दरवाज़े", "3D", "दरवाज़े खुलते हैं और फ़्लिप होते हैं - असली 3D",
        "cine_hollywood", 0.7f, listOf(DOOR_3D, FLIP_3D, SWING_3D), 800, S, 2400,
        title = "c2_2", titleText = "OPEN", cutSfx = "swoosh", accent = 0xFFDDEBFF),
    EditTemplate("d_flip", "3D फ़्लिप स्टोरी", "3D", "कार्ड की तरह पलटते शॉट और टिल्ट ज़ूम",
        "viv_clean", 0.7f, listOf(FLIP_3D, TILT_ZOOM, CUBE, SWING_3D), 650, S, 2000,
        title = "c8_1", titleText = "STORY", introFx = "d3_flip_card", cutSfx = "swipe", accent = 0xFFFF5252),
    EditTemplate("d_space", "3D स्पेस", "3D", "अंतरिक्ष जैसा: 3D टनल इंट्रो, ग्लोब और गहरा नीला रंग",
        "night_purple", 0.85f, listOf(TILT_ZOOM, CUBE, PRISM), 700, S, 2400,
        title = "c30_3", titleText = "UNIVERSE", introFx = "d3_zoom_through", outroFx = "d3_globe", introSfx = "riser", accent = 0xFFB388FF),
    EditTemplate("d_parallax", "3D पैरालैक्स", "3D", "फ़ोटो में गहराई: 3D पैरालैक्स और डॉली ज़ूम",
        "film_fuji", 0.8f, listOf(SWING_3D, DISSOLVE, TILT_ZOOM), 800, S, 3000,
        title = "c3_1", titleText = "MEMORIES", wholeFx = "d3_parallax", photoMotion = false, accent = 0xFFBFE6FF),

    // ---------------- विंटेज / रेट्रो
    EditTemplate("r_vhs", "VHS 90s", "विंटेज / रेट्रो", "पुरानी VHS कैसेट जैसा: रंग बिखरे, स्कैन लाइन",
        "film_90s", 0.9f, listOf(GLITCH, CHROMA, FADE_BLACK), 400, S, 2000,
        title = "c21_1", titleText = "1995", wholeFx = "vhs_tape", cutSfx = "glitch", accent = 0xFFFF2D95),
    EditTemplate("r_oldfilm", "पुरानी फ़िल्म", "विंटेज / रेट्रो", "पुरानी रील: दाने, फ़िल्म बर्न और सीपिया",
        "film_old", 0.9f, listOf(FILM_BURN, FILM_ROLL, FADE_BLACK), 700, S, 2600,
        title = "c24_0", titleText = "Memories", wholeFx = "old_film", accent = 0xFFD7B98E),
    EditTemplate("r_bolly_retro", "रेट्रो बॉलीवुड", "विंटेज / रेट्रो", "70s-80s बॉलीवुड: गर्म रंग, ज़ूम और देसी टाइटल",
        "bolly_retro", 0.9f, listOf(ZOOM_IN, CIRCLE, DISSOLVE), 600, S, 2400,
        title = "c6_0", titleText = "पुरानी यादें", wholeFx = "film_grain", accent = 0xFFFFB347),
    EditTemplate("r_80s", "रेट्रो 80s", "विंटेज / रेट्रो", "80s सिंथवेव: गुलाबी-बैंगनी नियॉन",
        "film_80s", 0.9f, listOf(CHROMA, WIPE, PRISM), 450, STRONG, 1800,
        title = "c21_3", titleText = "RETRO", wholeFx = "retro_80s", accent = 0xFFFF2D95),

    // ---------------- मूडी / सैड
    EditTemplate("m_sad", "सैड स्टेटस", "मूडी / सैड", "उदास गाने के लिए: ठंडा फीका रंग, धीमे डिज़ॉल्व",
        "mo_sad", 0.9f, listOf(DISSOLVE, FADE_BLACK, BLUR), 1100, S, 3600,
        title = "c18_0", titleText = "alone", wholeFx = "rain", videoPush = 0.05f, accent = 0xFF90A4AE),
    EditTemplate("m_dark", "डार्क मूड", "मूडी / सैड", "गहरा अंधेरा लुक, धुआँ और धीमा ज़ूम",
        "mo_dark", 0.9f, listOf(FADE_BLACK, LUMA, DISSOLVE), 900, S, 3000,
        title = "c13_3", titleText = "DARK", introFx = "fog", introSfx = "drone", accent = 0xFF5A0000),
    EditTemplate("m_bw", "ब्लैक एंड व्हाइट", "मूडी / सैड", "क्लासिक ब्लैक-व्हाइट: फ़िल्म दाने और सिल्वर टाइटल",
        "bw_film", 1f, listOf(DISSOLVE, FADE_BLACK, LUMA), 800, S, 3000,
        title = "c3_0", titleText = "TIMELESS", wholeFx = "film_grain", accent = 0xFFE0E0E0),

    // ---------------- नेचर
    EditTemplate("n_green", "हरियाली", "नेचर", "जंगल / खेत: गहरा हरा रंग, धीमे क्रॉस-ज़ूम",
        "nat_lush", 0.85f, listOf(DISSOLVE, CROSS_ZOOM, LIGHT_LEAK), 900, S, 3200,
        title = "c18_3", titleText = "NATURE", videoPush = 0.06f, accent = 0xFF8BC34A),
    EditTemplate("n_sunset", "सनसेट", "नेचर", "सूरज ढलना: गोल्डन आवर, लेंस फ्लेयर",
        "nat_sunset", 0.9f, listOf(LENS_FLARE, DISSOLVE, GOD_RAYS), 1000, S, 3400,
        title = "c17_0", titleText = "Golden Hour", introFx = "lens_flare", accent = 0xFFFFB86B),
    EditTemplate("n_rain", "बारिश", "नेचर", "मानसून: ठंडे रंग, बारिश की बूँदें, रिपल ट्रांज़िशन",
        "mo_rain", 0.85f, listOf(RIPPLE, DISSOLVE, BLUR), 900, S, 3000,
        title = "c9_4", titleText = "बारिश", wholeFx = "rain", accent = 0xFF4FC3F7),

    // ---------------- बिज़नेस / न्यूज़
    EditTemplate("x_news", "न्यूज़ ब्रेकिंग", "बिज़नेस / न्यूज़", "ख़बर वाला वीडियो: पीली न्यूज़ बार, साफ़ कट",
        "crisp", 0.7f, listOf(WIPE, SLIDE_LEFT, BARS), 400, S, 3000,
        title = "c19_0", titleText = "BREAKING NEWS", introSfx = "notification", cutSfx = "swipe", photoMotion = true, accent = 0xFFFFD60A),
    EditTemplate("x_promo", "प्रोडक्ट प्रोमो", "बिज़नेस / न्यूज़", "दुकान / प्रोडक्ट का विज्ञापन: शार्प रंग, 3D टिल्ट, क्रोम टाइटल",
        "viv_sharp", 0.8f, listOf(TILT_ZOOM, CROSS_ZOOM, SLIDE_UP), 500, STRONG, 1800,
        title = "c2_1", titleText = "NEW LAUNCH", end = "c19_2", endText = "अभी ख़रीदें", cutSfx = "whoosh_fast", accent = 0xFFDDEBFF),
    EditTemplate("x_corporate", "कॉर्पोरेट", "बिज़नेस / न्यूज़", "प्रोफ़ेशनल: साफ़ ठंडा रंग, मिनिमल टाइटल, स्मूद स्लाइड",
        "cool_steel", 0.7f, listOf(SLIDE_LEFT, DISSOLVE, WIPE), 600, S, 3200,
        title = "c26_4", titleText = "OUR STORY", end = "c18_1", endText = "Thank you", accent = 0xFF00B8D4),
    // ---------------- स्लो-मो (viral SlowMo edits)
    EditTemplate("sm_slowmo", "स्लो मोशन", "स्लो-मो", "हर शॉट आधी स्पीड पर, हल्का ग्लो और स्मूद ब्लर ट्रांज़िशन",
        "viv_clean", 0.8f, listOf(DISSOLVE, BLUR, DREAM), 700, S, 2600,
        title = "c18_3", titleText = "slow down", wholeFx = "slowmo_glow", cutSfx = "swoosh", speed = 0.5f, accent = 0xFFFFFFFF),
    EditTemplate("sm_viral", "वायरल स्लो-मो", "स्लो-मो", "स्लो-मो + बीट पर वेलोसिटी ब्लर और फ्लैश - रील वाला ट्रेंड",
        "viv_reel", 0.9f, listOf(FLASH, CROSS_ZOOM, WHIP_LEFT), 350, STRONG, 1800,
        title = "c4_2", titleText = "VIBE", wholeFx = "heavy_hd", cutFx = "velocity_blur", cutSfx = "whoosh_fast", speed = 0.5f, accent = 0xFFFF3FA4),
    EditTemplate("sm_heavy_hd", "हेवी HD स्लो-मो", "स्लो-मो", "4K जैसी साफ़ डिटेल, गहरे रंग और धीमी चाल",
        "hd_4k_ultra", 0.9f, listOf(CROSS_ZOOM, DISSOLVE, ZOOM_IN), 500, S, 2400,
        title = "c2_1", titleText = "HD", wholeFx = "hd_4k_clarity", cutFx = "zoom_blur_beat", cutSfx = "whoosh_fast", speed = 0.5f, accent = 0xFF7FF6FF),
    EditTemplate("sm_sad", "सैड स्लो-मो", "स्लो-मो", "नीले-ग्रे रंग, किनारों पर ब्लर और धीमे फेड",
        "mo_sad", 0.85f, listOf(DISSOLVE, FADE_BLACK, DREAM), 900, S, 3000,
        title = "c18_0", titleText = "alone", wholeFx = "sad_vibe", introSfx = "drone", speed = 0.5f, accent = 0xFF90A4AE),
    EditTemplate("sm_new_trend", "न्यू ट्रेंड स्लो-मो", "स्लो-मो", "स्लो-मो के बीच बीट पर ज़ूम-ब्लर झटका",
        "viv_punch", 0.85f, listOf(ZOOM_IN, WHIP_RIGHT, SPIN_BLUR), 400, STRONG, 2000,
        title = "c8_2", titleText = "NEW TREND", cutFx = "beat_zoom_blur", cutSfx = "swipe", speed = 0.6f, accent = 0xFFFF5252),
    EditTemplate("sm_dslr", "DSLR स्लो-मो", "स्लो-मो", "कैमरे जैसा बैकग्राउंड ब्लर (बोकेह) और धीमी चाल",
        "por_natural", 0.8f, listOf(BOKEH, DISSOLVE, LUMA), 700, S, 2800,
        title = "c24_1", titleText = "Portrait", wholeFx = "dslr_portrait", introFx = "focus_in", speed = 0.5f, accent = 0xFFFFF1D6),
    EditTemplate("sm_glow", "ग्लो स्लो-मो", "स्लो-मो", "चमकता चेहरा, सॉफ्ट ग्लो, 0.75x स्पीड",
        "por_glow", 0.85f, listOf(BOKEH, OVEREXPOSE, DISSOLVE), 600, S, 2400,
        title = "c14_1", titleText = "Glow", wholeFx = "glow_portrait", cutSfx = "swoosh", speed = 0.75f, accent = 0xFFFFB6D9),

    // ---------------- ट्रेंडिंग (more)
    EditTemplate("t_insta_trend", "इंस्टाग्राम ट्रेंडिंग", "ट्रेंडिंग", "तेज़ बीट कट, RGB शेक और ज़ूम-ब्लर",
        "viv_insta", 0.85f, listOf(WHIP_LEFT, CROSS_ZOOM, CHROMA, WHIP_UP), 300, STRONG, 1100,
        title = "c5_2", titleText = "TRENDING", cutFx = "rgb_beat_shake", introFx = "flash_zoom_out", cutSfx = "swipe", videoPush = 0.05f, accent = 0xFFFF3FA4),
    EditTemplate("t_4k_trend", "4K ट्रेंडिंग", "ट्रेंडिंग", "4K क्लैरिटी, पंची कलर और साफ़ कट",
        "hd_4k_crisp", 0.9f, listOf(CROSS_ZOOM, SLIDE_LEFT, ZOOM_IN), 400, S, 1800,
        title = "c2_3", titleText = "4K", wholeFx = "hd_4k_clarity", cutSfx = "whoosh_fast", accent = 0xFF7FF6FF),
    EditTemplate("t_gangster", "गैंगस्टर वाइब", "ट्रेंडिंग", "डार्क कॉन्ट्रास्ट, ग्रेन, व्हिप पैन और ब्राम साउंड",
        "cine_thriller", 0.9f, listOf(WHIP_LEFT, FADE_BLACK, WHIP_RIGHT), 350, STRONG, 1600,
        title = "c11_2", titleText = "BOSS", wholeFx = "gangster_vibe", cutFx = "earthquake_blur", introSfx = "braam", cutSfx = "impact", speed = 0.8f, accent = 0xFFB0BEC5),
    EditTemplate("t_the_end", "द एंड", "ट्रेंडिंग", "आख़िर में धीरे-धीरे ब्लैक-एंड-व्हाइट होकर खत्म",
        "cine_epic", 0.85f, listOf(DISSOLVE, FADE_BLACK, LIGHT_LEAK), 700, S, 2600,
        title = "c3_1", titleText = "MEMORIES", end = "c0_3", endText = "THE END", outroFx = "the_end", introSfx = "riser", accent = 0xFFFFFFFF),
    EditTemplate("t_stop_motion", "स्टॉप मोशन", "ट्रेंडिंग", "छोटे-छोटे झटकेदार शॉट, स्टॉप-मोशन जैसा",
        "film_analog", 0.8f, listOf(FLASH), 200, STRONG, 700,
        title = "c22_0", titleText = "STOP", wholeFx = "stop_motion", cutSfx = "click", accent = 0xFFFFC46B),
    EditTemplate("t_live_photo", "लाइव फोटो", "ट्रेंडिंग", "हर फोटो/शॉट धुंधले से साफ़ होकर ज़िंदा होता है",
        "soft_air", 0.8f, listOf(DISSOLVE, ZOOM_OUT, BOKEH), 600, S, 2200,
        title = "c18_2", titleText = "live", cutFx = "live_photo", cutSfx = "shutter", accent = 0xFFFFFFFF),
    EditTemplate("t_five_clip", "5 क्लिप एडिट", "ट्रेंडिंग", "5 शॉट की तेज़ कहानी, क्रॉस-ज़ूम और व्हिप",
        "viv_pop", 0.85f, listOf(CROSS_ZOOM, WHIP_LEFT, ZOOM_IN, WHIP_UP, FLASH), 350, STRONG, 1600,
        title = "c26_2", titleText = "5 MOMENTS", cutFx = "zoom_blur_beat", cutSfx = "whoosh_fast", accent = 0xFFFFD60A),
    EditTemplate("t_handheld", "हैंडहेल्ड व्लॉग", "ट्रेंडिंग", "हाथ में कैमरे जैसा हल्का हिलना, नैचुरल रंग",
        "lively", 0.8f, listOf(SLIDE_LEFT, WHIP_RIGHT, DISSOLVE), 450, S, 2200,
        title = "c18_1", titleText = "vlog", wholeFx = "handheld_cam", cutSfx = "swipe", accent = 0xFF8BC34A),
    EditTemplate("t_freeze_flash", "फ्रीज़ फ्लैश", "ट्रेंडिंग", "हर कट पर ब्लैक-एंड-व्हाइट फ्लैश और ज़ूम",
        "viv_sharp", 0.85f, listOf(FLASH, ZOOM_IN, OVEREXPOSE), 300, STRONG, 1500,
        title = "c0_4", titleText = "FREEZE", cutFx = "freeze_flash", cutSfx = "shutter", accent = 0xFFFFFFFF),
    EditTemplate("t_neon_edge", "नियॉन एज बीट", "ट्रेंडिंग", "बीट पर चमकती नियॉन आउटलाइन",
        "night_neon", 0.85f, listOf(GLITCH, CHROMA, PRISM), 350, STRONG, 1400,
        title = "c5_4", titleText = "NEON", cutFx = "edge_neon_beat", cutSfx = "glitch", accent = 0xFF00E5FF),
    EditTemplate("t_shine", "शाइन स्वीप", "ट्रेंडिंग", "चमकती रोशनी की पट्टी और सनफ्लेयर",
        "golden", 0.8f, listOf(LIGHT_LEAK, LENS_FLARE, DISSOLVE), 600, S, 2200,
        title = "c1_2", titleText = "SHINE", wholeFx = "shine_sweep", introFx = "sun_flare_sweep", cutSfx = "swoosh", accent = 0xFFFFE08A),

    // ---------------- DSLR / सिनेमैटिक (more)
    EditTemplate("c_dslr_cinema", "DSLR सिनेमा", "सिनेमैटिक", "बैकग्राउंड बोकेह ब्लर, ब्लैक बार और टील-ऑरेंज",
        "teal_orange", 0.85f, listOf(FADE_BLACK, BOKEH, DISSOLVE), 800, S, 3000,
        title = "c0_1", titleText = "CINEMATIC", wholeFx = "cinema_dof", introFx = "focus_in", introSfx = "boom", videoPush = 0.05f, accent = 0xFFFFB347),
    EditTemplate("c_pro_mist", "प्रो मिस्ट फ़िल्म", "सिनेमैटिक", "कैमरा फ़िल्टर जैसी नरम रोशनी, फ़िल्म रंग",
        "film_portra", 0.85f, listOf(DISSOLVE, LIGHT_LEAK, FILM_BURN), 800, S, 3000,
        title = "c24_0", titleText = "Golden Days", wholeFx = "pro_mist", introSfx = "drone", videoPush = 0.05f, accent = 0xFFFFF1D6),
    EditTemplate("c_rack_focus", "रैक फोकस", "सिनेमैटिक", "फोकस आगे-पीछे खिसकता है, फ़िल्म जैसा",
        "cine_hollywood", 0.85f, listOf(BOKEH, DISSOLVE, LUMA), 800, S, 3000,
        title = "c3_2", titleText = "FOCUS", wholeFx = "rack_focus", introSfx = "riser", accent = 0xFFFFE08A),
    EditTemplate("v_tilt_shift", "मिनिएचर सिटी", "व्लॉग / ट्रैवल", "टिल्ट-शिफ्ट ब्लर: शहर खिलौने जैसा दिखे",
        "viv_summer", 0.85f, listOf(SLIDE_LEFT, CROSS_ZOOM, DISSOLVE), 500, S, 2200,
        title = "c26_1", titleText = "TINY CITY", wholeFx = "tilt_shift_dslr", cutSfx = "swipe", accent = 0xFF8BC34A),
    EditTemplate("w_dslr_wedding", "DSLR वेडिंग", "शादी / प्यार", "बोकेह लाइट, सुनहरी बारिश और धीमी चाल",
        "wed_golden", 0.85f, listOf(BOKEH, DISSOLVE, LIGHT_LEAK), 900, S, 3200,
        title = "c7_0", titleText = "शुभ विवाह", end = "c25_0", endText = "धन्यवाद", wholeFx = "gold_bokeh_rain", introFx = "dslr_bokeh", introSfx = "ding", speed = 0.7f, accent = 0xFFE8C66A),
    EditTemplate("w_love_bokeh", "लव बोकेह", "शादी / प्यार", "दिल वाले बोकेह और गुलाबी सॉफ्ट रंग",
        "wed_pastel", 0.85f, listOf(HEART, DISSOLVE, BOKEH), 700, S, 2800,
        title = "c14_0", titleText = "Forever", wholeFx = "love_bokeh", cutSfx = "swoosh", speed = 0.8f, accent = 0xFFFFB6D9),
    EditTemplate("p_strobe", "स्ट्रोब पार्टी", "बर्थडे / पार्टी", "बीट पर ब्लैक-एंड-व्हाइट स्ट्रोब और तेज़ कट",
        "night_party", 0.85f, listOf(FLASH, GLITCH, ZOOM_IN), 300, STRONG, 1200,
        title = "c21_2", titleText = "PARTY", cutFx = "strobe_bw", cutSfx = "impact", accent = 0xFFFF2D95),

    // ---------------- स्टेटस / लिरिकल (WhatsApp / Insta status, 30 s)
    EditTemplate("st_lyrical", "लिरिकल स्टेटस", "स्टेटस / लिरिकल", "गाने के बोल के लिए: सॉफ्ट रंग, धीमी ज़ूम और शब्द-दर-शब्द टाइटल",
        "soft_dream", 0.85f, listOf(DISSOLVE, SOFT_FADE, BOKEH), 800, S, 3000,
        title = "c14_0", titleText = "तेरी याद", wholeFx = "leak_warm", clipCombo = ClipCombo.FLOAT, videoPush = 0.04f, accent = 0xFFFFB6D9),
    EditTemplate("st_whatsapp", "व्हाट्सऐप स्टेटस", "स्टेटस / लिरिकल", "30 सेकंड का स्टेटस: बीट पर कट, ग्लो और पॉप एंट्री",
        "viv_glow", 0.85f, listOf(FLASH_ZOOM, LIGHT_SWEEP, ZOOM_SLIDE), 400, STRONG, 1800,
        title = "c4_2", titleText = "Status", cutFx = "zoom_punch", cutSfx = "swoosh", clipIn = ClipMotion.POP, clipInMs = 350, accent = 0xFF25D366),
    EditTemplate("st_sad_lyric", "सैड लिरिक्स", "स्टेटस / लिरिकल", "दर्द भरे गाने: बारिश, ठंडा रंग और धीरे-धीरे फेड",
        "mo_sad", 0.9f, listOf(FILM_DISSOLVE, FADE_BLACK, DEFOCUS), 1100, S, 3600,
        title = "c18_0", titleText = "टूटा दिल", wholeFx = "rain_light", clipIn = ClipMotion.FADE, clipInMs = 700, speed = 0.8f, accent = 0xFF90A4AE),
    EditTemplate("st_love_lyric", "लव लिरिक्स", "स्टेटस / लिरिकल", "रोमांटिक बोल: गुलाब की पंखुड़ियाँ और हार्ट ट्रांज़िशन",
        "wed_pastel", 0.85f, listOf(HEART, DISSOLVE, HEART_BURST), 800, S, 3000,
        title = "c14_3", titleText = "Tum Ho", wholeFx = "rose_petals_fall", clipCombo = ClipCombo.DRIFT, accent = 0xFFFF6FA5),
    EditTemplate("st_attitude", "एटीट्यूड स्टेटस", "स्टेटस / लिरिकल", "स्वैग वाला लुक: डार्क रंग, स्लैम कट और बास",
        "cine_moody_dark", 0.85f, listOf(CAMERA_IMPACT, CRASH_ZOOM, RGB_SPLIT), 350, STRONG, 1500,
        title = "c8_0", titleText = "ATTITUDE", cutFx = "shake_rgb_hit", cutSfx = "impact", clipIn = ClipMotion.PUNCH, clipInMs = 400, accent = 0xFFFF3B30),
    EditTemplate("st_devotional", "भक्ति स्टेटस", "स्टेटस / लिरिकल", "भजन / आरती: सुनहरी रोशनी, दिव्य किरणें और धीमी चाल",
        "warm_candle", 0.85f, listOf(GOD_RAYS, DISSOLVE, LIGHT_LEAK), 900, S, 3200,
        title = "c25_2", titleText = "जय श्री राम", wholeFx = "floating_dust", introSfx = "ding", clipCombo = ClipCombo.KEN_BURNS, accent = 0xFFFFB300),

    // ---------------- यूट्यूब
    EditTemplate("yt_intro", "यूट्यूब इंट्रो", "यूट्यूब", "चैनल इंट्रो: तेज़ ज़ूम, ग्लिच टाइटल और राइज़र साउंड",
        "viv_sharp", 0.85f, listOf(CRASH_ZOOM, GLITCH_ZOOM, LIGHT_SWEEP), 400, STRONG, 1200,
        title = "c20_1", titleText = "MY CHANNEL", introFx = "flare_sun", introSfx = "riser", cutSfx = "whoosh_fast", clipIn = ClipMotion.ZOOM_OUT, clipInMs = 350, accent = 0xFFFF0000),
    EditTemplate("yt_subscribe", "सब्सक्राइब एंड", "यूट्यूब", "आख़िर में Subscribe कार्ड, क्लीन कट और पॉप साउंड",
        "vlog_bright", 0.8f, listOf(PUSH, FAST_SLIDE, DIP_WHITE), 450, S, 2600,
        title = "c18_3", titleText = "Welcome", end = "c19_1", endText = "SUBSCRIBE करें", cutSfx = "swipe", introSfx = "pop", accent = 0xFFFF0000),
    EditTemplate("yt_outro", "यूट्यूब आउट्रो", "यूट्यूब", "वीडियो का अंत: फेड, लाइक-शेयर टेक्स्ट और सॉफ्ट म्यूज़िक कट",
        "vlog_natural", 0.75f, listOf(SOFT_FADE, DISSOLVE, PULL_OUT), 700, S, 3000,
        end = "c19_2", endText = "Like • Share • Subscribe", outroFx = "vignette_soft", clipIn = ClipMotion.FADE, accent = 0xFFFFFFFF),
    EditTemplate("yt_podcast", "पॉडकास्ट क्लिप", "यूट्यूब", "बातचीत वाली क्लिप: साफ़ चेहरा, धीमे कट, कोई झटका नहीं",
        "por_natural", 0.7f, listOf(MORPH_CUT, SOFT_FADE, DISSOLVE), 350, S, 4500, beatSync = false,
        title = "c0_1", titleText = "Podcast", wholeFx = "clarity_boost", clipCombo = ClipCombo.KEN_BURNS, accent = 0xFF7C4DFF),
    EditTemplate("yt_shorts_hook", "शॉर्ट्स हुक", "यूट्यूब", "पहले 2 सेकंड में ध्यान खींचे: क्रैश ज़ूम, फ्लैश और तेज़ कट",
        "viv_punch", 0.9f, listOf(CRASH_ZOOM, COLOR_FLASH, WHIP_DOWN), 300, STRONG, 1100,
        title = "c4_4", titleText = "रुको! ये देखो", introFx = "exposure_flash", cutSfx = "whoosh_fast", clipIn = ClipMotion.PUNCH, clipInMs = 300, accent = 0xFFFFD60A),
    EditTemplate("yt_vlog_chapter", "व्लॉग चैप्टर", "यूट्यूब", "हर हिस्से का नाम: लोअर-थर्ड जैसे टाइटल, स्मूद पुश",
        "vlog_golden", 0.8f, listOf(PUSH, OFFSET_SLIDE, ZOOM_SLIDE), 450, S, 3200,
        title = "c3_1", titleText = "Chapter 1", cutSfx = "swoosh", clipIn = ClipMotion.SLIDE_LEFT, clipInMs = 400, accent = 0xFF00B0FF),

    // ---------------- एजुकेशन
    EditTemplate("ed_listicle", "टॉप 5 लिस्ट", "एजुकेशन", "Top 5 / फ़ैक्ट्स वीडियो: नंबर टाइटल, साफ़ कट और टिक साउंड",
        "viv_clean", 0.8f, listOf(PUSH, SLIDE_UP, WIPE_LEFT), 400, S, 3000,
        title = "c2_1", titleText = "TOP 5", cutSfx = "click", clipIn = ClipMotion.RISE, clipInMs = 400, accent = 0xFF00E5FF),
    EditTemplate("ed_before_after", "पहले / बाद में", "एजुकेशन", "Before / After: स्प्लिट ट्रांज़िशन और फ्लैश तुलना",
        "hd_4k_crisp", 0.75f, listOf(SPLIT_OPEN, WIPE, BARN_DOOR_V), 600, S, 3000, beatSync = false,
        title = "c2_2", titleText = "BEFORE → AFTER", cutFx = "flash_white", cutSfx = "shutter", accent = 0xFF76FF03),
    EditTemplate("ed_reaction", "रिएक्शन वीडियो", "एजुकेशन", "रिएक्शन / रिव्यू: पंच ज़ूम, कैमरा शेक और पॉप साउंड",
        "viv_pop", 0.85f, listOf(CAMERA_SHAKE, CRASH_ZOOM, POP), 350, STRONG, 2000,
        title = "c23_2", titleText = "OMG", cutSfx = "pop", clipIn = ClipMotion.PUNCH, clipInMs = 300, accent = 0xFFFF9100),
    EditTemplate("ed_tutorial", "ट्यूटोरियल", "एजुकेशन", "स्टेप-बाय-स्टेप: साफ़ HD रंग, धीमे कट, कोई तेज़ इफेक्ट नहीं",
        "hd_mobile_fix", 0.7f, listOf(SOFT_FADE, PUSH, DISSOLVE), 400, S, 4500, beatSync = false,
        title = "c0_2", titleText = "Step 1", wholeFx = "clarity_boost", clipIn = ClipMotion.FADE, accent = 0xFF448AFF),
    EditTemplate("ed_facts", "रोचक तथ्य", "एजुकेशन", "Facts / Mystery: डार्क रंग, धीमा ज़ूम और रहस्य वाला ड्रोन",
        "cine_cold_blue", 0.85f, listOf(DEFOCUS, FILM_DISSOLVE, ZOOM_BLUR), 700, S, 3200,
        title = "c9_4", titleText = "क्या आप जानते हैं?", wholeFx = "vignette_soft", introSfx = "drone", clipCombo = ClipCombo.KEN_BURNS, accent = 0xFF18FFFF),

    // ---------------- बिज़नेस
    EditTemplate("x_flash_sale", "फ़्लैश सेल", "बिज़नेस / न्यूज़", "ऑफ़र / सेल: तेज़ कट, कलर फ्लैश और बड़ा टाइटल",
        "viv_punch", 0.9f, listOf(COLOR_FLASH, CRASH_ZOOM, SPLIT_CLOSE), 300, STRONG, 1200,
        title = "c4_2", titleText = "50% OFF", end = "c0_3", endText = "आज ही ख़रीदें", cutSfx = "swipe", introSfx = "braam", clipIn = ClipMotion.POP, clipInMs = 300, accent = 0xFFFF1744),
    EditTemplate("x_price_tag", "प्राइस टैग", "बिज़नेस / न्यूज़", "प्रोडक्ट + दाम: साफ़ रंग, स्लाइड एंट्री और डिंग",
        "viv_clean", 0.8f, listOf(PUSH, SLIDE_LEFT, ZOOM_SLIDE), 400, S, 2400,
        title = "c3_2", titleText = "₹ 999 only", cutSfx = "ding", clipIn = ClipMotion.SLIDE_RIGHT, clipInMs = 400, accent = 0xFFFFC400),
    EditTemplate("x_real_estate", "रियल एस्टेट", "बिज़नेस / न्यूज़", "घर / फ़्लैट टूर: चौड़ा क्लीन लुक, धीमा पुश, प्रीमियम फील",
        "hd_hdr_natural", 0.8f, listOf(DISSOLVE, PUSH, PERSPECTIVE_ZOOM), 800, S, 3600, beatSync = false,
        title = "c5_0", titleText = "Dream Home", end = "c3_0", endText = "Call Now", outroFx = "vignette_soft", videoPush = 0.05f, accent = 0xFF00C853),
    EditTemplate("x_restaurant", "रेस्टोरेंट / फ़ूड", "बिज़नेस / न्यूज़", "खाने का प्रोमो: स्वादिष्ट गर्म रंग, क्लोज़-अप ज़ूम",
        "food_delicious", 0.9f, listOf(ZOOM_BLUR, PUSH, DISSOLVE), 450, S, 2200,
        title = "c6_1", titleText = "Taste It", cutSfx = "swoosh", clipCombo = ClipCombo.ZOOM_IN_OUT, accent = 0xFFFF6D00),

    // ---------------- त्योहार / परिवार
    EditTemplate("f_navratri", "नवरात्रि / गरबा", "त्योहार / भक्ति", "डांडिया की धुन: रंगीन रोशनी, बीट पर कट और घूमते ट्रांज़िशन",
        "bolly_festival", 0.9f, listOf(SPIN_360, KALEIDOSCOPE, FLASH_ZOOM), 400, STRONG, 1500,
        title = "c25_2", titleText = "शुभ नवरात्रि", wholeFx = "glitter", cutSfx = "swoosh", clipCombo = ClipCombo.BEAT_BOUNCE, accent = 0xFFFF4081),
    EditTemplate("w_anniversary", "सालगिरह", "शादी / प्यार", "Anniversary: पुरानी यादें, सुनहरा रंग और दिल वाले ट्रांज़िशन",
        "wed_golden", 0.85f, listOf(FILM_DISSOLVE, HEART, LIGHT_LEAK), 900, S, 3000,
        title = "c14_3", titleText = "Happy Anniversary", end = "c25_0", endText = "हमेशा साथ", wholeFx = "leak_vintage", clipCombo = ClipCombo.KEN_BURNS, accent = 0xFFFFD54F),
    EditTemplate("w_save_date", "सेव द डेट", "शादी / प्यार", "शादी का न्योता: सफ़ेद-सुनहरा लुक, कर्टेन एंट्री और तारीख़",
        "wed_ivory", 0.85f, listOf(CURTAIN, DISSOLVE, DIP_WHITE), 900, S, 3200,
        title = "c7_0", titleText = "Save The Date", end = "c25_1", endText = "12 • 02 • 2027", wholeFx = "floating_dust", introSfx = "ding", clipIn = ClipMotion.FLOAT_IN, clipInMs = 700, accent = 0xFFE8C66A),

    // ---------------- व्लॉग
    EditTemplate("v_photo_dump", "फ़ोटो डंप", "व्लॉग / ट्रैवल", "बहुत सारी फ़ोटो: तेज़ स्लाइड, शटर साउंड और पोलरॉइड फ़्रेम जैसा फील",
        "film_portra", 0.85f, listOf(FAST_SLIDE, PUSH, WHIP_LEFT, DIP_WHITE), 250, STRONG, 800,
        title = "c31_4", titleText = "photo dump", cutSfx = "shutter", clipIn = ClipMotion.DROP, clipInMs = 300, accent = 0xFFFFFFFF),
    EditTemplate("v_date_stamp", "डेट स्टैम्प व्लॉग", "व्लॉग / ट्रैवल", "पुराने कैमरे जैसा: कोडक रंग, फ़िल्म दाने और तारीख़ टाइटल",
        "film_kodak", 0.85f, listOf(FILM_ROLL, FILM_DISSOLVE, LIGHT_LEAK), 500, S, 2600,
        title = "c31_4", titleText = "'26 12 28", wholeFx = "kodak_look", cutSfx = "click", accent = 0xFFFF9100),
    EditTemplate("v_map_travel", "ट्रैवल मैप", "व्लॉग / ट्रैवल", "शहर से शहर: ज़ूम-थ्रू ट्रांज़िशन, जगह का नाम और व्हूश",
        "vlog_clear_sky", 0.85f, listOf(INFINITE_ZOOM, FLY_THROUGH, PULL_IN), 600, S, 2800,
        title = "c26_1", titleText = "GOA → MANALI", cutSfx = "whoosh_long", clipIn = ClipMotion.ZOOM_IN, accent = 0xFF00B8D4),
    EditTemplate("v_summer_vlog", "समर व्लॉग", "व्लॉग / ट्रैवल", "गर्मी की छुट्टी: चमकीले रंग, सन फ्लेयर और स्लाइड",
        "vlog_summer", 0.85f, listOf(SUN_FLARE_CUT, OFFSET_SLIDE, ZOOM_SLIDE), 450, S, 2200,
        title = "c26_2", titleText = "Summer", cutSfx = "swoosh", clipCombo = ClipCombo.DRIFT, accent = 0xFFFFC107),

    // ---------------- गेमिंग
    EditTemplate("a_gaming_montage", "गेमिंग मोंटाज", "एक्शन / स्पोर्ट्स", "किल-मोंटाज: स्पीड रैंप, RGB स्प्लिट, बास और शेक",
        "night_neon_blue", 0.9f, listOf(SPEED_RAMP, RGB_SPLIT, CAMERA_IMPACT, GLITCH_ZOOM), 300, STRONG, 1000,
        title = "c20_1", titleText = "CLUTCH", cutFx = "shake_rgb_hit", cutSfx = "impact", clipIn = ClipMotion.SHAKE_IN, clipInMs = 300, accent = 0xFF00E676),
    EditTemplate("a_esports", "ईस्पोर्ट्स हाईलाइट", "एक्शन / स्पोर्ट्स", "टूर्नामेंट हाईलाइट: नियॉन फ्लैश, लेज़र और तेज़ कट",
        "night_neon_pink", 0.9f, listOf(NEON_FLASH, VHS_DISTORT, CRASH_ZOOM), 300, STRONG, 1200,
        title = "c21_1", titleText = "VICTORY", wholeFx = "laser_beams", cutSfx = "glitch", accent = 0xFFE040FB),
)

/** Pure builder (unit-tested): applies [t] to [base]. */
object TemplateEngine {
    private const val MIN_SHOT = 700L

    fun byId(id: String) = EDIT_TEMPLATES.firstOrNull { it.id == id } ?: CloudTemplates.templates.value.firstOrNull { it.id == id }

    fun titleStyle(presetId: String?): TextStyle? {
        val p = CINEMATIC_PRESETS.firstOrNull { it.id == presetId } ?: return null
        return p.style(TextStyle()).copy(sizeSp = 34f)
    }

    /** The main music clip (longest, not voiceover / sfx). */
    fun music(p: Project): AudioClip? = p.audio.filter { !it.isVoiceover && !it.isSfx }.maxByOrNull { it.durationMs }

    /** Beat times of [a] on the timeline. */
    fun beatTimes(a: AudioClip): List<Long> = a.beats.map { a.startMs + ((it - a.trimStartMs) / a.speed).toLong() }.filter { it in a.startMs..a.endMs }.sorted()

    fun build(
        base: Project, t: EditTemplate, o: TemplateOptions,
        okEffects: Set<String>, sfxFiles: Map<String, String>,
        /** Ready file of [EditTemplate.lut] (null = not downloaded -> the filter is used instead). */
        lutPath: String? = null,
    ): Project {
        if (base.clips.isEmpty()) return base
        val beats = music(base)?.let { beatTimes(it) }.orEmpty()
        // ---- shots (cut pace / beat sync)
        var cursor = 0L
        val clips = base.clips.mapIndexed { i, c0 ->
            var c = if (t.lut != null && lutPath != null) c0.copy(filterId = "none", lutId = t.lut, lutPath = lutPath, lutIntensity = t.lutK)
            else c0.copy(filterId = t.filter, filterIntensity = t.filterK, lutId = null, lutPath = null)
            if (!c.isPhoto && t.speed in 0.2f..0.99f && kotlin.math.abs(c.speed - 1f) < 0.01f) c = c.copy(speed = t.speed)
            // speed ramp: fast shot -> slow hero shot -> fast ... (only shots the user left at 1x)
            if (!c.isPhoto && t.rampFast > 0f && t.rampSlow > 0f && kotlin.math.abs(c0.speed - 1f) < 0.01f) {
                val sp = if (i % 2 == 0) t.rampFast else t.rampSlow
                // a slow hero shot needs enough source; a fast one needs 2x the length
                if (c.sourceDurationMs >= 900) c = c.copy(speed = sp.coerceIn(0.25f, 4f))
            }
            if (t.brightness != 0f) c = c.copy(grade = c.grade.copy(brightness = (c0.grade.brightness + t.brightness).coerceIn(-1f, 1f)))
            if (t.audioBlendMs > 0 && c.hasAudio && !c.isPhoto) c = c.copy(fadeInMs = maxOf(c0.fadeInMs, if (i > 0) t.audioBlendMs else 0), fadeOutMs = maxOf(c0.fadeOutMs, if (i < base.clips.lastIndex) t.audioBlendMs else 0))
            var want: Long? = null
            if (o.autoCut && t.paceMs > 0) want = t.paceMs
            if (c.isPhoto && want == null) want = if (t.paceMs > 0) t.paceMs else c.durationMs
            val w0 = want
            if (w0 != null && o.autoCut && t.beatSync && beats.size >= 2) {
                val from = cursor
                val target = from + w0
                beats.filter { it > from + MIN_SHOT && it in (from + w0 * 6 / 10)..(from + w0 * 17 / 10) }
                    .minByOrNull { kotlin.math.abs(it - target) }?.let { want = it - cursor }
            }
            if (want != null) {
                if (c.isPhoto) c = c.copy(trimStartMs = 0, trimEndMs = (want!! * c.speed).toLong().coerceAtMost(c.sourceDurationMs).coerceAtLeast(MIN_SHOT))
                else if (c.durationMs > want!! * 13 / 10 && !c.reversed) {
                    // keep the start of the shot (skip a little dead air at the very start)
                    val lenSrc = (want!! * c.speed).toLong()
                    val skip = minOf((c.trimEndMs - c.trimStartMs - lenSrc) * 15 / 100, 800L)
                    val s = (c.trimStartMs + skip).coerceIn(c.minTrimMs, c.maxTrimMs - lenSrc)
                    c = c.copy(trimStartMs = s, trimEndMs = s + lenSrc)
                }
            }
            // motion: Ken Burns on photos, slow push-in on videos (only if the user has no keyframes)
            if (c.keyframes.isEmpty()) {
                val d = c.durationMs
                val b = c.transform
                if (c.isPhoto && t.photoMotion) {
                    val z = 1.12f
                    val (a, e) = when (i % 4) {
                        0 -> b to b.copy(scale = b.scale * z)
                        1 -> b.copy(scale = b.scale * z) to b
                        2 -> b.copy(scale = b.scale * 1.15f, x = b.x + 0.04f) to b.copy(scale = b.scale * 1.15f, x = b.x - 0.04f)
                        else -> b.copy(scale = b.scale * 1.15f, y = b.y + 0.03f) to b.copy(scale = b.scale * 1.15f, y = b.y - 0.03f)
                    }
                    c = c.copy(keyframes = listOf(Keyframe(0, a, c.opacity), Keyframe(d, e, c.opacity)))
                } else if (!c.isPhoto && t.videoPush > 0f) {
                    c = c.copy(keyframes = listOf(Keyframe(0, b, c.opacity), Keyframe(d, b.copy(scale = b.scale * (1f + t.videoPush)), c.opacity)))
                }
            }
            if (t.clipIn != ClipMotion.NONE || t.clipCombo != ClipCombo.NONE)
                c = c.copy(anim = c.anim.copy(inMotion = t.clipIn, inMs = minOf(t.clipInMs, c.durationMs / 3), combo = t.clipCombo, comboK = 0.5f))
            cursor += c.durationMs
            c
        }
        // ---- transitions on every cut (short enough for both shots)
        val last = clips.lastIndex
        val withTr = clips.mapIndexed { k, c ->
            if (k >= last) c.copy(transition = TransitionType.NONE) else {
                val room = minOf(c.durationMs, clips[k + 1].durationMs) / 2 - 50
                val ms = minOf(t.trMs, room).coerceAtLeast(200)
                c.copy(transition = t.transitions[k % t.transitions.size], transitionMs = ms, transitionEasing = t.easing)
            }
        }
        val total = withTr.sumOf { it.durationMs }
        val cuts = (1..last).map { k -> withTr.take(k).sumOf { it.durationMs } }

        // ---- effects (only the ones that downloaded)
        val adjLane0 = (base.adjustments.maxOfOrNull { it.lane } ?: -1) + 1
        val adds = ArrayList<AdjustmentLayer>()
        fun fx(id: String?, start: Long, dur: Long, lane: Int, k: Float = 0.8f) {
            if (id == null || id !in okEffects || dur < 200) return
            adds += AdjustmentLayer(name = id, startMs = start.coerceAtLeast(0), durationMs = dur, effectId = id, effectCategory = "video", intensity = k, lane = lane)
        }
        fx(t.wholeFx, 0, total, adjLane0, t.wholeK.coerceIn(0.2f, 1f))
        // face retouch: 0.35 = full strength of the effect (smooth skin + small skin brightness lift)
        if (t.faceRetouch > 0f) fx(EditTemplate.FACE_FX, 0, total, adjLane0 + 4, (t.faceRetouch / 0.35f).coerceIn(0.2f, 1f))
        val edge = minOf(1600L, total / 3)
        fx(t.introFx, 0, edge, adjLane0 + 1)
        fx(t.outroFx, total - edge, edge, adjLane0 + 1)
        cuts.forEachIndexed { k, at ->
            val s = at - 180; val e = at + 320
            if (s > edge && e < total - (if (t.outroFx != null) edge else 0)) fx(t.cutFx, s, e - s, adjLane0 + 2 + (k % 2), 0.9f)
        }

        // ---- titles
        val txtLane0 = (base.texts.maxOfOrNull { it.lane } ?: -1) + 1
        val texts = ArrayList<TextItem>()
        fun font(st: TextStyle) = if (t.fontId != null) st.copy(fontId = t.fontId) else st
        titleStyle(t.title)?.let(::font)?.let { st ->
            val txt = (o.titleText ?: t.titleText).trim()
            if (txt.isNotEmpty()) texts += TextItem(text = txt, startMs = 0, durationMs = minOf(3200L, maxOf(1500L, total * 45 / 100)), style = st, transform = Transform(y = 0.5f), lane = txtLane0)
        }
        // story scene labels: "दृश्य 2" .. at the start of every shot after the first (not over the end card)
        t.sceneLabel?.takeIf { it.isNotBlank() && withTr.size >= 3 }?.let { label ->
            val st = TextStyle(
                fontId = t.fontId ?: "notosansdevanagari", sizeSp = 15f, bold = true, color = t.accent.toInt(),
                bg = TextBg.PILL, bgColor = 0xB3000000.toInt(),
                animIn = TextMotion.POP, animOut = TextMotion.FADE, inMs = 350, outMs = 300,
            )
            val endFrom = total - minOf(2600L, total / 3)
            cuts.forEachIndexed { k, at ->
                val dur = minOf(1600L, withTr[k + 1].durationMs - 200)
                if (dur >= 800 && at + dur < endFrom) texts += TextItem(
                    text = "$label ${k + 2}", startMs = at + 150, durationMs = dur, style = st,
                    transform = Transform(x = 0.5f, y = 0.16f), lane = txtLane0 + 1,
                )
            }
        }
        titleStyle(t.end)?.let(::font)?.let { st ->
            val txt = (o.endText ?: t.endText).trim()
            val d = minOf(2600L, total / 3)
            if (txt.isNotEmpty() && total >= 6000) texts += TextItem(text = txt, startMs = total - d, durationMs = d, style = st, transform = Transform(y = 0.5f), lane = txtLane0)
        }

        // ---- sound effects
        val sounds = ArrayList<AudioClip>()
        if (o.sound) {
            val aLane0 = (base.audio.maxOfOrNull { it.lane } ?: -1) + 1
            t.introSfx?.let { id -> sfxFiles[id]?.let { f -> sfxClip(id, f, 0, aLane0 + 1, 0.8f)?.let(sounds::add) } }
            t.cutSfx?.let { id ->
                sfxFiles[id]?.let { f ->
                    var lastEnd = -1L
                    cuts.forEach { at ->
                        val c = sfxClip(id, f, (at - 160).coerceAtLeast(0), aLane0, 0.55f) ?: return@forEach
                        if (c.startMs >= lastEnd) { sounds += c; lastEnd = c.endMs }
                    }
                }
            }
        }

        // auto ducking: mark the music, the VM measures the speech and writes the volume keys
        val m0 = music(base)
        val audio = if (t.duckBgm > 0f && m0 != null) base.audio.map { if (it.id == m0.id) it.copy(duckOn = true, duckLevel = t.duckBgm) else it } else base.audio
        return base.copy(
            clips = withTr,
            adjustments = base.adjustments + adds,
            texts = base.texts + texts,
            audio = audio + sounds,
        )
    }

    private fun sfxClip(id: String, path: String, at: Long, lane: Int, vol: Float): AudioClip? {
        val s = com.dk.videoeditor.engine.audio.SfxLibrary.all.firstOrNull { it.id == id }
        if (s != null) return AudioClip(uri = path, name = s.name, startMs = at, sourceDurationMs = s.durationMs, isSfx = true, volume = vol, lane = lane)
        // cloud sound (sounds/catalog.json, downloaded by the VM)
        val c = com.dk.videoeditor.engine.audio.SoundLibrary.catalog.value.sfx.firstOrNull { it.id == id } ?: return null
        return AudioClip(uri = path, name = c.name, startMs = at, sourceDurationMs = c.durMs.toLong().coerceAtLeast(100), isSfx = true, volume = vol, lane = lane)
    }
}
