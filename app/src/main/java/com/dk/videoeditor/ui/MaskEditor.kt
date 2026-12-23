package com.dk.videoeditor.ui

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.BlurMaskFilter
import android.graphics.DashPathEffect
import android.graphics.Matrix
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Shader
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ZoomOutMap
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.dk.videoeditor.ui.theme.DkColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.min

private enum class MaskTool(val label: String) { DOTS("Dots"), LASSO("Lasso"), ERASE("Erase brush"), RESTORE("Restore brush") }

/** Builds a keep-mask (ARGB, white + alpha) for [w] x [h] from an ALPHA_8 [mask]. */
fun alphaToArgbMask(mask: Bitmap): Bitmap {
    val out = Bitmap.createBitmap(mask.width, mask.height, Bitmap.Config.ARGB_8888)
    android.graphics.Canvas(out).drawBitmap(mask, 0f, 0f, android.graphics.Paint().apply { color = android.graphics.Color.WHITE })
    return out
}

/**
 * Full screen "select & remove" editor (like Adobe / Photoshop on a tablet).
 *
 * - Dots: tap points around the object, lines join them; tap the first dot (or "Close") to finish.
 * - Lasso: draw around the object with one finger.
 * - When the shape is closed an animated marching-ants outline runs around it, then
 *   Remove / Keep only / Restore apply it (with optional soft edge).
 * - Erase / Restore brush for small touch-ups.
 * - Two fingers: pinch to zoom in / out and move the photo at any time.
 *
 * [onDone] gets an ARGB keep-mask (alpha = visible) at the size of [source].
 */
