package com.dk.videoeditor.engine.opengl

import com.dk.videoeditor.model.ColorGrade
import com.dk.videoeditor.model.CurvePoint
import com.dk.videoeditor.model.Curves
import com.dk.videoeditor.model.DEFAULT_CURVE
import com.dk.videoeditor.model.HslBand
import com.dk.videoeditor.model.Wheel

data class FilterPreset(val id: String, val name: String, val grade: ColorGrade)

/** Shader-driven filter looks (rendered by the same GL grading pass). */
object FilterPresets {
    private fun hsl(vararg pairs: Pair<Int, HslBand>): List<HslBand> {
        val l = MutableList(8) { HslBand() }
        pairs.forEach { (i, b) -> l[i] = b }
        return l
    }

    private fun sCurve(k: Float) = listOf(
        CurvePoint(0f, 0f), CurvePoint(0.25f, 0.25f - k), CurvePoint(0.5f, 0.5f),
        CurvePoint(0.75f, 0.75f + k), CurvePoint(1f, 1f),
    )

    val all: List<FilterPreset> = listOf(
        FilterPreset("none", "None", ColorGrade()),
        FilterPreset("subtle", "Subtle", ColorGrade(contrast = 8f, saturation = 8f, clarity = 6f)),
        FilterPreset("light", "Light", ColorGrade(exposure = 10f, shadows = 20f, highlights = -10f, fade = 10f)),
        FilterPreset("fresh", "Fresh", ColorGrade(temperature = -12f, saturation = 15f, brightness = 5f, hsl = hsl(3 to HslBand(0f, 20f, 5f), 5 to HslBand(0f, 15f, 0f)))),
        FilterPreset("lively", "Lively", ColorGrade(saturation = 30f, contrast = 12f, clarity = 10f)),
        FilterPreset("crisp", "Crisp", ColorGrade(sharpen = 35f, clarity = 25f, contrast = 15f, blacks = -10f)),
        FilterPreset("warm", "Warm", ColorGrade(temperature = 30f, tint = 5f, saturation = 6f)),
        FilterPreset("cool", "Cool", ColorGrade(temperature = -30f, tint = -4f)),
        FilterPreset("cinema", "Cinema", ColorGrade(contrast = 10f, saturation = -10f, wheelShadows = Wheel(195f, 0.35f), wheelHighlights = Wheel(35f, 0.3f), curves = Curves(master = sCurve(0.05f)), vignette = 25f)),
        FilterPreset("teal_orange", "Teal & Orange", ColorGrade(wheelShadows = Wheel(190f, 0.5f), wheelHighlights = Wheel(30f, 0.45f), saturation = 10f, hsl = hsl(1 to HslBand(0f, 25f, 5f), 4 to HslBand(0f, 20f, 0f)))),
        FilterPreset("vintage", "Vintage", ColorGrade(fade = 35f, saturation = -20f, temperature = 18f, vignette = 30f, curves = Curves(blue = listOf(CurvePoint(0f, 0.12f), CurvePoint(0.5f, 0.5f), CurvePoint(1f, 0.88f)), master = DEFAULT_CURVE))),
        FilterPreset("retro", "Retro", ColorGrade(fade = 20f, tint = 12f, contrast = -10f, saturation = 12f, curves = Curves(red = listOf(CurvePoint(0f, 0.08f), CurvePoint(0.5f, 0.55f), CurvePoint(1f, 1f))))),
        FilterPreset("bw", "B&W", ColorGrade(saturation = -100f, contrast = 15f)),
        FilterPreset("noir", "Noir", ColorGrade(saturation = -100f, contrast = 40f, blacks = -25f, vignette = 40f)),
        FilterPreset("moody", "Moody", ColorGrade(exposure = -10f, highlights = -25f, shadows = -15f, saturation = -15f, wheelShadows = Wheel(220f, 0.3f), vignette = 30f)),
        FilterPreset("golden", "Golden hour", ColorGrade(temperature = 40f, highlights = 10f, wheelHighlights = Wheel(45f, 0.4f), saturation = 10f)),
        FilterPreset("pastel", "Pastel", ColorGrade(contrast = -25f, saturation = -15f, brightness = 10f, fade = 20f)),
        FilterPreset("vivid", "Vivid", ColorGrade(saturation = 45f, contrast = 20f, clarity = 15f, hsl = hsl(0 to HslBand(0f, 15f, 0f), 5 to HslBand(0f, 15f, 0f)))),
        FilterPreset("dramatic", "Dramatic", ColorGrade(contrast = 35f, clarity = 40f, highlights = -30f, shadows = 20f, saturation = -10f, vignette = 35f)),
        FilterPreset("film", "Film", ColorGrade(fade = 15f, curves = Curves(master = sCurve(0.04f)), temperature = 8f, wheelShadows = Wheel(160f, 0.15f))),
    )

    fun byId(id: String): FilterPreset = all.firstOrNull { it.id == id } ?: all.first()
}
