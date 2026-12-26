package com.dk.videoeditor.ui.thumb

import android.graphics.RectF
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateRotation
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dk.videoeditor.thumb.*
import com.dk.videoeditor.ui.ToolButton
import com.dk.videoeditor.ui.ToolRow
import com.dk.videoeditor.ui.persist
import com.dk.videoeditor.ui.theme.DkColors
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** Pending gallery pick: what to do with the picked photo / video. */
private enum class PickFor { PHOTO, PNG, BACKGROUND }

@Composable
fun ThumbScreen(vm: ThumbViewModel) {
    val ctx = LocalContext.current
    LaunchedEffect(Unit) { vm.toast.collect { Toast.makeText(ctx, it, Toast.LENGTH_SHORT).show() } }
    var pickFor by remember { mutableStateOf(PickFor.PHOTO) }
    var frameUri by remember { mutableStateOf<String?>(null) }
    var renaming by remember { mutableStateOf(false) }
    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            persist(ctx, uri)
            when (pickFor) {
                PickFor.PHOTO -> vm.addPhoto(uri.toString())
                PickFor.PNG -> vm.addPhoto(uri.toString(), png = true)
                PickFor.BACKGROUND -> vm.setBackgroundFromGallery(uri)
            }
        }
    }
    val pickVideo = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) { persist(ctx, uri); frameUri = uri.toString() }
    }
    fun launchImage(f: PickFor) { pickFor = f; pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }

    BackHandler {
        when {
            vm.maskMode != null -> vm.maskMode = null
            vm.tool != ThumbTool.NONE -> vm.tool = ThumbTool.NONE
            vm.selectedId != null -> vm.select(null)
            else -> vm.close()
        }
    }

    Column(Modifier.fillMaxSize().background(DkColors.Bg).systemBarsPadding()) {
        // ---- top bar
        Row(Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { vm.close() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = DkColors.Text) }
            Column(Modifier.weight(1f).clickable { renaming = true }) {
                Text(vm.project.title, color = DkColors.Text, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 1)
                Text("${vm.project.size.label} · ${vm.project.w}×${vm.project.h}", color = DkColors.TextDim, fontSize = 11.sp, maxLines = 1)
            }
            IconButton(onClick = { vm.undo() }, enabled = vm.canUndo) { Icon(Icons.AutoMirrored.Filled.Undo, "Undo", tint = if (vm.canUndo) DkColors.Text else DkColors.TextDim.copy(alpha = 0.4f)) }
            IconButton(onClick = { vm.redo() }, enabled = vm.canRedo) { Icon(Icons.AutoMirrored.Filled.Redo, "Redo", tint = if (vm.canRedo) DkColors.Text else DkColors.TextDim.copy(alpha = 0.4f)) }
            Box(
                Modifier.padding(end = 8.dp).clip(RoundedCornerShape(18.dp)).background(DkColors.Yellow)
                    .clickable { vm.select(null); vm.tool = ThumbTool.EXPORT }.padding(horizontal = 16.dp, vertical = 8.dp),
            ) { Text("Export", color = Color.Black, fontWeight = FontWeight.Bold, fontSize = 14.sp) }
        }

        // ---- canvas
        Box(Modifier.weight(1f).fillMaxWidth().padding(10.dp), contentAlignment = Alignment.Center) {
            DesignCanvas(vm)
            if (vm.busy != null || vm.renderer.busyCount > 0) {
                vm.tick
                Row(
                    Modifier.align(Alignment.TopCenter).clip(RoundedCornerShape(14.dp)).background(Color(0xCC000000)).padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(color = DkColors.Yellow, strokeWidth = 2.dp, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(vm.busy ?: "Processing photo…", color = DkColors.Text, fontSize = 12.sp)
                }
            }
        }

        // ---- panels + tool rows
        val sel = vm.selected
        Column(Modifier.fillMaxWidth().background(DkColors.Panel)) {
            ThumbPanels(vm, sel, onPickBackground = { launchImage(PickFor.BACKGROUND) })
            if (vm.tool == ThumbTool.NONE || vm.tool == ThumbTool.DRAW && sel == null) {
                when (sel?.type) {
                    null -> MainTools(vm, onPhoto = { launchImage(PickFor.PHOTO) }, onPng = { launchImage(PickFor.PNG) },
                        onFrame = { pickVideo.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)) })
                    LayerType.PHOTO -> PhotoTools(vm, sel)
                    LayerType.TEXT -> TextTools(vm)
                    LayerType.SHAPE -> ShapeTools(vm)
                    LayerType.DRAW -> ToolRow {
                        ToolButton(Icons.Default.Brush, "Draw more") { vm.select(null); vm.tool = ThumbTool.DRAW }
                        ToolButton(Icons.Default.Tune, "Arrange") { vm.tool = ThumbTool.ARRANGE }
                        ToolButton(Icons.Default.Delete, "Delete") { vm.deleteLayer(sel.id) }
                        ToolButton(Icons.Default.Close, "Deselect") { vm.select(null) }
                    }
                }
            }
        }
    }

    frameUri?.let { u -> FramePicker(vm, u, onDone = { ms -> frameUri = null; if (ms != null) vm.addPhoto(u, asBackground = vm.project.layers.none { it.type == LayerType.PHOTO }, videoMs = ms) }) }
    if (renaming) {
        var t by remember { mutableStateOf(vm.project.title) }
        AlertDialog(
            onDismissRequest = { renaming = false }, containerColor = DkColors.Panel,
            title = { Text("Design name", color = DkColors.Text) },
            text = { OutlinedTextField(t, { t = it }, singleLine = true) },
            confirmButton = { TextButton(onClick = { vm.rename(t); renaming = false }) { Text("Save", color = DkColors.Yellow) } },
            dismissButton = { TextButton(onClick = { renaming = false }) { Text("Cancel", color = DkColors.TextDim) } },
        )
    }
}

