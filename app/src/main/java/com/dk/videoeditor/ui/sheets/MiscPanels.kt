package com.dk.videoeditor.ui.sheets

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.dk.videoeditor.editor.EditorViewModel
import com.dk.videoeditor.engine.captions.CaptionSource
import com.dk.videoeditor.engine.captions.SpokenLanguage
import com.dk.videoeditor.engine.opengl.FilterPresets
import com.dk.videoeditor.model.*
import com.dk.videoeditor.ui.*
import com.dk.videoeditor.ui.canvas.DoodleState
import com.dk.videoeditor.ui.theme.DkColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun PanelHost(vm: EditorViewModel, panel: Panel, setPanel: (Panel) -> Unit, pickers: Pickers, doodle: DoodleState, onEditText: (String?) -> Unit) {
    val close = { setPanel(Panel.NONE) }
    when (panel) {
        Panel.NONE -> {}
        Panel.AUDIO_ADD -> AudioAddPanel(pickers, close)
        Panel.TEXT -> TextPanel(vm) { onEditText(null); vm.removeEmptyTexts(); close() }
        Panel.VOICE -> VoicePanel(vm, close)
        Panel.CAPTIONS -> CaptionsPanel(vm, close) { setPanel(Panel.CAPTION_EDIT) }
        Panel.CAPTION_EDIT -> CaptionEditPanel(vm, close)
        Panel.DOODLE -> DoodlePanel(vm, doodle, close)
        Panel.ADJUST -> AdjustPanel(vm, close)
        Panel.FILTERS -> FiltersPanel(vm, close)
        Panel.SFX -> SfxPanel(vm, pickers, close)
        Panel.CUTOUT_MENU -> CutoutMenu(vm, close) { setPanel(Panel.CUTOUT_BRUSH) }
        Panel.CUTOUT_BRUSH -> CutoutBrush(vm, close)
        Panel.STICKER -> StickerPanel(vm, pickers, close)
        Panel.AUDIO_EDIT -> AudioEditPanel(vm, close)
        Panel.CLIP_VOLUME -> ClipVolumePanel(vm, close)
        Panel.SPEED -> SpeedPanel(vm, close)
        Panel.EFFECTS -> EffectsPanel(vm, close)
        Panel.CROP -> CropPanel(vm, close)
        Panel.TRANSITION -> TransitionPanel(vm, close)
        Panel.TRANSFORM -> TransformPanel(vm, close)
        Panel.MASK -> MaskPanel(vm, close)
        Panel.OPACITY -> OpacityPanel(vm, close)
        Panel.AUTO_MOTION -> AutoMotionPanel(vm, close)
        Panel.SLIP -> SlipPanel(vm, close)
        Panel.AUDIO_FX -> AudioFxPanel(vm, close)
        Panel.FADE_CLIP -> FadeClipPanel(vm, close)
        Panel.GREEN_SCREEN -> GreenScreenPanel(vm, close)
        Panel.PHOTO_DURATION -> PhotoDurationPanel(vm, close)
    }
}

