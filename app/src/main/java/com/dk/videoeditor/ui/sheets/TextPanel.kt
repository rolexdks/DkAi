package com.dk.videoeditor.ui.sheets

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.launch
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Close
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dk.videoeditor.editor.EditorViewModel
import com.dk.videoeditor.engine.render.FontLibrary
import com.dk.videoeditor.model.*
import com.dk.videoeditor.ui.*
import com.dk.videoeditor.ui.theme.DkColors
import kotlin.math.atan2
import kotlin.math.hypot

/** Screenshot tests: opening tab (and animation sub-tab = tab / 10). */
val LocalTextPanelTab = androidx.compose.runtime.staticCompositionLocalOf { 0 }
/** Screenshot tests: fixed animation clock instead of an infinite animation. */
val LocalTextAnimClock = androidx.compose.runtime.staticCompositionLocalOf<Float?> { null }

@Composable
fun TextPanel(vm: EditorViewModel, onFinished: () -> Unit) {
    val item = vm.selectedText() ?: run { onFinished(); return }
    val startTab = LocalTextPanelTab.current
    var tab by remember { mutableIntStateOf(startTab % 10) }
    var applyToTrack by remember { mutableStateOf(false) }
    val st = item.style
    fun set(ns: TextStyle) {
        if (applyToTrack) vm.applyTextStyleToAll(ns) else vm.updateText(item.id) { it.copy(style = ns) }
    }
    // slider changes are live (no undo spam); the final value is committed on release
    fun live(f: (TextStyle) -> TextStyle) = vm.updateText(item.id, true) { t -> t.copy(style = f(t.style)) }
    val end: () -> Unit = {
        vm.endLive()
        if (applyToTrack) vm.selectedText()?.let { vm.applyTextStyleToAll(it.style) }
    }
    val compact = isCompactWidth()
    val tabs = listOf(0 to "Aa Font", 1 to "Cinematic", 2 to "Color", 3 to "Style", 6 to "3D / Shadow", 4 to "Animation", 5 to "Alignment")
    Column(Modifier.fillMaxSize().background(DkColors.Panel, RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)).padding(horizontal = if (compact) 6.dp else 14.dp, vertical = if (compact) 2.dp else 8.dp)) {
        // phone row 1: small switch, small tabs (slide sideways), expand, small Finished
        if (compact) FixedFont {
            Row(Modifier.fillMaxWidth().height(MINI_TOUCH), verticalAlignment = Alignment.CenterVertically) {
                Row(
                    Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically,
                ) {
                    MiniSwitch("Apply to track", applyToTrack) { applyToTrack = it; if (it) vm.applyTextStyleToAll(st) }
                    Spacer(Modifier.width(2.dp))
                    tabs.forEach { (i, t) -> MiniTab(t, tab == i) { tab = i } }
                }
                LocalPanelExpand.current?.let { (expanded, toggle) ->
                    MiniIconButton(if (expanded) androidx.compose.material.icons.Icons.Default.KeyboardArrowDown else androidx.compose.material.icons.Icons.Default.KeyboardArrowUp,
                        if (expanded) "छोटा करें" else "पूरा खोलें", onClick = toggle)
                }
                Box(Modifier.height(MINI_TOUCH).clickable(onClick = onFinished), contentAlignment = Alignment.Center) {
                    Box(Modifier.height(30.dp).clip(RoundedCornerShape(15.dp)).background(Color.White).padding(horizontal = 11.dp), contentAlignment = Alignment.Center) {
                        Text("Finished", color = Color.Black, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
                    }
                }
            }
        } else Row(verticalAlignment = Alignment.CenterVertically) {
            Switch(applyToTrack, { applyToTrack = it; if (it) vm.applyTextStyleToAll(st) },
                colors = SwitchDefaults.colors(checkedTrackColor = DkColors.Yellow, checkedThumbColor = Color.Black))
            Text("  Apply to track", color = DkColors.Text, fontSize = 13.sp, modifier = Modifier.weight(1f))
            LocalPanelExpand.current?.let { (expanded, toggle) ->
                IconButton(onClick = toggle) {
                    Icon(if (expanded) androidx.compose.material.icons.Icons.Default.KeyboardArrowDown else androidx.compose.material.icons.Icons.Default.KeyboardArrowUp,
                        if (expanded) "छोटा करें" else "पूरा खोलें", tint = DkColors.Text)
                }
            }
            Button(onClick = onFinished, colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black), shape = RoundedCornerShape(18.dp)) {
                Text("Finished", fontWeight = FontWeight.SemiBold)
            }
        }
        if (!compact) ChipRow { tabs.forEach { (i, t) -> Chip(t, tab == i) { tab = i } } }
        Box(Modifier.fillMaxWidth().weight(1f)) {
            when (tab) {
                0 -> FontTab(st.fontId) { set(st.copy(fontId = it)) }
                1 -> CinematicTab(st, { p -> set(p.style(st)); vm.previewText(item.id, true) }) { p -> set(p.apply(st)); vm.previewText(item.id, true) }
                2 -> ColorTab(st.color) { set(st.copy(color = it, gradientColor = if (st.gradientColor != 0) st.gradientColor else 0)) }
                3 -> StyleTab(st, item.durationMs, ::set, ::live, end) { ms -> vm.updateText(item.id, true) { t -> t.copy(durationMs = ms) } }
                4 -> AnimationTab(st, ::set, ::live, end) { inPhase -> vm.previewText(item.id, inPhase) }
                6 -> TextEffectsEditor(st, ::set, ::live, end)
                5 -> ChipRow { com.dk.videoeditor.model.TextAlign.entries.forEach { a -> Chip(a.label, st.align == a) { set(st.copy(align = a)) } } }
            }
        }
    }
}

@Composable
private fun ChipRow2(content: @Composable () -> Unit) {
    @OptIn(ExperimentalLayoutApi::class)
    FlowRow { content() }
}

