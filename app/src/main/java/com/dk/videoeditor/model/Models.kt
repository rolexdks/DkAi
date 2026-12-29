package com.dk.videoeditor.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import java.util.UUID

fun newId(): String = UUID.randomUUID().toString().take(8)

// ---------------------------------------------------------------- Export / canvas

@Serializable
enum class Resolution(val label: String, val shortLabel: String, val shortEdge: Int, val bitrate: Int) {
    P144("144p", "144p", 144, 250_000),
    P240("240p", "240p", 240, 600_000),
    P360("360p", "360p", 360, 1_200_000),
    P480("480p (SD)", "480p", 480, 2_500_000),
    P540("540p (qHD)", "540p", 540, 3_500_000),
    HD("HD (720p)", "HD", 720, 6_000_000),
    FHD("Full HD (1080p)", "FHD", 1080, 12_000_000),
    K2("2K (1440p)", "2K", 1440, 20_000_000),
    K4("4K (2160p)", "4K", 2160, 40_000_000),
    K8("8K (4320p)", "8K", 4320, 100_000_000),
}

@Serializable
enum class AspectRatio(val label: String, val w: Int, val h: Int) {
    R9_16("9:16", 9, 16),
    R3_4("3:4", 3, 4),
    R1_1("1:1", 1, 1),
    R16_9("16:9", 16, 9);

    val ratio: Float get() = w.toFloat() / h

    companion object {
        /** Closest canvas ratio for a source video (16:9 YouTube -> 16:9, 9:16 Reels -> 9:16 ...). */
        fun closestTo(width: Int, height: Int): AspectRatio {
            if (width <= 0 || height <= 0) return R9_16
            val r = width.toFloat() / height
            return entries.minBy { kotlin.math.abs(kotlin.math.ln(it.ratio / r)) }
        }
    }
}

@Serializable
data class ExportSettings(
    val resolution: Resolution = Resolution.HD,
    /** 0 = Auto (keeps the source frame rate). */
    val fps: Int = 0,
    val aspect: AspectRatio = AspectRatio.R9_16,
) {
    companion object {
        val FPS_OPTIONS = listOf(0, 20, 24, 25, 30, 50, 60, 90)
        fun fpsLabel(f: Int) = if (f == 0) "Auto" else "$f"
    }

    /** Output size in pixels (even numbers, short edge = resolution). */
    fun outputSize(): Pair<Int, Int> {
        val s = resolution.shortEdge
        return if (aspect.w <= aspect.h) {
            val w = s
            val h = even(s * aspect.h.toFloat() / aspect.w)
            w to h
        } else {
            val h = s
            val w = even(s * aspect.w.toFloat() / aspect.h)
            w to h
        }
    }

    /** Smaller size used by the live preview pipeline. */
    fun previewSize(base: Int = 720): Pair<Int, Int> {
        return if (aspect.w <= aspect.h) base to even(base * aspect.h.toFloat() / aspect.w)
        else even(base * aspect.w.toFloat() / aspect.h) to base
    }

    private fun even(v: Float): Int = (Math.round(v / 2f) * 2)
}

// ---------------------------------------------------------------- Geometry

/** Position is the element centre in normalised canvas coordinates (0..1, y down). */
@Serializable
data class Transform(
    val x: Float = 0.5f,
    val y: Float = 0.5f,
    val scale: Float = 1f,
    val rotation: Float = 0f, // degrees, clockwise on screen
)

/** Keyframe time is relative to the item start on the timeline. */
@Serializable
data class Keyframe(val timeMs: Long, val transform: Transform, val opacity: Float, /** straight motion to this key (face tracking: no stop at every key) */ val linear: Boolean = false)

@Serializable
data class CropRect(val left: Float = 0f, val top: Float = 0f, val right: Float = 1f, val bottom: Float = 1f) {
    val isFull get() = left <= 0f && top <= 0f && right >= 1f && bottom >= 1f
}

@Serializable
enum class MaskShape(val label: String) { NONE("None"), LINEAR("Split"), MIRROR("Mirror"), CIRCLE("Circle"), RECTANGLE("Rectangle"), HEART("Heart"), STAR("Star") }

@Serializable
data class Mask(
    val shape: MaskShape = MaskShape.NONE,
    val centerX: Float = 0.5f,
    val centerY: Float = 0.5f,
    val size: Float = 0.5f,
    val feather: Float = 0.1f,
    val rotation: Float = 0f,
    val invert: Boolean = false,
)

@Serializable
data class ChromaKey(
    val enabled: Boolean = false,
    val color: Int = 0xFF00FF00.toInt(),
    val strength: Float = 0.4f,   // threshold
    val smoothness: Float = 0.1f,
)

@Serializable
enum class VideoFx(val label: String, val id: Int) {
    NONE("None", 0), MONO("B&W", 1), SEPIA("Sepia", 2), RGB_SPLIT("RGB split", 3), GLITCH("Glitch", 4),
    VHS("VHS", 5), BLUR("Blur", 6), GRAIN("Film grain", 7), ZOOM_PULSE("Zoom pulse", 8), SHAKE("Shake", 9),
    INVERT("Invert", 10), PIXELATE("Pixelate", 11), DREAMY("Dreamy glow", 12),
}

@Serializable
enum class AudioFx(val label: String) {
    NONE("None"), ECHO("Echo"), REVERB("Reverb"), TELEPHONE("Telephone"), RADIO("Radio"),
    ROBOT("Robot"), DEEP("Deep voice"), CHIPMUNK("Chipmunk"), UNDERWATER("Underwater"), MEGAPHONE("Megaphone"),
}

// ---------------------------------------------------------------- Timeline items

