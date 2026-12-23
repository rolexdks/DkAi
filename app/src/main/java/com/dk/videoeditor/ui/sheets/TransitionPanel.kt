package com.dk.videoeditor.ui.sheets

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import com.dk.videoeditor.editor.EditorViewModel
import com.dk.videoeditor.engine.opengl.FrameParams
import com.dk.videoeditor.model.TransitionType
import com.dk.videoeditor.ui.Chip
import com.dk.videoeditor.ui.ChipRow
import com.dk.videoeditor.ui.DkSlider
import com.dk.videoeditor.ui.ToolPanel
import com.dk.videoeditor.ui.theme.DkColors
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin

/** Fixed animation time for UI screenshot tests (null in the app). */
val LocalTransitionThumbTime = androidx.compose.runtime.staticCompositionLocalOf<Float?> { null }

/** Transition picker for the cut after clip [EditorViewModel.transitionCut]. */
@Composable
fun TransitionPanel(vm: EditorViewModel, onDone: () -> Unit) {
    val p = vm.project
    val i = vm.transitionCut
    val c = p.clips.getOrNull(i)
    if (c == null || i >= p.clips.lastIndex) { LaunchedEffect(Unit) { onDone() }; return }
    // one shared animation clock for all animated tiles
    val anim = rememberInfiniteTransition(label = "tr")
    val animT by anim.animateFloat(
        0f, 1f,
        infiniteRepeatable(keyframes { durationMillis = 1900; 0f at 250 using LinearEasing; 1f at 1550 }, RepeatMode.Restart),
        label = "p",
    )
    val t = LocalTransitionThumbTime.current ?: animT
    val effective = FrameParams.transitionLength(p, i)
    ToolPanel("Transition", onDone) {
        val cuts = p.clips.size - 1
        Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            androidx.compose.material3.IconButton(onClick = { vm.goToCut(i - 1) }, enabled = i > 0) {
                androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Default.ChevronLeft, "Previous cut", tint = if (i > 0) DkColors.Text else DkColors.Panel3)
            }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Cut ${i + 1} of $cuts  (clip ${i + 1} → ${i + 2})", color = DkColors.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    if (c.transition == TransitionType.NONE) "No transition"
                    else "${c.transition.label} · ${String.format("%.1fs", c.transitionMs / 1000f)} · ${c.transitionEasing.label}",
                    color = DkColors.TextDim, fontSize = 11.sp,
                )
            }
            androidx.compose.material3.IconButton(onClick = { vm.goToCut(i + 1) }, enabled = i < cuts - 1) {
                androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Default.ChevronRight, "Next cut", tint = if (i < cuts - 1) DkColors.Text else DkColors.Panel3)
            }
        }
        if (c.transition != TransitionType.NONE) {
            DkSlider(
                "Duration", c.transitionMs / 1000f, 0.2f..2.0f, format = { String.format("%.1fs", it) },
                onChange = { vm.setTransitionMs(i, (it * 1000).toLong(), live = true) },
                onEnd = { vm.endLive(); vm.previewTransition(i) },
            )
            Text("Easing (this cut only)", color = DkColors.Text, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp, bottom = 4.dp))
            Row(Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
                com.dk.videoeditor.model.TransitionEasing.entries.forEach { e ->
                    val sel = c.transitionEasing == e
                    Column(
                        Modifier.weight(1f).padding(horizontal = 3.dp).clip(RoundedCornerShape(8.dp))
                            .background(if (sel) DkColors.Panel3 else DkColors.Panel2)
                            .then(if (sel) Modifier.border(1.5.dp, DkColors.Yellow, RoundedCornerShape(8.dp)) else Modifier)
                            .clickable { vm.setTransitionEasing(i, e) }.padding(vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Canvas(Modifier.size(40.dp, 26.dp)) {
                            val path = Path()
                            for (k in 0..24) {
                                val x = k / 24f
                                val pt = Offset(x * size.width, size.height - e.apply(x) * size.height)
                                if (k == 0) path.moveTo(pt.x, pt.y) else path.lineTo(pt.x, pt.y)
                            }
                            drawPath(path, if (sel) DkColors.Yellow else Color.White, style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
                            // moving dot shows the speed of this curve
                            val x = t
                            drawCircle(if (sel) DkColors.Yellow else Color.White, 3.dp.toPx(), Offset(x * size.width, size.height - e.apply(x) * size.height))
                        }
                        Text(e.label, fontSize = 10.sp, maxLines = 1, color = if (sel) DkColors.Yellow else DkColors.Text, modifier = Modifier.padding(top = 3.dp))
                    }
                }
            }
            if (effective in 1 until c.transitionMs) {
                Text("Clip is short: plays as ${String.format("%.1f", effective / 1000f)}s", color = DkColors.TextDim, fontSize = 11.sp)
            }
            ChipRow {
                Chip("Preview", false) { vm.previewTransition(i) }
                Chip("Apply this to all cuts", false) { vm.applyTransitionToAll(i) }
                Chip("Remove", false) { vm.setTransition(i, TransitionType.NONE, preview = false) }
            }
        } else {
            Text("Pick an animation to play at this cut.", color = DkColors.TextDim, fontSize = 11.sp)
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val cols = (maxWidth / 84.dp).toInt().coerceIn(3, 10)
            Column {
                TransitionType.entries.chunked(cols).forEach { row ->
                    Row(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                        row.forEach { type ->
                            val sel = c.transition == type
                            Column(
                                Modifier.weight(1f).clip(RoundedCornerShape(8.dp)).clickable { vm.setTransition(i, type) }.padding(3.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Box(
                                    Modifier.fillMaxWidth().aspectRatio(16f / 10f).clip(RoundedCornerShape(8.dp)).background(Color.Black)
                                        .border(if (sel) 2.dp else 1.dp, if (sel) DkColors.Yellow else DkColors.Panel3, RoundedCornerShape(8.dp)),
                                ) {
                                    Canvas(Modifier.fillMaxSize().clip(RoundedCornerShape(8.dp))) { drawTransitionThumb(type, c.transitionEasing.apply(t)) }
                                }
                                Text(
                                    type.label, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                                    color = if (sel) DkColors.Yellow else DkColors.Text, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                                    modifier = Modifier.padding(top = 4.dp),
                                )
                            }
                        }
                        repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}

private val brushA = listOf(Color(0xFFFF8A3D), Color(0xFFB03A7A))
private val brushB = listOf(Color(0xFF2E7DFF), Color(0xFF27C3A8))

private fun ease(x: Float): Float { val v = x.coerceIn(0f, 1f); return v * v * (3 - 2 * v) }
private fun smooth(a: Float, b: Float, x: Float) = ease((x - a) / (b - a))

/** Draws clip A (warm) or clip B (cool) as a tiny frame. */
private fun DrawScope.frame(b: Boolean, alpha: Float = 1f) {
    if (alpha <= 0f) return
    drawRect(Brush.linearGradient(if (b) brushB else brushA, Offset.Zero, Offset(size.width, size.height)), alpha = alpha)
    val sun = if (b) Offset(size.width * 0.3f, size.height * 0.55f) else Offset(size.width * 0.68f, size.height * 0.4f)
    drawCircle(Color.White.copy(alpha = 0.85f), size.minDimension * 0.16f, sun, alpha = alpha)
    drawRect(Color.Black.copy(alpha = 0.25f), Offset(0f, size.height * 0.75f), Size(size.width, size.height * 0.25f), alpha = alpha)
}

/** Lightweight CPU approximation of each GLSL transition, used for the animated picker tiles. */
internal fun DrawScope.drawTransitionThumb(type: TransitionType, p: Float) {
    val q = p   // p is already eased by the cut's easing curve
    val r = 1f - abs(p * 2f - 1f)
    val w = size.width
    val h = size.height
    when (type) {
        TransitionType.NONE -> frame(p >= 0.5f)
        TransitionType.DISSOLVE -> { frame(false); frame(true, q) }
        TransitionType.FADE_BLACK -> if (p < 0.5f) { frame(false); drawRect(Color.Black, alpha = ease(p * 2)) }
            else { drawRect(Color.Black); frame(true, ease(p * 2 - 1)) }
        TransitionType.FLASH -> { frame(p >= 0.5f); drawRect(Color.White, alpha = r.pow(1.6f)) }
        TransitionType.SLIDE_LEFT -> { translate(-q * w) { frame(false) }; translate((1 - q) * w) { frame(true) } }
        TransitionType.SLIDE_RIGHT -> { translate(q * w) { frame(false) }; translate(-(1 - q) * w) { frame(true) } }
        TransitionType.SLIDE_UP -> { translate(top = -q * h) { frame(false) }; translate(top = (1 - q) * h) { frame(true) } }
        TransitionType.SLIDE_DOWN -> { translate(top = q * h) { frame(false) }; translate(top = -(1 - q) * h) { frame(true) } }
        TransitionType.WIPE -> { frame(false); clipRect(right = q * w) { frame(true) } }
        TransitionType.CIRCLE -> {
            frame(false)
            val rad = q * hypot(w, h) / 2f
            val path = Path().apply { addOval(androidx.compose.ui.geometry.Rect(Offset(w / 2, h / 2), rad)) }
            clipPath(path) { frame(true) }
        }
        TransitionType.ZOOM_IN -> {
            val k = smooth(0.35f, 0.65f, p)
            scale(1f + 2f * q) { frame(false, 1f) }
            scale(1f + (1f - q) * 0.6f) { frame(true, k) }
        }
        TransitionType.ZOOM_OUT -> {
            val k = smooth(0.35f, 0.65f, p)
            drawRect(Color.Black)
            scale(1f / (1f + 1.5f * q)) { frame(false, 1f - k) }
            scale(1f / (0.45f + 0.55f * q)) { frame(true, k) }
        }
        TransitionType.SPIN -> {
            val k = if (p < 0.5f) ease(p * 2) else ease(2 - p * 2)
            drawRect(Color.Black)
            rotate((if (p < 0.5f) 1f else -1f) * k * 180f) { scale(1f / (1f + 1.5f * k)) { frame(p >= 0.5f) } }
        }
        TransitionType.BLUR -> {
            val k = smooth(0.3f, 0.7f, p)
            val o = r * w * 0.04f
            for (dx in listOf(-o, 0f, o)) translate(dx) { frame(false, (1f - k) * if (dx == 0f) 1f else 0.45f); frame(true, k * if (dx == 0f) 1f else 0.45f) }
        }
        TransitionType.GLITCH -> {
            val b = p >= 0.5f
            frame(b)
            val seed = (p * 24).toInt()
            val bands = 7
            for (k in 0 until bands) {
                val n = sin((k * 12.9898f + seed * 78.233f)) * 43758.547f
                val f = n - kotlin.math.floor(n)
                if (f < 0.45f) continue
                clipRect(top = h * k / bands, bottom = h * (k + 1) / bands) { translate((f - 0.7f) * w * 0.5f * r) { frame(b) } }
            }
            drawRect(Color(0xFFFF0055), alpha = 0.18f * r)
        }
        TransitionType.PIXELATE -> {
            val b = p >= 0.5f
            frame(b)
            val cell = (r * w / 5f).coerceAtLeast(1f)
            if (r > 0.08f) {
                var y = 0f; var row = 0
                while (y < h) {
                    var x = 0f; var col = 0
                    while (x < w) {
                        if ((row + col) % 2 == 0) drawRect(Color.Black, Offset(x, y), Size(cell, cell), alpha = 0.22f)
                        x += cell; col++
                    }
                    y += cell; row++
                }
            }
        }
        TransitionType.DOORWAY -> {
            drawRect(Color.Black)
            scale(0.75f + 0.25f * q) { frame(true) }
            clipRect(right = w / 2 - q * w / 2) { translate(-q * w / 2) { frame(false) } }
            clipRect(left = w / 2 + q * w / 2) { translate(q * w / 2) { frame(false) } }
        }
        TransitionType.SWIRL -> {
            val k = smooth(0.4f, 0.6f, p)
            drawRect(Color.Black)
            rotate(r * 160f) { scale(1f + r * 0.5f) { frame(false, 1f - k); frame(true, k) } }
        }
    }
}