private val SIZE_PRESETS = listOf("S" to 18f, "M" to 28f, "L" to 40f, "XL" to 56f, "XXL" to 80f, "Title" to 110f, "Huge" to 150f)

@Composable
private fun StyleTab(
    st: TextStyle, durationMs: Long, set: (TextStyle) -> Unit, live: ((TextStyle) -> TextStyle) -> Unit, end: () -> Unit,
    setDuration: (Long) -> Unit,
) {
    Column(Modifier.verticalScroll(rememberScrollState())) {
        Text("Size", color = DkColors.TextDim, fontSize = 12.sp)
        ChipRow { SIZE_PRESETS.forEach { (n, v) -> Chip(n, kotlin.math.abs(st.sizeSp - v) < 0.5f) { set(st.copy(sizeSp = v)) } } }
        DkSlider("Font size", st.sizeSp, 8f..200f, onChange = { v -> live { it.copy(sizeSp = v) } }, onEnd = end)
        ChipRow {
            Chip("Bold", st.bold) { set(st.copy(bold = !st.bold)) }
            Chip("Italic", st.italic) { set(st.copy(italic = !st.italic)) }
            Chip("CAPS", st.caps) { set(st.copy(caps = !st.caps)) }
        }
        Text("Background / effect", color = DkColors.TextDim, fontSize = 12.sp)
        ChipRow { TextBg.entries.forEach { b -> Chip(b.label, st.bg == b) { set(st.copy(bg = b)) } } }
        if (st.bg != TextBg.NONE && st.bg != TextBg.GOLD && st.bg != TextBg.CHROME && st.bg != TextBg.LINES)
            ChipRow { PALETTE.forEach { c -> ColorDot(Color(c), st.bgColor == c, 26) { set(st.copy(bgColor = c)) } } }
        DkSlider("Letter spacing", st.letterSpacing * 100f, -5f..100f, onChange = { v -> live { it.copy(letterSpacing = v / 100f) } }, onEnd = end)
        DkSlider("Line height", st.lineHeight * 100f, 60f..250f, format = { "${it.toInt()}%" }, onChange = { v -> live { it.copy(lineHeight = v / 100f) } }, onEnd = end)
        DkSlider("Outline", st.strokeWidth * 100f, 0f..25f, onChange = { v -> live { it.copy(strokeWidth = v / 100f) } }, onEnd = end)
        if (st.strokeWidth > 0f) ChipRow { PALETTE.forEach { c -> ColorDot(Color(c), st.strokeColor == c, 26) { set(st.copy(strokeColor = c)) } } }
        Text("Gradient (second colour)", color = DkColors.TextDim, fontSize = 12.sp)
        ChipRow {
            Chip("Off", st.gradientColor == 0) { set(st.copy(gradientColor = 0)) }
            PALETTE.forEach { c -> ColorDot(Color(c), st.gradientColor == c, 26) { set(st.copy(gradientColor = c)) } }
        }
        DkSlider("Duration (s)", durationMs / 1000f, 0.5f..30f, format = { "%.1f".format(it) }, onChange = { setDuration((it * 1000).toLong()) }, onEnd = end)
    }
}

/** Ready-made cinematic looks (font + effect + spacing + animations). */
class TextPreset(val name: String, private val look: (TextStyle) -> TextStyle, val previewFont: String) {
    /** Applies the look on a clean slate of the extra effects so earlier shadow / 3D settings do not leak in. */
    val apply: (TextStyle) -> TextStyle = { look(it.copy(shadowAlpha = 0f, outline2Width = 0f, depth3d = 0f, depthColor = 0, strokeWidth = 0f, light = TextLight.NONE)) }
}