// ====================================================================== canvas

@Composable
private fun DesignCanvas(vm: ThumbViewModel) {
    val p = vm.project
    var viewSize by remember { mutableStateOf(IntSize.Zero) }
    var guideX by remember { mutableStateOf(false) }
    var guideY by remember { mutableStateOf(false) }
    // live freehand / brush stroke while the finger is down (canvas-normalised points)
    var livePts by remember { mutableStateOf<List<Float>>(emptyList()) }
    val project by rememberUpdatedState(p)
    val tool by rememberUpdatedState(vm.tool)
    val mask by rememberUpdatedState(vm.maskMode)

    Box(
        Modifier.aspectRatio(p.ratio, matchHeightConstraintsFirst = p.ratio < 1.2f).clipToBounds().border(1.dp, DkColors.Panel3)
            .onSizeChanged { viewSize = it }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val vw = size.width.toFloat(); val vh = size.height.toFloat()
                    val pr = project
                    val s = vw / pr.w // view px per canvas px
                    fun norm(o: Offset) = Offset(o.x / vw, o.y / vh)
                    // ---------- freehand drawing
                    if (tool == ThumbTool.DRAW) {
                        val pts = ArrayList<Float>()
                        norm(down.position).let { pts += it.x; pts += it.y }
                        livePts = pts.toList()
                        while (true) {
                            val e = awaitPointerEvent()
                            val c = e.changes.firstOrNull { it.id == down.id } ?: break
                            if (!c.pressed) break
                            if (c.positionChanged()) { norm(c.position).let { pts += it.x; pts += it.y }; livePts = pts.toList(); c.consume() }
                        }
                        livePts = emptyList()
                        vm.addStroke(DrawStroke(vm.brushColor, vm.brushSize, pts.toList(), vm.brushNeon))
                        return@awaitEachGesture
                    }
                    // ---------- erase / restore brush on the selected photo
                    val selL = pr.layers.firstOrNull { it.id == vm.selectedId }
                    if (mask != null && selL?.type == LayerType.PHOTO) {
                        val box = vm.renderer.boxOf(selL, pr.w, pr.h)
                        fun local(o: Offset): Offset {
                            val cx = o.x / s; val cy = o.y / s
                            val r = Math.toRadians(-selL.rotation.toDouble())
                            val dx = cx - box.centerX(); val dy = cy - box.centerY()
                            var lx = (dx * cos(r) - dy * sin(r)).toFloat(); var ly = (dx * sin(r) + dy * cos(r)).toFloat()
                            if (selL.flipX) lx = -lx; if (selL.flipY) ly = -ly
                            return Offset(lx / box.width() + 0.5f, ly / box.height() + 0.5f)
                        }
                        val pts = ArrayList<Float>(); val vpts = ArrayList<Float>()
                        local(down.position).let { pts += it.x; pts += it.y }
                        norm(down.position).let { vpts += it.x; vpts += it.y }
                        livePts = vpts.toList()
                        while (true) {
                            val e = awaitPointerEvent()
                            val c = e.changes.firstOrNull { it.id == down.id } ?: break
                            if (!c.pressed) break
                            if (c.positionChanged()) {
                                local(c.position).let { pts += it.x; pts += it.y }; norm(c.position).let { vpts += it.x; vpts += it.y }
                                livePts = vpts.toList(); c.consume()
                            }
                        }
                        livePts = emptyList()
                        // radius is a fraction of the photo width; the brush size is relative to the canvas
                        vm.addMaskStroke(selL.id, MaskStroke(erase = mask == true, radius = vm.maskSize * pr.w / box.width() / 2f, pts = pts.toList()))
                        return@awaitEachGesture
                    }
                    // ---------- select + move / pinch / rotate
                    val hit = hitTest(vm, pr, Offset(down.position.x / s, down.position.y / s))
                    val wasSelected = hit != null && hit.id == vm.selectedId
                    if (hit?.id != vm.selectedId) vm.select(hit?.id)
                    if (hit == null || hit.locked) return@awaitEachGesture
                    var moved = false
                    var totalPan = Offset.Zero
                    while (true) {
                        val e = awaitPointerEvent()
                        if (e.changes.none { it.pressed }) break
                        val pan = e.calculatePan(); val zoom = e.calculateZoom(); val rot = e.calculateRotation()
                        totalPan += pan
                        if (!moved && totalPan.getDistance() < viewConfiguration.touchSlop && zoom == 1f && rot == 0f) continue
                        moved = true
                        e.changes.forEach { it.consume() }
                        val cur = vm.project.layers.firstOrNull { it.id == hit.id } ?: break
                        var nx = cur.x + pan.x / vw; var ny = cur.y + pan.y / vh
                        val snap = 0.012f
                        guideX = abs(nx - 0.5f) < snap; guideY = abs(ny - 0.5f) < snap
                        if (guideX) nx = 0.5f; if (guideY) ny = 0.5f
                        val nr = (cur.rotation + rot).let { r -> val m = ((r % 90f) + 90f) % 90f; if (m < 2f || m > 88f) Math.round(r / 90f) * 90f else r }
                        vm.liveLayer(hit.id) {
                            it.copy(x = nx.coerceIn(-0.2f, 1.2f), y = ny.coerceIn(-0.2f, 1.2f), w = (it.w * zoom).coerceIn(0.03f, if (it.type == LayerType.TEXT) 6f else 4f), rotation = nr)
                        }
                    }
                    guideX = false; guideY = false
                    if (moved) vm.endLive()
                    else if (wasSelected && hit.type == LayerType.TEXT) vm.tool = ThumbTool.TEXT_EDIT
                    else if (wasSelected) vm.select(null) // tap the selected item again to deselect
                }
            },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            vm.tick
            val s = size.width / p.w
            drawIntoCanvasCompat { nc ->
                nc.save(); nc.scale(s, s)
                vm.renderer.draw(nc, p)
                nc.restore()
            }
            // selection box
            val sl = p.layers.firstOrNull { it.id == vm.selectedId }
            if (sl != null && !sl.hidden) {
                val b = vm.renderer.boxOf(sl, p.w, p.h)
                val r = RectF(b.left * s, b.top * s, b.right * s, b.bottom * s)
                rotate(sl.rotation, Offset(r.centerX(), r.centerY())) {
                    drawRect(if (sl.locked) DkColors.TextDim else DkColors.Yellow, Offset(r.left, r.top), androidx.compose.ui.geometry.Size(r.width(), r.height()),
                        style = Stroke(2.dp.toPx(), pathEffect = if (sl.locked) PathEffect.dashPathEffect(floatArrayOf(10f, 8f)) else null))
                    if (!sl.locked) listOf(Offset(r.left, r.top), Offset(r.right, r.top), Offset(r.left, r.bottom), Offset(r.right, r.bottom)).forEach {
                        drawCircle(Color.White, 5.dp.toPx(), it); drawCircle(DkColors.Yellow, 3.5.dp.toPx(), it)
                    }
                }
            }
            if (guideX) drawLine(Color(0xFFFF2D95), Offset(size.width / 2, 0f), Offset(size.width / 2, size.height), 1.5.dp.toPx())
            if (guideY) drawLine(Color(0xFFFF2D95), Offset(0f, size.height / 2), Offset(size.width, size.height / 2), 1.5.dp.toPx())
            // live stroke
            if (livePts.size >= 2) {
                val path = androidx.compose.ui.graphics.Path()
                path.moveTo(livePts[0] * size.width, livePts[1] * size.height)
                var i = 2
                while (i + 1 < livePts.size) { path.lineTo(livePts[i] * size.width, livePts[i + 1] * size.height); i += 2 }
                val (col, wpx) = if (vm.tool == ThumbTool.DRAW) Color(vm.brushColor) to vm.brushSize * size.width
                    else (if (vm.maskMode == true) Color(0x88FF453A) else Color(0x8830D158)) to vm.maskSize * size.width
                drawPath(path, col, style = Stroke(wpx, cap = androidx.compose.ui.graphics.StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
            }
        }
    }
}

