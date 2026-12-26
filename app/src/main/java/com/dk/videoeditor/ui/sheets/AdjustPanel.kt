package com.dk.videoeditor.ui.sheets

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dk.videoeditor.editor.EditorViewModel
import com.dk.videoeditor.engine.opengl.CurveLut
import com.dk.videoeditor.model.*
import com.dk.videoeditor.ui.*
import com.dk.videoeditor.ui.theme.DkColors
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.math.*

/** Grade target: the selected clip, adjustment layer, or (fallback) the clip under the playhead. */
class GradeTarget(private val vm: EditorViewModel) {
    val grade: ColorGrade?
        get() = vm.selectedAdjustment()?.grade ?: vm.selectedClip()?.grade

    fun set(g: ColorGrade, live: Boolean) {
        vm.selectedAdjustment()?.let { a -> vm.updateAdjustment(a.id, live) { it.copy(grade = g) }; return }
        vm.selectedClip()?.let { c -> vm.updateClip(c.id, live) { it.copy(grade = g) } }
    }
}

@Serializable
data class SavedGrade(val name: String, val grade: ColorGrade)

object GradePresets {
    private val json = Json { ignoreUnknownKeys = true }
    fun load(ctx: Context): List<SavedGrade> = runCatching {
        json.decodeFromString<List<SavedGrade>>(ctx.getSharedPreferences("dk", 0).getString("grades", "[]")!!)
    }.getOrDefault(emptyList())
    fun save(ctx: Context, list: List<SavedGrade>) = ctx.getSharedPreferences("dk", 0).edit().putString("grades", json.encodeToString(list)).apply()
}

@Composable
fun AdjustPanel(vm: EditorViewModel, onDone: () -> Unit) {
    val ctx = LocalContext.current
    val target = remember(vm) { GradeTarget(vm) }
    val g = target.grade
    if (g == null) {
        ToolPanel("Adjust", onDone) { Text("Select a clip or an adjustment layer", color = DkColors.TextDim) }
        return
    }
    var tab by remember { mutableIntStateOf(vm.adjustTab) }
    LaunchedEffect(tab) { vm.adjustTab = tab }
    var saved by remember { mutableStateOf(GradePresets.load(ctx)) }
    val tabs = GRADE_TABS
    fun set(ng: ColorGrade) = target.set(ng, live = true)
    val end = { vm.endLive() }

    ToolPanel(
        "", onDone, scroll = false,
        leading = {
            Row(Modifier.clip(RoundedCornerShape(8.dp)).clickable {
                val n = SavedGrade("Preset ${saved.size + 1}", g)
                saved = saved + n; GradePresets.save(ctx, saved); vm.toast("Adjustment saved")
            }.padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.BookmarkBorder, null, tint = DkColors.Text, modifier = Modifier.size(18.dp))
                Text(" Save adjustment", color = DkColors.Text, fontSize = 13.sp)
            }
        },
    ) {
        if (saved.isNotEmpty()) ChipRow {
            saved.forEach { s -> Chip(s.name, false) { target.set(s.grade, false) } }
            Chip("Clear saved", false) { saved = emptyList(); GradePresets.save(ctx, saved) }
        }
        val clip = if (vm.selectedAdjustment() == null) vm.selectedClip() else null
        if (clip != null) AutoGradeBox(
            on = clip.autoGrade != null, k = clip.autoK, busy = vm.autoGrading,
            summary = clip.autoGrade?.let { com.dk.videoeditor.engine.opengl.AutoGrade.describe(it) },
            onAuto = { vm.autoGradeClip(clip.id) },
            onK = { k -> vm.updateClip(clip.id, liveOnly = true) { it.copy(autoK = k) } },
            onEnd = end,
            onOff = { vm.updateClip(clip.id) { it.copy(autoGrade = null) } },
            onAll = if (vm.project.clips.size > 1) ({ vm.autoGradeAll() }) else null,
        )
        ChipRow { tabs.forEachIndexed { i, t -> Chip(t, tab == i) { tab = i } } }
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
            GradeTabContent(tab, g, ::set, end)
        }
        TextButton(onClick = { target.set(ColorGrade(), false) }, modifier = Modifier.align(Alignment.CenterHorizontally)) { Text("Reset", color = DkColors.Text) }
    }
}

/**
 * "ऑटो" colour grading button + strength slider. Shared by the video editor and the Thumbnail Designer.
 * The auto grade is kept apart from the manual sliders, so the strength slider only scales the auto part.
 */
