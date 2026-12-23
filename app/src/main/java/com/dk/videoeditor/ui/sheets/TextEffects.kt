package com.dk.videoeditor.ui.sheets

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.dk.videoeditor.model.TextStyle
import com.dk.videoeditor.ui.*
import com.dk.videoeditor.ui.theme.DkColors

/** One-tap looks for shadow / outline / 3D (only these fields change, font and colour stay). */
private data class FxLook(val name: String, val f: (TextStyle) -> TextStyle)

private fun off(s: TextStyle) = s.copy(shadowAlpha = 0f, strokeWidth = 0f, outline2Width = 0f, depth3d = 0f, depthColor = 0)

private val FX_LOOKS = listOf(
    FxLook("None") { off(it) },
    FxLook("Soft shadow") { off(it).copy(shadowAlpha = 0.75f, shadowBlur = 0.35f, shadowDistance = 0.1f, shadowAngle = 60f, shadowColor = 0xFF000000.toInt()) },
    FxLook("Hard shadow") { off(it).copy(shadowAlpha = 1f, shadowBlur = 0f, shadowDistance = 0.09f, shadowAngle = 45f, shadowColor = 0xFF000000.toInt()) },
    FxLook("Outline") { off(it).copy(strokeWidth = 0.06f, strokeColor = 0xFF000000.toInt()) },
    FxLook("Double outline") { off(it).copy(strokeWidth = 0.05f, strokeColor = 0xFF000000.toInt(), outline2Width = 0.05f, outline2Color = 0xFFFFFFFF.toInt(), shadowAlpha = 0.6f, shadowBlur = 0.3f, shadowDistance = 0.08f) },
    FxLook("YouTube") { off(it).copy(strokeWidth = 0.07f, strokeColor = 0xFF000000.toInt(), shadowAlpha = 0.9f, shadowBlur = 0.15f, shadowDistance = 0.1f, shadowAngle = 50f) },
    FxLook("3D Block") { off(it).copy(depth3d = 0.35f, depthAngle = 45f, depthShade = true, strokeWidth = 0.03f, strokeColor = 0xFF000000.toInt(), shadowAlpha = 0.6f, shadowBlur = 0.3f, shadowDistance = 0.08f) },
    FxLook("3D Deep") { off(it).copy(depth3d = 0.7f, depthAngle = 60f, depthShade = true, strokeWidth = 0.025f, strokeColor = 0xFF000000.toInt(), shadowAlpha = 0.7f, shadowBlur = 0.4f, shadowDistance = 0.1f) },
    FxLook("3D Retro") { off(it).copy(depth3d = 0.45f, depthAngle = 30f, depthShade = false, depthColor = 0xFFFF2D55.toInt(), outline2Width = 0.03f, outline2Color = 0xFF000000.toInt()) },
    FxLook("3D Up") { off(it).copy(depth3d = 0.4f, depthAngle = -60f, depthShade = true, strokeWidth = 0.03f, strokeColor = 0xFF000000.toInt()) },
    FxLook("Neon edge") { off(it).copy(strokeWidth = 0.035f, strokeColor = 0xFF00E5FF.toInt(), shadowAlpha = 1f, shadowColor = 0xFF00E5FF.toInt(), shadowBlur = 0.8f, shadowDistance = 0f) },
    FxLook("Sticker") { off(it).copy(outline2Width = 0.12f, outline2Color = 0xFFFFFFFF.toInt(), shadowAlpha = 0.5f, shadowBlur = 0.25f, shadowDistance = 0.06f) },
)

private val ANGLES = listOf("↘" to 45f, "↓" to 90f, "↙" to 135f, "←" to 180f, "↖" to 225f, "↑" to 270f, "↗" to 315f, "→" to 0f)

/**
 * Shadow, single / double outline and real 3D extrusion for a text, shared by the video editor
 * and the Thumbnail Designer (both draw text with the same TextRenderer, so it looks identical in export).
 */
@Composable
fun TextEffectsEditor(st: TextStyle, set: (TextStyle) -> Unit, live: ((TextStyle) -> TextStyle) -> Unit, end: () -> Unit, scroll: Boolean = true) {
    val mod = if (scroll) Modifier.verticalScroll(rememberScrollState()) else Modifier
    Column(mod) {
        Text("Quick looks", color = DkColors.TextDim, fontSize = 12.sp)
        ChipRow { FX_LOOKS.forEach { lk -> Chip(lk.name, false) { set(lk.f(st)) } } }

        Text("Shadow", color = DkColors.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        DkSlider("Shadow strength", st.shadowAlpha * 100f, 0f..100f, format = { "${it.toInt()}%" }, onChange = { v -> live { it.copy(shadowAlpha = v / 100f) } }, onEnd = end)
        if (st.shadowAlpha > 0f) {
            DkSlider("Softness (blur)", st.shadowBlur * 100f, 0f..100f, onChange = { v -> live { it.copy(shadowBlur = v / 100f) } }, onEnd = end)
            DkSlider("Distance", st.shadowDistance * 100f, 0f..60f, onChange = { v -> live { it.copy(shadowDistance = v / 100f) } }, onEnd = end)
            DkSlider("Direction", st.shadowAngle, -180f..360f, format = { "${it.toInt()}°" }, onChange = { v -> live { it.copy(shadowAngle = v) } }, onEnd = end)
            ChipRow { ANGLES.forEach { (n, a) -> Chip(n, st.shadowAngle == a) { set(st.copy(shadowAngle = a)) } } }
            ChipRow { PALETTE.forEach { c -> ColorDot(Color(c), st.shadowColor == c, 26) { set(st.copy(shadowColor = c)) } } }
        }

        Text("Outline", color = DkColors.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        DkSlider("Outline", st.strokeWidth * 100f, 0f..25f, onChange = { v -> live { it.copy(strokeWidth = v / 100f) } }, onEnd = end)
        if (st.strokeWidth > 0f) ChipRow { PALETTE.forEach { c -> ColorDot(Color(c), st.strokeColor == c, 26) { set(st.copy(strokeColor = c)) } } }
        DkSlider("Second outline (outside)", st.outline2Width * 100f, 0f..25f, onChange = { v -> live { it.copy(outline2Width = v / 100f) } }, onEnd = end)
        if (st.outline2Width > 0f) ChipRow { PALETTE.forEach { c -> ColorDot(Color(c), st.outline2Color == c, 26) { set(st.copy(outline2Color = c)) } } }

        Text("3D text", color = DkColors.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        DkSlider("3D depth", st.depth3d * 100f, 0f..100f, onChange = { v -> live { it.copy(depth3d = v / 100f) } }, onEnd = end)
        if (st.depth3d > 0f) {
            DkSlider("3D direction", st.depthAngle, -180f..360f, format = { "${it.toInt()}°" }, onChange = { v -> live { it.copy(depthAngle = v) } }, onEnd = end)
            ChipRow { ANGLES.forEach { (n, a) -> Chip(n, st.depthAngle == a) { set(st.copy(depthAngle = a)) } } }
            ChipRow {
                Chip("Lit sides", st.depthShade) { set(st.copy(depthShade = !st.depthShade)) }
                Chip("Auto colour", st.depthColor == 0) { set(st.copy(depthColor = 0)) }
            }
            ChipRow { PALETTE.forEach { c -> ColorDot(Color(c), st.depthColor == c, 26) { set(st.copy(depthColor = c)) } } }
        }
    }
}
