package com.dk.videoeditor.engine.opengl

import com.dk.videoeditor.model.ColorGrade
import kotlin.math.sqrt

/**
 * Makes every filter look clearly visible on a real video.
 *
 * Many looks were tuned very gently (e.g. "warm" = temperature 30, which only moves red/blue by ~9/255),
 * so on a phone screen the video looked "normal" after applying them. Here each look is measured on a
 * fixed palette of everyday colours (skin, sky, foliage, greys) with the exact GPU maths ([CpuGrade.colour])
 * and its colour part is scaled up until the average change reaches [TARGET] (max [MAX_GAIN]×).
 * Looks that are already strong (B&W, vivid, moody…) stay as they are. Sharpness / clarity / vignette are
 * raised less ([MAX_SPATIAL]) so nothing turns cartoon-like.
 *
 * The same boosted look is used by the live preview, the export and the filter cards, so the card
 * now shows exactly what the video will look like.
 */
object LookGain {
    /** Average colour change (0..1 RGB, per channel RMS) a filter should reach at 100%. */
    const val TARGET = 0.06f
    const val MAX_GAIN = 2f
    const val MAX_SPATIAL = 1.3f

    private val cache = HashMap<ColorGrade, Float>()

    /** Everyday colours the strength is measured on (deterministic). */
    private val palette: FloatArray by lazy {
        val out = ArrayList<Float>()
        fun hsv(h: Float, s: Float, v: Float) {
            fun ch(k: Float): Float { val p = kotlin.math.abs(((h + k) % 1f) * 6f - 3f); return v * (1f + ((p - 1f).coerceIn(0f, 1f) - 1f) * s) }
            out += ch(1f); out += ch(2f / 3f); out += ch(1f / 3f)
        }
        for (li in 0 until 8) {
            val v = 0.08f + li * 0.12f
            for (hi in 0 until 12) { hsv(hi / 12f, 0.15f, v); hsv(hi / 12f, 0.45f, v) }
            out += v; out += v; out += v
        }
        // skin tones count extra: faces are what people look at
        val skin = listOf(floatArrayOf(0.85f, 0.62f, 0.5f), floatArrayOf(0.7f, 0.48f, 0.36f), floatArrayOf(0.55f, 0.36f, 0.27f), floatArrayOf(0.93f, 0.76f, 0.66f))
        repeat(6) { skin.forEach { out += it[0]; out += it[1]; out += it[2] } }
        out.toFloatArray()
    }

    /** Average colour change of [g] (curves included) on the palette. */
    fun strength(g: ColorGrade): Float {
        val curve = if (g.curves.isIdentity) null else CurveLut.build(listOf(g.curves))
        val pal = palette
        val c = FloatArray(3)
        var sum = 0.0
        var i = 0
        while (i < pal.size) {
            c[0] = pal[i]; c[1] = pal[i + 1]; c[2] = pal[i + 2]
            CpuGrade.colour(g, c, curve)
            val dr = c[0] - pal[i]; val dg = c[1] - pal[i + 1]; val db = c[2] - pal[i + 2]
            sum += sqrt((dr * dr + dg * dg + db * db) / 3.0)
            i += 3
        }
        return (sum / (pal.size / 3)).toFloat()
    }

    /** Boost factor for this look (1 = already clearly visible). */
    fun gain(g: ColorGrade): Float {
        if (g.isIdentity) return 1f
        synchronized(cache) { cache[g]?.let { return it } }
        val s = runCatching { strength(g) }.getOrDefault(TARGET)
        val k = if (s < 1e-4f) 1f else (TARGET / s).coerceIn(1f, MAX_GAIN)
        synchronized(cache) { cache[g] = k }
        return k
    }

    /**
     * Filter [g] at strength [k] (0..1 slider) with the visibility boost applied.
     * Curves are kept as they are (they are composed separately by the LUT builder).
     */
    fun look(g: ColorGrade, k: Float): ColorGrade {
        if (g.isIdentity || k <= 0f) return ColorGrade(curves = g.curves)
        val gain = gain(g)
        val colour = g.copy(clarity = 0f, sharpen = 0f, noiseReduction = 0f, vignette = 0f)
        val spatial = ColorGrade(clarity = g.clarity, sharpen = g.sharpen, noiseReduction = g.noiseReduction, vignette = g.vignette)
        return ColorGrade().combine(colour, k * gain).combine(spatial, k * minOf(gain, MAX_SPATIAL)).clamped().copy(curves = g.curves)
    }

    private fun ColorGrade.clamped(): ColorGrade {
        fun c(v: Float) = v.coerceIn(-100f, 100f)
        return copy(
            brightness = c(brightness), contrast = c(contrast), blacks = c(blacks), clarity = c(clarity), exposure = c(exposure),
            highlights = c(highlights), shadows = c(shadows), whites = c(whites), saturation = c(saturation), temperature = c(temperature),
            tint = c(tint), sharpen = sharpen.coerceIn(0f, 100f), vignette = c(vignette), fade = fade.coerceIn(0f, 100f),
            noiseReduction = noiseReduction.coerceIn(0f, 100f),
        )
    }
}
