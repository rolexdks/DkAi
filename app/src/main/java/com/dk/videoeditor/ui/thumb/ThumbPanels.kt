package com.dk.videoeditor.ui.thumb

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dk.videoeditor.model.TextAlign
import com.dk.videoeditor.model.TextBg
import com.dk.videoeditor.thumb.*
import com.dk.videoeditor.ui.Chip
import com.dk.videoeditor.ui.ChipRow
import com.dk.videoeditor.ui.ColorDot
import com.dk.videoeditor.ui.DkSlider
import com.dk.videoeditor.ui.PALETTE
import com.dk.videoeditor.ui.PrimaryButton
import com.dk.videoeditor.ui.ToggleRow
import com.dk.videoeditor.ui.ToolPanel
import com.dk.videoeditor.ui.sheets.ColorTab
import com.dk.videoeditor.ui.sheets.FontTab
import com.dk.videoeditor.ui.sheets.PresetTab
import com.dk.videoeditor.ui.theme.DkColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val PATTERNS = listOf("none" to "None", "rays" to "Sun rays", "dots" to "Dots", "grid" to "Grid", "stripes" to "Stripes", "halftone" to "Halftone", "vignette" to "Vignette")

@Composable
fun ThumbPanels(vm: ThumbViewModel, sel: ThumbLayer?, onPickBackground: () -> Unit) {
    val done = { vm.tool = ThumbTool.NONE; vm.maskMode = null }
    val mod = Modifier.heightIn(max = 300.dp)
    when (vm.tool) {
        ThumbTool.NONE -> {}
        ThumbTool.TEMPLATES -> ToolPanel("Templates", done, mod, scroll = false) { TemplatesPanel(vm) }
        ThumbTool.BACKGROUND -> ToolPanel("Background", done, mod) { BackgroundPanel(vm, onPickBackground) }
        ThumbTool.SIZE -> ToolPanel("Canvas size", done, mod) {
            ThumbSize.entries.forEach { s ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(if (vm.project.size == s) DkColors.Panel3 else Color.Transparent)
                        .clickable { vm.setSize(s) }.padding(10.dp), verticalAlignment = Alignment.CenterVertically,
                ) {
                    val r = s.w.toFloat() / s.h
                    Box(Modifier.size(28.dp), contentAlignment = Alignment.Center) {
                        Box(Modifier.size(if (r >= 1) 28.dp else (28 * r).dp, if (r >= 1) (28 / r).dp else 28.dp).border(2.dp, if (vm.project.size == s) DkColors.Yellow else DkColors.TextDim, RoundedCornerShape(3.dp)))
                    }
                    Spacer(Modifier.width(12.dp))
                    Text(s.label, color = DkColors.Text, modifier = Modifier.weight(1f))
                    Text("${s.w}×${s.h}", color = DkColors.TextDim, fontSize = 12.sp)
                }
            }
        }
        ThumbTool.LAYERS -> ToolPanel("Layers (top first)", done, mod, scroll = false) { LayersPanel(vm) }
        ThumbTool.ADD -> {}
        ThumbTool.SHAPES -> ToolPanel(if (sel?.type == LayerType.SHAPE) "Change shape" else "Shapes & stickers", done, mod, scroll = false) {
            ShapeGrid { k -> if (sel?.type == LayerType.SHAPE) vm.updateSelected { it.copy(shape = k, aspect = ThumbShapes.defaultAspect(k)) } else vm.addShape(k) }
        }
        ThumbTool.DRAW -> ToolPanel("Draw (finger on the canvas)", done, mod) {
            ChipRow { PALETTE.forEach { c -> ColorDot(Color(c), vm.brushColor == c, 26) { vm.brushColor = c } } }
            DkSlider("Brush size", vm.brushSize * 1000, 2f..60f, onChange = { vm.brushSize = it / 1000f })
            ToggleRow("Neon glow", vm.brushNeon) { vm.brushNeon = it }
            Row { TextButton(onClick = { vm.undoStroke() }) { Text("Undo last stroke", color = DkColors.Yellow) } }
        }
        ThumbTool.EXPORT -> ToolPanel("Export", done, mod) { ExportPanel(vm) }
        else -> if (sel != null) LayerPanel(vm, sel, done, mod)
    }
}

