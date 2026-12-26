package com.dk.videoeditor.thumb

import com.dk.videoeditor.model.TextItem
import com.dk.videoeditor.model.Transform
import com.dk.videoeditor.model.newId
import kotlinx.serialization.Serializable

/** Canvas sizes for thumbnails / posts (pixels of the exported image). */
@Serializable
enum class ThumbSize(val label: String, val w: Int, val h: Int) {
    YOUTUBE("YouTube 16:9", 1280, 720),
    YOUTUBE_HD("YouTube HD 1920×1080", 1920, 1080),
    YOUTUBE_4K("YouTube 4K", 3840, 2160),
    SHORTS("Shorts / Reels 9:16", 1080, 1920),
    SQUARE("Square 1:1", 1080, 1080),
    PORTRAIT("Post 4:5", 1080, 1350),
    BANNER("Channel banner", 2560, 1440),
    STORY_COVER("Cover 3:4", 1080, 1440),
}

/** Art looks that turn a photo into a cartoon / painting (all on-device, no internet). */
@Serializable
enum class ArtStyle(val label: String, val group: String) {
    NONE("Original", "Basic"),
    CARTOON_2D("2D Cartoon", "Cartoon"),
    CARTOON_3D("3D Cartoon", "Cartoon"),
    ANIME("Anime", "Cartoon"),
    COMIC("Comic book", "Cartoon"),
    OIL_PAINT("Oil painting", "Painting"),
    WATERCOLOR("Watercolor", "Painting"),
    PENCIL("Pencil sketch", "Painting"),
    COLOR_SKETCH("Color sketch", "Painting"),
    POP_ART("Pop art", "Painting"),
    HDR("HDR pop", "Photo"),
    CINEMATIC("Cinematic teal", "Photo"),
    VIVID("Vivid", "Photo"),
    WARM("Golden hour", "Photo"),
    COOL("Cool blue", "Photo"),
    VINTAGE("Vintage", "Photo"),
    NOIR("Noir B&W", "Photo"),
    DRAMATIC("Dramatic", "Photo"),
    NEON("Neon glow", "Photo"),
    DUOTONE("Duotone", "Photo"),
}

/** Photo adjustments (all 0 = unchanged). Ranges: -100..100 unless noted. */
@Serializable
data class PhotoAdjust(
    val brightness: Float = 0f,
    val contrast: Float = 0f,
    val saturation: Float = 0f,
    val warmth: Float = 0f,
    val tint: Float = 0f,
    val highlights: Float = 0f,
    val shadows: Float = 0f,
    /** 0..100 */ val sharpen: Float = 0f,
    /** 0..100 */ val blur: Float = 0f,
    /** 0..100 */ val vignette: Float = 0f,
) {
    val isIdentity: Boolean get() = this == PhotoAdjust()
    /** Parts that need CPU pixel processing (the others are a live colour matrix). */
    val pixelPart: PhotoAdjust get() = PhotoAdjust(highlights = highlights, shadows = shadows, sharpen = sharpen, blur = blur, vignette = vignette)
}

/** Brush stroke for erase / restore on a photo (points normalised to the photo, radius as a fraction of its width). */
@Serializable
data class MaskStroke(val erase: Boolean, val radius: Float, val pts: List<Float>, val soft: Boolean = true)

@Serializable
data class CropBox(val left: Float = 0f, val top: Float = 0f, val right: Float = 1f, val bottom: Float = 1f) {
    val isFull: Boolean get() = left <= 0f && top <= 0f && right >= 1f && bottom >= 1f
}

@Serializable
enum class Blend(val label: String) { NORMAL("Normal"), MULTIPLY("Multiply"), SCREEN("Screen"), OVERLAY("Overlay"), LIGHTEN("Lighten"), DARKEN("Darken"), ADD("Add") }

/** Stroke / glow / shadow around a photo or PNG cut-out (the classic thumbnail "white border"). */
@Serializable
data class Outline(
    val width: Float = 0f, // fraction of the layer's shorter side (0 = none)
    val color: Int = 0xFFFFFFFF.toInt(),
    val glow: Float = 0f, // 0..1
    val glowColor: Int = 0xFFFFD60A.toInt(),
    val shadow: Float = 0f, // 0..1
    val shadowColor: Int = 0xFF000000.toInt(),
)