@Serializable
data class VideoClip(
    val id: String = newId(),
    val uri: String,
    val name: String = "Clip",
    val isPhoto: Boolean = false,
    val hasAudio: Boolean = true,
    val sourceDurationMs: Long,
    val width: Int = 1080,
    val height: Int = 1920,
    /** Detected source frame rate (0 = unknown). */
    val fps: Float = 0f,
    val trimStartMs: Long = 0,
    val trimEndMs: Long = sourceDurationMs,
    val speed: Float = 1f,
    val volume: Float = 1f,
    val fadeInMs: Long = 0,
    val fadeOutMs: Long = 0,
    val reversed: Boolean = false,
    /** Pre-rendered reversed copy of the source (video only). */
    val reversedUri: String? = null,
    /** Light editing copy made by "Optimize for editing" (null = edit the original). */
    val proxyUri: String? = null,
    /** Source range (original media time) that [reversedUri] covers, reversed. */
    val reversedRangeStartMs: Long = 0,
    val reversedRangeEndMs: Long = 0,
    val transform: Transform = Transform(),
    val keyframes: List<Keyframe> = emptyList(),
    val crop: CropRect = CropRect(),
    val mirror: Boolean = false,
    val opacity: Float = 1f,
    val grade: ColorGrade = ColorGrade(),
    /** Auto colour grade made from the whole clip (see AutoGrade), null = off; [autoK] = its strength 0..1. */
    val autoGrade: ColorGrade? = null,
    val autoK: Float = 1f,
    val filterId: String = "none",
    val filterIntensity: Float = 1f,
    /** Cinematic colour grade (3D LUT, see LutLibrary): id, ready file on the phone, strength 0..1. */
    val lutId: String? = null,
    val lutPath: String? = null,
    val lutIntensity: Float = 1f,
    val fx: VideoFx = VideoFx.NONE,
    val fxIntensity: Float = 0.7f,
    val mask: Mask = Mask(),
    val chroma: ChromaKey = ChromaKey(),
    val voiceEnhance: Boolean = false,
    val audioFx: AudioFx = AudioFx.NONE,
    /** Audio was extracted to an audio track -> clip itself is silent. */
    val audioExtracted: Boolean = false,
    /** Transition played at the cut between this clip and the next one. */
    val transition: TransitionType = TransitionType.NONE,
    val transitionMs: Long = 600,
    val transitionEasing: TransitionEasing = TransitionEasing.SMOOTH,
    /** Eye contact: 0 = off, 1 = full (the eyes are turned to the camera). */
    val eyeContact: Float = 0f,
    /** Saved face/eye track of this clip (see FaceTracker), null = not tracked yet. */
    val faceTrackPath: String? = null,
    /** In / Out / Combo animation of the whole clip (see ClipAnimator). */
    val anim: ClipAnimation = ClipAnimation(),
) {
    val durationMs: Long get() = ((trimEndMs - trimStartMs) / speed).toLong().coerceAtLeast(1)
    /** What the live preview plays: the light editing copy when optimized (same timing). */
    val playUri: String get() = if (reversed && reversedUri != null) reversedUri else (proxyUri ?: uri)
    /** What the export reads: always the original quality file. */
    val exportUri: String get() = if (reversed && reversedUri != null) reversedUri else uri

    /** Source position (in the *original* media) for a time relative to clip start on timeline. */
    fun sourceTimeAt(relMs: Long): Long {
        val inTrim = (relMs * speed).toLong().coerceIn(0, trimEndMs - trimStartMs)
        return if (reversed) trimEndMs - inTrim else trimStartMs + inTrim
    }

    /** Clipping range inside [playUri]. */
    fun playClipStartMs(): Long = if (reversed && reversedUri != null) (reversedRangeEndMs - trimEndMs).coerceAtLeast(0) else trimStartMs
    fun playClipEndMs(): Long = if (reversed && reversedUri != null) (reversedRangeEndMs - trimStartMs).coerceAtLeast(1) else trimEndMs

    /** Allowed trim bounds (reversed clips can only be trimmed inside the rendered range). */
    val minTrimMs: Long get() = if (reversed && reversedUri != null) reversedRangeStartMs else 0
    val maxTrimMs: Long get() = if (reversed && reversedUri != null) reversedRangeEndMs else sourceDurationMs
}

@Serializable
data class AudioClip(
    val id: String = newId(),
    val uri: String,
    val name: String,
    val startMs: Long,
    val sourceDurationMs: Long,
    val trimStartMs: Long = 0,
    val trimEndMs: Long = sourceDurationMs,
    val volume: Float = 1f,
    val fadeInMs: Long = 0,
    val fadeOutMs: Long = 0,
    val isVoiceover: Boolean = false,
    val isSfx: Boolean = false,
    val speed: Float = 1f,
    /** Volume automation (ducking). time relative to clip start on timeline, gain 0..1 */
    val gainKeys: List<GainKey> = emptyList(),
    /** Ducking on/off switch (keys are kept so it can be turned back on instantly). */
    val duckOn: Boolean = true,
    val duckLevel: Float = 0.25f,
    /** Music level in pauses / between dialogue (balanced, never jumps to full). */
    val duckGapLevel: Float = 0.40f,
    val duckSource: DuckSource = DuckSource.VOICE_IN_VIDEO,
    /** Detected speech (timeline ms), kept so level / speed changes apply instantly without re-analysing. */
    val duckSpeech: List<SpeechSpan> = emptyList(),
    /** How fast the music goes down / comes back. */
    val duckSpeed: DuckSpeed = DuckSpeed.FAST,
    val beats: List<Long> = emptyList(),
    val voiceEnhance: Boolean = false,
    val audioFx: AudioFx = AudioFx.NONE,
    val lane: Int = 0,
) {
    val durationMs: Long get() = ((trimEndMs - trimStartMs) / speed).toLong().coerceAtLeast(1)
    val endMs: Long get() = startMs + durationMs
    val duckActive: Boolean get() = duckOn && gainKeys.isNotEmpty()
}

