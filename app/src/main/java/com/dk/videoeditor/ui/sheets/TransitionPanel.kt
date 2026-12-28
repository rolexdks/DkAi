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
import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt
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
            TransitionSoundSuggest(vm, i, c.transition)
        } else {
            Text("Pick an animation to play at this cut.", color = DkColors.TextDim, fontSize = 11.sp)
        }
        var group by remember { mutableStateOf("सभी") }
        HindiInfo("दो क्लिप के बीच का एनिमेशन चुनें। 'ट्रेंडिंग' में Reels/Shorts वाले (व्हिप, फ्लैश ज़ूम, वेलोसिटी, शेक ज़ूम, ग्लिच ज़ूम, एनीमे स्पीड लाइन्स); 'बेसिक' (डिसॉल्व / डिप), 'कैमरा' (क्रैश ज़ूम, पुल, स्पिन, पुश, इम्पैक्ट), 'ब्लर', 'ग्लिच', 'लाइट' (फ़ायर/पेपर बर्न, स्मोक), 'कार्टून', '2D' (वाइप, बार्न डोर, ब्रश, फटा कागज़, पर्दा), '3D' (ओरिगामी, शीशा टूटना), 'सोशल' (स्प्लिट स्क्रीन, स्लाइस, स्पीड रैम्प) अलग-अलग सेक्शन में हैं। ऊपर ↕ बटन से पूरी स्क्रीन पर खोलें। ट्रांज़िशन लगाने के बाद नीचे 'साउंड सुझाव' से मैचिंग साउंड / म्यूज़िक सुनें और + से जोड़ें।")
        val ctx = androidx.compose.ui.platform.LocalContext.current
        LaunchedEffect(Unit) { if (thumbAtlas == null) thumbAtlas = loadThumbAtlas(ctx) }
        ChipRow {
            TransitionType.GROUPS.forEach { g ->
                val n = TransitionType.entries.count { it != TransitionType.NONE && it.inGroup(g) }
                Chip("$g ($n)", group == g) { group = g }
            }
        }
        val shown = TransitionType.entries.filter { it == TransitionType.NONE || it.inGroup(group) }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val cols = (maxWidth / 84.dp).toInt().coerceIn(3, 10)
            Column {
                shown.chunked(cols).forEach { row ->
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
    if (size.width < 2f || size.height < 2f) return
    try { drawTransitionThumbImpl(type, p) } catch (t: Throwable) { android.util.Log.w("DkTransition", "thumb $type", t) }
}

private fun DrawScope.drawTransitionThumbImpl(type: TransitionType, p: Float) {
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
        TransitionType.HEART -> { frame(false); clipPath(heartPath(Offset(w / 2, h / 2), q * w * 1.3f)) { frame(true) } }
        TransitionType.STAR -> { frame(false); clipPath(starPath(Offset(w / 2, h / 2), q * w * 1.5f)) { frame(true) } }
        TransitionType.DIAMOND -> {
            frame(false)
            val d = q * (w + h) * 0.55f
            clipPath(Path().apply { moveTo(w / 2, h / 2 - d); lineTo(w / 2 + d, h / 2); lineTo(w / 2, h / 2 + d); lineTo(w / 2 - d, h / 2); close() }) { frame(true) }
        }
        TransitionType.CLOCK -> {
            frame(false)
            val rr = hypot(w, h)
            clipPath(Path().apply {
                moveTo(w / 2, h / 2)
                arcTo(androidx.compose.ui.geometry.Rect(Offset(w / 2, h / 2), rr), -90f, 360f * q, false); close()
            }) { frame(true) }
        }
        TransitionType.BLINDS -> { frame(false); for (k in 0 until 6) clipRect(top = h * k / 6, bottom = h * k / 6 + h / 6 * q) { frame(true) } }
        TransitionType.CHECKER -> {
            frame(false)
            val cw = w / 6; val chh = h / 4
            for (y in 0 until 4) for (x in 0 until 6) {
                val tc = ((x + y) % 2) * 0.45f + hash01(x, y) * 0.3f
                val k = smooth(tc, tc + 0.25f, q)
                if (k > 0f) clipRect(x * cw, y * chh, (x + 1) * cw, (y + 1) * chh) { frame(true, k) }
            }
        }
        TransitionType.DIAGONAL -> {
            frame(false)
            val d = q * (w + h) * 1.05f
            clipPath(Path().apply { moveTo(0f, 0f); lineTo(d, 0f); lineTo(0f, d); close() }) { frame(true) }
        }
        TransitionType.BARS -> {
            frame(false)
            for (k in 0 until 8) {
                val td = hash01(k, 3) * 0.5f
                val l = bounceOut(((q - td) / 0.5f).coerceIn(0f, 1f))
                clipRect(w * k / 8, 0f, w * (k + 1) / 8, h * l) { frame(true) }
            }
        }
        TransitionType.FLIP -> {
            drawRect(Color.Black)
            val sx = abs(kotlin.math.cos(q * Math.PI.toFloat())).coerceAtLeast(0.01f)
            scale(sx, 1f) { frame(q >= 0.5f, 0.6f + 0.4f * sx) }
        }
        TransitionType.BOUNCE -> { frame(false); translate(top = -(1f - bounceOut(q)) * h) { frame(true) } }
        TransitionType.RIPPLE -> {
            val k = smooth(0.35f, 0.65f, p)
            scale(1f + sin(p * 30f) * 0.03f * r) { frame(false, 1f); frame(true, k) }
        }
        TransitionType.CARTOON_IRIS -> {
            drawRect(Color.Black)
            val rad = abs(p * 2f - 1f) * hypot(w, h) / 2f * 1.03f
            clipPath(Path().apply { addOval(androidx.compose.ui.geometry.Rect(Offset(w / 2, h / 2), rad)) }) { frame(p >= 0.5f) }
        }
        TransitionType.INK -> {
            frame(false)
            val blobs = listOf(0.2f to 0.3f, 0.7f to 0.25f, 0.5f to 0.65f, 0.15f to 0.8f, 0.85f to 0.75f)
            val path = Path()
            blobs.forEachIndexed { k, (bx, by) ->
                val rad = ((q * 1.4f - k * 0.06f).coerceAtLeast(0f)) * w * 0.5f
                if (rad > 0f) path.addOval(androidx.compose.ui.geometry.Rect(Offset(bx * w, by * h), rad))
            }
            clipPath(path) { frame(true) }
        }
        TransitionType.SHUTTER -> {
            frame(p >= 0.5f)
            val hh = r * h / 2
            drawRect(Color(0xFF1A1A1F), Offset.Zero, Size(w, hh)); drawRect(Color(0xFF1A1A1F), Offset(0f, h - hh), Size(w, hh))
            if (r > 0.02f) { drawRect(DkColors.Yellow, Offset(0f, hh - 1.5f), Size(w, 3f)); drawRect(DkColors.Yellow, Offset(0f, h - hh - 1.5f), Size(w, 3f)) }
        }
        TransitionType.SPLIT -> {
            frame(true)
            clipRect(bottom = h / 2) { translate(top = -q * h / 2) { frame(false) } }
            clipRect(top = h / 2) { translate(top = q * h / 2) { frame(false) } }
        }
        TransitionType.COLOR_SWIPE -> {
            val x0 = (q * 1.7f - 0.4f) * w
            frame(false)
            clipRect(right = x0.coerceAtLeast(0f)) { frame(true) }
            drawRect(Brush.horizontalGradient(listOf(DkColors.Yellow, Color(0xFFFF5A33)), x0, x0 + 0.3f * w), Offset(x0, 0f), Size(0.3f * w, h))
        }
        TransitionType.DREAM -> {
            val k = smooth(0.3f, 0.7f, p)
            translate(sin(p * 12f) * r * w * 0.03f) { frame(false); frame(true, k) }
            drawRect(Color.White, alpha = r * 0.3f)
        }
        TransitionType.COMIC_BURST -> {
            frame(p >= 0.5f)
            if (r > 0.02f) {
                val rad = r * hypot(w, h) * 0.65f
                for (k in 0 until 18) {
                    val a0 = (k / 18f + p * 2f / 18f) * 2f * Math.PI.toFloat()
                    val a1 = a0 + Math.PI.toFloat() / 18f
                    val path = Path().apply {
                        moveTo(w / 2, h / 2)
                        lineTo(w / 2 + kotlin.math.cos(a0) * rad, h / 2 + sin(a0) * rad)
                        lineTo(w / 2 + kotlin.math.cos(a1) * rad, h / 2 + sin(a1) * rad); close()
                    }
                    drawPath(path, if (k % 2 == 0) DkColors.Yellow else Color(0xFFFF7A1A), alpha = smooth(0f, 0.25f, r))
                }
            }
        }
        TransitionType.SQUEEZE -> {
            val k = (1f - q) * w
            clipRect(right = k) { scale(1f - q, 1f, pivot = Offset.Zero) { frame(false) } }
            clipRect(left = k) { translate(k) { scale(q.coerceAtLeast(0.001f), 1f, pivot = Offset.Zero) { frame(true) } } }
        }
        TransitionType.WIND -> {
            frame(false)
            val rows = 14
            for (k in 0 until rows) {
                val x = (q * 1.6f - hash01(k, 1) * 0.4f) * w
                if (x > 0f) clipRect(0f, h * k / rows, x, h * (k + 1) / rows) { frame(true) }
            }
        }
        TransitionType.LIGHT_LEAK -> {
            mixFrames(smooth(0.35f, 0.65f, p))
            drawRect(Brush.radialGradient(listOf(Color(0xFFFF8A1E).copy(alpha = 0.9f * r), Color(0xFFFF2D78).copy(alpha = 0.4f * r), Color.Transparent),
                Offset((-0.2f + 1.4f * p) * w, h * 0.4f), w * 0.8f))
        }
        TransitionType.FILM_BURN -> {
            mixFrames(smooth(0.45f, 0.55f, p))
            val rad = (r * 1.2f).coerceAtLeast(0.001f) * w * 0.7f
            drawCircle(Brush.radialGradient(listOf(Color(0xFFFFF3D0), Color(0xFFFF8A1E), Color(0xFFB83A05).copy(alpha = 0.6f), Color.Transparent), Offset(w * 0.55f, h * 0.5f), rad), rad, Offset(w * 0.55f, h * 0.5f))
        }
        TransitionType.LENS_FLARE -> {
            mixFrames(smooth(0.4f, 0.6f, p))
            val fx = (-0.3f + 1.6f * p) * w; val fy = h * 0.45f
            val a = 0.4f + 0.6f * r
            drawRect(Brush.horizontalGradient(listOf(Color.Transparent, Color(0xFFCFE8FF).copy(alpha = a), Color.Transparent), fx - w, fx + w), Offset(0f, fy - 1.5f), Size(w, 3f))
            drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = a), Color(0xFFBFE6FF).copy(alpha = a * 0.4f), Color.Transparent), Offset(fx, fy), h * 0.3f), h * 0.3f, Offset(fx, fy))
            drawCircle(Color(0xFF8AB8FF).copy(alpha = 0.35f * a), h * 0.08f, Offset(w - fx, h - fy))
            drawCircle(Color(0xFFFFC46B).copy(alpha = 0.3f * a), h * 0.05f, Offset(w * 0.5f + (w * 0.5f - fx) * 1.3f, h * 0.5f))
        }
        TransitionType.GOD_RAYS -> {
            mixFrames(smooth(0.4f, 0.6f, p))
            val c = Offset(w * 0.5f, h * 0.4f)
            for (k in 0 until 14) {
                val an = k / 14f * 6.283f + p * 0.6f
                drawLine(Color(0xFFFFEFC4).copy(alpha = 0.55f * r), c, Offset(c.x + kotlin.math.cos(an) * w, c.y + kotlin.math.sin(an) * w), strokeWidth = w * 0.03f)
            }
            drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = r), Color.Transparent), c, h * 0.5f), h * 0.5f, c)
        }
        TransitionType.CROSS_ZOOM, TransitionType.SPIN_BLUR -> {
            val k = smooth(0.38f, 0.62f, p)
            for (g in 0 until 4) {
                val f = g / 3f
                val sc = 1f + r * 0.5f * f
                val rt = if (type == TransitionType.SPIN_BLUR) (f - 0.5f) * r * 50f else 0f
                rotate(rt) { scale(sc) { frame(false, (1f - k) * (if (g == 0) 1f else 0.3f)); frame(true, k * (if (g == 0) 1f else 0.3f)) } }
            }
            drawRect(Color.White.copy(alpha = r * r * 0.3f))
        }
        TransitionType.WHIP_LEFT, TransitionType.WHIP_RIGHT, TransitionType.WHIP_UP, TransitionType.FILM_ROLL -> {
            val vertical = type == TransitionType.WHIP_UP || type == TransitionType.FILM_ROLL
            val sgn = if (type == TransitionType.WHIP_RIGHT) 1f else -1f
            val ghosts = if (type == TransitionType.FILM_ROLL) 1 else 4
            for (g in 0 until ghosts) {
                val off = q + (g - (ghosts - 1) / 2f) * r * 0.08f
                val a = if (ghosts == 1) 1f else 0.4f
                if (vertical) {
                    translate(top = -off * h) { frame(false, a) }; translate(top = (1f - off) * h) { frame(true, a) }
                    if (type == TransitionType.FILM_ROLL) drawRect(Color.Black, Offset(0f, (1f - off) * h - 2f), Size(w, 4f))
                } else {
                    translate(left = sgn * off * w) { frame(false, a) }; translate(left = sgn * (off - 1f) * w) { frame(true, a) }
                }
            }
        }
        TransitionType.CUBE -> {
            val a = q * 1.5708f; val ca = kotlin.math.cos(a); val sa = kotlin.math.sin(a); val tot = ca + sa
            drawRect(Color(0xFF08080A))
            val fw = w * ca / tot
            clipRect(right = fw) { scale(ca / tot, 1f - 0.25f * sa, pivot = Offset.Zero) { frame(false) }; drawRect(Color.Black.copy(alpha = 0.5f * sa)) }
            clipRect(left = fw) { translate(left = fw) { scale(sa / tot, 1f - 0.25f * ca, pivot = Offset.Zero) { frame(true) } }; drawRect(Color.Black.copy(alpha = 0.5f * ca), Offset(fw, 0f)) }
        }
        TransitionType.FLIP_3D -> {
            drawRect(Color(0xFF08080A))
            val ca = kotlin.math.cos(q * 3.14159f)
            scale(abs(ca).coerceAtLeast(0.01f), 1f - 0.15f * kotlin.math.sin(q * 3.14159f)) { frame(q >= 0.5f) }
        }
        TransitionType.DOOR_3D -> {
            scale(0.82f + 0.18f * q) { frame(true, 0.5f + 0.5f * q) }
            val hw = w * 0.5f * kotlin.math.cos(q * 1.5708f)
            clipRect(right = hw) { scale(hw / (w * 0.5f), 1f, pivot = Offset.Zero) { frame(false) } }
            clipRect(left = w - hw) { scale(hw / (w * 0.5f), 1f, pivot = Offset(w, 0f)) { frame(false) } }
        }
        TransitionType.SWING_3D -> {
            frame(false, 1f); drawRect(Color.Black.copy(alpha = 0.6f * q))
            val sx = kotlin.math.sin(q * 1.5708f).coerceAtLeast(0.01f)
            scale(sx, 1f + 0.2f * (1f - sx), pivot = Offset(0f, h / 2)) { frame(true) }
        }
        TransitionType.TILT_ZOOM -> {
            val k = smooth(0.4f, 0.6f, p)
            rotate(-20f * q) { scale(1f + q * 0.7f) { frame(false, 1f - k) } }
            rotate(20f * (1f - q)) { scale(1f + (1f - q) * 0.7f) { frame(true, k) } }
        }
        TransitionType.CHROMA -> {
            val k = smooth(0.4f, 0.6f, p); val o = r * w * 0.06f
            translate(left = o) { frame(k >= 0.5f) }
            drawRect(Color(0xFFFF2D55).copy(alpha = 0.25f * r))
            translate(left = -o) { frame(k >= 0.5f, 0.6f) }
            drawRect(Color(0xFF00E5FF).copy(alpha = 0.2f * r))
        }
        TransitionType.LUMA -> { frame(false); frame(true, smooth(0.1f, 0.9f, q)) ; drawCircle(Color.White.copy(alpha = 0.4f * r), size.minDimension * 0.25f * (0.5f + q), Offset(w * 0.3f, h * 0.55f)) }
        TransitionType.BOKEH -> {
            mixFrames(smooth(0.35f, 0.65f, p))
            for (k in 0 until 9) drawCircle(Color(0xFFFFE0A0).copy(alpha = 0.5f * r), h * (0.06f + 0.08f * hash01(k, 2)), Offset(hash01(k, 5) * w, hash01(k, 9) * h))
        }
        TransitionType.OVEREXPOSE -> { mixFrames(smooth(0.45f, 0.55f, p)); drawRect(Color.White.copy(alpha = (r * r * 1.1f).coerceAtMost(1f))) }
        TransitionType.PRISM -> {
            mixFrames(smooth(0.4f, 0.6f, p))
            for (k in -4..8) drawLine(Color.White.copy(alpha = 0.5f * r), Offset(k * w * 0.15f, 0f), Offset(k * w * 0.15f + h * 0.8f, h), strokeWidth = 2f)
        }
        TransitionType.STRETCH -> {
            val k = smooth(0.4f, 0.6f, p)
            scale(1f + q * 4f, 1f) { frame(false, 1f - k) }
            scale(1f + (1f - q) * 4f, 1f) { frame(true, k) }
        }
        // Phase 2 transitions: frames pre-rendered from the real GLSL (effects/tools/transition_thumbs.py)
        else -> {
            val atlas = thumbAtlas
            val row = type.id - ATLAS_FIRST
            if (atlas == null || row < 0 || (row + 1) * ATLAS_H > atlas.height) { mixFrames(smooth(0.4f, 0.6f, p)); return }
            val k = (p.coerceIn(0f, 1f) * (ATLAS_N - 1)).roundToInt()
            drawImage(
                atlas, srcOffset = IntOffset(k * ATLAS_W, row * ATLAS_H), srcSize = IntSize(ATLAS_W, ATLAS_H),
                dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
            )
        }
    }
}