private inline fun androidx.compose.ui.graphics.drawscope.DrawScope.drawIntoCanvasCompat(block: (android.graphics.Canvas) -> Unit) {
    drawContext.canvas.nativeCanvas.let(block)
}

/** Top-most visible layer under a point (canvas pixels), honouring rotation. Drawing layers are picked from the Layers list. */
private fun hitTest(vm: ThumbViewModel, p: ThumbProject, pt: Offset): ThumbLayer? {
    val minTouch = p.w * 0.06f
    for (l in p.layers.asReversed()) {
        if (l.hidden || l.type == LayerType.DRAW) continue
        val b = vm.renderer.boxOf(l, p.w, p.h)
        val r = Math.toRadians(-l.rotation.toDouble())
        val dx = pt.x - b.centerX(); val dy = pt.y - b.centerY()
        val lx = (dx * cos(r) - dy * sin(r)).toFloat(); val ly = (dx * sin(r) + dy * cos(r)).toFloat()
        val hw = maxOf(b.width(), minTouch) / 2; val hh = maxOf(b.height(), minTouch) / 2
        // a full-canvas background photo is only picked when nothing else is under the finger
        if (abs(lx) <= hw && abs(ly) <= hh) return l
    }
    return null
}

// ====================================================================== tool rows

@Composable
private fun MainTools(vm: ThumbViewModel, onPhoto: () -> Unit, onPng: () -> Unit, onFrame: () -> Unit) {
    ToolRow {
        ToolButton(Icons.Default.Dashboard, "Templates") { vm.tool = ThumbTool.TEMPLATES }
        ToolButton(Icons.Default.AddPhotoAlternate, "Photo") { onPhoto() }
        ToolButton(Icons.Default.Wallpaper, "PNG") { onPng() }
        ToolButton(Icons.Default.Movie, "Video frame") { onFrame() }
        ToolButton(Icons.Default.TextFields, "Text") { vm.addText() }
        ToolButton(Icons.Default.Translate, "हिंदी Text") { vm.addText(hindi = true) }
        ToolButton(Icons.Default.Category, "Shapes") { vm.tool = ThumbTool.SHAPES }
        ToolButton(Icons.Default.Brush, "Draw", active = vm.tool == ThumbTool.DRAW) { vm.tool = ThumbTool.DRAW }
        ToolButton(Icons.Default.FormatColorFill, "Background") { vm.tool = ThumbTool.BACKGROUND }
        ToolButton(Icons.Default.AspectRatio, "Size") { vm.tool = ThumbTool.SIZE }
        ToolButton(Icons.Default.Layers, "Layers") { vm.tool = ThumbTool.LAYERS }
    }
}