@Serializable
data class GainKey(val timeMs: Long, val gain: Float)

@Serializable
data class SpeechSpan(val startMs: Long, val endMs: Long)

/** Ducking response: [attackMs] fade down before speech, [releaseMs] rise after, pauses < [holdMs] stay ducked. */
@Serializable
enum class DuckSpeed(val label: String, val attackMs: Long, val releaseMs: Long, val holdMs: Long) {
    FAST("Fast", 100, 300, 500),
    NORMAL("Normal", 200, 600, 800),
    SMOOTH("Smooth", 300, 1000, 1200),
}

@Serializable
enum class DuckSource(val label: String) { VOICEOVER("Voiceover"), VOICE_IN_VIDEO("Voice in video") }

@Serializable
enum class TextAnim(val label: String) { NONE("None"), FADE("Fade"), POP("Pop"), SLIDE_UP("Slide up"), TYPEWRITER("Typewriter"), BOUNCE("Bounce"), ZOOM("Zoom in") }
@Serializable
enum class TextBg(val label: String) {
    NONE("None"), BOX("Box"), ROUNDED("Rounded"), OUTLINE("Outline"), SHADOW("Shadow"), NEON("Neon"),
    GLOW("Soft glow"), EXTRUDE("3D"), BAR("Cinema bar"), LINES("Title lines"), GOLD("Gold"), CHROME("Chrome"),
    PILL("Pill"), HIGHLIGHT("Marker"), RAINBOW("Rainbow"), FIRE("Fire"), ICE("Ice"), LONG_SHADOW("Long shadow"),
    STICKER("Sticker"), SPLIT("Two-tone"), RETRO("Retro 80s"), COMIC("Comic"),
}

/** One entrance / exit motion. As "In" it plays at the start, as "Out" the same motion runs backwards at the end. */
@Serializable
enum class TextMotion(val label: String) {
    NONE("None"), FADE("Fade"), POP("Pop"), ZOOM_IN("Zoom in"), ZOOM_OUT("Zoom out"),
    SLIDE_UP("Slide up"), SLIDE_DOWN("Slide down"), SLIDE_LEFT("Slide left"), SLIDE_RIGHT("Slide right"),
    RISE("Rise"), DROP("Drop"), BOUNCE("Bounce"), SPIN("Spin"), FLIP("Flip"), SWING("Swing"),
    BLUR("Blur"), WIPE("Wipe"), TYPEWRITER("Typewriter"), LETTERS("Letter by letter"),
    CINEMATIC("Cinematic"), STRETCH("Stretch"), FLICKER("Flicker"), GLITCH("Glitch"),
    ELASTIC("Elastic"), ROLL("Roll in"), UNFOLD("Unfold"), SKEW("Skew"), SQUEEZE("Squeeze"), FALL("Fall & land"),
    ZOOM_BLUR("Zoom blur"), WAVE_IN("Wave in"), SHUTTER("Shutter"),
    LIGHT_WIPE("Light wipe"), FLASH_IN("Flash"), FOCUS_PULL("Focus pull"), TRACK_IN("Tracking"), EPIC_RISE("Epic rise"),
    SLAM("Slam"), CHROMA("Chroma split"), CURTAIN("Curtain"), BLOOM("Bloom"),
    RANDOM_LETTERS("Random letters"), WORDS("Word by word"), LETTER_BOUNCE("Letter bounce"), MASK_RISE("Mask rise"),
}

/** Light that plays on / around the text (cinematic lighting). [hi] = Hindi name for the UI. */
@Serializable
enum class TextLight(val label: String, val hi: String) {
    NONE("None", "कोई नहीं"), SWEEP("Light sweep", "लाइट स्वीप"), GLINT("Glint", "चमक"), GOLD_SHINE("Gold shine", "गोल्डन शाइन"),
    SCAN("Scan line", "स्कैन लाइन"), LEAK("Light leak", "लाइट लीक"), SPOT("Spotlight", "स्पॉटलाइट"), GLOW_PULSE("Glow pulse", "ग्लो पल्स"),
    NEON_ON("Neon on", "नियॉन ऑन"), BACKLIGHT("Backlight", "बैकलाइट"), RAYS("God rays", "रोशनी की किरणें"), FLARE("Lens flare", "लेंस फ्लेयर"),
    HALO("Halo ring", "हेलो रिंग"), SPARKLE("Sparkle", "तारे/स्पार्कल"), STROBE("Strobe", "स्ट्रोब फ्लैश"), FIRE("Fire glow", "आग की लौ"),
    ELECTRIC("Electric", "बिजली"), RIM("Rim light", "रिम लाइट"),
}

/** Motion that repeats while the text is on screen. */
@Serializable
enum class TextLoop(val label: String) {
    NONE("None"), PULSE("Pulse"), HEARTBEAT("Heartbeat"), BREATHE("Breathe"), FLOAT("Float"),
    WIGGLE("Wiggle"), SWAY("Sway"), SHAKE("Shake"), BLINK("Blink"), WAVE("Wave"), SHIMMER("Shimmer"),
    ROTATE("Rotate"), JELLY("Jelly"), BOUNCE("Bounce"), SWING3D("3D swing"), GLITCH("Glitch"), ZOOM("Slow zoom"), TILT("Tilt"),
    CREDITS("End credits roll"), TICKER("News ticker"), SPIN3D("3D spin"),
}
@Serializable
enum class TextAlign(val label: String) { LEFT("Left"), CENTER("Center"), RIGHT("Right") }