@Composable
private fun LayerPanel(vm: ThumbViewModel, l: ThumbLayer, done: () -> Unit, mod: Modifier) {
    val st = l.text?.style
    when (vm.tool) {
        ThumbTool.PHOTO_ART -> ToolPanel("Filters & art styles", done, mod) {
            Text("On-device effects. 2D / 3D cartoon, anime and paintings turn your photo into art.", color = DkColors.TextDim, fontSize = 11.sp)
            ArtStyle.entries.groupBy { it.group }.forEach { (g, list) ->
                Text(g, color = DkColors.Text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 6.dp))
                ChipRow { list.forEach { a -> Chip(a.label, l.art == a) { vm.updateSelected { it.copy(art = a) } } } }
            }
            if (l.art != ArtStyle.NONE) DkSlider("Strength", l.artAmount * 100, 0f..100f, onChange = { v -> vm.liveSelected { it.copy(artAmount = v / 100f) } }, onEnd = { vm.endLive() })
        }
        ThumbTool.PHOTO_FILTER -> ToolPanel("फ़िल्टर", done, mod) {
            val frame = com.dk.videoeditor.ui.rememberSmallBitmap(l.uri, l.videoMs)
            fun applyF(id: String, k: Float) {
                val g = com.dk.videoeditor.engine.opengl.FilterPresets.byId(id).grade
                vm.updateSelected { it.copy(filterId = id, filterAmount = k, grade = com.dk.videoeditor.engine.opengl.LookGain.look(g, k)) }
            }
            com.dk.videoeditor.ui.FilterGallery(frame, l.filterId) { id -> applyF(id, l.filterAmount) }
            if (l.filterId != "none") {
                var k by remember(l.id) { mutableFloatStateOf(l.filterAmount) }
                DkSlider("तीव्रता (Intensity)", k * 100, 0f..100f, onChange = { k = it / 100f }, onEnd = { applyF(l.filterId, k) })
            }
            ChipRow {
                Chip("सभी फ़ोटो पर लगाएँ", false) { vm.applyGradeToAllPhotos(l.grade) }
                Chip("और बारीक कलर ग्रेडिंग", false) { vm.tool = ThumbTool.PHOTO_GRADE }
            }
        }
        ThumbTool.PHOTO_GRADE -> ToolPanel("Color grading", done, mod) {
            var tab by remember { mutableIntStateOf(0) }
            val g = l.grade
            Text("Same pro grading as the video editor: filters, white balance, HSL, colour wheels and curves.", color = DkColors.TextDim, fontSize = 11.sp)
            com.dk.videoeditor.ui.sheets.AutoGradeBox(
                on = l.autoGrade != null, k = l.autoK, busy = vm.autoGrading,
                summary = l.autoGrade?.let { com.dk.videoeditor.engine.opengl.AutoGrade.describe(it) },
                onAuto = { vm.autoGradeSelected() },
                onK = { k -> vm.liveSelected { it.copy(autoK = k) } },
                onEnd = { vm.endLive() },
                onOff = { vm.updateSelected { it.copy(autoGrade = null) } },
            )
            ChipRow { Chip("170+ फ़िल्टर देखें", false) { vm.tool = ThumbTool.PHOTO_FILTER } }
            ChipRow { com.dk.videoeditor.ui.sheets.GRADE_TABS.forEachIndexed { i, t -> Chip(t, tab == i) { tab = i } } }
            com.dk.videoeditor.ui.sheets.GradeTabContent(tab, g, { ng -> vm.liveSelected { it.copy(grade = ng) } }, { vm.endLive() })
            ChipRow {
                Chip("Reset grade", false) { vm.updateSelected { it.copy(grade = com.dk.videoeditor.model.ColorGrade()) } }
                Chip("Apply to all photos", false) { vm.applyGradeToAllPhotos(g) }
            }
        }
        ThumbTool.TEXT_EFFECTS -> ToolPanel("Shadow, outline & 3D", done, mod) {
            if (st != null) com.dk.videoeditor.ui.sheets.TextEffectsEditor(st, { ns -> vm.setStyle { ns.copy(sizeSp = it.sizeSp) } }, { f -> vm.liveStyle(f) }, { vm.endLive() }, scroll = false)
        }
        ThumbTool.PHOTO_ADJUST -> ToolPanel("Adjust", done, mod) {
            val a = l.adjust
            AdjSlider(vm, "Brightness", a.brightness) { p, x -> p.copy(brightness = x) }
            AdjSlider(vm, "Contrast", a.contrast) { p, x -> p.copy(contrast = x) }
            AdjSlider(vm, "Saturation", a.saturation) { p, x -> p.copy(saturation = x) }
            AdjSlider(vm, "Warmth", a.warmth) { p, x -> p.copy(warmth = x) }
            AdjSlider(vm, "Tint", a.tint) { p, x -> p.copy(tint = x) }
            AdjSlider(vm, "Highlights", a.highlights) { p, x -> p.copy(highlights = x) }
            AdjSlider(vm, "Shadows", a.shadows) { p, x -> p.copy(shadows = x) }
            AdjSlider(vm, "Sharpen", a.sharpen, 0f..100f) { p, x -> p.copy(sharpen = x) }
            AdjSlider(vm, "Blur", a.blur, 0f..100f) { p, x -> p.copy(blur = x) }
            AdjSlider(vm, "Vignette", a.vignette, 0f..100f) { p, x -> p.copy(vignette = x) }
            TextButton(onClick = { vm.updateSelected { it.copy(adjust = com.dk.videoeditor.thumb.PhotoAdjust()) } }) { Text("Reset", color = DkColors.Yellow) }
        }
        ThumbTool.PHOTO_CUT -> ToolPanel("Remove background / brush", done, mod) {
            val hd = com.dk.videoeditor.engine.cutout.HdSegmenter.isReady
            ToggleRow(if (hd) "Auto remove background (HD AI)" else "Auto remove background (basic AI)", l.removeBg) { on -> vm.updateSelected { it.copy(removeBg = on) } }
            com.dk.videoeditor.ui.HdModelCard(Modifier.padding(vertical = 6.dp))
            com.dk.videoeditor.ui.PrimaryButton("Select & remove (dots, lasso, zoom)") { vm.openMaskEditor() }
            if (l.maskFile != null) Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Manual cut is on", color = DkColors.TextDim, fontSize = 12.sp, modifier = Modifier.weight(1f))
                TextButton(onClick = { vm.clearManualMask() }) { Text("Remove manual cut", color = DkColors.Danger) }
            }
            vm.maskEditor?.let { (src, init) ->
                com.dk.videoeditor.ui.MaskEditor(
                    source = src, initialMask = init, title = "Select & remove",
                    autoMask = { b -> vm.autoCutForEditor(b) },
                    onCancel = { vm.closeMaskEditor() },
                    onDone = { m -> vm.saveManualMask(m) },
                )
            }
            Text("Quick touch-up: brush on the photo with your finger to erase or bring back parts:", color = DkColors.TextDim, fontSize = 12.sp)
            ChipRow {
                Chip("Erase", vm.maskMode == true) { vm.maskMode = true }
                Chip("Restore", vm.maskMode == false) { vm.maskMode = false }
                Chip("Move photo", vm.maskMode == null) { vm.maskMode = null }
            }
            DkSlider("Brush size", vm.maskSize * 1000, 5f..200f, onChange = { vm.maskSize = it / 1000f })
            Row {
                TextButton(onClick = { vm.updateSelected { it.copy(mask = it.mask.dropLast(1)) } }, enabled = l.mask.isNotEmpty()) { Text("Undo stroke", color = DkColors.Yellow) }
                TextButton(onClick = { vm.updateSelected { it.copy(mask = emptyList()) } }, enabled = l.mask.isNotEmpty()) { Text("Clear brush", color = DkColors.TextDim) }
            }
        }
        ThumbTool.PHOTO_OUTLINE -> ToolPanel("Outline · glow · shadow", done, mod) { OutlineControls(vm, l, photo = true) }
        ThumbTool.PHOTO_CROP -> ToolPanel("Crop", done, mod) { CropControls(vm, l) }
        ThumbTool.ARRANGE -> ToolPanel("Arrange", done, mod) { ArrangeControls(vm, l) }
        ThumbTool.SHAPE_STYLE -> ToolPanel("Shape style", done, mod) {
            Text("Fill", color = DkColors.TextDim, fontSize = 12.sp)
            ChipRow { PALETTE.forEach { c -> ColorDot(Color(c), l.fill == c, 26) { vm.updateSelected { it.copy(fill = c) } } } }
            Text("Gradient", color = DkColors.TextDim, fontSize = 12.sp)
            ChipRow {
                Chip("Off", l.fill2 == 0) { vm.updateSelected { it.copy(fill2 = 0) } }
                PALETTE.forEach { c -> ColorDot(Color(c), l.fill2 == c, 26) { vm.updateSelected { it.copy(fill2 = c) } } }
            }
            DkSlider("Border", l.strokeW * 1000, 0f..80f, onChange = { v -> vm.liveSelected { it.copy(strokeW = v / 1000f) } }, onEnd = { vm.endLive() })
            if (l.strokeW > 0f) ChipRow { PALETTE.forEach { c -> ColorDot(Color(c), l.stroke == c, 26) { vm.updateSelected { it.copy(stroke = c) } } } }
            DkSlider("Stretch (height)", l.aspect * 100, 5f..300f, onChange = { v -> vm.liveSelected { it.copy(aspect = v / 100f) } }, onEnd = { vm.endLive() })
            var label by remember(l.id) { mutableStateOf(l.label) }
            OutlinedTextField(label, { label = it; vm.liveSelected { x -> x.copy(label = it) } }, Modifier.fillMaxWidth(), label = { Text("Label on shape (e.g. NEW, SUBSCRIBE)") }, singleLine = true)
            LaunchedEffect(label) { kotlinx.coroutines.delay(600); vm.endLive() }
            OutlineControls(vm, l, photo = false)
        }
        ThumbTool.TEXT_EDIT -> ToolPanel("Edit text", done, mod) {
            var t by remember(l.id) { mutableStateOf(l.text?.text ?: "") }
            OutlinedTextField(
                t, { t = it; vm.liveText(it) }, Modifier.fillMaxWidth(), minLines = 2,
                label = { Text("Text (Hindi / English: switch your keyboard language)") },
            )
            LaunchedEffect(t) { kotlinx.coroutines.delay(600); vm.endLive() }
            ChipRow {
                listOf("SUBSCRIBE", "NEW", "PART 2", "OMG!", "TOP 10", "भाग 2", "ज़रूर देखें", "सच्चाई").forEach { q -> Chip(q, false) { t = q; vm.setText(q) } }
            }
        }
        ThumbTool.TEXT_PRESET -> ToolPanel("Text styles", done, mod, scroll = false) {
            if (st != null) PresetTab(st) { p -> vm.setStyle { s -> p.apply(s).copy(sizeSp = s.sizeSp) } }
        }
        ThumbTool.TEXT_FONT -> ToolPanel("Fonts (Hindi + English)", done, mod, scroll = false) {
            if (st != null) FontTab(st.fontId) { f -> vm.setStyle { it.copy(fontId = f) } }
        }
        ThumbTool.TEXT_COLOR -> ToolPanel("Text colour", done, mod) {
            if (st != null) ColorTab(st.color) { c -> vm.liveStyle { it.copy(color = c) } }
            LaunchedEffect(st?.color) { kotlinx.coroutines.delay(500); vm.endLive() }
        }
        ThumbTool.TEXT_STYLE -> ToolPanel("Text style", done, mod) {
            if (st == null) return@ToolPanel
            DkSlider("Size", st.sizeSp, 8f..200f, onChange = { v -> vm.liveStyle { it.copy(sizeSp = v) } }, onEnd = { vm.endLive() })
            ChipRow {
                Chip("Bold", st.bold) { vm.setStyle { it.copy(bold = !it.bold) } }
                Chip("Italic", st.italic) { vm.setStyle { it.copy(italic = !it.italic) } }
                Chip("CAPS", st.caps) { vm.setStyle { it.copy(caps = !it.caps) } }
                TextAlign.entries.forEach { a -> Chip(a.label, st.align == a) { vm.setStyle { it.copy(align = a) } } }
            }
            Text("Background behind text", color = DkColors.TextDim, fontSize = 12.sp)
            ChipRow { TextBg.entries.forEach { b -> Chip(b.label, st.bg == b) { vm.setStyle { it.copy(bg = b) } } } }
            if (st.bg != TextBg.NONE && st.bg != TextBg.GOLD && st.bg != TextBg.CHROME && st.bg != TextBg.LINES)
                ChipRow { PALETTE.forEach { c -> ColorDot(Color(c), st.bgColor == c, 26) { vm.setStyle { it.copy(bgColor = c) } } } }
            DkSlider("Outline", st.strokeWidth * 100f, 0f..25f, onChange = { v -> vm.liveStyle { it.copy(strokeWidth = v / 100f) } }, onEnd = { vm.endLive() })
            if (st.strokeWidth > 0f) ChipRow { PALETTE.forEach { c -> ColorDot(Color(c), st.strokeColor == c, 26) { vm.setStyle { it.copy(strokeColor = c) } } } }
            Text("Gradient (second colour)", color = DkColors.TextDim, fontSize = 12.sp)
            ChipRow {
                Chip("Off", st.gradientColor == 0) { vm.setStyle { it.copy(gradientColor = 0) } }
                PALETTE.forEach { c -> ColorDot(Color(c), st.gradientColor == c, 26) { vm.setStyle { it.copy(gradientColor = c) } } }
            }
            DkSlider("Letter spacing", st.letterSpacing * 100f, -5f..100f, onChange = { v -> vm.liveStyle { it.copy(letterSpacing = v / 100f) } }, onEnd = { vm.endLive() })
            DkSlider("Line height", st.lineHeight * 100f, 60f..250f, format = { "${it.toInt()}%" }, onChange = { v -> vm.liveStyle { it.copy(lineHeight = v / 100f) } }, onEnd = { vm.endLive() })
        }
        else -> {}
    }
}