val TEXT_PRESETS: List<TextPreset> = listOf(
    TextPreset("Blockbuster", { it.copy(fontId = "cinzel", color = 0xFFFFFFFF.toInt(), gradientColor = 0, bg = TextBg.SHADOW, letterSpacing = 0.25f, caps = true, bold = true, animIn = TextMotion.CINEMATIC, inMs = 1400, animOut = TextMotion.FADE, outMs = 700, loop = TextLoop.NONE) }, "cinzel"),
    TextPreset("Gold Title", { it.copy(fontId = "cinzeldeco", bg = TextBg.GOLD, gradientColor = 0, letterSpacing = 0.1f, caps = true, animIn = TextMotion.ZOOM_OUT, inMs = 1000, animOut = TextMotion.FADE, outMs = 600, loop = TextLoop.SHIMMER) }, "cinzeldeco"),
    TextPreset("Trailer", { it.copy(fontId = "bebas", color = 0xFFFFFFFF.toInt(), gradientColor = 0, bg = TextBg.LINES, letterSpacing = 0.35f, caps = true, animIn = TextMotion.BLUR, inMs = 900, animOut = TextMotion.CINEMATIC, outMs = 900, loop = TextLoop.NONE) }, "bebas"),
    TextPreset("Chrome", { it.copy(fontId = "michroma", bg = TextBg.CHROME, gradientColor = 0, letterSpacing = 0.08f, caps = true, animIn = TextMotion.WIPE, inMs = 900, animOut = TextMotion.WIPE, outMs = 700, loop = TextLoop.SHIMMER) }, "michroma"),
    TextPreset("Red Title", { it.copy(fontId = "bebas", color = 0xFFE50914.toInt(), gradientColor = 0, bg = TextBg.SHADOW, letterSpacing = 0.05f, caps = true, animIn = TextMotion.ZOOM_IN, inMs = 800, animOut = TextMotion.ZOOM_OUT, outMs = 600, loop = TextLoop.NONE) }, "bebas"),
    TextPreset("Horror", { it.copy(fontId = "creepster", color = 0xFFD0021B.toInt(), gradientColor = 0, bg = TextBg.GLOW, bgColor = 0xFF8B0000.toInt(), letterSpacing = 0.05f, animIn = TextMotion.FLICKER, inMs = 1200, animOut = TextMotion.FLICKER, outMs = 800, loop = TextLoop.SHAKE) }, "creepster"),
    TextPreset("Sci-Fi", { it.copy(fontId = "orbitron", color = 0xFFE8FDFF.toInt(), gradientColor = 0, bg = TextBg.NEON, bgColor = 0xFF00E5FF.toInt(), letterSpacing = 0.2f, caps = true, animIn = TextMotion.GLITCH, inMs = 800, animOut = TextMotion.GLITCH, outMs = 600, loop = TextLoop.NONE) }, "orbitron"),
    TextPreset("Elegant", { it.copy(fontId = "playfair", color = 0xFFFFFFFF.toInt(), gradientColor = 0, bg = TextBg.NONE, italic = true, letterSpacing = 0.04f, caps = false, animIn = TextMotion.RISE, inMs = 1000, animOut = TextMotion.FADE, outMs = 700, loop = TextLoop.FLOAT) }, "playfair"),
    TextPreset("Wedding", { it.copy(fontId = "greatvibes", color = 0xFFF6D46A.toInt(), gradientColor = 0, bg = TextBg.GLOW, bgColor = 0xFFE8B23A.toInt(), letterSpacing = 0f, caps = false, animIn = TextMotion.LETTERS, inMs = 1500, animOut = TextMotion.FADE, outMs = 800, loop = TextLoop.BREATHE) }, "greatvibes"),
    TextPreset("Action", { it.copy(fontId = "blackops", color = 0xFFFFFFFF.toInt(), gradientColor = 0, bg = TextBg.EXTRUDE, bgColor = 0xFFFF6A00.toInt(), strokeWidth = 0.04f, strokeColor = 0xFF000000.toInt(), caps = true, animIn = TextMotion.SLIDE_LEFT, inMs = 500, animOut = TextMotion.SLIDE_LEFT, outMs = 400, loop = TextLoop.NONE) }, "blackops"),
    TextPreset("Documentary", { it.copy(fontId = "oswald", color = 0xFFFFFFFF.toInt(), gradientColor = 0, bg = TextBg.BAR, bgColor = 0xCC000000.toInt(), letterSpacing = 0.12f, caps = true, animIn = TextMotion.WIPE, inMs = 800, animOut = TextMotion.WIPE, outMs = 600, loop = TextLoop.NONE) }, "oswald"),
    TextPreset("Typewriter", { it.copy(fontId = "specialelite", color = 0xFFFFFFFF.toInt(), gradientColor = 0, bg = TextBg.BOX, bgColor = 0xAA000000.toInt(), caps = false, animIn = TextMotion.TYPEWRITER, inMs = 1600, animOut = TextMotion.FADE, outMs = 500, loop = TextLoop.NONE) }, "specialelite"),
    TextPreset("Retro 80s", { it.copy(fontId = "audiowide", color = 0xFFFF4FD8.toInt(), gradientColor = 0xFF00E5FF.toInt(), bg = TextBg.NEON, bgColor = 0xFFFF2D95.toInt(), letterSpacing = 0.1f, caps = true, animIn = TextMotion.STRETCH, inMs = 700, animOut = TextMotion.ZOOM_IN, outMs = 500, loop = TextLoop.PULSE) }, "audiowide"),
    TextPreset("Bollywood", { it.copy(fontId = "yatra", color = 0xFFFFE08A.toInt(), gradientColor = 0xFFE8862A.toInt(), bg = TextBg.EXTRUDE, bgColor = 0xFF7A1E00.toInt(), caps = false, animIn = TextMotion.BOUNCE, inMs = 1000, animOut = TextMotion.ZOOM_IN, outMs = 500, loop = TextLoop.NONE) }, "yatra"),
    TextPreset("हिंदी Title", { it.copy(fontId = "rozha", color = 0xFFFFFFFF.toInt(), gradientColor = 0, bg = TextBg.SHADOW, letterSpacing = 0.02f, caps = false, animIn = TextMotion.CINEMATIC, inMs = 1200, animOut = TextMotion.FADE, outMs = 600, loop = TextLoop.NONE) }, "rozha"),
    TextPreset("Neon Sign", { it.copy(fontId = "monoton", color = 0xFFFFFFFF.toInt(), gradientColor = 0, bg = TextBg.NEON, bgColor = 0xFFFF2D95.toInt(), caps = true, animIn = TextMotion.FLICKER, inMs = 1000, animOut = TextMotion.FADE, outMs = 500, loop = TextLoop.BREATHE) }, "monoton"),
    TextPreset("Epic Fraktur", { it.copy(fontId = "unifraktur", color = 0xFFFFFFFF.toInt(), gradientColor = 0, bg = TextBg.SHADOW, caps = false, animIn = TextMotion.BLUR, inMs = 1200, animOut = TextMotion.BLUR, outMs = 800, loop = TextLoop.NONE) }, "unifraktur"),
    TextPreset("Subtitle", { it.copy(fontId = "poppins", color = 0xFFFFFFFF.toInt(), gradientColor = 0, bg = TextBg.ROUNDED, bgColor = 0x99000000.toInt(), sizeSp = 20f, letterSpacing = 0f, caps = false, italic = false, animIn = TextMotion.FADE, inMs = 250, animOut = TextMotion.FADE, outMs = 250, loop = TextLoop.NONE) }, "poppins"),
    TextPreset("Comic", { it.copy(fontId = "bangers", color = 0xFFFFD60A.toInt(), gradientColor = 0, bg = TextBg.EXTRUDE, bgColor = 0xFF000000.toInt(), strokeWidth = 0.05f, strokeColor = 0xFF000000.toInt(), caps = true, letterSpacing = 0.04f, animIn = TextMotion.POP, inMs = 500, animOut = TextMotion.POP, outMs = 400, loop = TextLoop.WIGGLE) }, "bangers"),
    TextPreset("Ocean Wave", { it.copy(fontId = "baloo", color = 0xFF64D2FF.toInt(), gradientColor = 0xFFFFFFFF.toInt(), bg = TextBg.GLOW, bgColor = 0xFF0A84FF.toInt(), caps = false, animIn = TextMotion.LETTERS, inMs = 1000, animOut = TextMotion.FADE, outMs = 500, loop = TextLoop.WAVE) }, "baloo"),
    // ---- 3D, shadow and outline looks
    TextPreset("3D Gamer", { it.copy(fontId = "titanone", color = 0xFFFFD60A.toInt(), gradientColor = 0xFFFF9500.toInt(), bg = TextBg.NONE, caps = true, strokeWidth = 0.035f, strokeColor = 0xFF000000.toInt(), depth3d = 0.45f, depthAngle = 60f, depthColor = 0xFFB34700.toInt(), depthShade = true, shadowAlpha = 0.7f, shadowBlur = 0.3f, shadowDistance = 0.1f, shadowAngle = 60f, animIn = TextMotion.ELASTIC, inMs = 700, animOut = TextMotion.ZOOM_OUT, outMs = 400, loop = TextLoop.JELLY) }, "titanone"),
    TextPreset("YouTube Bold", { it.copy(fontId = "archivoblack", color = 0xFFFFFFFF.toInt(), gradientColor = 0, bg = TextBg.NONE, caps = true, strokeWidth = 0.07f, strokeColor = 0xFF000000.toInt(), shadowAlpha = 0.9f, shadowBlur = 0.15f, shadowDistance = 0.1f, shadowAngle = 50f, animIn = TextMotion.POP, inMs = 450, animOut = TextMotion.FADE, outMs = 300, loop = TextLoop.NONE) }, "archivoblack"),
    TextPreset("Double Outline", { it.copy(fontId = "lilita", color = 0xFFFF2D55.toInt(), gradientColor = 0, bg = TextBg.NONE, caps = true, strokeWidth = 0.05f, strokeColor = 0xFFFFFFFF.toInt(), outline2Width = 0.05f, outline2Color = 0xFF000000.toInt(), shadowAlpha = 0.6f, shadowBlur = 0.3f, shadowDistance = 0.08f, animIn = TextMotion.SQUEEZE, inMs = 500, animOut = TextMotion.FADE, outMs = 300, loop = TextLoop.NONE) }, "lilita"),
    TextPreset("3D Deep Block", { it.copy(fontId = "bowlby", color = 0xFFFFFFFF.toInt(), gradientColor = 0, bg = TextBg.NONE, caps = true, strokeWidth = 0.02f, strokeColor = 0xFF000000.toInt(), depth3d = 0.8f, depthAngle = 45f, depthColor = 0xFF0A84FF.toInt(), depthShade = true, shadowAlpha = 0.6f, shadowBlur = 0.4f, shadowDistance = 0.1f, animIn = TextMotion.FALL, inMs = 900, animOut = TextMotion.ZOOM_BLUR, outMs = 500, loop = TextLoop.NONE) }, "bowlby"),
    TextPreset("Fire", { it.copy(fontId = "kanit", color = 0xFFFFFFFF.toInt(), gradientColor = 0, bg = TextBg.FIRE, caps = true, letterSpacing = 0.03f, animIn = TextMotion.ZOOM_BLUR, inMs = 700, animOut = TextMotion.FLICKER, outMs = 500, loop = TextLoop.SHAKE) }, "kanit"),
    TextPreset("Ice", { it.copy(fontId = "russo", color = 0xFFFFFFFF.toInt(), gradientColor = 0, bg = TextBg.ICE, caps = true, letterSpacing = 0.06f, animIn = TextMotion.SHUTTER, inMs = 700, animOut = TextMotion.BLUR, outMs = 500, loop = TextLoop.SHIMMER) }, "russo"),
    TextPreset("Rainbow", { it.copy(fontId = "sigmar", color = 0xFFFFFFFF.toInt(), gradientColor = 0, bg = TextBg.RAINBOW, strokeWidth = 0.03f, strokeColor = 0xFFFFFFFF.toInt(), animIn = TextMotion.WAVE_IN, inMs = 900, animOut = TextMotion.FADE, outMs = 400, loop = TextLoop.WAVE) }, "sigmar"),
    TextPreset("Long Shadow", { it.copy(fontId = "fjalla", color = 0xFFFFFFFF.toInt(), gradientColor = 0, bg = TextBg.LONG_SHADOW, bgColor = 0xFF5E2CA5.toInt(), caps = true, animIn = TextMotion.SKEW, inMs = 600, animOut = TextMotion.SLIDE_LEFT, outMs = 400, loop = TextLoop.NONE) }, "fjalla"),
    TextPreset("Sticker", { it.copy(fontId = "chewy", color = 0xFFFF2D95.toInt(), gradientColor = 0, bg = TextBg.STICKER, bgColor = 0xFFFFFFFF.toInt(), animIn = TextMotion.POP, inMs = 500, animOut = TextMotion.POP, outMs = 350, loop = TextLoop.FLOAT) }, "chewy"),
    TextPreset("Marker", { it.copy(fontId = "barlowcond", color = 0xFF000000.toInt(), gradientColor = 0, bg = TextBg.HIGHLIGHT, bgColor = 0xFFFFD60A.toInt(), caps = true, animIn = TextMotion.WIPE, inMs = 600, animOut = TextMotion.FADE, outMs = 300, loop = TextLoop.NONE) }, "barlowcond"),
    TextPreset("Pill Tag", { it.copy(fontId = "montserrat", color = 0xFFFFFFFF.toInt(), gradientColor = 0, bg = TextBg.PILL, bgColor = 0xFFFF3B30.toInt(), bold = true, caps = true, letterSpacing = 0.05f, animIn = TextMotion.UNFOLD, inMs = 450, animOut = TextMotion.UNFOLD, outMs = 300, loop = TextLoop.PULSE) }, "montserrat"),
    TextPreset("Retro Wave", { it.copy(fontId = "racing", color = 0xFFFFFFFF.toInt(), gradientColor = 0, bg = TextBg.RETRO, caps = true, animIn = TextMotion.ROLL, inMs = 800, animOut = TextMotion.SLIDE_RIGHT, outMs = 400, loop = TextLoop.TILT) }, "racing"),
    TextPreset("Comic Pow", { it.copy(fontId = "bangers", color = 0xFFFFD60A.toInt(), gradientColor = 0xFFFF9500.toInt(), bg = TextBg.COMIC, bgColor = 0xFFFFFFFF.toInt(), caps = true, animIn = TextMotion.ELASTIC, inMs = 700, animOut = TextMotion.POP, outMs = 300, loop = TextLoop.BOUNCE) }, "bangers"),
    TextPreset("Two-tone", { it.copy(fontId = "bebas", color = 0xFFFFFFFF.toInt(), gradientColor = 0, bg = TextBg.SPLIT, bgColor = 0xFFFFD60A.toInt(), letterSpacing = 0.12f, caps = true, shadowAlpha = 0.7f, shadowBlur = 0.3f, shadowDistance = 0.06f, animIn = TextMotion.CINEMATIC, inMs = 900, animOut = TextMotion.FADE, outMs = 500, loop = TextLoop.NONE) }, "bebas"),
    TextPreset("Western", { it.copy(fontId = "rye", color = 0xFFF5DEB3.toInt(), gradientColor = 0xFFC08040.toInt(), bg = TextBg.NONE, strokeWidth = 0.03f, strokeColor = 0xFF3E2010.toInt(), depth3d = 0.25f, depthAngle = 90f, depthColor = 0xFF3E2010.toInt(), animIn = TextMotion.DROP, inMs = 800, animOut = TextMotion.FADE, outMs = 500, loop = TextLoop.NONE) }, "rye"),
    TextPreset("Horror Drip", { it.copy(fontId = "nosifer", color = 0xFFE50914.toInt(), gradientColor = 0, bg = TextBg.NONE, shadowAlpha = 1f, shadowColor = 0xFF8B0000.toInt(), shadowBlur = 0.6f, shadowDistance = 0f, animIn = TextMotion.FLICKER, inMs = 1100, animOut = TextMotion.FLICKER, outMs = 700, loop = TextLoop.GLITCH) }, "nosifer"),
    TextPreset("हिंदी 3D", { it.copy(fontId = "khand", color = 0xFFFFD60A.toInt(), gradientColor = 0xFFFF9500.toInt(), bg = TextBg.NONE, strokeWidth = 0.035f, strokeColor = 0xFF000000.toInt(), depth3d = 0.4f, depthAngle = 55f, depthColor = 0xFF8B2500.toInt(), shadowAlpha = 0.7f, shadowBlur = 0.3f, shadowDistance = 0.1f, animIn = TextMotion.ELASTIC, inMs = 700, animOut = TextMotion.FADE, outMs = 400, loop = TextLoop.NONE) }, "khand"),
    TextPreset("हिंदी Sticker", { it.copy(fontId = "modak", color = 0xFFFF3B30.toInt(), gradientColor = 0, bg = TextBg.STICKER, bgColor = 0xFFFFFFFF.toInt(), animIn = TextMotion.POP, inMs = 500, animOut = TextMotion.POP, outMs = 300, loop = TextLoop.JELLY) }, "modak"),
    TextPreset("हिंदी News", { it.copy(fontId = "mukta", color = 0xFFFFFFFF.toInt(), gradientColor = 0, bg = TextBg.BAR, bgColor = 0xEEC62828.toInt(), bold = true, animIn = TextMotion.WIPE, inMs = 500, animOut = TextMotion.WIPE, outMs = 400, loop = TextLoop.NONE) }, "mukta"),
    TextPreset("हिंदी Shayari", { it.copy(fontId = "amita", color = 0xFFFFE6F0.toInt(), gradientColor = 0, bg = TextBg.GLOW, bgColor = 0xFFFF4F9A.toInt(), animIn = TextMotion.LETTERS, inMs = 1400, animOut = TextMotion.FADE, outMs = 700, loop = TextLoop.BREATHE) }, "amita"),
    TextPreset("Lower Third", { it.copy(fontId = "montserrat", color = 0xFFFFFFFF.toInt(), gradientColor = 0, bg = TextBg.BAR, bgColor = 0xDD0A84FF.toInt(), sizeSp = 18f, bold = true, caps = false, letterSpacing = 0.02f, animIn = TextMotion.MASK_RISE, inMs = 600, animOut = TextMotion.SLIDE_LEFT, outMs = 400, loop = TextLoop.NONE) }, "montserrat"),
    TextPreset("End Credits", { it.copy(fontId = "playfair", color = 0xFFFFFFFF.toInt(), gradientColor = 0, bg = TextBg.NONE, sizeSp = 18f, caps = false, letterSpacing = 0.04f, animIn = TextMotion.FADE, inMs = 400, animOut = TextMotion.FADE, outMs = 400, loop = TextLoop.CREDITS) }, "playfair"),
    TextPreset("News Ticker", { it.copy(fontId = "mukta", color = 0xFFFFFFFF.toInt(), gradientColor = 0, bg = TextBg.BAR, bgColor = 0xEEC62828.toInt(), sizeSp = 16f, bold = true, animIn = TextMotion.FADE, inMs = 300, animOut = TextMotion.FADE, outMs = 300, loop = TextLoop.TICKER) }, "mukta"),
    TextPreset("Word Pop", { it.copy(fontId = "poppins", color = 0xFFFFFFFF.toInt(), gradientColor = 0, bg = TextBg.NONE, bold = true, strokeWidth = 0.06f, strokeColor = 0xFF000000.toInt(), animIn = TextMotion.WORDS, inMs = 1200, animOut = TextMotion.FADE, outMs = 300, loop = TextLoop.NONE) }, "poppins"),
    TextPreset("Random Reveal", { it.copy(fontId = "inter", color = 0xFFFFFFFF.toInt(), gradientColor = 0, bg = TextBg.NONE, caps = true, letterSpacing = 0.18f, animIn = TextMotion.RANDOM_LETTERS, inMs = 1200, animOut = TextMotion.RANDOM_LETTERS, outMs = 700, loop = TextLoop.NONE) }, "inter"),
    TextPreset("Spring Letters", { it.copy(fontId = "lilita", color = 0xFFFFD60A.toInt(), gradientColor = 0, bg = TextBg.NONE, caps = true, strokeWidth = 0.05f, strokeColor = 0xFF000000.toInt(), animIn = TextMotion.LETTER_BOUNCE, inMs = 1100, animOut = TextMotion.POP, outMs = 300, loop = TextLoop.NONE) }, "lilita"),
    TextPreset("3D Spin", { it.copy(fontId = "titanone", color = 0xFFFFFFFF.toInt(), gradientColor = 0xFF64D2FF.toInt(), bg = TextBg.NONE, caps = true, depth3d = 0.4f, depthAngle = 60f, depthColor = 0xFF0A3D91.toInt(), depthShade = true, animIn = TextMotion.ZOOM_IN, inMs = 600, animOut = TextMotion.FADE, outMs = 400, loop = TextLoop.SPIN3D) }, "titanone"),
)