@Composable
fun MaskEditor(
    source: Bitmap,
    initialMask: Bitmap?,
    title: String = "Select & remove",
    autoMask: (suspend (Bitmap) -> Bitmap?)? = null,
    onCancel: () -> Unit,
    onDone: (Bitmap) -> Unit,
) {
    val density = LocalDensity.current.density
    val scope = rememberCoroutineScope()
    val bw = source.width; val bh = source.height

    // ---- mask state (ALPHA_8, alpha = keep)
    val mask = remember(source) {
        Bitmap.createBitmap(bw, bh, Bitmap.Config.ALPHA_8).also { m ->
            val c = android.graphics.Canvas(m)
            if (initialMask == null) c.drawColor(android.graphics.Color.BLACK)
            else c.drawBitmap(initialMask, null, RectF(0f, 0f, bw.toFloat(), bh.toFloat()),
                android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC) })
        }
    }
    val composite = remember(source) { Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888) }
    var version by remember { mutableIntStateOf(0) }
    val undo = remember { ArrayDeque<Bitmap>() }
    val redo = remember { ArrayDeque<Bitmap>() }
    var canUndo by remember { mutableStateOf(false) }
    var canRedo by remember { mutableStateOf(false) }
    fun rebuild() {
        val c = android.graphics.Canvas(composite)
        c.drawColor(0, PorterDuff.Mode.CLEAR)
        c.drawBitmap(source, 0f, 0f, null)
        c.drawBitmap(mask, 0f, 0f, android.graphics.Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) })
        version++
    }
    LaunchedEffect(source) { rebuild() }
    fun pushUndo() {
        undo.addLast(mask.copy(Bitmap.Config.ALPHA_8, false))
        while (undo.size > 15) undo.removeFirst().recycle()
        redo.clear(); canUndo = true; canRedo = false
    }
    fun restoreFrom(b: Bitmap) {
        android.graphics.Canvas(mask).drawBitmap(b, 0f, 0f, android.graphics.Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC) })
        rebuild()
    }

    // ---- view (zoom / pan)
    var zoom by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    var boxW by remember { mutableFloatStateOf(1f) }
    var boxH by remember { mutableFloatStateOf(1f) }
    fun fit() = min(boxW / bw, boxH / bh) * 0.94f
    fun scale() = fit() * zoom
    fun left() = boxW / 2 + pan.x - bw * scale() / 2
    fun top() = boxH / 2 + pan.y - bh * scale() / 2
    fun toImg(p: Offset) = Offset((p.x - left()) / scale(), (p.y - top()) / scale())

    // ---- tools
    var tool by remember { mutableStateOf(MaskTool.DOTS) }
    val dots = remember { mutableStateListOf<Offset>() } // image coords
    var lassoLive by remember { mutableStateOf<List<Offset>>(emptyList()) }
    var brushLive by remember { mutableStateOf<List<Offset>>(emptyList()) }
    var selection by remember { mutableStateOf<List<Offset>?>(null) } // closed shape, image coords
    var brushPx by remember { mutableFloatStateOf(36f) } // on screen (dp)
    var feather by remember { mutableFloatStateOf(2f) } // edge softness, image px
    var ghost by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }

    fun path(pts: List<Offset>, close: Boolean) = android.graphics.Path().apply {
        pts.forEachIndexed { i, o -> if (i == 0) moveTo(o.x, o.y) else lineTo(o.x, o.y) }
        if (close) close()
    }

    /** mode: 0 remove inside, 1 keep only inside, 2 restore inside */
    fun applySelection(mode: Int) {
        val sel = selection ?: return
        pushUndo()
        val shape = Bitmap.createBitmap(bw, bh, Bitmap.Config.ALPHA_8)
        android.graphics.Canvas(shape).drawPath(path(sel, true), android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            style = android.graphics.Paint.Style.FILL
            if (feather > 0.5f) maskFilter = BlurMaskFilter(feather * max(bw, bh) / 1000f, BlurMaskFilter.Blur.NORMAL)
        })
        val m = when (mode) { 0 -> PorterDuff.Mode.DST_OUT; 1 -> PorterDuff.Mode.DST_IN; else -> PorterDuff.Mode.SRC_OVER }
        android.graphics.Canvas(mask).drawBitmap(shape, 0f, 0f, android.graphics.Paint().apply { xfermode = PorterDuffXfermode(m) })
        shape.recycle()
        selection = null
        rebuild()
    }

    fun applyBrush(pts: List<Offset>, erase: Boolean) {
        if (pts.isEmpty()) return
        pushUndo()
        val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            style = android.graphics.Paint.Style.STROKE
            strokeWidth = brushPx * density / scale()
            strokeCap = android.graphics.Paint.Cap.ROUND; strokeJoin = android.graphics.Paint.Join.ROUND
            color = android.graphics.Color.BLACK
            xfermode = PorterDuffXfermode(if (erase) PorterDuff.Mode.CLEAR else PorterDuff.Mode.SRC_OVER)
        }
        val pa = path(pts, false)
        if (pts.size == 1) pa.lineTo(pts[0].x + 0.5f, pts[0].y)
        android.graphics.Canvas(mask).drawPath(pa, p)
        rebuild()
    }

    fun closeDots() {
        if (dots.size >= 3) { selection = dots.toList(); dots.clear() }
    }

    // ---- marching ants
    val ants by rememberInfiniteTransition(label = "ants").animateFloat(
        0f, 20f, infiniteRepeatable(tween(700, easing = LinearEasing), RepeatMode.Restart), label = "phase",
    )
    val checker = remember {
        val t = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(t); c.drawColor(0xFF3A3A3F.toInt())
        val p = android.graphics.Paint().apply { color = 0xFF5A5A60.toInt() }
        c.drawRect(0f, 0f, 16f, 16f, p); c.drawRect(16f, 16f, 32f, 32f, p)
        android.graphics.Paint().apply { shader = BitmapShader(t, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT) }
    }

    Dialog(onDismissRequest = onCancel, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Column(Modifier.fillMaxSize().background(Color.Black).systemBarsPadding()) {
            // ---- top bar
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onCancel) { Icon(Icons.Default.Close, "Close", tint = Color.White) }
                Text(title, color = Color.White, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                IconButton(enabled = canUndo, onClick = {
                    undo.removeLastOrNull()?.let { b -> redo.addLast(mask.copy(Bitmap.Config.ALPHA_8, false)); restoreFrom(b); b.recycle() }
                    canUndo = undo.isNotEmpty(); canRedo = redo.isNotEmpty()
                }) { Icon(Icons.AutoMirrored.Filled.Undo, "Undo", tint = if (canUndo) Color.White else Color.Gray) }
                IconButton(enabled = canRedo, onClick = {
                    redo.removeLastOrNull()?.let { b -> undo.addLast(mask.copy(Bitmap.Config.ALPHA_8, false)); restoreFrom(b); b.recycle() }
                    canUndo = undo.isNotEmpty(); canRedo = redo.isNotEmpty()
                }) { Icon(Icons.AutoMirrored.Filled.Redo, "Redo", tint = if (canRedo) Color.White else Color.Gray) }
                IconButton(onClick = { zoom = 1f; pan = Offset.Zero }) { Icon(Icons.Default.ZoomOutMap, "Fit", tint = Color.White) }
                IconButton(enabled = !busy, onClick = { onDone(alphaToArgbMask(mask)) }) { Icon(Icons.Default.Check, "Done", tint = DkColors.Yellow) }
            }

            // ---- canvas
            Box(Modifier.weight(1f).fillMaxWidth()) {
                Canvas(Modifier.fillMaxSize().pointerInput(tool) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        boxW = size.width.toFloat(); boxH = size.height.toFloat()
                        var multi = false
                        var moved = 0f
                        val start = down.position
                        var last = down.position
                        val pts = arrayListOf(toImg(down.position))
                        when (tool) {
                            MaskTool.LASSO -> { selection = null; lassoLive = pts.toList() }
                            MaskTool.ERASE, MaskTool.RESTORE -> brushLive = pts.toList()
                            else -> {}
                        }
                        while (true) {
                            val e = awaitPointerEvent()
                            val pressed = e.changes.count { it.pressed }
                            if (pressed >= 2) {
                                if (!multi) { multi = true; lassoLive = emptyList(); brushLive = emptyList() }
                                val k = e.calculateZoom()
                                val c = e.calculateCentroid(useCurrent = true)
                                val pn = e.calculatePan()
                                val nz = (zoom * k).coerceIn(0.5f, 16f)
                                val kk = nz / zoom
                                // zoom around the fingers
                                val l = left(); val t = top()
                                val nl = c.x - (c.x - l) * kk + pn.x
                                val nt = c.y - (c.y - t) * kk + pn.y
                                zoom = nz
                                val s = scale()
                                pan = Offset(nl - boxW / 2 + bw * s / 2, nt - boxH / 2 + bh * s / 2)
                                e.changes.forEach { it.consume() }
                            } else if (pressed == 1 && !multi) {
                                val ch = e.changes.first { it.pressed }
                                if (ch.positionChanged()) {
                                    moved += (ch.position - last).getDistance(); last = ch.position
                                    when (tool) {
                                        MaskTool.LASSO -> { pts += toImg(ch.position); lassoLive = pts.toList() }
                                        MaskTool.ERASE, MaskTool.RESTORE -> { pts += toImg(ch.position); brushLive = pts.toList() }
                                        MaskTool.DOTS -> if (moved > 18 * density) pan += ch.position - ch.previousPosition // one-finger drag moves the photo
                                    }
                                    ch.consume()
                                }
                            }
                            if (e.changes.none { it.pressed }) break
                        }
                        if (multi) return@awaitEachGesture
                        when (tool) {
                            MaskTool.DOTS -> if (moved <= 18 * density) {
                                val p = toImg(start)
                                val first = dots.firstOrNull()
                                val nearFirst = first != null && dots.size >= 3 &&
                                    (Offset(first.x * scale() + left(), first.y * scale() + top()) - start).getDistance() < 24 * density
                                if (nearFirst) closeDots() else { selection = null; dots += p }
                            }
                            MaskTool.LASSO -> { if (pts.size >= 3 && moved > 20 * density) selection = pts.toList(); lassoLive = emptyList() }
                            MaskTool.ERASE -> { applyBrush(pts, true); brushLive = emptyList() }
                            MaskTool.RESTORE -> { applyBrush(pts, false); brushLive = emptyList() }
                        }
                    }
                }) {
                    boxW = size.width; boxH = size.height
                    @Suppress("UNUSED_VARIABLE") val v = version
                    val s = scale(); val l = left(); val t = top()
                    val dst = RectF(l, t, l + bw * s, t + bh * s)
                    val mtx = Matrix().apply { setScale(s, s); postTranslate(l, t) }
                    drawIntoCanvas { cv ->
                        val nc = cv.nativeCanvas
                        nc.save(); nc.translate(l, t); nc.drawRect(0f, 0f, bw * s, bh * s, checker); nc.restore()
                        val fp = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)
                        if (ghost) nc.drawBitmap(source, null, dst, android.graphics.Paint(fp).apply { alpha = 60 })
                        nc.drawBitmap(composite, null, dst, if (s > 3f) null else fp)

                        // live brush stroke
                        if (brushLive.isNotEmpty()) {
                            val pa = path(brushLive, false).apply { transform(mtx) }
                            nc.drawPath(pa, android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                                style = android.graphics.Paint.Style.STROKE; strokeWidth = brushPx * density
                                strokeCap = android.graphics.Paint.Cap.ROUND; strokeJoin = android.graphics.Paint.Join.ROUND
                                color = if (tool == MaskTool.ERASE) 0x88FF3B30.toInt() else 0x8834C759.toInt()
                            })
                        }
                        // selection (closed) or lasso / dots in progress: marching ants
                        val antsPts = selection ?: lassoLive.takeIf { it.isNotEmpty() } ?: dots.toList().takeIf { it.isNotEmpty() }
                        if (antsPts != null) {
                            val closed = selection != null
                            val pa = path(antsPts, closed).apply { transform(mtx) }
                            if (closed) nc.drawPath(pa, android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = 0x332F80ED; style = android.graphics.Paint.Style.FILL })
                            val w = 2f * density
                            nc.drawPath(pa, android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { style = android.graphics.Paint.Style.STROKE; strokeWidth = w; color = android.graphics.Color.WHITE })
                            nc.drawPath(pa, android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                                style = android.graphics.Paint.Style.STROKE; strokeWidth = w; color = android.graphics.Color.BLACK
                                pathEffect = DashPathEffect(floatArrayOf(6f * density, 6f * density), -ants * density * 0.6f)
                            })
                        }
                        // dots
                        if (selection == null && dots.isNotEmpty()) {
                            val fill = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.WHITE }
                            val ring = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { style = android.graphics.Paint.Style.STROKE; strokeWidth = 1.5f * density; color = 0xFF2F80ED.toInt() }
                            dots.forEachIndexed { i, d ->
                                val x = d.x * s + l; val y = d.y * s + t
                                val r = (if (i == 0) 7f else 4.5f) * density
                                nc.drawCircle(x, y, r, fill); nc.drawCircle(x, y, r, ring)
                            }
                        }
                    }
                }
                if (busy) Box(Modifier.fillMaxSize().background(Color(0x88000000)), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(color = DkColors.Yellow)
                        Text("Removing background…", color = Color.White, modifier = Modifier.padding(top = 10.dp))
                    }
                }
                Text(
                    when {
                        selection != null -> "Shape closed - choose Remove or Keep only"
                        tool == MaskTool.DOTS && dots.isEmpty() -> "Tap dots around the part to remove. Two fingers: zoom / move"
                        tool == MaskTool.DOTS && dots.size < 3 -> "Keep tapping dots…"
                        tool == MaskTool.DOTS -> "Tap the first (big) dot or Close to finish"
                        tool == MaskTool.LASSO -> "Draw around the part with one finger. Two fingers: zoom / move"
                        else -> "Paint with one finger. Two fingers: zoom / move"
                    },
                    color = Color.White, fontSize = 12.sp,
                    modifier = Modifier.align(Alignment.TopCenter).padding(6.dp).background(Color(0x99000000), androidx.compose.foundation.shape.RoundedCornerShape(8.dp)).padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }

            // ---- bottom controls
            Column(Modifier.fillMaxWidth().background(DkColors.Panel).padding(horizontal = 12.dp, vertical = 8.dp)) {
                ChipRow {
                    MaskTool.entries.forEach { tl -> Chip(tl.label, tool == tl) { tool = tl; dots.clear(); lassoLive = emptyList() } }
                }
                val sel = selection
                when {
                    sel != null -> {
                        ChipRow {
                            Chip("Remove", false) { applySelection(0) }
                            Chip("Keep only", false) { applySelection(1) }
                            Chip("Restore", false) { applySelection(2) }
                            Chip("Deselect", false) { selection = null }
                        }
                        DkSlider("Edge softness", feather, 0f..20f, onChange = { feather = it })
                    }
                    tool == MaskTool.DOTS && dots.isNotEmpty() -> ChipRow {
                        Chip("Close shape", false) { closeDots() }
                        Chip("Undo dot", false) { dots.removeLastOrNull() }
                        Chip("Clear dots", false) { dots.clear() }
                    }
                    tool == MaskTool.ERASE || tool == MaskTool.RESTORE ->
                        DkSlider("Brush size", brushPx, 6f..120f, onChange = { brushPx = it })
                    else -> {}
                }
                ChipRow {
                    if (autoMask != null) Chip("Auto AI cut", false) {
                        if (busy) return@Chip
                        busy = true
                        scope.launch {
                            val m = runCatching { withContext(Dispatchers.Default) { autoMask(source) } }.getOrNull()
                            if (m != null) {
                                pushUndo()
                                android.graphics.Canvas(mask).drawBitmap(m, null, RectF(0f, 0f, bw.toFloat(), bh.toFloat()),
                                    android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC) })
                                rebuild()
                            }
                            busy = false
                        }
                    }
                    Chip("Show removed", ghost) { ghost = !ghost }
                    Chip("Reset", false) { pushUndo(); android.graphics.Canvas(mask).drawColor(android.graphics.Color.BLACK, PorterDuff.Mode.SRC); selection = null; dots.clear(); rebuild() }
                }
            }
        }
    }
}