@Serializable
data class TextStyle(
    val fontId: String = "poppins",
    val color: Int = 0xFFFFFFFF.toInt(),
    val bg: TextBg = TextBg.NONE,
    val bgColor: Int = 0xCC000000.toInt(),
    val sizeSp: Float = 28f,
    val align: TextAlign = TextAlign.CENTER,
    val anim: TextAnim = TextAnim.NONE,
    val bold: Boolean = false,
    val animIn: TextMotion = TextMotion.NONE,
    val animOut: TextMotion = TextMotion.NONE,
    val loop: TextLoop = TextLoop.NONE,
    val inMs: Int = 600,
    val outMs: Int = 500,
    /** Extra space between letters in em (0 = normal, 0.3 = wide cinematic tracking). */
    val letterSpacing: Float = 0f,
    val italic: Boolean = false,
    val caps: Boolean = false,
    /** Outline thickness as a fraction of the text size (0 = none). */
    val strokeWidth: Float = 0f,
    val strokeColor: Int = 0xFF000000.toInt(),
    /** Second colour for a vertical gradient fill (0 = solid colour). */
    val gradientColor: Int = 0,
    val lineHeight: Float = 1f,
    /** Drop shadow: strength 0 = off .. 1 = solid. */
    val shadowAlpha: Float = 0f,
    val shadowColor: Int = 0xFF000000.toInt(),
    /** Softness 0 (hard) .. 1 (very soft), as a fraction of the text size. */
    val shadowBlur: Float = 0.25f,
    /** Distance 0..1 of the text size, direction in degrees (0 = right, 90 = down). */
    val shadowDistance: Float = 0.12f,
    val shadowAngle: Float = 45f,
    /** Second (outer) outline, drawn outside the first one: thickness fraction of text size (0 = none). */
    val outline2Width: Float = 0f,
    val outline2Color: Int = 0xFFFFFFFF.toInt(),
    /** Real 3D extrusion: depth 0 = off .. 1 = very deep, direction in degrees, side colour (0 = auto darker shade). */
    val depth3d: Float = 0f,
    val depthAngle: Float = 45f,
    val depthColor: Int = 0,
    /** Shade the 3D side from light (front) to dark (back) for a lit, solid look. */
    val depthShade: Boolean = true,
    /** Cinematic light animation, its colour and speed (1 = normal). */
    val light: TextLight = TextLight.NONE,
    val lightColor: Int = 0xFFFFFFFF.toInt(),
    val lightSpeed: Float = 1f,
) {
    /** Entrance motion, including projects saved before In/Out existed. */
    val inMotion: TextMotion get() = if (animIn != TextMotion.NONE || anim == TextAnim.NONE) animIn else when (anim) {
        TextAnim.FADE -> TextMotion.FADE; TextAnim.POP -> TextMotion.POP; TextAnim.SLIDE_UP -> TextMotion.SLIDE_UP
        TextAnim.TYPEWRITER -> TextMotion.TYPEWRITER; TextAnim.BOUNCE -> TextMotion.BOUNCE; TextAnim.ZOOM -> TextMotion.ZOOM_IN
        TextAnim.NONE -> TextMotion.NONE
    }
    val outMotion: TextMotion get() = if (animOut != TextMotion.NONE || anim == TextAnim.NONE) animOut else when (anim) {
        TextAnim.FADE, TextAnim.POP, TextAnim.SLIDE_UP, TextAnim.ZOOM -> TextMotion.FADE
        else -> TextMotion.NONE
    }
    val isAnimated: Boolean get() = inMotion != TextMotion.NONE || outMotion != TextMotion.NONE || loop != TextLoop.NONE || light != TextLight.NONE
}

@Serializable
data class TextItem(
    val id: String = newId(),
    val text: String,
    val startMs: Long,
    val durationMs: Long = 3000,
    val style: TextStyle = TextStyle(),
    val transform: Transform = Transform(y = 0.5f),
    val keyframes: List<Keyframe> = emptyList(),
    val opacity: Float = 1f,
    val lane: Int = 0,
) {
    val endMs get() = startMs + durationMs
}

@Serializable
data class CaptionSegment(val id: String = newId(), val startMs: Long, val endMs: Long, val text: String)

@Serializable
enum class CaptionStyle(val label: String) { CLASSIC("Classic"), BOX("Box"), BOLD_YELLOW("Bold yellow"), KARAOKE("Karaoke"), NEON("Neon"), MINIMAL("Minimal") }

@Serializable
data class Captions(
    val segments: List<CaptionSegment> = emptyList(),
    val style: CaptionStyle = CaptionStyle.CLASSIC,
    val y: Float = 0.78f,
)

@Serializable
enum class OverlayKind { PHOTO, VIDEO, STICKER_EMOJI, STICKER_IMAGE, CUTOUT_SEQUENCE, DOODLE }

@Serializable
data class DoodleStroke(
    val points: List<Pair<Float, Float>>, // normalised canvas coords
    val color: Int,
    val width: Float, // fraction of canvas width
    val eraser: Boolean = false,
)

@Serializable
data class OverlayItem(
    val id: String = newId(),
    val kind: OverlayKind,
    val startMs: Long,
    val durationMs: Long,
    val uri: String? = null,
    val emoji: String? = null,
    /** For CUTOUT_SEQUENCE: folder with frame_%05d.png and fps. */
    val frameDir: String? = null,
    val frameFps: Float = 10f,
    val frameCount: Int = 0,
    val sourceDurationMs: Long = durationMs,
    val trimStartMs: Long = 0,
    val width: Int = 0,
    val height: Int = 0,
    val transform: Transform = Transform(scale = 0.5f),
    val keyframes: List<Keyframe> = emptyList(),
    val opacity: Float = 1f,
    val strokes: List<DoodleStroke> = emptyList(),
    val chroma: ChromaKey = ChromaKey(),
    val mirror: Boolean = false,
    @Transient val status: String? = null, // e.g. "Cutting out..."
    val name: String = "Overlay",
    val lane: Int = 0,
    /** Set on a background picture: id of the cut-out it sits behind. */
    /** Video overlay repeats when shorter than its time on the timeline (animated backgrounds). */
    val loop: Boolean = false,
    val bgFor: String? = null,
    /** In / Out / Combo animation (see ClipAnimator). */
    val anim: ClipAnimation = ClipAnimation(),
    /** Part of the picture that is shown (applied first), normalized to the source frame. */
    val crop: CropRect = CropRect(),
    /** Shape cut-out on the cropped picture (applied after the crop), in the overlay's own box. */
    val mask: Mask = Mask(),
) {
    val endMs get() = startMs + durationMs
}