@Composable
private fun PhotoTools(vm: ThumbViewModel, l: ThumbLayer) {
    ToolRow {
        ToolButton(Icons.Default.Photo, "फ़िल्टर", active = l.filterId != "none") { vm.tool = ThumbTool.PHOTO_FILTER }
        ToolButton(Icons.Default.AutoAwesome, "Art / कार्टून", active = l.art != ArtStyle.NONE) { vm.tool = ThumbTool.PHOTO_ART }
        ToolButton(Icons.Default.Tune, "Adjust", active = !l.adjust.isIdentity) { vm.tool = ThumbTool.PHOTO_ADJUST }
        ToolButton(Icons.Default.Palette, "Color grade", active = !l.fullGrade.isIdentity) { vm.tool = ThumbTool.PHOTO_GRADE }
        ToolButton(Icons.Default.ContentCut, "Remove BG", active = l.removeBg) { vm.updateSelected { it.copy(removeBg = !it.removeBg) }; if (!l.removeBg) vm.toast("Removing background on this phone…") }
        ToolButton(Icons.Default.AutoFixHigh, "Erase / Restore", active = l.mask.isNotEmpty()) { vm.tool = ThumbTool.PHOTO_CUT; vm.maskMode = true }
        ToolButton(Icons.Default.BorderOuter, "Outline / Glow", active = l.outline != Outline()) { vm.tool = ThumbTool.PHOTO_OUTLINE }
        ToolButton(Icons.Default.Crop, "Crop", active = !l.crop.isFull) { vm.tool = ThumbTool.PHOTO_CROP }
        ToolButton(Icons.Default.Flip, "Flip") { vm.updateSelected { it.copy(flipX = !it.flipX) } }
        ToolButton(Icons.Default.Opacity, "Opacity / Blend") { vm.tool = ThumbTool.ARRANGE }
        ToolButton(Icons.Default.ContentCopy, "Duplicate") { vm.duplicateSelected() }
        ToolButton(Icons.Default.Delete, "Delete") { vm.deleteLayer(l.id) }
    }
}