@Composable
private fun AdjSlider(vm: ThumbViewModel, label: String, v: Float, range: ClosedFloatingPointRange<Float> = -100f..100f, f: (PhotoAdjust, Float) -> PhotoAdjust) {
    DkSlider(label, v, range, onChange = { x -> vm.liveSelected { it.copy(adjust = f(it.adjust, x)) } }, onEnd = { vm.endLive() })
}

@Composable
private fun OutlineControls(vm: ThumbViewModel, l: ThumbLayer, photo: Boolean) {
    val o = l.outline
    if (photo) {
        DkSlider("Border (sticker outline)", o.width * 1000, 0f..80f, onChange = { v -> vm.liveSelected { it.copy(outline = it.outline.copy(width = v / 1000f)) } }, onEnd = { vm.endLive() })
        ChipRow { PALETTE.forEach { c -> ColorDot(Color(c), o.color == c, 26) { vm.updateSelected { it.copy(outline = it.outline.copy(color = c)) } } } }
    }
    DkSlider("Glow", o.glow * 100, 0f..100f, onChange = { v -> vm.liveSelected { it.copy(outline = it.outline.copy(glow = v / 100f)) } }, onEnd = { vm.endLive() })
    if (o.glow > 0f) ChipRow { PALETTE.forEach { c -> ColorDot(Color(c), o.glowColor == c, 26) { vm.updateSelected { it.copy(outline = it.outline.copy(glowColor = c)) } } } }
    DkSlider("Shadow", o.shadow * 100, 0f..100f, onChange = { v -> vm.liveSelected { it.copy(outline = it.outline.copy(shadow = v / 100f)) } }, onEnd = { vm.endLive() })
    if (photo) DkSlider("Round corners", l.cornerRadius * 200, 0f..100f, onChange = { v -> vm.liveSelected { it.copy(cornerRadius = v / 200f) } }, onEnd = { vm.endLive() })
    if (photo && !l.removeBg && o.width > 0f) Text("Tip: turn on Remove BG to get the outline around the person.", color = DkColors.TextDim, fontSize = 11.sp)
}