@Serializable
data class AdjustmentLayer(
    val id: String = newId(),
    val name: String = "Adjust 1",
    val startMs: Long,
    val durationMs: Long,
    val grade: ColorGrade = ColorGrade(),
    val lane: Int = 0,
    /** Downloadable effect (Effects library); null = plain adjustment layer. */
    val effectId: String? = null,
    /** "video" | "body" | "photo" */
    val effectCategory: String = "",
    val intensity: Float = 0.8f,
    val speed: Float = 1f,
    /** Body tracking: person masks (PNG 0..n-1) sampled at [maskFps] from timeline time [maskStartMs]. */
    val maskDir: String? = null,
    val maskFps: Float = 12f,
    val maskCount: Int = 0,
    val maskStartMs: Long = 0,
    /** Where the effect shows: 0 = whole frame, 1 = only background (person kept clean), 2 = only on the body. */
    val area: Int = 0,
    /** Effect opacity 0..1 (mix with the original). */
    val opacity: Float = 1f,
    /** Settings of the DSLR bokeh engine (only used when [effectId] is the built-in bokeh effect). */
    val bokeh: BokehSettings = BokehSettings(),
) {
    val endMs get() = startMs + durationMs
    val isEffect get() = effectId != null
    val needsMask get() = effectCategory == "body" || area != 0
    /** Body masks cover the whole layer (false after it was moved / extended). */
    val masksValid get() = maskDir != null && maskCount > 0 && maskStartMs <= startMs + 50 && maskStartMs + (maskCount * 1000 / maskFps).toLong() >= endMs - 200
}

/**
 * DSLR bokeh engine settings. [mode] 0 = Portrait DSLR (person sharp, background lens blur),
 * 1 = Full-frame bokeh (whole picture), 2 = Floating overlay (light orbs on top of the video).
 */
@Serializable
data class BokehSettings(
    val mode: Int = 0,
    /** Lens aperture f/1.4 (strongest blur) .. f/8 (light blur). */
    val aperture: Float = 2.0f,
    /** Highlight bloom 0..1: bright spots grow into glowing discs. */
    val glow: Float = 0.6f,
    /** Brightness above which a pixel blooms (0.5..0.95). */
    val threshold: Float = 0.75f,
    /** 0 circle, 1 hexagon, 2 heart, 3 star. */
    val shape: Int = 0,
    /** Chromatic edge 0..0.3 (lens colour fringe on the discs). */
    val chromatic: Float = 0.08f,
    /** Floating overlay: 0 warm gold, 1 cool blue, 2 rainbow. */
    val tint: Int = 0,
    /** Floating overlay opacity 0..1. */
    val overlayOpacity: Float = 0.7f,
    /** Floating overlay: number of orbs 0..1. */
    val density: Float = 0.5f,
    /** Floating overlay blend: 0 screen, 1 add. */
    val blend: Int = 0,
)

@Serializable
data class Project(
    val id: String = newId(),
    val title: String = "New project",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val settings: ExportSettings = ExportSettings(),
    val clips: List<VideoClip> = emptyList(),
    val audio: List<AudioClip> = emptyList(),
    val texts: List<TextItem> = emptyList(),
    val overlays: List<OverlayItem> = emptyList(),
    val adjustments: List<AdjustmentLayer> = emptyList(),
    val captions: Captions = Captions(),
) {
    val videoDurationMs: Long get() = clips.sumOf { it.durationMs }

    val durationMs: Long
        get() = maxOf(
            videoDurationMs,
            audio.maxOfOrNull { it.endMs } ?: 0,
            texts.maxOfOrNull { it.endMs } ?: 0,
            overlays.maxOfOrNull { it.endMs } ?: 0,
            adjustments.maxOfOrNull { it.endMs } ?: 0,
        )

    fun clipStartMs(index: Int): Long = clips.take(index).sumOf { it.durationMs }

    /** Returns (clipIndex, relativeMs) for a timeline time. */
    fun clipAt(timeMs: Long): Pair<Int, Long>? {
        var acc = 0L
        clips.forEachIndexed { i, c ->
            if (timeMs < acc + c.durationMs) return i to (timeMs - acc).coerceAtLeast(0)
            acc += c.durationMs
        }
        return if (clips.isNotEmpty()) clips.lastIndex to clips.last().durationMs - 1 else null
    }
}

// ---------------------------------------------------------------- Selection

sealed class Selection {
    data object None : Selection()
    data class Clip(val id: String) : Selection()
    data class Audio(val id: String) : Selection()
    data class Text(val id: String) : Selection()
    data class Overlay(val id: String) : Selection()
    data class Adjustment(val id: String) : Selection()
    data object CaptionsTrack : Selection()
}

/** Clipboard for Copy / Paste. */
sealed class ClipboardItem {
    data class ClipItem(val clip: VideoClip) : ClipboardItem()
    data class AudioItem(val clip: AudioClip) : ClipboardItem()
    data class TextClip(val item: TextItem) : ClipboardItem()
    data class OverlayClip(val item: OverlayItem) : ClipboardItem()
    data class AdjustClip(val item: AdjustmentLayer) : ClipboardItem()
}

// ---------------------------------------------------------------- Keyframe interpolation