// ------------------------------------------------------------------ captions
@Composable
fun CaptionsPanel(vm: EditorViewModel, onDone: () -> Unit, onEdit: () -> Unit) {
    var source by remember { mutableStateOf(if (vm.project.audio.any { it.isVoiceover }) CaptionSource.VOICEOVER else CaptionSource.VIDEO) }
    var lang by remember { mutableStateOf(SpokenLanguage.AUTO) }
    var style by remember { mutableStateOf(vm.project.captions.style) }
    val has = vm.project.captions.segments.isNotEmpty()
    ToolPanel("Captions", onDone) {
        Column(Modifier.heightIn(max = 300.dp).verticalScroll(rememberScrollState())) {
            Text("Generate from", color = DkColors.TextDim, fontSize = 12.sp)
            ChipRow { CaptionSource.entries.forEach { s -> Chip(s.label, source == s) { source = s } } }
            Text("Spoken language", color = DkColors.TextDim, fontSize = 12.sp)
            ChipRow { SpokenLanguage.entries.forEach { l -> Chip(l.label, lang == l) { lang = l } } }
            Text("Styles", color = DkColors.TextDim, fontSize = 12.sp)
            ChipRow { CaptionStyle.entries.forEach { s -> Chip(s.label, style == s) { style = s; if (has) vm.setCaptionStyle(s) } } }
            if (has) {
                Text("Transcription", color = DkColors.TextDim, fontSize = 12.sp)
                ChipRow {
                    Chip("Edit lines (${vm.project.captions.segments.size})", false, onEdit)
                    Chip("Add line at playhead", false) { vm.addCaptionAtPlayhead(); onEdit() }
                }
                DkSlider("Position", vm.project.captions.y * 100, 10f..95f, onChange = {
                    vm.live(vm.project.copy(captions = vm.project.captions.copy(y = it / 100f)))
                }, onEnd = { vm.endLive() })
            }
            Spacer(Modifier.height(6.dp))
            PrimaryButton(if (has) "Generate captions again" else "Generate captions") { vm.generateCaptions(source, lang, style) }
            Text("Runs on this phone. Best on Android 13+ with the offline speech pack for your language installed.", color = DkColors.TextDim, fontSize = 11.sp)
        }
    }
}


@Composable
fun CaptionEditPanel(vm: EditorViewModel, onDone: () -> Unit) {
    val segs = vm.project.captions.segments
    ToolPanel("Edit captions", { vm.endLive(); onDone() }) {
        LazyColumn(Modifier.heightIn(max = 280.dp)) {
            items(segs, key = { it.id }) { s ->
                Row(Modifier.fillMaxWidth().padding(vertical = 3.dp).background(DkColors.Panel2, RoundedCornerShape(10.dp)).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(formatTime(s.startMs), color = DkColors.Yellow, fontSize = 11.sp, modifier = Modifier.width(44.dp).clickable { vm.preview.seekTo(s.startMs) })
                    var txt by remember(s.id) { mutableStateOf(s.text) }
                    BasicTextField(txt, { txt = it; vm.editCaption(s.id, it) }, textStyle = androidx.compose.ui.text.TextStyle(color = DkColors.Text, fontSize = 14.sp),
                        cursorBrush = SolidColor(DkColors.Yellow), modifier = Modifier.weight(1f))
                    IconButton(onClick = { vm.endLive(); vm.deleteCaption(s.id) }) { Icon(Icons.Default.Delete, "Delete", tint = DkColors.TextDim) }
                }
            }
        }
        TextButton(onClick = { vm.endLive(); vm.addCaptionAtPlayhead() }) { Text("+ Add line at playhead", color = DkColors.Yellow) }
    }
}

// ------------------------------------------------------------------ doodle
@Composable
fun DoodlePanel(vm: EditorViewModel, d: DoodleState, onDone: () -> Unit) {
    ToolPanel("Doodle", {
        if (d.strokes.isNotEmpty()) vm.addDoodle(d.strokes.toList())
        d.strokes.clear(); onDone()
    }, onClose = { d.strokes.clear(); onDone() }) {
        Text("Draw on the preview.", color = DkColors.TextDim, fontSize = 12.sp)
        ChipRow {
            Chip("Brush", !d.eraser) { d.eraser = false }
            Chip("Eraser", d.eraser) { d.eraser = true }
            Chip("Undo stroke", false) { if (d.strokes.isNotEmpty()) d.strokes.removeAt(d.strokes.lastIndex) }
            Chip("Clear", false) { d.strokes.clear() }
        }
        Row(Modifier.horizontalScroll(rememberScrollState())) { PALETTE.forEach { c -> ColorDot(Color(c), d.color == c && !d.eraser, 28) { d.color = c; d.eraser = false } } }
        DkSlider("Size", d.width * 1000, 2f..60f, onChange = { d.width = it / 1000f })
    }
}