@Composable
fun AutoGradeBox(
    on: Boolean, k: Float, busy: Boolean, summary: String?,
    onAuto: () -> Unit, onK: (Float) -> Unit, onEnd: () -> Unit, onOff: () -> Unit,
    onAll: (() -> Unit)? = null,
) {
    Column(
        Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(12.dp)).background(DkColors.Panel2).padding(10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.clip(RoundedCornerShape(10.dp)).background(if (on) DkColors.Yellow else DkColors.Panel3)
                    .clickable(enabled = !busy) { onAuto() }.padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                Text(if (busy) "देख रहा है…" else if (on) "ऑटो ✓" else "ऑटो", color = if (on) Color.Black else DkColors.Text, fontSize = 14.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
            }
            Text(
                if (on) (summary ?: "ऑटो कलर ग्रेडिंग लगी है") else "पूरा वीडियो देखकर अपने-आप कलर ग्रेडिंग",
                color = DkColors.TextDim, fontSize = 12.sp, modifier = Modifier.weight(1f).padding(start = 10.dp),
            )
            if (busy) CircularProgressIndicator(Modifier.size(18.dp), color = DkColors.Yellow, strokeWidth = 2.dp)
        }
        if (on) {
            DkSlider("ऑटो की ताकत", k * 100f, 0f..100f, format = { "${it.toInt()}%" }, onChange = { onK(it / 100f) }, onEnd = onEnd)
            ChipRow {
                Chip("फिर से ऑटो", false) { onAuto() }
                if (onAll != null) Chip("सभी क्लिप पर ऑटो", false) { onAll() }
                Chip("ऑटो हटाएँ", false) { onOff() }
            }
        } else if (onAll != null) ChipRow { Chip("सभी क्लिप पर ऑटो", false) { onAll() } }
    }
}

val GRADE_TABS = listOf("Adjust", "WB", "HSL", "Style", "Wheels", "Curves")

/** The grading controls of one tab; shared by the video editor and the Thumbnail Designer. */
@Composable
fun GradeTabContent(tab: Int, g: ColorGrade, set: (ColorGrade) -> Unit, end: () -> Unit) {
    when (tab) {
        0 -> {
            DkSlider("Brightness", g.brightness, onChange = { set(g.copy(brightness = it)) }, onEnd = end)
            DkSlider("Contrast", g.contrast, onChange = { set(g.copy(contrast = it)) }, onEnd = end)
            DkSlider("Blacks", g.blacks, onChange = { set(g.copy(blacks = it)) }, onEnd = end)
            DkSlider("Clarity", g.clarity, onChange = { set(g.copy(clarity = it)) }, onEnd = end)
            DkSlider("Exposure", g.exposure, onChange = { set(g.copy(exposure = it)) }, onEnd = end)
            DkSlider("Highlights", g.highlights, onChange = { set(g.copy(highlights = it)) }, onEnd = end)
            DkSlider("Shadows", g.shadows, onChange = { set(g.copy(shadows = it)) }, onEnd = end)
            DkSlider("Whites", g.whites, onChange = { set(g.copy(whites = it)) }, onEnd = end)
            DkSlider("Saturation", g.saturation, onChange = { set(g.copy(saturation = it)) }, onEnd = end)
        }
        1 -> {
            DkSlider("Temperature", g.temperature, track = Brush.horizontalGradient(listOf(Color(0xFF2E7BFF), Color(0xFFDDDDDD), Color(0xFFFFC107))), onChange = { set(g.copy(temperature = it)) }, onEnd = end)
            DkSlider("Tint", g.tint, track = Brush.horizontalGradient(listOf(Color(0xFF2ECC40), Color(0xFFDDDDDD), Color(0xFFE91E63))), onChange = { set(g.copy(tint = it)) }, onEnd = end)
        }
        2 -> HslTab(g, set, end)
        3 -> {
            DkSlider("Sharpen", g.sharpen, 0f..100f, onChange = { set(g.copy(sharpen = it)) }, onEnd = end)
            DkSlider("Vignette", g.vignette, 0f..100f, onChange = { set(g.copy(vignette = it)) }, onEnd = end)
            DkSlider("Fade", g.fade, 0f..100f, onChange = { set(g.copy(fade = it)) }, onEnd = end)
            DkSlider("Noise reduction", g.noiseReduction, 0f..100f, onChange = { set(g.copy(noiseReduction = it)) }, onEnd = end)
        }
        4 -> WheelsTab(g, set, end)
        5 -> CurvesTab(g, set, end)
    }
}