fun interpolate(keys: List<Keyframe>, base: Transform, baseOpacity: Float, relMs: Long): Pair<Transform, Float> {
    if (keys.isEmpty()) return base to baseOpacity
    val sorted = keys.sortedBy { it.timeMs }
    if (relMs <= sorted.first().timeMs) return sorted.first().transform to sorted.first().opacity
    if (relMs >= sorted.last().timeMs) return sorted.last().transform to sorted.last().opacity
    for (i in 0 until sorted.lastIndex) {
        val a = sorted[i]
        val b = sorted[i + 1]
        if (relMs in a.timeMs..b.timeMs) {
            val span = (b.timeMs - a.timeMs).coerceAtLeast(1)
            var t = (relMs - a.timeMs).toFloat() / span
            if (!b.linear) t = t * t * (3 - 2 * t) // ease in-out
            fun lerp(x: Float, y: Float) = x + (y - x) * t
            val tr = Transform(
                lerp(a.transform.x, b.transform.x),
                lerp(a.transform.y, b.transform.y),
                lerp(a.transform.scale, b.transform.scale),
                lerp(a.transform.rotation, b.transform.rotation),
            )
            return tr to lerp(a.opacity, b.opacity)
        }
    }
    return base to baseOpacity
}

fun gainAt(keys: List<GainKey>, relMs: Long): Float {
    if (keys.isEmpty()) return 1f
    if (relMs <= keys.first().timeMs) return keys.first().gain
    if (relMs >= keys.last().timeMs) return keys.last().gain
    var lo = 0
    var hi = keys.lastIndex
    while (hi - lo > 1) {
        val mid = (lo + hi) / 2
        if (keys[mid].timeMs <= relMs) lo = mid else hi = mid
    }
    val a = keys[lo]
    val b = keys[hi]
    val t = (relMs - a.timeMs).toFloat() / (b.timeMs - a.timeMs).coerceAtLeast(1)
    return a.gain + (b.gain - a.gain) * t
}