// ------------------------------------------------------------------ filters
@Composable
fun FiltersPanel(vm: EditorViewModel, onDone: () -> Unit) {
    val adj = vm.selectedAdjustment()
    val clip = vm.selectedClip() ?: vm.project.clipAt(vm.playhead)?.let { vm.project.clips[it.first] }
    var toAll by remember { mutableStateOf(false) }
    var chosen by remember(clip?.id, adj?.id) { mutableStateOf(clip?.filterId ?: "none") }
    var intensity by remember(clip?.id) { mutableFloatStateOf(clip?.filterIntensity ?: 1f) }
    if (clip == null && adj == null) { ToolPanel("Filters", onDone) { Text("Add a video first", color = DkColors.TextDim) }; return }
    val frame by produceState<ImageBitmap?>(null, clip?.id) {
        value = clip?.let { c -> vm.thumbs.get(c.uri, c.trimStartMs, 200)?.asImageBitmap() }
    }
    fun apply(id: String, k: Float) {
        chosen = id
        if (adj != null) {
            val g = FilterPresets.byId(id).grade
            vm.updateAdjustment(adj.id) { it.copy(grade = ColorGrade().combine(g, k)) }
        } else clip?.let { vm.applyFilter(it.id, id, k, toAll) }
    }
    ToolPanel("Filters", onDone) {
        if (adj == null) ToggleRow("Apply filter to all clips", toAll) { toAll = it; if (it) apply(chosen, intensity) }
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            FilterPresets.all.forEach { f ->
                val sel = f.id == chosen
                Column(Modifier.padding(end = 8.dp).width(66.dp).clickable { apply(f.id, intensity) }, horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.size(64.dp, 80.dp).clip(RoundedCornerShape(10.dp)).border(2.dp, if (sel) DkColors.Yellow else Color.Transparent, RoundedCornerShape(10.dp))) {
                        frame?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, colorFilter = previewFilter(f.grade)) }
                            ?: Box(Modifier.fillMaxSize().background(DkColors.Panel3))
                    }
                    Text(f.name, color = if (sel) DkColors.Yellow else DkColors.Text, fontSize = 11.sp, maxLines = 1)
                }
            }
        }
        if (chosen != "none") DkSlider("Intensity", intensity * 100, 0f..100f, onChange = { intensity = it / 100f }, onEnd = { apply(chosen, intensity) })
    }
}

/** Fast CPU approximation of a grade for the small filter cards (the real preview uses the GPU shader). */
private fun previewFilter(g: ColorGrade): ColorFilter? {
    if (g.isIdentity) return null
    val m = android.graphics.ColorMatrix()
    val sat = android.graphics.ColorMatrix().apply { setSaturation(1f + g.saturation / 100f) }
    m.postConcat(sat)
    val c = 1f + g.contrast / 100f
    val b = (g.brightness + g.exposure * 0.6f) * 1.2f + (1 - c) * 128f
    val t = g.temperature / 100f * 25f
    m.postConcat(android.graphics.ColorMatrix(floatArrayOf(
        c, 0f, 0f, 0f, b + t,
        0f, c, 0f, 0f, b + g.tint / 100f * -10f,
        0f, 0f, c, 0f, b - t,
        0f, 0f, 0f, 1f, 0f,
    )))
    return ColorFilter.colorMatrix(ColorMatrix(m.array))
}