@Composable
private fun CropControls(vm: ThumbViewModel, l: ThumbLayer) {
    val c = l.crop
    // aspect of the uncropped photo (height / width)
    val full = l.aspect * (c.right - c.left) / (c.bottom - c.top)
    fun apply(n: CropBox, live: Boolean) {
        val f: (ThumbLayer) -> ThumbLayer = { it.copy(crop = n, aspect = full * (n.bottom - n.top) / (n.right - n.left)) }
        if (live) vm.liveSelected(f) else vm.updateSelected(f)
    }
    fun ratio(r: Float) { // r = width / height of the crop
        val photoR = 1f / full
        val n = if (photoR > r) { val w = r / photoR; CropBox((1 - w) / 2, 0f, (1 + w) / 2, 1f) } else { val h = photoR / r; CropBox(0f, (1 - h) / 2, 1f, (1 + h) / 2) }
        apply(n, false)
    }
    ChipRow {
        Chip("Original", c.isFull) { apply(CropBox(), false) }
        Chip("1:1", false) { ratio(1f) }
        Chip("16:9", false) { ratio(16f / 9) }
        Chip("9:16", false) { ratio(9f / 16) }
        Chip("4:5", false) { ratio(4f / 5) }
        Chip("3:4", false) { ratio(3f / 4) }
    }
    DkSlider("Left", c.left * 100, 0f..90f, onChange = { v -> apply(c.copy(left = (v / 100f).coerceAtMost(c.right - 0.05f)), true) }, onEnd = { vm.endLive() })
    DkSlider("Right", c.right * 100, 10f..100f, onChange = { v -> apply(c.copy(right = (v / 100f).coerceAtLeast(c.left + 0.05f)), true) }, onEnd = { vm.endLive() })
    DkSlider("Top", c.top * 100, 0f..90f, onChange = { v -> apply(c.copy(top = (v / 100f).coerceAtMost(c.bottom - 0.05f)), true) }, onEnd = { vm.endLive() })
    DkSlider("Bottom", c.bottom * 100, 10f..100f, onChange = { v -> apply(c.copy(bottom = (v / 100f).coerceAtLeast(c.top + 0.05f)), true) }, onEnd = { vm.endLive() })
}