@Composable
private fun TextTools(vm: ThumbViewModel) {
    val id = vm.selectedId ?: return
    ToolRow {
        ToolButton(Icons.Default.Edit, "Edit") { vm.tool = ThumbTool.TEXT_EDIT }
        ToolButton(Icons.Default.AutoAwesome, "Styles") { vm.tool = ThumbTool.TEXT_PRESET }
        ToolButton(Icons.Default.FontDownload, "Font") { vm.tool = ThumbTool.TEXT_FONT }
        ToolButton(Icons.Default.FormatSize, "Style") { vm.tool = ThumbTool.TEXT_STYLE }
        ToolButton(Icons.Default.Layers, "Shadow / 3D") { vm.tool = ThumbTool.TEXT_EFFECTS }
        ToolButton(Icons.Default.Palette, "Colour") { vm.tool = ThumbTool.TEXT_COLOR }
        ToolButton(Icons.Default.Tune, "Arrange") { vm.tool = ThumbTool.ARRANGE }
        ToolButton(Icons.Default.ContentCopy, "Duplicate") { vm.duplicateSelected() }
        ToolButton(Icons.Default.Delete, "Delete") { vm.deleteLayer(id) }
    }
}

@Composable
private fun ShapeTools(vm: ThumbViewModel) {
    val id = vm.selectedId ?: return
    ToolRow {
        ToolButton(Icons.Default.Palette, "Style") { vm.tool = ThumbTool.SHAPE_STYLE }
        ToolButton(Icons.Default.Category, "Change shape") { vm.tool = ThumbTool.SHAPES }
        ToolButton(Icons.Default.Tune, "Arrange") { vm.tool = ThumbTool.ARRANGE }
        ToolButton(Icons.Default.Flip, "Flip") { vm.updateSelected { it.copy(flipX = !it.flipX) } }
        ToolButton(Icons.Default.ContentCopy, "Duplicate") { vm.duplicateSelected() }
        ToolButton(Icons.Default.Delete, "Delete") { vm.deleteLayer(id) }
    }
}