private const val ATLAS_FIRST = 59
private const val ATLAS_N = 16
private const val ATLAS_W = 96
private const val ATLAS_H = 60
@Volatile private var thumbAtlas: ImageBitmap? = null

private suspend fun loadThumbAtlas(ctx: android.content.Context): ImageBitmap? = withContext(Dispatchers.IO) {
    runCatching { ctx.assets.open("transition_thumbs.jpg").use { BitmapFactory.decodeStream(it) }?.asImageBitmap() }.getOrNull()
}

private fun DrawScope.mixFrames(k: Float) { frame(false, 1f); frame(true, k) }

private fun hash01(a: Int, b: Int): Float {
    val n = sin(a * 12.9898f + b * 78.233f) * 43758.547f
    return n - kotlin.math.floor(n)
}

private fun bounceOut(x: Float): Float {
    var t = x
    return when {
        t < 1f / 2.75f -> 7.5625f * t * t
        t < 2f / 2.75f -> { t -= 1.5f / 2.75f; 7.5625f * t * t + 0.75f }
        t < 2.5f / 2.75f -> { t -= 2.25f / 2.75f; 7.5625f * t * t + 0.9375f }
        else -> { t -= 2.625f / 2.75f; 7.5625f * t * t + 0.984375f }
    }
}

private fun heartPath(c: Offset, size: Float): Path = Path().apply {
    val s = size / 2f
    if (s <= 0.5f) return@apply
    moveTo(c.x, c.y + s * 0.9f)
    cubicTo(c.x - s * 1.6f, c.y - s * 0.1f, c.x - s * 0.7f, c.y - s * 1.2f, c.x, c.y - s * 0.45f)
    cubicTo(c.x + s * 0.7f, c.y - s * 1.2f, c.x + s * 1.6f, c.y - s * 0.1f, c.x, c.y + s * 0.9f)
    close()
}

private fun starPath(c: Offset, size: Float): Path = Path().apply {
    val ro = size / 2f; val ri = ro * 0.45f
    if (ro <= 0.5f) return@apply
    for (k in 0 until 10) {
        val a = -Math.PI / 2 + k * Math.PI / 5
        val rr = if (k % 2 == 0) ro else ri
        val x = c.x + (kotlin.math.cos(a) * rr).toFloat(); val y = c.y + (kotlin.math.sin(a) * rr).toFloat()
        if (k == 0) moveTo(x, y) else lineTo(x, y)
    }
    close()
}