@Composable
private fun HslTab(g: ColorGrade, set: (ColorGrade) -> Unit, end: () -> Unit) {
    var band by remember { mutableIntStateOf(0) }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        HslColor.entries.forEachIndexed { i, c -> ColorDot(Color(c.argb), band == i, 28) { band = i } }
    }
    Text(HslColor.entries[band].label, color = DkColors.TextDim, fontSize = 12.sp)
    val b = g.hsl[band]
    fun upd(nb: HslBand) = set(g.copy(hsl = g.hsl.mapIndexed { i, x -> if (i == band) nb else x }))
    DkSlider("Hue", b.hue, onChange = { upd(b.copy(hue = it)) }, onEnd = end)
    DkSlider("Saturation", b.saturation, onChange = { upd(b.copy(saturation = it)) }, onEnd = end)
    DkSlider("Luminance", b.luminance, onChange = { upd(b.copy(luminance = it)) }, onEnd = end)
}

@Composable
private fun WheelsTab(g: ColorGrade, set: (ColorGrade) -> Unit, end: () -> Unit) {
    var which by remember { mutableIntStateOf(0) }
    val names = listOf("Global", "Midtones", "Shadows", "Highlights")
    ChipRow { names.forEachIndexed { i, n -> Chip(n, which == i) { which = i } } }
    val w = when (which) { 0 -> g.wheelGlobal; 1 -> g.wheelMidtones; 2 -> g.wheelShadows; else -> g.wheelHighlights }
    fun upd(nw: Wheel) = set(when (which) { 0 -> g.copy(wheelGlobal = nw); 1 -> g.copy(wheelMidtones = nw); 2 -> g.copy(wheelShadows = nw); else -> g.copy(wheelHighlights = nw) })
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        ColorWheel(w, onChange = { a, amt -> upd(w.copy(angle = a, amount = amt)) }, onEnd = end, modifier = Modifier.size(150.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            DkSlider("Luminance", w.luma * 100f, onChange = { upd(w.copy(luma = it / 100f)) }, onEnd = end)
            DkSlider("Amount", w.amount * 100f, 0f..100f, onChange = { upd(w.copy(amount = it / 100f)) }, onEnd = end)
            TextButton(onClick = { upd(Wheel()); end() }) { Text("Reset wheel", color = DkColors.TextDim) }
        }
    }
}

@Composable
fun ColorWheel(w: Wheel, onChange: (Float, Float) -> Unit, onEnd: () -> Unit, modifier: Modifier) {
    fun handle(pos: Offset, sizePx: Float) {
        val c = sizePx / 2
        val dx = pos.x - c; val dy = pos.y - c
        val amt = (hypot(dx, dy) / c).coerceIn(0f, 1f)
        // screen angle (0 = right, counter-clockwise positive) maps to the wheel hue angle
        val ang = Math.toDegrees(atan2(-dy.toDouble(), dx.toDouble())).toFloat()
        onChange(ang, amt)
    }
    var sz by remember { mutableFloatStateOf(1f) }
    Canvas(
        modifier
            .pointerInput(Unit) { detectTapGestures { handle(it, size.width.toFloat()); onEnd() } }
            .pointerInput(Unit) { detectDragGestures(onDragEnd = onEnd) { ch, _ -> handle(ch.position, size.width.toFloat()) } },
    ) {
        sz = size.width
        val r = size.width / 2
        val hues = (0..360 step 30).map { h -> Color.hsv(((360 - h) % 360).toFloat(), 1f, 1f) }
        drawCircle(Brush.sweepGradient(hues, center), r)
        drawCircle(Brush.radialGradient(listOf(Color(0xFF808080), Color.Transparent), center, r), r)
        drawCircle(Color.White, r, style = Stroke(1.dp.toPx()))
        // colour of the wheel at angle a must match Wheel.toRgb: red at 0°, green at 120°, blue at 240°
        val a = Math.toRadians(w.angle.toDouble())
        val p = Offset(center.x + (cos(a) * w.amount * r).toFloat(), center.y - (sin(a) * w.amount * r).toFloat())
        drawCircle(Color.Black, 9.dp.toPx(), p)
        drawCircle(Color.White, 7.dp.toPx(), p)
    }
}

