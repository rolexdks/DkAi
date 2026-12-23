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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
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

@Composable
fun TextPanel(vm: EditorViewModel, onFinished: () -> Unit) {
    val item = vm.selectedText() ?: run { onFinished(); return }
    var tab by remember { mutableIntStateOf(0) }
    var applyToTrack by remember { mutableStateOf(false) }
    val st = item.style
    fun set(ns: TextStyle) {
        if (applyToTrack) vm.applyTextStyleToAll(ns) else vm.updateText(item.id) { it.copy(style = ns) }
    }
    Column(Modifier.fillMaxWidth().background(DkColors.Panel, RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)).padding(horizontal = 14.dp, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Switch(applyToTrack, { applyToTrack = it; if (it) vm.applyTextStyleToAll(st) },
                colors = SwitchDefaults.colors(checkedTrackColor = DkColors.Yellow, checkedThumbColor = Color.Black))
            Text("  Apply to track", color = DkColors.Text, fontSize = 13.sp, modifier = Modifier.weight(1f))
            Button(onClick = onFinished, colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black), shape = RoundedCornerShape(18.dp)) {
                Text("Finished", fontWeight = FontWeight.SemiBold)
            }
        }
        ChipRow { listOf("Aa Font", "Color", "Style", "Animation", "Alignment").forEachIndexed { i, t -> Chip(t, tab == i) { tab = i } } }
        Box(Modifier.heightIn(max = 230.dp)) {
            when (tab) {
                0 -> FontTab(st.fontId) { set(st.copy(fontId = it)) }
                1 -> ColorTab(st.color) { set(st.copy(color = it)) }
                2 -> Column {
                    Text("Background", color = DkColors.TextDim, fontSize = 12.sp)
                    ChipRow { TextBg.entries.forEach { b -> Chip(b.label, st.bg == b) { set(st.copy(bg = b)) } } }
                    if (st.bg != TextBg.NONE) Row { PALETTE.take(10).forEach { c -> ColorDot(Color(c), st.bgColor == c, 26) { set(st.copy(bgColor = c)) } } }
                    DkSlider("Size", st.sizeSp, 10f..96f, onChange = { vm.updateText(item.id, true) { t -> t.copy(style = t.style.copy(sizeSp = it)) } }, onEnd = { vm.endLive() })
                    ToggleRow("Bold", st.bold) { set(st.copy(bold = it)) }
                    DkSlider("Duration (s)", item.durationMs / 1000f, 0.5f..30f, format = { "%.1f".format(it) },
                        onChange = { vm.updateText(item.id, true) { t -> t.copy(durationMs = (it * 1000).toLong()) } }, onEnd = { vm.endLive() })
                }
                3 -> ChipRow2 { TextAnim.entries.forEach { a -> Chip(a.label, st.anim == a) { set(st.copy(anim = a)) } } }
                4 -> ChipRow { com.dk.videoeditor.model.TextAlign.entries.forEach { a -> Chip(a.label, st.align == a) { set(st.copy(align = a)) } } }
            }
        }
    }
}

@Composable
private fun ChipRow2(content: @Composable () -> Unit) {
    @OptIn(ExperimentalLayoutApi::class)
    FlowRow { content() }
}

@Composable
private fun FontTab(selected: String, onPick: (String) -> Unit) {
    var cat by remember { mutableStateOf("All") }
    Column {
        ChipRow { FontLibrary.categories.forEach { c -> Chip(c, cat == c) { cat = c } } }
        LazyVerticalGrid(GridCells.Fixed(3), Modifier.height(170.dp)) {
            items(FontLibrary.inCategory(cat), key = { it.id }) { f ->
                val fam = remember(f.id) { FontFamily(Font(f.resId)) }
                Box(
                    Modifier.padding(4.dp).height(48.dp).clip(RoundedCornerShape(10.dp)).background(DkColors.Panel2)
                        .border(2.dp, if (f.id == selected) DkColors.Yellow else Color.Transparent, RoundedCornerShape(10.dp))
                        .clickable { onPick(f.id) },
                    contentAlignment = Alignment.Center,
                ) { Text(f.name, fontFamily = fam, color = DkColors.Text, fontSize = 14.sp, maxLines = 1) }
            }
        }
    }
}

@Composable
private fun ColorTab(color: Int, onPick: (Int) -> Unit) {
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