// ------------------------------------------------------------------ cutout
@Composable
fun CutoutMenu(vm: EditorViewModel, onDone: () -> Unit, onCustom: () -> Unit) {
    ToolPanel("Cutout", onDone) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            val hd = com.dk.videoeditor.engine.cutout.HdSegmenter.isReady
            CutCard(Modifier.weight(1f), Icons.Default.AutoAwesome, if (hd) "Auto HD" else "Auto", if (hd) "HD AI: perfect edges & hair" else "AI finds the person/subject") { vm.cutout(null); onDone() }
            CutCard(Modifier.weight(1f), Icons.Default.Brush, "Custom", "Paint what to keep") { onCustom() }
        }
        com.dk.videoeditor.ui.HdModelCard(Modifier.padding(top = 10.dp))
        if (com.dk.videoeditor.engine.cutout.HdSegmenter.isReady && vm.selectedClip() != null)
            TextButton(onClick = { vm.cutout(null, hd = false); onDone() }) { Text("Quick auto (faster for long videos, basic edges)", color = DkColors.TextDim, fontSize = 12.sp) }
        Text("Works on this phone. The cut-out appears as a new layer on top (\"Cutting out...\"). HD on videos takes longer: every frame goes through the big model.", color = DkColors.TextDim, fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp))
    }
}

@Composable
private fun CutCard(modifier: Modifier, icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, sub: String, onClick: () -> Unit) {
    Column(modifier.clip(RoundedCornerShape(14.dp)).background(DkColors.Panel2).clickable(onClick = onClick).padding(14.dp)) {
        Icon(icon, null, tint = DkColors.Yellow)
        Text(title, color = DkColors.Text, fontWeight = FontWeight.SemiBold)
        Text(sub, color = DkColors.TextDim, fontSize = 11.sp)
    }
}

@Composable
fun CutoutBrush(vm: EditorViewModel, onDone: () -> Unit) {
    val frame by produceState<Bitmap?>(null) { value = withContext(Dispatchers.IO) { vm.cutoutCanvasFrame() } }
    val strokes = remember { mutableStateListOf<Pair<List<Offset>, Boolean>>() } // normalised points, eraser
    var current by remember { mutableStateOf<List<Offset>>(emptyList()) }
    var erase by remember { mutableStateOf(false) }
    var brush by remember { mutableFloatStateOf(0.06f) }
    Dialog(onDismissRequest = onDone, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().background(Color.Black).systemBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onDone) { Icon(Icons.Default.Close, "Close", tint = Color.White) }
                Text("Paint the area to keep", color = Color.White, modifier = Modifier.weight(1f))
                IconButton(onClick = {
                    val f = frame ?: return@IconButton
                    val mask = Bitmap.createBitmap(f.width, f.height, Bitmap.Config.ARGB_8888)
                    val c = android.graphics.Canvas(mask)
                    strokes.forEach { (pts, er) ->
                        val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                            style = android.graphics.Paint.Style.STROKE; strokeWidth = brush * f.width; strokeCap = android.graphics.Paint.Cap.ROUND; strokeJoin = android.graphics.Paint.Join.ROUND
                            color = android.graphics.Color.WHITE
                            if (er) xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.CLEAR)
                        }
                        val path = android.graphics.Path()
                        pts.forEachIndexed { i, o -> if (i == 0) path.moveTo(o.x * f.width, o.y * f.height) else path.lineTo(o.x * f.width, o.y * f.height) }
                        if (pts.size == 1) path.lineTo(pts[0].x * f.width + 1, pts[0].y * f.height)
                        c.drawPath(path, p)
                    }
                    if (strokes.isEmpty()) { vm.toast("Paint over the subject first"); return@IconButton }
                    vm.cutout(mask); onDone()
                }) { Icon(Icons.Default.Check, "Done", tint = DkColors.Yellow) }
            }
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                val f = frame
                if (f == null) CircularProgressIndicator(color = DkColors.Yellow)
                else Box(Modifier.aspectRatio(f.width.toFloat() / f.height)) {
                    Image(f.asImageBitmap(), null, Modifier.fillMaxSize())
                    Canvas(Modifier.fillMaxSize().pointerInput(erase, brush) {
                        awaitEachGesture {
                            val d = awaitFirstDown()
                            val pts = arrayListOf(Offset(d.position.x / size.width, d.position.y / size.height))
                            current = pts.toList()
                            do {
                                val e = awaitPointerEvent()
                                e.changes.firstOrNull()?.let { ch -> if (ch.positionChanged()) { pts += Offset(ch.position.x / size.width, ch.position.y / size.height); current = pts.toList(); ch.consume() } }
                            } while (e.changes.any { it.pressed })
                            strokes += pts.toList() to erase
                            current = emptyList()
                        }
                    }) {
                        val layer = (strokes + listOfNotNull(current.takeIf { it.isNotEmpty() }?.let { it to erase }))
                        drawIntoCanvas { cv ->
                            cv.saveLayer(androidx.compose.ui.geometry.Rect(0f, 0f, size.width, size.height), Paint())
                            layer.forEach { (pts, er) ->
                                val path = Path()
                                pts.forEachIndexed { i, o -> if (i == 0) path.moveTo(o.x * size.width, o.y * size.height) else path.lineTo(o.x * size.width, o.y * size.height) }
                                if (pts.size == 1) path.lineTo(pts[0].x * size.width + 1, pts[0].y * size.height)
                                drawPath(path, if (er) Color.Transparent else Color(0x99FF2D55), style = Stroke(brush * size.width, cap = StrokeCap.Round, join = StrokeJoin.Round),
                                    blendMode = if (er) BlendMode.Clear else BlendMode.SrcOver)
                            }
                            cv.restore()
                        }
                    }
                }
            }
            Column(Modifier.fillMaxWidth().background(DkColors.Panel).padding(14.dp)) {
                ChipRow {
                    Chip("Brush", !erase) { erase = false }
                    Chip("Eraser", erase) { erase = true }
                    Chip("Undo", false) { if (strokes.isNotEmpty()) strokes.removeAt(strokes.lastIndex) }
                    Chip("Clear", false) { strokes.clear() }
                }
                DkSlider("Brush size", brush * 100, 1f..20f, onChange = { brush = it / 100f })
            }
        }
    }
}