@Composable
internal fun PresetTab(st: TextStyle, onPick: (TextPreset) -> Unit) {
    LazyVerticalGrid(GridCells.Fixed(3), Modifier.fillMaxSize()) {
        items(TEXT_PRESETS, key = { it.name }) { p ->
            val fam = rememberDkFontFamily(p.previewFont)
            val look = remember(p.name) { p.apply(TextStyle()) }
            val sel = st.fontId == look.fontId && st.bg == look.bg && st.inMotion == look.animIn
            Column(
                Modifier.padding(4.dp).clip(RoundedCornerShape(10.dp)).background(Color(0xFF0B0B0D))
                    .border(2.dp, if (sel) DkColors.Yellow else Color.Transparent, RoundedCornerShape(10.dp))
                    .clickable { onPick(p) }.padding(vertical = 8.dp, horizontal = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                val brush = when (look.bg) {
                    TextBg.GOLD -> Brush.verticalGradient(listOf(Color(0xFFFFF2B0), Color(0xFFE8B23A), Color(0xFF9C6A10), Color(0xFFF6D46A)))
                    TextBg.CHROME -> Brush.verticalGradient(listOf(Color.White, Color(0xFFB8C2CC), Color(0xFF4A5560), Color(0xFFE6EEF5)))
                    else -> if (look.gradientColor != 0) Brush.verticalGradient(listOf(Color(look.color), Color(look.gradientColor))) else null
                }
                val shadow = if (look.bg == TextBg.NEON || look.bg == TextBg.GLOW) androidx.compose.ui.graphics.Shadow(Color(look.bgColor), blurRadius = 18f)
                    else androidx.compose.ui.graphics.Shadow(Color.Black, Offset(3f, 4f), 6f)
                val label = if (look.caps) "Title".uppercase() else "Title"
                val ts = androidx.compose.ui.text.TextStyle(
                    fontFamily = fam, fontSize = 20.sp, color = Color(look.color), shadow = shadow,
                    letterSpacing = (look.letterSpacing * 20).sp,
                    fontStyle = if (look.italic) androidx.compose.ui.text.font.FontStyle.Italic else null,
                    fontWeight = if (look.bold) FontWeight.Bold else null,
                )
                if (brush != null) Text(label, style = ts.copy(brush = brush), maxLines = 1) else Text(label, style = ts, maxLines = 1)
                Text(p.name, color = DkColors.TextDim, fontSize = 11.sp, maxLines = 1)
            }
        }
    }
}

@Composable
private fun AnimationTab(
    st: TextStyle, set: (TextStyle) -> Unit, live: ((TextStyle) -> TextStyle) -> Unit, end: () -> Unit, preview: (Boolean) -> Unit,
) {
    val startSub = LocalTextPanelTab.current / 10
    var sub by remember { mutableIntStateOf(startSub) }
    val fixed = LocalTextAnimClock.current
    val clock: State<Float> = if (fixed != null) remember { mutableFloatStateOf(fixed) }
        else rememberInfiniteTransition(label = "txt").animateFloat(0f, 1f, infiniteRepeatable(tween(1800, easing = LinearEasing)), label = "c")
    Column(Modifier.fillMaxSize()) {
        ChipRow {
            Chip("In" + if (st.inMotion != TextMotion.NONE) " •" else "", sub == 0) { sub = 0 }
            Chip("Out" + if (st.outMotion != TextMotion.NONE) " •" else "", sub == 1) { sub = 1 }
            Chip("Loop" + if (st.loop != TextLoop.NONE) " •" else "", sub == 2) { sub = 2 }
            Chip("रोशनी / Light" + if (st.light != TextLight.NONE) " •" else "", sub == 3) { sub = 3 }
        }
        if (sub == 3) LightTab(st, set, live, end)
        when (sub) {
            0 -> DkSlider("In duration", st.inMs / 1000f, 0.1f..3f, format = { "%.1fs".format(it) }, onChange = { v -> live { it.copy(inMs = (v * 1000).toInt()) } }, onEnd = { end(); preview(true) })
            1 -> DkSlider("Out duration", st.outMs / 1000f, 0.1f..3f, format = { "%.1fs".format(it) }, onChange = { v -> live { it.copy(outMs = (v * 1000).toInt()) } }, onEnd = { end(); preview(false) })
        }
        if (sub != 3) LazyVerticalGrid(GridCells.Adaptive(76.dp), Modifier.fillMaxWidth().weight(1f)) {
            if (sub < 2) items(TextMotion.entries.toList(), key = { it.name }) { mo ->
                val selected = if (sub == 0) st.inMotion == mo else st.outMotion == mo
                MotionTile(mo.label, selected, clock, { ms, w, h ->
                    val m = com.dk.videoeditor.engine.render.TextRenderer.Motion()
                    val k = if (sub == 0) (ms / 900f).coerceIn(0f, 1f) else (1f - ((ms - 700f) / 900f)).coerceIn(0f, 1f)
                    com.dk.videoeditor.engine.render.TextRenderer.apply(m, mo, k, sub == 1, w, h, ms.toLong())
                    m
                }) {
                    if (sub == 0) { set(st.copy(animIn = mo, anim = TextAnim.NONE)); preview(true) }
                    else { set(st.copy(animOut = mo, anim = TextAnim.NONE)); preview(false) }
                }
            } else items(TextLoop.entries.toList(), key = { it.name }) { lo ->
                MotionTile(lo.label, st.loop == lo, clock, { ms, w, h ->
                    val m = com.dk.videoeditor.engine.render.TextRenderer.Motion()
                    com.dk.videoeditor.engine.render.TextRenderer.applyLoop(m, lo, ms.toLong(), w, h)
                    m
                }) { set(st.copy(loop = lo)); preview(true) }
            }
        }
    }
}

/** Small tile that plays the motion on "Aa" (uses the same maths as the real renderer). */
@Composable
private fun MotionTile(
    label: String, selected: Boolean, clock: State<Float>,
    motion: (Float, Int, Int) -> com.dk.videoeditor.engine.render.TextRenderer.Motion, onClick: () -> Unit,
) {
    Column(
        Modifier.padding(3.dp).clip(RoundedCornerShape(10.dp)).background(DkColors.Panel2)
            .border(2.dp, if (selected) DkColors.Yellow else Color.Transparent, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick).padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(width = 64.dp, height = 34.dp).clip(RoundedCornerShape(6.dp)), contentAlignment = Alignment.Center) {
            Text(
                "Aa", color = if (selected) DkColors.Yellow else Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.graphicsLayer {
                    val m = motion(clock.value * 1800f, size.width.toInt() * 2, size.height.toInt() * 3)
                    alpha = (m.alpha * (if (m.chars in 0f..0.5f) 0.4f else 1f) * (if (m.letters in 0f..0.6f) m.letters / 0.6f else 1f)).coerceIn(0f, 1f)
                    scaleX = m.scale * m.sx; scaleY = m.scale * m.sy
                    translationX = m.dx * 0.25f; translationY = m.dy * 0.25f
                    rotationZ = m.rot
                    if (m.revealTo < 1f || m.revealFrom > 0f) alpha *= (m.revealTo - m.revealFrom).coerceIn(0f, 1f)
                    if (m.blur > 0.05f) alpha *= (1f - m.blur * 0.6f)
                },
            )
        }
        Text(label, color = if (selected) DkColors.Yellow else DkColors.TextDim, fontSize = 10.sp, maxLines = 1)
    }
}

