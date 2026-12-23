package com.dk.videoeditor.model

import kotlinx.serialization.Serializable

/** HSL band adjustment, each value -100..100 */
@Serializable
data class HslBand(val hue: Float = 0f, val saturation: Float = 0f, val luminance: Float = 0f) {
    operator fun plus(o: HslBand) = HslBand(hue + o.hue, saturation + o.saturation, luminance + o.luminance)
    fun times(k: Float) = HslBand(hue * k, saturation * k, luminance * k)
    val isZero get() = hue == 0f && saturation == 0f && luminance == 0f
}

/** A colour wheel: angle (degrees) + amount (0..1) and a luminance offset (-1..1). */
@Serializable
data class Wheel(val angle: Float = 0f, val amount: Float = 0f, val luma: Float = 0f) {
    /** Convert wheel position to an RGB offset vector (zero-sum around grey). */
    fun toRgb(): FloatArray {
        val a = Math.toRadians(angle.toDouble())
        // Hue angle -> RGB direction (0 = red, 120 = green, 240 = blue)
        val r = Math.cos(a).toFloat()
        val g = Math.cos(a - 2 * Math.PI / 3).toFloat()
        val b = Math.cos(a - 4 * Math.PI / 3).toFloat()
        val k = amount * 0.25f
        return floatArrayOf(r * k + luma * 0.25f, g * k + luma * 0.25f, b * k + luma * 0.25f)
    }

    operator fun plus(o: Wheel): Wheel {
        // add as vectors
        val a1 = Math.toRadians(angle.toDouble()); val a2 = Math.toRadians(o.angle.toDouble())
        val x = amount * Math.cos(a1) + o.amount * Math.cos(a2)
        val y = amount * Math.sin(a1) + o.amount * Math.sin(a2)
        val amt = Math.hypot(x, y).toFloat().coerceAtMost(1f)
        val ang = Math.toDegrees(Math.atan2(y, x)).toFloat()
        return Wheel(ang, amt, (luma + o.luma).coerceIn(-1f, 1f))
    }

    fun times(k: Float) = Wheel(angle, amount * k, luma * k)
}

/** Curve control point (x,y in 0..1). */
@Serializable
data class CurvePoint(val x: Float, val y: Float)

val DEFAULT_CURVE = listOf(CurvePoint(0f, 0f), CurvePoint(0.25f, 0.25f), CurvePoint(0.5f, 0.5f), CurvePoint(0.75f, 0.75f), CurvePoint(1f, 1f))

@Serializable
data class Curves(
    val master: List<CurvePoint> = DEFAULT_CURVE,
    val red: List<CurvePoint> = DEFAULT_CURVE,
    val green: List<CurvePoint> = DEFAULT_CURVE,
    val blue: List<CurvePoint> = DEFAULT_CURVE,
) {
    val isIdentity get() = listOf(master, red, green, blue).all { c -> c.all { kotlin.math.abs(it.x - it.y) < 1e-4f } }
}

@Serializable
enum class HslColor(val label: String, val hueDeg: Float, val argb: Long) {
    RED("Red", 0f, 0xFFE53935), ORANGE("Orange", 30f, 0xFFFB8C00), YELLOW("Yellow", 60f, 0xFFFDD835),
    GREEN("Green", 120f, 0xFF43A047), CYAN("Cyan", 180f, 0xFF00ACC1), BLUE("Blue", 230f, 0xFF1E88E5),
    PURPLE("Purple", 275f, 0xFF8E24AA), MAGENTA("Magenta", 315f, 0xFFD81B60),
}

/**
 * Full pro colour grade. All slider values are in -100..100 (style values 0..100).
 */
@Serializable
data class ColorGrade(
    // Adjust
    val brightness: Float = 0f,
    val contrast: Float = 0f,
    val blacks: Float = 0f,
    val clarity: Float = 0f,
    val exposure: Float = 0f,
    val highlights: Float = 0f,
    val shadows: Float = 0f,
    val whites: Float = 0f,
    val saturation: Float = 0f,
    // White balance
    val temperature: Float = 0f,
    val tint: Float = 0f,
    // HSL (8 bands, in HslColor order)
    val hsl: List<HslBand> = List(8) { HslBand() },
    // Style
    val sharpen: Float = 0f,
    val vignette: Float = 0f,
    val fade: Float = 0f,
    val noiseReduction: Float = 0f,
    // Wheels
    val wheelGlobal: Wheel = Wheel(),
    val wheelMidtones: Wheel = Wheel(),
    val wheelShadows: Wheel = Wheel(),
    val wheelHighlights: Wheel = Wheel(),
    // Curves
    val curves: Curves = Curves(),
) {
    val isIdentity: Boolean get() = this == ColorGrade()

    /** Parametric combination (used for filter + clip grade + adjustment layers). */
    fun combine(o: ColorGrade, k: Float = 1f): ColorGrade = ColorGrade(
        brightness = brightness + o.brightness * k,
        contrast = contrast + o.contrast * k,
        blacks = blacks + o.blacks * k,
        clarity = clarity + o.clarity * k,
        exposure = exposure + o.exposure * k,
        highlights = highlights + o.highlights * k,
        shadows = shadows + o.shadows * k,
        whites = whites + o.whites * k,
        saturation = saturation + o.saturation * k,
        temperature = temperature + o.temperature * k,
        tint = tint + o.tint * k,
        hsl = hsl.zip(o.hsl) { a, b -> a + b.times(k) },
        sharpen = sharpen + o.sharpen * k,
        vignette = vignette + o.vignette * k,
        fade = fade + o.fade * k,
        noiseReduction = noiseReduction + o.noiseReduction * k,
        wheelGlobal = wheelGlobal + o.wheelGlobal.times(k),
        wheelMidtones = wheelMidtones + o.wheelMidtones.times(k),
        wheelShadows = wheelShadows + o.wheelShadows.times(k),
        wheelHighlights = wheelHighlights + o.wheelHighlights.times(k),
        // curves are composed in the LUT builder (see CurveLut.compose)
        curves = curves,
    )
}