@Composable
private fun CurvesTab(g: ColorGrade, set: (ColorGrade) -> Unit, end: () -> Unit) {
    var ch by remember { mutableIntStateOf(0) }
    val names = listOf("Master", "Red", "Green", "Blue")
    val colors = listOf(Color.White, Color(0xFFFF453A), Color(0xFF30D158), Color(0xFF0A84FF))
    ChipRow { names.forEachIndexed { i, n -> Chip(n, ch == i) { ch = i } } }
    val pts = when (ch) { 0 -> g.curves.master; 1 -> g.curves.red; 2 -> g.curves.green; else -> g.curves.blue }
    fun upd(np: List<CurvePoint>) = set(g.copy(curves = when (ch) {
        0 -> g.curves.copy(master = np); 1 -> g.curves.copy(red = np); 2 -> g.curves.copy(green = np); else -> g.curves.copy(blue = np)
    }))
    var dragIdx by remember { mutableIntStateOf(-1) }
    val ptsState = rememberUpdatedState(pts)
    val confTop = androidx.compose.ui.platform.LocalConfiguration.current
    if (confTop.screenWidthDp <= confTop.screenHeightDp) Text("Drag points. Tap to add a point, double-tap a point to remove it.", color = DkColors.TextDim, fontSize = 11.sp)
    BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical = 6.dp), contentAlignment = Alignment.Center) {
        // big graph: full panel width, near-square (capped so it never pushes the panel too tall)
        val conf = androidx.compose.ui.platform.LocalConfiguration.current
        val land = conf.screenWidthDp > conf.screenHeightDp
        val side = minOf(maxWidth, 420.dp)
        val gh = minOf(side * 0.85f, (conf.screenHeightDp * (if (land) 0.22f else 0.25f)).dp)
        Canvas(
            Modifier.width(if (land) minOf(side, gh * 1.4f) else side).height(gh).clip(RoundedCornerShape(10.dp)).background(DkColors.Panel2)
                .pointerInput(ch) {
                    detectTapGestures(
                        onTap = { o ->
                            val p = ptsState.value
                            val x = (o.x / size.width).coerceIn(0.02f, 0.98f)
                            val y = (1 - o.y / size.height).coerceIn(0f, 1f)
                            if (p.none { kotlin.math.abs(it.x - x) < 0.04f } && p.size < 12) { upd((p + CurvePoint(x, y)).sortedBy { it.x }); end() }
                        },
                        onDoubleTap = { o ->
                            val p = ptsState.value
                            val i = p.indices.minByOrNull { i -> hypot(p[i].x * size.width - o.x, (1 - p[i].y) * size.height - o.y) } ?: return@detectTapGestures
                            if (i != 0 && i != p.lastIndex && hypot(p[i].x * size.width - o.x, (1 - p[i].y) * size.height - o.y) < 40.dp.toPx()) { upd(p.filterIndexed { k, _ -> k != i }); end() }
                        },
                    )
                }
                .pointerInput(ch) {
                    detectDragGestures(
                        onDragStart = { o ->
                            val p = ptsState.value
                            dragIdx = p.indices.minByOrNull { i -> hypot(p[i].x * size.width - o.x, (1 - p[i].y) * size.height - o.y) } ?: -1
                        },
                        onDragEnd = { dragIdx = -1; end() },
                    ) { change, _ ->
                        val p = ptsState.value
                        if (dragIdx < 0) return@detectDragGestures
                        val x = (change.position.x / size.width).coerceIn(0f, 1f)
                        val y = (1 - change.position.y / size.height).coerceIn(0f, 1f)
                        val lo = if (dragIdx == 0) 0f else p[dragIdx - 1].x + 0.02f
                        val hi = if (dragIdx == p.lastIndex) 1f else p[dragIdx + 1].x - 0.02f
                        val nx = if (dragIdx == 0) 0f else if (dragIdx == p.lastIndex) 1f else x.coerceIn(lo, hi)
                        upd(p.mapIndexed { i, cp -> if (i == dragIdx) CurvePoint(nx, y) else cp })
                    }
                },
        ) {
            val grid = Color(0x33FFFFFF)
            for (i in 1..3) {
                drawLine(grid, Offset(size.width * i / 4, 0f), Offset(size.width * i / 4, size.height))
                drawLine(grid, Offset(0f, size.height * i / 4), Offset(size.width, size.height * i / 4))
            }
            drawLine(Color(0x22FFFFFF), Offset(0f, size.height), Offset(size.width, 0f))
            val lut = FloatArray(64) { CurveLut.eval(pts, it / 63f).coerceIn(0f, 1f) }
            val path = Path()
            lut.forEachIndexed { i, v ->
                val x = i / 63f * size.width; val y = (1 - v) * size.height
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            drawPath(path, colors[ch], style = Stroke(2.dp.toPx()))
            pts.forEach {
                drawCircle(Color.Black, 9.dp.toPx(), Offset(it.x * size.width, (1 - it.y) * size.height))
                drawCircle(colors[ch], 7.dp.toPx(), Offset(it.x * size.width, (1 - it.y) * size.height))
            }
        }
    }
    TextButton(onClick = { upd(DEFAULT_CURVE); end() }) { Text("Reset curve", color = DkColors.TextDim) }
}