/** 2D transitions at the cut between two main-track clips (rendered by the GPU compositor). */
@Serializable
enum class TransitionType(val id: Int, val label: String) {
    NONE(0, "None"),
    DISSOLVE(1, "Dissolve"),
    FADE_BLACK(2, "Fade black"),
    FLASH(3, "Flash"),
    SLIDE_LEFT(4, "Slide left"),
    SLIDE_RIGHT(5, "Slide right"),
    SLIDE_UP(6, "Slide up"),
    SLIDE_DOWN(7, "Slide down"),
    WIPE(8, "Wipe"),
    CIRCLE(9, "Circle"),
    ZOOM_IN(10, "Zoom in"),
    ZOOM_OUT(11, "Zoom out"),
    SPIN(12, "Spin"),
    BLUR(13, "Blur"),
    GLITCH(14, "Glitch"),
    PIXELATE(15, "Pixelate"),
    DOORWAY(16, "Doorway"),
    SWIRL(17, "Swirl"),
    // ---- cartoon / 2D story transitions
    HEART(18, "Heart"),
    STAR(19, "Star"),
    DIAMOND(20, "Diamond"),
    CLOCK(21, "Clock wipe"),
    BLINDS(22, "Blinds"),
    CHECKER(23, "Checker"),
    DIAGONAL(24, "Diagonal"),
    BARS(25, "Falling bars"),
    FLIP(26, "Card flip"),
    BOUNCE(27, "Bounce drop"),
    RIPPLE(28, "Ripple"),
    CARTOON_IRIS(29, "Cartoon iris"),
    INK(30, "Ink splash"),
    SHUTTER(31, "Shutter"),
    SPLIT(32, "Split open"),
    COLOR_SWIPE(33, "Color swipe"),
    DREAM(34, "Dream wave"),
    COMIC_BURST(35, "Comic burst"),
    SQUEEZE(36, "Squeeze"),
    WIND(37, "Wind"),
    // ---- cinematic light / camera
    LIGHT_LEAK(38, "Light leak"),
    FILM_BURN(39, "Film burn"),
    LENS_FLARE(40, "Lens flare"),
    GOD_RAYS(41, "Light rays"),
    CROSS_ZOOM(42, "Cross zoom"),
    WHIP_LEFT(43, "Whip pan ←"),
    WHIP_RIGHT(44, "Whip pan →"),
    WHIP_UP(45, "Whip pan ↑"),
    // ---- 3D
    CUBE(46, "3D cube"),
    FLIP_3D(47, "3D flip"),
    DOOR_3D(48, "3D doors"),
    SWING_3D(49, "3D swing"),
    TILT_ZOOM(50, "3D tilt zoom"),
    // ---- cinematic look
    CHROMA(51, "Chroma split"),
    LUMA(52, "Luma fade"),
    BOKEH(53, "Bokeh"),
    SPIN_BLUR(54, "Spin blur"),
    OVEREXPOSE(55, "Overexpose"),
    FILM_ROLL(56, "Film roll"),
    PRISM(57, "Prism"),
    STRETCH(58, "Stretch"),
    // ---- Phase 2: blur
    LENS_WIPE(59, "Lens wipe"),
    FLUTED_GLASS(60, "Fluted glass"),
    FROST(61, "Frost blur"),
    RADIAL_SLICE(62, "Radial blur slices"),
    // ---- glitch
    SLICE_GLITCH(63, "Slice glitch"),
    SIGNAL(64, "TV static"),
    DATAMOSH(65, "Datamosh"),
    VHS_REWIND(66, "VHS rewind"),
    PIXEL_MELT(67, "Pixel melt"),
    DIGITAL_BLOCKS(68, "Digital blocks"),
    // ---- light
    FLASH_ZOOM(69, "Flash zoom"),
    LIGHT_SWEEP(70, "Light sweep"),
    NEON_WIPE(71, "Neon wipe"),
    SPARKLE(72, "Sparkle burst"),
    RAINBOW_LEAK(73, "Rainbow leak"),
    STROBE(74, "Strobe cut"),
    // ---- cartoon
    CLOUD_PUFF(75, "Cloud puff"),
    PAINT_SPLASH(76, "Paint splatter"),
    BUBBLES(77, "Bubbles"),
    ZIGZAG(78, "Zigzag wipe"),
    WAVE_WIPE(79, "Wave wipe"),
    COMIC_PANELS(80, "Comic panels"),
    SPIRAL(81, "Spiral wipe"),
    HEART_BURST(82, "Heart burst"),
    HALFTONE(83, "Halftone dots"),
    // ---- 2D
    COVER(84, "Cover"),
    UNCOVER(85, "Uncover"),
    SQUARES(86, "Squares"),
    STRIPES(87, "Stripes slide"),
    TILES(88, "Tiles shrink"),
    ZOOM_SLIDE(89, "Zoom & slide"),
    SWIPE_BOUNCE(90, "Swipe up bounce"),
    POP(91, "Pop"),
    SPLIT_4(92, "Split 4"),
    // ---- 3D
    CUBE_V(93, "3D cube ↑"),
    PAGE_CURL(94, "Page curl"),
    FOLD_3D(95, "3D fold"),
    CAROUSEL_3D(96, "3D carousel"),
    FLY_THROUGH(97, "3D fly through"),
    FLIP_V(98, "3D flip ↕"),
    TILES_FLIP(99, "3D tiles flip"),
    // ---- trending reels
    SHAKE_ZOOM(100, "Shake zoom"),
    MIRROR_FLIP(101, "Mirror flip"),
    VELOCITY(102, "Velocity"),
    STOMP(103, "Stomp drop"),
    OBJECT_PASS(104, "Object pass"),
    STAR_IRIS(105, "Star iris"),
    SPEED_LINES(106, "Anime speed lines"),
    POLKA_DOTS(107, "Polka dots"),
    CARTOON_SMEAR(108, "Cartoon smear"),
    LIGHTNING(109, "Lightning split"),
    ROLL_3D(110, "3D roll"),
    PANELS_3D(111, "3D panels"),
    POP_OUT_3D(112, "3D pop out"),
    ANAMORPHIC(113, "Anamorphic flare"),
    SUN_BURST(114, "Sun burst"),
    SPOTLIGHT(115, "Spotlight"),
    FIREWORK(116, "Firework flash"),
    RGB_SHAKE(117, "RGB shake"),
    CRT_OFF(118, "TV switch off"),
    SCANLINE_GLITCH(119, "Scanline glitch"),
    GLITCH_ZOOM(120, "Glitch zoom"),
    ADDITIVE_DISSOLVE(121, "Additive dissolve"),
    NON_ADDITIVE_DISSOLVE(122, "Non-additive dissolve"),
    DIP_WHITE(123, "Dip to white"),
    DIP_COLOR(124, "Dip to color"),
    FILM_DISSOLVE(125, "Film dissolve"),
    MORPH_CUT(126, "Morph cut"),
    SOFT_FADE(127, "Soft fade"),
    EXPOSURE_FADE(128, "Exposure fade"),
    CRASH_ZOOM(129, "Crash zoom"),
    INFINITE_ZOOM(130, "Infinite zoom"),
    PULL_IN(131, "Pull in"),
    PULL_OUT(132, "Pull out"),
    SPIN_CCW(133, "Spin ↺"),
    SPIN_180(134, "Spin 180°"),
    SPIN_360(135, "Spin 360°"),
    WHIP_DOWN(136, "Whip pan ↓"),
    FAST_SLIDE(137, "Fast slide"),
    PUSH(138, "Push up"),
    CAMERA_SHAKE(139, "Camera shake"),
    CAMERA_IMPACT(140, "Camera impact"),
    OFFSET_SLIDE(141, "Offset slide"),
    PERSPECTIVE_ZOOM(142, "Perspective zoom"),
    MOTION_BLUR_CUT(143, "Motion blur cut"),
    RADIAL_BLUR(144, "Radial blur"),
    ZOOM_BLUR(145, "Zoom blur"),
    DIRECTIONAL_BLUR(146, "Directional blur"),
    OPTICAL_BLUR(147, "Optical blur"),
    DEFOCUS(148, "Defocus"),
    COLOR_FLASH(149, "Color flash"),
    GLARE(150, "Glare"),
    FIRE_BURN(151, "Fire burn"),
    PAPER_BURN(152, "Paper burn"),
    INK_DROP(153, "Ink drop"),
    SMOKE_WIPE(154, "Smoke wipe"),
    SUN_FLARE_CUT(155, "Sun flare cut"),
    NEON_FLASH(156, "Neon flash"),
    RGB_SPLIT(157, "RGB split"),
    VHS_DISTORT(158, "VHS distortion"),
    CHROMATIC_SHIFT(159, "Chromatic shift"),
    WIPE_LEFT(160, "Wipe ←"),
    WIPE_UP(161, "Wipe ↑"),
    WIPE_DOWN(162, "Wipe ↓"),
    BARN_DOOR_V(163, "Barn doors ⇿"),
    BARN_DOOR_H(164, "Barn doors ↕"),
    RADIAL_WIPE(165, "Radial wipe"),
    WEDGE_WIPE(166, "Wedge wipe"),
    TRIANGLE(167, "Triangle"),
    BRUSH_STROKE(168, "Brush stroke"),
    TORN_PAPER(169, "Torn paper"),
    CURTAIN(170, "Curtain open"),
    ORIGAMI(171, "Origami fold"),
    SWING_IN(172, "Swing in"),
    SWING_OUT(173, "Swing out"),
    SHATTER(174, "Glass shatter"),
    KALEIDOSCOPE(175, "Kaleidoscope"),
    SPLIT_OPEN(176, "Split screen open"),
    SPLIT_CLOSE(177, "Split screen close"),
    V_SLICE(178, "Vertical slices"),
    H_SLICE(179, "Horizontal slices"),
    MULTI_PANEL(180, "Multi-panel slide"),
    SPEED_RAMP(181, "Speed ramp"),
    ;
    /** Main Hindi section for the picker chips. */
    val group: String get() = when (id) {
        0 -> "सभी"
        13, 42, 43, 44, 45, 54, in 59..62, in 143..148 -> "ब्लर"
        14, 15, 51, in 63..68, in 117..120, in 157..159 -> "ग्लिच"
        38, 40, 41, 55, in 69..74, in 113..116, in 149..156 -> "लाइट"
        18, 19, 20, 21, 28, 29, 30, 33, 34, 35, 37, in 75..83, in 105..109 -> "कार्टून"
        22, 23, 24, 25, 26, 27, 31, 32, 36, 58, in 84..92, in 160..170 -> "2D"
        in 46..50, in 93..99, in 110..112, in 171..175 -> "3D"
        in 100..104 -> "ट्रेंडिंग"
        in 129..142 -> "कैमरा"
        in 176..181 -> "सोशल"
        39, 52, 53, 56, 57 -> "सिनेमैटिक"
        else -> "बेसिक"
    }
    /** Also shown under ट्रेंडिंग (most used in Reels / Shorts right now). */
    val trending: Boolean get() = id in TRENDING_IDS
    fun inGroup(g: String): Boolean = g == "सभी" || group == g || (g == "ट्रेंडिंग" && trending)

