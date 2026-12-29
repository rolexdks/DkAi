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
        Panel.AUDIO_ADD -> AudioAddPanel(pickers, setPanel, close)
        Panel.MUSIC -> MusicPanel(vm, pickers, setPanel, close)
        Panel.TEXT -> TextPanel(vm) { onEditText(null); vm.removeEmptyTexts(); close() }
        Panel.VOICE -> VoicePanel(vm, close)
        Panel.CAPTIONS -> CaptionsPanel(vm, close) { setPanel(Panel.CAPTION_EDIT) }
        Panel.CAPTION_EDIT -> CaptionEditPanel(vm, close)
        Panel.DOODLE -> DoodlePanel(vm, doodle, close)
        Panel.ADJUST -> AdjustPanel(vm, close)
        Panel.FILTERS -> FiltersPanel(vm, close)
        Panel.SFX -> SfxPanel(vm, pickers, setPanel, close)
        Panel.CUTOUT_MENU -> CutoutMenu(vm, close, onBackground = { setPanel(Panel.BACKGROUND) }) { setPanel(Panel.CUTOUT_BRUSH) }
        Panel.BACKGROUND -> CutoutBackgroundPanel(vm, pickers, close)
        Panel.CUTOUT_BRUSH -> CutoutBrush(vm, close)
        Panel.STICKER -> StickerPanel(vm, pickers, close)
        Panel.AUDIO_EDIT -> AudioEditPanel(vm, close)
        Panel.CLIP_VOLUME -> ClipVolumePanel(vm, close)
        Panel.SPEED -> SpeedPanel(vm, close)
        Panel.EFFECTS -> EffectsPanel(vm, close)
        Panel.FX_LIBRARY -> EffectLibraryPanel(vm, onBokeh = { vm.addBokeh(); if (vm.selectedEffect() != null) { vm.fxReplaceId = null; setPanel(Panel.FX_EDIT) } }) { vm.fxReplaceId = null; close() }
        Panel.FX_EDIT -> EffectEditPanel(vm, close) { setPanel(Panel.FX_LIBRARY) }
        Panel.CROP -> if (vm.selectedOverlay() != null) OverlayCropPanel(vm, close) else CropPanel(vm, close)
        Panel.TRANSITION -> TransitionPanel(vm, close)
        Panel.TRANSFORM -> TransformPanel(vm, close)
        Panel.MASK -> if (vm.selectedOverlay() != null) OverlayMaskPanel(vm, close) else MaskPanel(vm, close)
        Panel.OPACITY -> OpacityPanel(vm, close)
        Panel.CLIP_ANIM -> ClipAnimPanel(vm, close)
        Panel.AUTO_MOTION -> AutoMotionPanel(vm, close)
        Panel.TEMPLATES -> TemplatePanel(vm, close)
        Panel.LUT -> LutPanel(vm, close)
        Panel.SLIP -> SlipPanel(vm, close)
        Panel.AUDIO_FX -> AudioFxPanel(vm, close)
        Panel.FADE_CLIP -> FadeClipPanel(vm, close)
        Panel.GREEN_SCREEN -> GreenScreenPanel(vm, close)
        Panel.PHOTO_DURATION -> PhotoDurationPanel(vm, close)
        Panel.EYE_CONTACT -> EyeContactPanel(vm, close)
        Panel.FACE_TRACK -> FaceTrackPanel(vm, close)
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
                    Chip("Edit lines (${vm.project.captions.segments.size})", false, onClick = onEdit)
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
    val cardFrame = frame ?: com.dk.videoeditor.ui.canvas.LocalPreviewSource.current
    fun apply(id: String, k: Float) {
        chosen = id
        if (adj != null) {
            val g = FilterPresets.byId(id).grade
            vm.updateAdjustment(adj.id) { it.copy(grade = com.dk.videoeditor.engine.opengl.LookGain.look(g, k)) }
        } else clip?.let { vm.applyFilter(it.id, id, k, toAll) }
    }
    ToolPanel("फ़िल्टर", onDone) {
        if (adj == null) ToggleRow("सभी क्लिप पर लगाएँ", toAll) { toAll = it; if (it) apply(chosen, intensity) }
        com.dk.videoeditor.ui.FilterGallery(cardFrame, chosen) { id -> apply(id, intensity) }
        if (chosen != "none") DkSlider("तीव्रता (Intensity)", intensity * 100, 0f..100f, onChange = { intensity = it / 100f }, onEnd = { apply(chosen, intensity) })
    }
}

// ------------------------------------------------------------------ cutout
@Composable
fun CutoutMenu(vm: EditorViewModel, onDone: () -> Unit, onBackground: () -> Unit = {}, onCustom: () -> Unit) {
    ToolPanel("Cutout", onDone) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            val hd = com.dk.videoeditor.engine.cutout.HdSegmenter.isReady
            CutCard(Modifier.weight(1f), Icons.Default.AutoAwesome, if (hd) "Auto HD" else "Auto", if (hd) "HD AI: perfect edges & hair" else "AI finds the person/subject") { vm.cutout(null); onDone() }
            CutCard(Modifier.weight(1f), Icons.Default.Brush, "Custom", "Dots, lasso & zoom - select and remove") { onCustom() }
        }
        Row(Modifier.fillMaxWidth().padding(top = 10.dp)) {
            CutCard(Modifier.weight(1f), Icons.Default.Landscape, "बैकग्राउंड लगाएँ", "कटआउट के पीछे 100+ बैकग्राउंड या गैलरी से अपनी फ़ोटो") { onBackground() }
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
    val f = frame
    if (f == null) {
        Dialog(onDismissRequest = onDone) { CircularProgressIndicator(color = DkColors.Yellow) }
        return
    }
    MaskEditor(
        source = f, initialMask = null, title = "Select & remove",
        autoMask = { b -> vm.autoCutBitmap(b) },
        onCancel = onDone,
        onDone = { mask -> vm.cutout(mask); onDone() },
    )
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

// ------------------------------------------------------------------ background behind a cut-out
@Composable
fun CutoutBackgroundPanel(vm: EditorViewModel, pickers: Pickers, onDone: () -> Unit) {
    ToolPanel("बैकग्राउंड", onDone) {
        val cut = vm.cutoutForBackground()
        Text(
            if (cut == null) "अभी कोई कटआउट नहीं है: चुना हुआ बैकग्राउंड / एनिमेटेड इंट्रो सीधे वीडियो में जुड़ जाएगा (लोगो इंट्रो के लिए)। व्यक्ति के पीछे लगाने के लिए पहले Cutout → Auto करें।"
            else "कटआउट (व्यक्ति / चीज़) के पीछे लगेगा। एनिमेटेड वीडियो लूप में चलता रहेगा।",
            color = if (cut == null) DkColors.Yellow else DkColors.TextDim, fontSize = 12.sp, modifier = Modifier.padding(bottom = 6.dp),
        )
        val (w, h) = vm.project.settings.outputSize()
        com.dk.videoeditor.ui.BackgroundPicker(
            onGallery = pickers.background,
            onGalleryVideo = pickers.backgroundVideo,
            allowVideo = true,
            outW = w, outH = h,
            onPick = { f -> vm.setCutoutBackground(f.uri.toString(), f.width, f.height, f.durationMs) },
            onRemove = if (vm.hasCutoutBackground()) ({ vm.removeCutoutBackground() }) else null,
            gridHeight = 250,
        )
    }
}