// ------------------------------------------------------------------ stickers
private val EMOJI = mapOf(
    "Smileys" to listOf("😀", "😂", "🤣", "😍", "😎", "🥳", "😭", "😡", "🤯", "😴", "🤔", "😇", "🥺", "😜", "🤩", "😱"),
    "Love" to listOf("❤️", "🧡", "💛", "💚", "💙", "💜", "🖤", "💖", "💕", "💔", "💋", "🌹"),
    "Hands" to listOf("👍", "👎", "👏", "🙏", "✌️", "🤞", "👌", "💪", "🤝", "👋", "🫶", "☝️"),
    "Fun" to listOf("🔥", "✨", "⭐", "🎉", "🎂", "🎁", "💯", "⚡", "🌈", "☀️", "🌙", "❄️", "🎵", "📸", "🎬", "🏆"),
    "India" to listOf("🇮🇳", "🪔", "🙏", "🛕", "🏏", "🍛", "☕", "🪁", "🐘", "🦚", "🌺", "🥭"),
)

@Composable
fun StickerPanel(vm: EditorViewModel, pickers: Pickers, onDone: () -> Unit) {
    var cat by remember { mutableStateOf(EMOJI.keys.first()) }
    ToolPanel("Sticker", onDone) {
        ChipRow {
            EMOJI.keys.forEach { c -> Chip(c, cat == c) { cat = c } }
            Chip("+ PNG from phone", false) { pickers.sticker(); onDone() }
        }
        LazyVerticalGrid(GridCells.Adaptive(52.dp), Modifier.heightIn(max = 220.dp)) {
            items(EMOJI[cat]!!) { e ->
                Box(Modifier.padding(4.dp).size(48.dp).clip(RoundedCornerShape(10.dp)).background(DkColors.Panel2).clickable { vm.addEmojiSticker(e); onDone() }, contentAlignment = Alignment.Center) {
                    Text(e, fontSize = 26.sp)
                }
            }
        }
    }
}