@Composable
private fun ArrangeControls(vm: ThumbViewModel, l: ThumbLayer) {
    DkSlider("Opacity", l.opacity * 100, 0f..100f, format = { "${it.toInt()}%" }, onChange = { v -> vm.liveSelected { it.copy(opacity = v / 100f) } }, onEnd = { vm.endLive() })
    DkSlider("Size", l.w * 100, 3f..(if (l.type == LayerType.TEXT) 600f else 400f), format = { "${it.toInt()}%" }, onChange = { v -> vm.liveSelected { it.copy(w = v / 100f) } }, onEnd = { vm.endLive() })
    DkSlider("Rotate", l.rotation, -180f..180f, format = { "${it.toInt()}°" }, onChange = { v -> vm.liveSelected { it.copy(rotation = v) } }, onEnd = { vm.endLive() })
    Text("Blend", color = DkColors.TextDim, fontSize = 12.sp)
    ChipRow { Blend.entries.forEach { b -> Chip(b.label, l.blend == b) { vm.updateSelected { it.copy(blend = b) } } } }
    ChipRow {
        Chip("Flip ↔", l.flipX) { vm.updateSelected { it.copy(flipX = !it.flipX) } }
        Chip("Flip ↕", l.flipY) { vm.updateSelected { it.copy(flipY = !it.flipY) } }
        Chip("Centre", false) { vm.updateSelected { it.copy(x = 0.5f, y = 0.5f) } }
        Chip(if (l.locked) "Unlock" else "Lock", l.locked) { vm.updateSelected { it.copy(locked = !it.locked) } }
        Chip("Hide", l.hidden) { vm.updateSelected { it.copy(hidden = !it.hidden) } }
    }
    ChipRow {
        Chip("To front", false) { vm.toFront(l.id) }
        Chip("Forward", false) { vm.move(l.id, 1) }
        Chip("Backward", false) { vm.move(l.id, -1) }
        Chip("To back", false) { vm.toBack(l.id) }
    }
}