    companion object {
        val GROUPS = listOf("सभी", "ट्रेंडिंग", "बेसिक", "कैमरा", "ब्लर", "ग्लिच", "लाइट", "कार्टून", "2D", "3D", "सोशल", "सिनेमैटिक")
        private val TRENDING_IDS = setOf(3, 14, 38, 42, 43, 44, 54, 59, 63, 69, 70, 90, 97, 100, 101, 102, 103, 104, 106, 113, 117, 120, 129, 140, 151, 157, 174, 176, 181)
    }
}

/** Speed curve of a cut transition (maps linear time 0..1 to animation progress 0..1). */
@Serializable
enum class TransitionEasing(val label: String) {
    LINEAR("Linear"),
    SMOOTH("Smooth"),
    EASE_IN("Ease in"),
    EASE_OUT("Ease out"),
    STRONG("Strong"),
    /** cubic-bezier(0.16, 1, 0.3, 1): fast start, long soft landing (pro templates). */
    EXPO_OUT("Expo out"),
    /** cubic-bezier(0.76, 0, 0.24, 1): slow - fast - slow, very smooth (pro templates). */
    QUART_IN_OUT("Quart in-out");

    fun apply(x: Float): Float {
        val t = x.coerceIn(0f, 1f)
        return when (this) {
            LINEAR -> t
            SMOOTH -> t * t * (3 - 2 * t)
            EASE_IN -> t * t * t
            EASE_OUT -> 1 - (1 - t) * (1 - t) * (1 - t)
            STRONG -> if (t < 0.5f) 16 * t * t * t * t * t else 1 - 16 * (1 - t) * (1 - t) * (1 - t) * (1 - t) * (1 - t)
            EXPO_OUT -> CubicBezier.EXPO_OUT.y(t)
            QUART_IN_OUT -> CubicBezier.QUART_IN_OUT.y(t)
        }
    }
}


/** Editing preview quality (only the preview; export always uses the original files). */
enum class PreviewQuality(val label: String, val edge: Int, val hint: String) {
    TINY("Tiny", 144, "144p · सबसे हल्का, बहुत धीमे फ़ोन / लंबी वीडियो के लिए (धुँधला)"),
    VERY_LOW("Very low", 240, "240p · बहुत हल्का और स्मूद (थोड़ा धुँधला)"),
    LOW("Low", 360, "360p · सबसे स्मूद, हर फ़ोन पर (चलते समय थोड़ा धुँधला)"),
    MEDIUM("Medium", 540, "540p · स्मूद और साफ़"),
    HIGH("High", 720, "720p · HD, शार्प"),
    ULTRA("Ultra", 1080, "1080p · फ़ुल HD, सबसे शार्प (तेज़ फ़ोन चाहिए)"),
}

/** CSS-style cubic-bezier(x1, y1, x2, y2) easing curve (x solved with Newton + bisection). */
class CubicBezier(private val x1: Float, private val y1: Float, private val x2: Float, private val y2: Float) {
    private fun bez(t: Float, a: Float, b: Float): Float { val u = 1 - t; return 3 * u * u * t * a + 3 * u * t * t * b + t * t * t }
    private fun dBez(t: Float, a: Float, b: Float): Float { val u = 1 - t; return 3 * u * u * a + 6 * u * t * (b - a) + 3 * t * t * (1 - b) }

    fun y(x: Float): Float {
        val xx = x.coerceIn(0f, 1f)
        if (xx <= 0f) return 0f
        if (xx >= 1f) return 1f
        var t = xx
        repeat(6) {
            val e = bez(t, x1, x2) - xx
            val d = dBez(t, x1, x2)
            if (kotlin.math.abs(e) < 1e-5f) return bez(t, y1, y2)
            if (kotlin.math.abs(d) < 1e-6f) return@repeat
            t = (t - e / d).coerceIn(0f, 1f)
        }
        var lo = 0f; var hi = 1f
        repeat(20) { val m = (lo + hi) / 2; if (bez(m, x1, x2) < xx) lo = m else hi = m; t = m }
        return bez(t, y1, y2)
    }

    companion object {
        val EXPO_OUT = CubicBezier(0.16f, 1f, 0.3f, 1f)
        val QUART_IN_OUT = CubicBezier(0.76f, 0f, 0.24f, 1f)
    }
}