/** Compose FontFamily of a DK font (bundled or downloaded). Default until it is on the phone. */
@Composable
internal fun rememberDkFontFamily(id: String): FontFamily {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val installed by FontLibrary.installed.collectAsState()
    val ok = id in installed
    LaunchedEffect(id) { FontLibrary.init(ctx); FontLibrary.ensure(listOf(id)) }
    return remember(id, ok) {
        if (!ok) FontFamily.Default
        else runCatching { FontFamily(androidx.compose.ui.text.font.Typeface(FontLibrary.typeface(ctx, id))) }.getOrDefault(FontFamily.Default)
    }
}

@Composable
internal fun FontTab(selected: String, onPick: (String) -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(Unit) { FontLibrary.init(ctx) }
    var cat by remember { mutableStateOf("All") }
    val all by FontLibrary.all.collectAsState()
    val installed by FontLibrary.installed.collectAsState()
    val downloading by FontLibrary.downloading.collectAsState()
    val status by FontLibrary.status.collectAsState()
    val scope = rememberCoroutineScope()
    val list = remember(cat, all, installed) { FontLibrary.inCategory(cat) }
    val bulk by FontLibrary.bulk.collectAsState()
    val missingAll = remember(all, installed) { all.count { !it.bundled && it.id !in installed } }
    val compact = isCompactWidth()
    Column(Modifier.fillMaxSize()) {
        // phone row 2: सभी, हिंदी, सिंपल … (no "डाउनलोड हुए") + "All" download, all one line
        if (compact) FixedFont {
            Row(Modifier.fillMaxWidth().height(MINI_TOUCH), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(MINI_GAP), verticalAlignment = Alignment.CenterVertically) {
                    FontLibrary.categories.filter { it != "Cinematic" && it != "Downloaded" }.forEach { c -> MiniChip(FontLibrary.categoryHindi[c] ?: c, cat == c) { cat = c } }
                }
                val b = bulk
                Spacer(Modifier.width(MINI_GAP))
                if (b != null) MiniChip("${b.first}/${b.second}", false, icon = androidx.compose.material.icons.Icons.Default.Close) { FontLibrary.cancelDownloadAll() }
                else if (missingAll > 0) MiniChip("All", false, icon = androidx.compose.material.icons.Icons.Filled.Download) { FontLibrary.startDownloadAll() }
            }
        } else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            // "Cinematic" is its own tab above: not a second time as a font filter
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState())) {
                FontLibrary.categories.filter { it != "Cinematic" }.forEach { c -> Chip(FontLibrary.categoryHindi[c] ?: c, cat == c, compact = true) { cat = c } }
            }
            val b = bulk
            if (b != null) {
                Row(
                    Modifier.padding(start = 4.dp, bottom = 4.dp).clip(RoundedCornerShape(14.dp)).background(DkColors.Panel2)
                        .clickable { FontLibrary.cancelDownloadAll() }.padding(horizontal = 8.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(progress = { if (b.second > 0) b.first / b.second.toFloat() else 0f }, modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = DkColors.Yellow, trackColor = DkColors.Panel3)
                    Text(" ${b.first}/${b.second}", color = DkColors.Text, fontSize = 11.sp, maxLines = 1)
                    Icon(androidx.compose.material.icons.Icons.Default.Close, "रोकें", Modifier.padding(start = 3.dp).size(13.dp), tint = DkColors.TextDim)
                }
            } else if (missingAll > 0) {
                Row(
                    Modifier.padding(start = 4.dp, bottom = 4.dp).clip(RoundedCornerShape(14.dp)).background(DkColors.Panel2)
                        .clickable { FontLibrary.startDownloadAll() }.padding(horizontal = 9.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(androidx.compose.material.icons.Icons.Filled.Download, "सब डाउनलोड करें", Modifier.size(14.dp), tint = DkColors.Yellow)
                    Text(" All", color = DkColors.Text, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
            }
        }
        status?.let { Text(it, color = DkColors.Danger, fontSize = 11.sp, maxLines = 1, modifier = Modifier.padding(horizontal = 6.dp)) }
        LazyVerticalGrid(GridCells.Fixed(3), Modifier.fillMaxWidth().weight(1f)) {
            items(list, key = { it.id }) { f ->
                val have = f.id in installed
                val busy = f.id in downloading
                Box(
                    Modifier.padding(4.dp).height(48.dp).clip(RoundedCornerShape(10.dp)).background(DkColors.Panel2)
                        .border(2.dp, if (f.id == selected) DkColors.Yellow else Color.Transparent, RoundedCornerShape(10.dp))
                        .clickable {
                            if (have) onPick(f.id)
                            else scope.launch { if (FontLibrary.download(f.id)) onPick(f.id) }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    if (have) {
                        val fam = rememberDkFontFamily(f.id)
                        Text(f.name, fontFamily = fam, color = DkColors.Text, fontSize = 14.sp, maxLines = 1, modifier = Modifier.padding(horizontal = 4.dp))
                    } else {
                        var bmp by remember(f.id) { mutableStateOf<android.graphics.Bitmap?>(null) }
                        LaunchedEffect(f.id) { bmp = FontLibrary.preview(f.id) }
                        val b = bmp
                        if (b != null) androidx.compose.foundation.Image(
                            b.asImageBitmap(), f.name, Modifier.fillMaxWidth().height(22.dp).padding(horizontal = 6.dp),
                            colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(DkColors.TextDim),
                        ) else Text(f.name, color = DkColors.TextDim, fontSize = 12.sp, maxLines = 1)
                        Box(Modifier.align(Alignment.TopEnd).padding(3.dp)) {
                            if (busy) CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 1.5.dp, color = DkColors.Yellow)
                            else Icon(androidx.compose.material.icons.Icons.Filled.Download, "डाउनलोड", Modifier.size(13.dp), tint = DkColors.Yellow)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun ColorTab(color: Int, onPick: (Int) -> Unit) {
    var hsv by remember(color) { mutableStateOf(FloatArray(3).also { android.graphics.Color.colorToHSV(color, it) }) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        HueSatWheel(hsv[0], hsv[1], Modifier.size(140.dp)) { h, s ->
            val n = floatArrayOf(h, s, if (hsv[2] < 0.1f) 1f else hsv[2]); hsv = n; onPick(android.graphics.Color.HSVToColor(n))
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            DkSlider("Brightness", hsv[2] * 100, 0f..100f, onChange = {
                val n = floatArrayOf(hsv[0], hsv[1], it / 100f); hsv = n; onPick(android.graphics.Color.HSVToColor(n))
            })
            @OptIn(ExperimentalLayoutApi::class)
            FlowRow { PALETTE.forEach { c -> ColorDot(Color(c), c == color, 24) { onPick(c) } } }
        }
    }
}

@Composable
fun HueSatWheel(h: Float, s: Float, modifier: Modifier, onChange: (Float, Float) -> Unit) {
    fun handle(o: Offset, w: Float) {
        val c = w / 2; val dx = o.x - c; val dy = o.y - c
        val sat = (hypot(dx, dy) / c).coerceIn(0f, 1f)
        val hue = ((Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat() + 360f) % 360f)
        onChange(hue, sat)
    }
    Canvas(
        modifier.pointerInput(Unit) { detectTapGestures { handle(it, size.width.toFloat()) } }
            .pointerInput(Unit) { detectDragGestures { ch, _ -> handle(ch.position, size.width.toFloat()) } },
    ) {
        val r = size.width / 2
        drawCircle(Brush.sweepGradient((0..360 step 30).map { Color.hsv(it.toFloat() % 360, 1f, 1f) }, center), r)
        drawCircle(Brush.radialGradient(listOf(Color.White, Color.Transparent), center, r), r)
        val a = Math.toRadians(h.toDouble())
        val p = Offset(center.x + (kotlin.math.cos(a) * s * r).toFloat(), center.y + (kotlin.math.sin(a) * s * r).toFloat())
        drawCircle(Color.Black, 9.dp.toPx(), p, style = Stroke(2.dp.toPx()))
        drawCircle(Color.hsv(h, s, 1f), 7.dp.toPx(), p)
    }
    @Suppress("UNUSED_EXPRESSION") Color.White.toArgb()
}