@Composable
private fun TemplatesPanel(vm: ThumbViewModel) {
    val ratio = vm.project.ratio
    Text("Your photo is kept and placed into the design (background removed).", color = DkColors.TextDim, fontSize = 11.sp)
    Spacer(Modifier.height(6.dp))
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(ThumbTemplates.all, key = { it.name }) { t ->
            val img by produceState<ImageBitmap?>(null, t.name, vm.project.size) {
                value = withContext(Dispatchers.Default) {
                    val (bg, layers) = t.build(null, ratio)
                    vm.renderer.render(ThumbProject(size = vm.project.size, background = bg, layers = layers), 360).asImageBitmap()
                }
            }
            Column(Modifier.width(150.dp).clickable { vm.applyTemplate(t) }, horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.fillMaxWidth().aspectRatio(ratio.coerceIn(0.6f, 2f)).clip(RoundedCornerShape(8.dp)).background(DkColors.Panel3)) {
                    img?.let { Image(it, t.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                }
                Text(t.name, color = DkColors.Text, fontSize = 12.sp, maxLines = 1, modifier = Modifier.padding(top = 4.dp))
            }
        }
    }
}

@Composable
private fun BackgroundPanel(vm: ThumbViewModel, onPickBackground: () -> Unit) {
    val b = vm.project.background
    com.dk.videoeditor.ui.BackgroundPicker(
        onGallery = onPickBackground,
        onPick = { f -> vm.setBackgroundPhoto(f.uri.toString()) },
        onRemove = if (vm.hasBackgroundPhoto) ({ vm.removeBackgroundPhoto() }) else null,
        gridHeight = 220,
        outW = vm.project.w, outH = vm.project.h,
        onSolid = { c -> if (vm.hasBackgroundPhoto) vm.removeBackgroundPhoto(); vm.setBackground(b.copy(color = c, color2 = 0)) },
        onGradient = { cs, angle, radial ->
            if (vm.hasBackgroundPhoto) vm.removeBackgroundPhoto()
            vm.setBackground(b.copy(color = cs.first(), color2 = cs.getOrElse(1) { cs.first() }.let { if (it == 0) 1 else it }, angle = angle, radial = radial))
        },
        maxStops = 2,
    )
    Text("पैटर्न (ऊपर से)", color = DkColors.TextDim, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
    ChipRow { PATTERNS.forEach { (id, n) -> Chip(n, b.pattern == id) { vm.setBackground(b.copy(pattern = id)) } } }
    if (b.pattern != "none" && b.pattern != "vignette") ChipRow {
        listOf(0x22FFFFFF, 0x44FFFFFF, 0x22000000, 0x44000000, 0x55FFD60A, 0x5500E5FF, 0x55FF2D95).forEach { c ->
            ColorDot(Color(c.toInt() or 0xFF000000.toInt()).copy(alpha = 0.6f), b.patternColor == c, 26) { vm.setBackground(b.copy(patternColor = c)) }
        }
    }
}

@Composable
private fun LayersPanel(vm: ThumbViewModel) {
    val layers = vm.project.layers.asReversed()
    if (layers.isEmpty()) Text("No layers yet. Add a photo, PNG, text or shape.", color = DkColors.TextDim, fontSize = 13.sp)
    LazyColumn(Modifier.heightIn(max = 240.dp)) {
        items(layers, key = { it.id }) { l ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(if (l.id == vm.selectedId) DkColors.Panel3 else Color.Transparent)
                    .clickable { vm.select(l.id) }.padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    when (l.type) { LayerType.PHOTO -> Icons.Default.Image; LayerType.TEXT -> Icons.Default.TextFields; LayerType.SHAPE -> Icons.Default.Category; LayerType.DRAW -> Icons.Default.Brush },
                    null, tint = DkColors.TextDim, modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(l.name.ifBlank { l.type.name.lowercase() }, color = if (l.hidden) DkColors.TextDim else DkColors.Text, fontSize = 13.sp, maxLines = 1, modifier = Modifier.weight(1f))
                IconButton(onClick = { vm.updateLayer(l.id) { it.copy(hidden = !it.hidden) } }, Modifier.size(34.dp)) {
                    Icon(if (l.hidden) Icons.Default.VisibilityOff else Icons.Default.Visibility, "Hide", tint = DkColors.Text, modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = { vm.updateLayer(l.id) { it.copy(locked = !it.locked) } }, Modifier.size(34.dp)) {
                    Icon(if (l.locked) Icons.Default.Lock else Icons.Default.LockOpen, "Lock", tint = if (l.locked) DkColors.Yellow else DkColors.Text, modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = { vm.move(l.id, 1) }, Modifier.size(34.dp)) { Icon(Icons.Default.KeyboardArrowUp, "Up", tint = DkColors.Text) }
                IconButton(onClick = { vm.move(l.id, -1) }, Modifier.size(34.dp)) { Icon(Icons.Default.KeyboardArrowDown, "Down", tint = DkColors.Text) }
                IconButton(onClick = { vm.deleteLayer(l.id) }, Modifier.size(34.dp)) { Icon(Icons.Default.Delete, "Delete", tint = DkColors.Danger, modifier = Modifier.size(18.dp)) }
            }
        }
    }
}

@Composable
private fun ShapeGrid(onPick: (ShapeKind) -> Unit) {
    LazyVerticalGrid(GridCells.Adaptive(64.dp), Modifier.height(220.dp)) {
        items(ShapeKind.entries.toList(), key = { it.name }) { k ->
            Column(Modifier.padding(3.dp).clip(RoundedCornerShape(10.dp)).background(DkColors.Panel2).clickable { onPick(k) }.padding(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Canvas(Modifier.size(36.dp)) {
                    val a = ThumbShapes.defaultAspect(k)
                    val w = if (a <= 1f) size.width else size.height / a
                    val h = w * a
                    val path = ThumbShapes.path(k, w, h)
                    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFD60A.toInt() }
                    drawContext.canvas.nativeCanvas.apply { save(); translate((size.width - w) / 2, (size.height - h) / 2); drawPath(path, paint); restore() }
                }
                Text(k.label, color = DkColors.TextDim, fontSize = 10.sp, maxLines = 1)
            }
        }
    }
}

@Composable
private fun ExportPanel(vm: ThumbViewModel) {
    val ctx = LocalContext.current
    var fmt by remember { mutableStateOf(ExportFormat.PNG) }
    var q by remember { mutableFloatStateOf(98f) }
    val maxSc = vm.maxExportScale()
    var sc by remember { mutableIntStateOf(if (maxOf(vm.project.w, vm.project.h) <= 2000) minOf(2, maxSc) else 1) }
    val ow = vm.project.w * sc; val oh = vm.project.h * sc
    Text("${ow}×${oh} px · ${vm.project.size.label}", color = DkColors.Text, fontWeight = FontWeight.SemiBold)
    Text("Rendered fresh from your original photos at the chosen size: text, shapes and drawings are redrawn sharp, small photos are enlarged with bicubic + edge sharpening. No watermark.", color = DkColors.TextDim, fontSize = 12.sp)
    Text("Resolution", color = DkColors.TextDim, fontSize = 12.sp)
    ChipRow {
        (1..maxSc).forEach { k ->
            val label = when (k) { 1 -> "1× ${vm.project.w}×${vm.project.h}"; 2 -> "2× sharp zoom"; else -> "${k}× ${vm.project.w * k}×${vm.project.h * k}" }
            Chip(label, sc == k) { sc = k }
        }
    }
    if (sc > 1) Text("Tip: YouTube accepts thumbnails up to 2 MB. For upload use 1× JPG; for the best gallery zoom keep 2× PNG.", color = DkColors.TextDim, fontSize = 11.sp)
    ChipRow { ExportFormat.entries.forEach { f -> Chip(f.label, fmt == f) { fmt = f } } }
    Text(if (fmt == ExportFormat.PNG) "PNG is lossless: no compression blocks at any zoom." else "JPG: keep quality 95+ to avoid blocky artefacts.", color = DkColors.TextDim, fontSize = 11.sp)
    if (fmt == ExportFormat.JPG) DkSlider("JPG quality", q, 60f..100f, onChange = { q = it })
    OutlinedButton(onClick = { vm.export(ExportFormat.JPG, 100, scale = 1, fitBytes = 2_000_000) }, enabled = vm.busy == null, modifier = Modifier.fillMaxWidth()) {
        Text("YouTube upload: best JPG under 2 MB (${vm.project.w}×${vm.project.h})", color = DkColors.Text, fontSize = 12.sp)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        PrimaryButton(if (vm.busy != null) "Saving…" else "Save to gallery", Modifier.weight(1f), enabled = vm.busy == null) { vm.export(fmt, q.toInt(), scale = sc) }
        OutlinedButton(onClick = { vm.export(fmt, q.toInt(), share = true, context = ctx, scale = sc) }, enabled = vm.busy == null, modifier = Modifier.weight(1f)) { Text("Save & share", color = DkColors.Text) }
    }
    vm.lastExport?.let { Text("Last saved: Pictures/DK Thumbnails", color = DkColors.Yellow, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp)) }
}

/** Pick the exact frame of a video to use as the thumbnail photo. */
@Composable
fun FramePicker(vm: ThumbViewModel, uri: String, onDone: (Long?) -> Unit) {
    val dur = remember(uri) { vm.videoDurationMs(uri) }
    var ms by remember { mutableLongStateOf(dur / 3) }
    val frame by produceState<Bitmap?>(null, uri, ms / 100) {
        kotlinx.coroutines.delay(60)
        value = withContext(Dispatchers.IO) { vm.renderer.videoFrame(uri, ms, 640) }
    }
    AlertDialog(
        onDismissRequest = { onDone(null) }, containerColor = DkColors.Panel,
        title = { Text("Pick a frame", color = DkColors.Text) },
        text = {
            Column {
                Box(Modifier.fillMaxWidth().aspectRatio(16f / 9).clip(RoundedCornerShape(8.dp)).background(Color.Black), contentAlignment = Alignment.Center) {
                    frame?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) } ?: CircularProgressIndicator(color = DkColors.Yellow)
                }
                DkSlider("Time", ms / 1000f, 0f..(dur / 1000f).coerceAtLeast(0.1f), format = { com.dk.videoeditor.ui.formatTime((it * 1000).toLong()) }, onChange = { ms = (it * 1000).toLong() })
            }
        },
        confirmButton = { TextButton(onClick = { onDone(ms) }) { Text("Use this frame", color = DkColors.Yellow, fontWeight = FontWeight.Bold) } },
        dismissButton = { TextButton(onClick = { onDone(null) }) { Text("Cancel", color = DkColors.TextDim) } },
    )
}