@Serializable
enum class ShapeKind(val label: String) {
    RECT("Box"), ROUNDED("Rounded"), CIRCLE("Circle"), RING("Ring"), TRIANGLE("Triangle"), STAR("Star"), BURST("Burst"),
    ARROW("Arrow"), CURVED_ARROW("Curved arrow"), LINE("Line"), HEART("Heart"), BUBBLE("Speech"), THOUGHT("Thought"),
    BANNER("Ribbon"), TAG("Tag"), BOLT("Lightning"), CHECK("Tick"), CROSS("Cross"), PLAY("Play"), SUBSCRIBE("Subscribe"),
    BELL("Bell"), FIRE("Fire"), QUESTION("?"), EXCLAIM("!"), SPLASH("Splash"), BRACKET("Frame"), SPOTLIGHT("Spotlight"),
    GRADIENT_BAR("Fade bar"), BADGE("Badge"), HEXAGON("Hexagon"),
}

@Serializable
enum class LayerType { PHOTO, TEXT, SHAPE, DRAW }

@Serializable
data class DrawStroke(val color: Int, val width: Float, val pts: List<Float>, val neon: Boolean = false)

/**
 * One layer on the thumbnail. Everything is normalised to the canvas: x / y are the centre
 * (0..1), [w] is the width as a fraction of the canvas width, rotation in degrees.
 */
@Serializable
data class ThumbLayer(
    val id: String = newId(),
    val type: LayerType,
    val name: String = "",
    val x: Float = 0.5f,
    val y: Float = 0.5f,
    val w: Float = 0.5f,
    /** height / width of the box (photos keep their aspect, shapes can be stretched). */
    val aspect: Float = 1f,
    val rotation: Float = 0f,
    val opacity: Float = 1f,
    val flipX: Boolean = false,
    val flipY: Boolean = false,
    val hidden: Boolean = false,
    val locked: Boolean = false,
    val blend: Blend = Blend.NORMAL,
    // ---- photo / PNG
    val uri: String? = null,
    /** Frame time when the photo came from a video. */
    val videoMs: Long = -1,
    val crop: CropBox = CropBox(),
    val removeBg: Boolean = false,
    val art: ArtStyle = ArtStyle.NONE,
    /** 0..1 mix of the art style with the original. */
    val artAmount: Float = 1f,
    val adjust: PhotoAdjust = PhotoAdjust(),
    /** Pro colour grade (filters, adjust, white balance, HSL, wheels, curves). */
    val grade: com.dk.videoeditor.model.ColorGrade = com.dk.videoeditor.model.ColorGrade(),
    /** Auto colour grade of this photo (null = off) and its strength 0..1. */
    val autoGrade: com.dk.videoeditor.model.ColorGrade? = null,
    val autoK: Float = 1f,
    /** Last filter picked in the filter gallery (UI highlight + intensity). */
    val filterId: String = "none",
    val filterAmount: Float = 1f,
    val mask: List<MaskStroke> = emptyList(),
    /** Keep-mask PNG from "Select & remove" (whole uncropped photo, alpha = keep). Replaces the auto cut. */
    val maskFile: String? = null,
    val outline: Outline = Outline(),
    val cornerRadius: Float = 0f,
    // ---- text (style / text reused from the video editor's text engine)
    val text: TextItem? = null,
    // ---- shape
    val shape: ShapeKind = ShapeKind.RECT,
    val fill: Int = 0xFFFFD60A.toInt(),
    val fill2: Int = 0, // gradient second colour (0 = solid)
    val stroke: Int = 0xFF000000.toInt(),
    val strokeW: Float = 0f, // fraction of the shape width
    val label: String = "",
    // ---- freehand drawing
    val strokes: List<DrawStroke> = emptyList(),
)

@Serializable
data class ThumbBackground(
    val color: Int = 0xFF101014.toInt(),
    val color2: Int = 0, // gradient (0 = solid)
    val angle: Float = 90f,
    val radial: Boolean = false,
    val pattern: String = "none", // none, rays, dots, grid, stripes, halftone
    val patternColor: Int = 0x33FFFFFF,
)

@Serializable
data class ThumbProject(
    val id: String = newId(),
    val title: String = "Thumbnail",
    val size: ThumbSize = ThumbSize.YOUTUBE,
    val background: ThumbBackground = ThumbBackground(),
    val layers: List<ThumbLayer> = emptyList(),
    val updatedAt: Long = System.currentTimeMillis(),
) {
    val w: Int get() = size.w
    val h: Int get() = size.h
    val ratio: Float get() = size.w.toFloat() / size.h
}

/** Colour grade that is really drawn: the manual grade plus the auto grade at its strength. */
val ThumbLayer.fullGrade: com.dk.videoeditor.model.ColorGrade
    get() {
        val a = autoGrade ?: return grade
        return if (autoK > 0.001f) grade.combine(a, autoK.coerceIn(0f, 1f)) else grade
    }
