package com.dk.videoeditor.ui

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForwardIos
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.dk.videoeditor.editor.EditorViewModel
import com.dk.videoeditor.model.*
import com.dk.videoeditor.model.Selection
import com.dk.videoeditor.ui.canvas.DoodleState
import com.dk.videoeditor.ui.canvas.PreviewCanvas
import com.dk.videoeditor.ui.sheets.*
import com.dk.videoeditor.ui.theme.DkColors
import com.dk.videoeditor.ui.timeline.Timeline

enum class Panel {
    NONE, AUDIO_ADD, TEXT, VOICE, CAPTIONS, CAPTION_EDIT, DOODLE, ADJUST, FILTERS, SFX, CUTOUT_MENU, CUTOUT_BRUSH, STICKER,
    AUDIO_EDIT, CLIP_VOLUME, SPEED, EFFECTS, CROP, TRANSFORM, MASK, OPACITY, SLIP, AUDIO_FX, FADE_CLIP, GREEN_SCREEN, PHOTO_DURATION, TRANSITION, AUTO_MOTION, FX_LIBRARY, FX_EDIT, BACKGROUND, EYE_CONTACT, FACE_TRACK, TEMPLATES, LUT, MUSIC, CLIP_ANIM,
}

/** Activity-result launchers bundled so panels can open the system pickers. */
class Pickers(
    val media: () -> Unit,
    val overlay: () -> Unit,
    val audio: () -> Unit,
    val videoForAudio: () -> Unit,
    val sfx: () -> Unit,
    val sticker: () -> Unit,
    val replaceClip: () -> Unit,
    val replaceAudio: () -> Unit,
    /** gallery picture as the background behind a cut-out */
    val background: () -> Unit = {},
    /** gallery video (animated background) */
    val backgroundVideo: () -> Unit = {},
)

fun persist(ctx: android.content.Context, uri: Uri) {
    try { ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Throwable) {}
}

@Composable
fun EditorScreen(vm: EditorViewModel, initialPanel: Panel = Panel.NONE) {
    val ctx = LocalContext.current
    // keep the phone screen on while the video plays (and during export / AI work) so it never dims or locks
    val playingNow by vm.preview.playing.collectAsState()
    val hostView = androidx.compose.ui.platform.LocalView.current
    val keepOn = playingNow || vm.busy != null
    DisposableEffect(keepOn) {
        hostView.keepScreenOn = keepOn
        onDispose { hostView.keepScreenOn = false }
    }
    var panel by remember { mutableStateOf(initialPanel) }
    // big lists (transitions, cinematic text, effects) can open over the whole lower screen
    var panelExpanded by remember { mutableStateOf(false) }
    LaunchedEffect(panel) { if (panel == Panel.NONE) panelExpanded = false }
    var fullscreen by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var editingTextId by remember { mutableStateOf<String?>(null) }
    val doodle = remember { DoodleState() }

    LaunchedEffect(Unit) { vm.toast.collect { Toast.makeText(ctx, it, Toast.LENGTH_SHORT).show() } }
    if (vm.optimizeAsk.isNotEmpty()) OptimizeDialog(vm)

    // ---- pickers (all local storage, no network)
    val pickMedia = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(50)) { list ->
        if (list.isNotEmpty()) { list.forEach { persist(ctx, it) }; vm.addMainMedia(list) }
    }
    val pickBackground = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { u -> u?.let { vm.setCutoutBackgroundFromGallery(it) } }
    val pickBackgroundVideo = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { u -> u?.let { vm.setCutoutBackgroundVideoFromGallery(it) } }
    val pickOverlay = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { u -> u?.let { persist(ctx, it); vm.addOverlay(it) } }
    val pickAudio = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> u?.let { persist(ctx, it); vm.addAudioFile(it) } }
    val pickVideoAudio = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> u?.let { persist(ctx, it); vm.addAudioFile(it, extractedFromVideo = true) } }
    val pickSfx = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> u?.let { persist(ctx, it); vm.addSfxFile(it) } }
    val pickSticker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> u?.let { persist(ctx, it); vm.addImageSticker(it) } }
    val pickReplace = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { u -> u?.let { persist(ctx, it); vm.replaceClip(it) } }
    val pickReplaceAudio = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> u?.let { persist(ctx, it); vm.replaceAudio(it) } }
    val pickers = remember {
        Pickers(
            media = { pickMedia.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) },
            overlay = { pickOverlay.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) },
            audio = { pickAudio.launch(arrayOf("audio/*")) },
            videoForAudio = { pickVideoAudio.launch(arrayOf("video/*")) },
            sfx = { pickSfx.launch(arrayOf("audio/*")) },
            sticker = { pickSticker.launch(arrayOf("image/png", "image/webp", "image/*")) },
            replaceClip = { pickReplace.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) },
            replaceAudio = { pickReplaceAudio.launch(arrayOf("audio/*", "video/*")) },
            background = { pickBackground.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
            backgroundVideo = { pickBackgroundVideo.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)) },
        )
    }

    // close panels that no longer match the selection (e.g. after delete/undo)
    LaunchedEffect(vm.selection) {
        val s = vm.selection
        val needsClip = panel in setOf(Panel.CLIP_VOLUME, Panel.SPEED, Panel.EFFECTS, Panel.CROP, Panel.MASK, Panel.SLIP, Panel.AUDIO_FX, Panel.FADE_CLIP, Panel.GREEN_SCREEN, Panel.PHOTO_DURATION)
        if (needsClip && s !is Selection.Clip && s !is Selection.Overlay && s !is Selection.Audio) panel = Panel.NONE
        if (panel == Panel.AUDIO_EDIT && s !is Selection.Audio) panel = Panel.NONE
        if (panel == Panel.TEXT && s !is Selection.Text) { panel = Panel.NONE; editingTextId = null; vm.removeEmptyTexts() }
        // tap an effect on the timeline: its settings (strength, duration…) open straight away
        if (s is Selection.Adjustment && vm.selectedEffect() != null && panel == Panel.NONE) panel = Panel.FX_EDIT
        if (panel == Panel.FX_EDIT && vm.selectedEffect() == null) panel = Panel.NONE
    }

    BackHandler {
        when {
            fullscreen -> fullscreen = false
            panel != Panel.NONE -> { if (panel == Panel.TEXT) { editingTextId = null; vm.removeEmptyTexts() }; panel = Panel.NONE }
            vm.selection != Selection.None -> vm.selection = Selection.None
            else -> vm.closeEditor()
        }
    }

    val openPanel: (Panel) -> Unit = { panel = it; if (it == Panel.TEXT) editingTextId = vm.selectedText()?.id }
    val preview: @Composable (Modifier) -> Unit = { m ->
        Box(m) {
            PreviewCanvas(vm, Modifier.fillMaxSize(), null, if (panel == Panel.DOODLE) doodle else null)
            if (editingTextId != null) OnCanvasTextField(vm, editingTextId!!) { editingTextId = null }
        }
    }
    val chevron: @Composable () -> Unit = {
        Box(Modifier.fillMaxWidth().height(22.dp), contentAlignment = Alignment.Center) {
            Icon(
                if (fullscreen) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown, "Fullscreen", tint = DkColors.TextDim,
                modifier = Modifier.size(26.dp).clip(RoundedCornerShape(13.dp)).clickable { fullscreen = !fullscreen },
            )
        }
    }
    val panelOpen = panel != Panel.NONE
    val panelContent: @Composable (Modifier) -> Unit = { m ->
        Box(m.background(DkColors.Panel)) {
            androidx.compose.runtime.CompositionLocalProvider(LocalPanelExpand provides (panelExpanded to { panelExpanded = !panelExpanded })) {
                PanelHost(vm, panel, { panel = it }, pickers, doodle, onEditText = { editingTextId = it })
            }
        }
    }
    val toolbar: @Composable () -> Unit = {
        if (vm.selection == Selection.None) MainToolbar(vm, pickers, openPanel) else ContextToolbar(vm, pickers, openPanel)
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(DkColors.Bg).systemBarsPadding().imePadding()) {
        val landscape = maxWidth > maxHeight
        val h = maxHeight
        val w = maxWidth
        when {
            fullscreen -> Column(Modifier.fillMaxSize()) {
                preview(Modifier.weight(1f).fillMaxWidth())
                chevron()
                PlaybackRow(vm)
            }
            // Landscape + tool open: video on the left, the full tool panel on the right.
            landscape && panelOpen && panel != Panel.SLIP -> Column(Modifier.fillMaxSize()) {
                TopBar(vm, compact = true, onNext = { showSettings = true })
                Row(Modifier.weight(1f).fillMaxWidth()) {
                    Column(Modifier.weight(1f).fillMaxHeight()) {
                        preview(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 4.dp))
                        PlaybackRow(vm)
                    }
                    panelContent(Modifier.weight(1f).fillMaxHeight())
                }
            }
            // Portrait and landscape: video on top (as big as possible), timeline below (~42%), scrolls.
            else -> Column(Modifier.fillMaxSize()) {
                TopBar(vm, compact = landscape, onNext = { showSettings = true })
                preview(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 2.dp))
                if (!landscape) chevron()
                PlaybackRow(vm, onFullscreen = if (landscape) ({ fullscreen = true }) else null)
                val big = panel == Panel.TRANSITION || panel == Panel.FX_LIBRARY || panel == Panel.TEXT || panel == Panel.FILTERS || panel == Panel.BACKGROUND || panel == Panel.EYE_CONTACT || panel == Panel.FACE_TRACK || panel == Panel.TEMPLATES || panel == Panel.LUT
                // phones: the video keeps the exact same height when a tool opens; the tool takes the timeline's place
                val phone = !landscape && w < 600.dp
                val bottomH = if (panelOpen && panelExpanded) h * 0.86f
                    else if (phone) h * 0.40f
                    else if (panelOpen) h * (if (landscape) 0.5f else if (big) 0.66f else if (panel == Panel.ADJUST || panel == Panel.CROP) 0.60f else 0.46f)
                    else h * (if (landscape) 0.45f else 0.40f)
                Column(Modifier.fillMaxWidth().height(bottomH)) {
                    if (panelOpen) {
                        // tool panel replaces the timeline (Slip keeps a small timeline to see the clip)
                        if (panel == Panel.SLIP) Timeline(vm, onAddAudio = { panel = Panel.AUDIO_ADD }, onAddClip = pickers.media, onTransition = { vm.transitionCut = it; panel = Panel.TRANSITION }, modifier = Modifier.weight(0.45f))
                        panelContent(Modifier.weight(1f).fillMaxWidth())
                    } else {
                        Timeline(vm, onAddAudio = { panel = Panel.AUDIO_ADD }, onAddClip = pickers.media, onTransition = { vm.transitionCut = it; panel = Panel.TRANSITION }, modifier = Modifier.weight(1f))
                        toolbar()
                    }
                }
            }
        }
    }

    if (showSettings) ExportSheet(vm) { showSettings = false }
    vm.busy?.let { BusyOverlay(it, vm) }
    vm.captionProgress?.let { (p, s) -> BusyOverlay(com.dk.videoeditor.editor.Busy("Captions: $s", p), vm) }
    vm.exportedUri?.let { uri -> ExportDoneDialog(uri) { vm.exportedUri = null } }
}

@Composable
private fun TopBar(vm: EditorViewModel, compact: Boolean = false, onNext: () -> Unit) {
    // Project name / picker lives on the Home screen; quality (720p / 1080p / 4K) moved to the export sheet after "Next".
    Row(Modifier.fillMaxWidth().height(if (compact) 42.dp else 50.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { vm.closeEditor() }) { Icon(Icons.Default.Close, "Close", tint = DkColors.Text) }
        Spacer(Modifier.weight(1f))
        AspectButton(vm)
        Spacer(Modifier.width(8.dp))
        Row(
            Modifier.clip(RoundedCornerShape(20.dp)).background(Color.White).clickable(onClick = onNext)
                .padding(start = 16.dp, end = 10.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Next", color = Color.Black, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            Icon(Icons.AutoMirrored.Filled.ArrowForwardIos, null, tint = Color.Black, modifier = Modifier.padding(start = 4.dp).size(12.dp))
        }
    }
}

/** One compact canvas-format button (9:16 Reels/Shorts, 16:9 YouTube, 1:1 ...). */
@Composable
private fun AspectButton(vm: EditorViewModel) {
    var open by remember { mutableStateOf(false) }
    val s = vm.project.settings
    Box {
        Row(
            Modifier.clip(RoundedCornerShape(8.dp)).background(DkColors.Panel2).clickable { open = true }.padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Default.AspectRatio, "Aspect ratio", tint = DkColors.Text, modifier = Modifier.size(16.dp))
            Text(" ${s.aspect.label}", color = DkColors.Text, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        }
        androidx.compose.material3.DropdownMenu(expanded = open, onDismissRequest = { open = false }, modifier = Modifier.background(DkColors.Panel)) {
            val options = listOf(
                AspectRatio.R9_16 to "9:16  Reels / Shorts",
                AspectRatio.R16_9 to "16:9  YouTube",
                AspectRatio.R1_1 to "1:1  Square",
                AspectRatio.R3_4 to "3:4  Post",
            )
            options.forEach { (a, label) ->
                androidx.compose.material3.DropdownMenuItem(
                    text = { Text(label, color = if (s.aspect == a) DkColors.Yellow else DkColors.Text, fontSize = 14.sp) },
                    onClick = { open = false; vm.setSettings(s.copy(aspect = a)) },
                )
            }
            vm.project.clips.firstOrNull()?.let { c ->
                val m = AspectRatio.closestTo(c.width, c.height)
                androidx.compose.material3.DropdownMenuItem(
                    text = { Text("Match video (${m.label})", color = DkColors.TextDim, fontSize = 14.sp) },
                    onClick = { open = false; vm.setSettings(s.copy(aspect = m)) },
                )
            }
        }
    }
}

@Composable
private fun PlaybackRow(vm: EditorViewModel, onFullscreen: (() -> Unit)? = null) {
    val playing by vm.preview.playing.collectAsState()
    val tState = vm.preview.position.collectAsState()
    // recomposes only when the answer changes, not on every playback tick
    val hasKey by remember(vm.project, vm.selection) { derivedStateOf { tState.value; vm.keyframeAtPlayhead() } }
    val audioStatus by vm.preview.audioStatus.collectAsState()
    Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        val buffering by vm.preview.buffering.collectAsState()
        Box(
            Modifier.padding(horizontal = 4.dp).size(38.dp).clip(CircleShape).background(DkColors.Yellow).clickable { vm.preview.toggle() },
            contentAlignment = Alignment.Center,
        ) {
            Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, if (playing) "Pause" else "Play", tint = Color.Black, modifier = Modifier.size(26.dp))
            if (buffering) CircularProgressIndicator(color = Color.Black, strokeWidth = 2.dp, modifier = Modifier.size(36.dp))
        }
        if (onFullscreen != null) IconButton(onClick = onFullscreen) { Icon(Icons.Default.Fullscreen, "Fullscreen", tint = DkColors.Text) }
        IconButton(onClick = { vm.toggleKeyframe() }) {
            Icon(Icons.Default.Diamond, "Keyframe", tint = if (hasKey) DkColors.Yellow else DkColors.Text, modifier = Modifier.size(20.dp))
        }
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
            TimeLabel(tState, vm.project.durationMs)
            audioStatus?.let { Text(it, color = DkColors.TextDim, fontSize = 10.sp, maxLines = 1) }
            val problem by vm.preview.problem.collectAsState()
            problem?.let { Text(it, color = Color(0xFFFF6B6B), fontSize = 10.sp, lineHeight = 12.sp, maxLines = 3, textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.clickable { vm.preview.dismissProblem() }) }
            vm.optimizeStatus?.let { st ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(st, color = DkColors.Yellow, fontSize = 10.sp, maxLines = 1)
                    Text("  Cancel", color = DkColors.TextDim, fontSize = 10.sp, modifier = Modifier.clickable { vm.cancelOptimize() })
                }
            }
        }
        IconButton(onClick = { vm.undo() }, enabled = vm.canUndo) { Icon(Icons.AutoMirrored.Filled.Undo, "Undo", tint = if (vm.canUndo) DkColors.Text else DkColors.TextDim.copy(alpha = 0.4f)) }
        IconButton(onClick = { vm.redo() }, enabled = vm.canRedo) { Icon(Icons.AutoMirrored.Filled.Redo, "Redo", tint = if (vm.canRedo) DkColors.Text else DkColors.TextDim.copy(alpha = 0.4f)) }
    }
}

@Composable
private fun MainToolbar(vm: EditorViewModel, pickers: Pickers, open: (Panel) -> Unit) {
    var moveMode by remember { mutableStateOf(false) }
    if (moveMode) { com.dk.videoeditor.ui.timeline.MoveBar(vm) { moveMode = false }; return }
    ToolRow {
        ToolButton(Icons.Default.AutoFixHigh, "टेम्पलेट") {
            if (vm.project.clips.isEmpty()) vm.toast("पहले वीडियो या फ़ोटो जोड़ें") else open(Panel.TEMPLATES)
        }
        ToolButton(Icons.Default.Palette, "कलर ग्रेड") {
            if (vm.project.clips.isEmpty()) vm.toast("पहले वीडियो या फ़ोटो जोड़ें") else open(Panel.LUT)
        }
        ToolButton(Icons.Default.SyncAlt, "Move") { moveMode = true }
        ToolButton(Icons.Default.MusicNote, "Music") { open(Panel.AUDIO_ADD) }
        ToolButton(Icons.Default.TextFields, "Text") { vm.addText(); open(Panel.TEXT) }
        ToolButton(Icons.Default.Mic, "Voice") { open(Panel.VOICE) }
        ToolButton(Icons.Default.ClosedCaption, "Captions") { open(Panel.CAPTIONS) }
        ToolButton(Icons.Default.Draw, "Doodle") { open(Panel.DOODLE) }
        ToolButton(Icons.Default.AutoAwesome, "Effects") { vm.fxReplaceId = null; open(Panel.FX_LIBRARY) }
        ToolButton(Icons.Default.BlurCircular, "BG ब्लर") { vm.addBackgroundBlur(); if (vm.selectedEffect() != null) open(Panel.FX_EDIT) }
        ToolButton(Icons.Default.Camera, "DSLR बोके") { vm.addBokeh(); if (vm.selectedEffect() != null) open(Panel.FX_EDIT) }
        ToolButton(Icons.Default.Tune, "Adjust") { vm.addAdjustmentLayer(); open(Panel.ADJUST) }
        ToolButton(Icons.Default.FilterVintage, "Filters") { open(Panel.FILTERS) }
        ToolButton(Icons.Default.PictureInPicture, "Overlay") { pickers.overlay() }
        ToolButton(Icons.Default.GraphicEq, "Sound FX") { open(Panel.SFX) }
        ToolButton(Icons.Default.ContentCut, "Cutout") {
            val c = vm.project.clipAt(vm.playhead)?.let { vm.project.clips[it.first] }
            if (c == null) vm.toast("Add a video first") else { vm.selection = Selection.Clip(c.id); open(Panel.CUTOUT_MENU) }
        }
        ToolButton(Icons.Default.RemoveRedEye, "Eye contact") {
            val c = vm.project.clipAt(vm.playhead)?.let { vm.project.clips[it.first] }
            if (c == null) vm.toast("पहले एक वीडियो जोड़ें") else { vm.selection = Selection.Clip(c.id); open(Panel.EYE_CONTACT) }
        }
        ToolButton(Icons.Default.EmojiEmotions, "Sticker") { open(Panel.STICKER) }
        ToolButton(Icons.Default.ContentPaste, "Paste", enabled = vm.clipboard != null) { vm.paste() }
        ToolButton(Icons.Default.AddPhotoAlternate, "Add clip") { pickers.media() }
    }
}

@Composable
private fun ContextToolbar(vm: EditorViewModel, pickers: Pickers, open: (Panel) -> Unit) {
    val back: @Composable () -> Unit = {
        IconButton(onClick = { vm.selection = Selection.None }) { Icon(Icons.Default.KeyboardArrowDown, "Back", tint = DkColors.Text) }
    }
    // Move tool: opens the back / forward hold buttons in place of the tools, back arrow returns.
    var moveMode by remember(vm.selection) { mutableStateOf(false) }
    if (moveMode && vm.selection != Selection.None) {
        com.dk.videoeditor.ui.timeline.MoveBar(vm) { moveMode = false }
        return
    }
    val moveBtn: @Composable () -> Unit = { ToolButton(Icons.Default.SyncAlt, "Move") { moveMode = true } }
    when (val s = vm.selection) {
        is Selection.Clip -> {
            val c = vm.selectedClip() ?: return
            ToolRow {
                back()
                moveBtn()
                ToolButton(Icons.Default.ContentCut, "Split") { vm.splitClip() }
                if (c.isPhoto) ToolButton(Icons.Default.Timer, "Duration") { open(Panel.PHOTO_DURATION) }
                ToolButton(Icons.Default.VolumeUp, "Volume", enabled = c.hasAudio && !c.audioExtracted) { open(Panel.CLIP_VOLUME) }
                ToolButton(Icons.Default.Speed, "Speed") { open(Panel.SPEED) }
                ToolButton(Icons.Default.ZoomIn, "Auto motion", active = c.keyframes.isNotEmpty()) { open(Panel.AUTO_MOTION) }
                ToolButton(Icons.Default.AutoAwesome, "Effects") { vm.fxReplaceId = null; open(Panel.FX_LIBRARY) }
                ToolButton(Icons.Default.BlurCircular, "BG ब्लर") { vm.addBackgroundBlur(); if (vm.selectedEffect() != null) open(Panel.FX_EDIT) }
        ToolButton(Icons.Default.Camera, "DSLR बोके") { vm.addBokeh(); if (vm.selectedEffect() != null) open(Panel.FX_EDIT) }
                ToolButton(Icons.Default.BlurOn, "Quick FX") { open(Panel.EFFECTS) }
                ToolButton(Icons.Default.Delete, "Delete") { vm.deleteSelected() }
                ToolButton(Icons.Default.Tune, "Adjust") { open(Panel.ADJUST) }
                ToolButton(Icons.Default.FilterVintage, "Filters") { open(Panel.FILTERS) }
                ToolButton(Icons.Default.Palette, "कलर ग्रेड") { open(Panel.LUT) }
                ToolButton(Icons.Default.PersonOutline, "Cutout") { open(Panel.CUTOUT_MENU) }
                ToolButton(Icons.Default.RemoveRedEye, "Eye contact") { open(Panel.EYE_CONTACT) }
                ToolButton(Icons.Default.Face, "Face track") { open(Panel.FACE_TRACK) }
                ToolButton(Icons.Default.Landscape, "बैकग्राउंड") { open(Panel.BACKGROUND) }
                ToolButton(Icons.Default.RecordVoiceOver, "Voice enhance", active = c.voiceEnhance, enabled = c.hasAudio) {
                    vm.updateClip(c.id) { it.copy(voiceEnhance = !it.voiceEnhance) }
                    vm.toast(if (!c.voiceEnhance) "Voice enhance on" else "Voice enhance off")
                }
                ToolButton(Icons.Default.Crop, "Crop") { open(Panel.CROP) }
                ToolButton(Icons.Default.OpenWith, "Transform") { open(Panel.TRANSFORM) }
                ToolButton(Icons.Default.Flip, "Mirror", active = c.mirror) { vm.updateClip(c.id) { it.copy(mirror = !it.mirror) } }
                ToolButton(Icons.Default.PictureInPicture, "Overlay") { pickers.overlay() }
                ToolButton(Icons.Default.Gradient, "Mask") { open(Panel.MASK) }
                ToolButton(Icons.Default.Animation, "Animation") { open(Panel.CLIP_ANIM) }
                ToolButton(Icons.Default.Opacity, "Opacity") { open(Panel.OPACITY) }
                ToolButton(Icons.Default.SwapHoriz, "Replace") { pickers.replaceClip() }
                ToolButton(Icons.Default.ContentCopy, "Copy") { vm.copySelected() }
                ToolButton(Icons.Default.LibraryAdd, "Duplicate") { vm.duplicateSelected() }
                ToolButton(Icons.Default.Compare, "Slip", enabled = !c.isPhoto) { open(Panel.SLIP) }
                ToolButton(Icons.Default.Audiotrack, "Extract audio", enabled = c.hasAudio && !c.audioExtracted) { vm.extractAudio() }
                ToolButton(Icons.Default.GraphicEq, "Audio FX", enabled = c.hasAudio) { open(Panel.AUDIO_FX) }
                ToolButton(Icons.Default.Waves, "Fade audio", enabled = c.hasAudio) { open(Panel.FADE_CLIP) }
                ToolButton(Icons.Default.AcUnit, "Freeze") { vm.freezeFrame() }
                ToolButton(Icons.Default.FastRewind, "Reverse", active = c.reversed, enabled = !c.isPhoto) { vm.reverseClip() }
                ToolButton(Icons.Default.Bolt, if (c.proxyUri != null) "Use original" else "Optimize", active = c.proxyUri != null, enabled = !c.isPhoto && vm.optimizeStatus == null) { vm.toggleOptimizeSelected() }
                ToolButton(Icons.Default.Wallpaper, "Chroma key") { open(Panel.GREEN_SCREEN) }
                ToolButton(Icons.Default.VolumeOff, "Cut silence", enabled = c.hasAudio && !c.isPhoto) { vm.cutSilence() }
                ToolButton(Icons.Default.ChevronLeft, "Move left") { vm.moveClip(c.id, -1) }
                ToolButton(Icons.Default.ChevronRight, "Move right") { vm.moveClip(c.id, 1) }
            }
        }
        is Selection.Audio -> {
            val a = vm.selectedAudio() ?: return
            ToolRow {
                back()
                moveBtn()
                ToolButton(Icons.Default.ContentCut, "Split") { vm.splitAudio() }
                ToolButton(Icons.Default.LastPage, "Till end") { vm.extendItem(vm.selection, full = false) }
                ToolButton(Icons.Default.SettingsEthernet, "Full video") { vm.extendItem(vm.selection, full = true) }
                ToolButton(Icons.Default.VolumeUp, "Volume") { open(Panel.AUDIO_EDIT) }
                ToolButton(Icons.Default.Waves, "Fade audio") { open(Panel.AUDIO_EDIT) }
                ToolButton(Icons.Default.VolumeDown, if (a.duckActive) "Ducking ON" else "Ducking OFF", active = a.duckActive) { vm.toggleDucking() }
                ToolButton(Icons.Default.Tune, "Duck settings") { open(Panel.AUDIO_EDIT) }
                ToolButton(Icons.Default.Delete, "Delete") { vm.deleteSelected() }
                ToolButton(Icons.Default.GraphicEq, "Beats", active = a.beats.isNotEmpty()) { vm.detectBeats() }
                ToolButton(Icons.Default.SwapHoriz, "Replace") { pickers.replaceAudio() }
                ToolButton(Icons.Default.ContentCopy, "Copy") { vm.copySelected() }
                ToolButton(Icons.Default.LibraryAdd, "Duplicate") { vm.duplicateSelected() }
                ToolButton(Icons.Default.Compare, "Slip") { open(Panel.SLIP) }
                ToolButton(Icons.Default.Speed, "Speed") { open(Panel.SPEED) }
                ToolButton(Icons.Default.RecordVoiceOver, "Voice enhance", active = a.voiceEnhance) { vm.updateAudio(a.id) { it.copy(voiceEnhance = !it.voiceEnhance) } }
                ToolButton(Icons.Default.Equalizer, "Audio FX") { open(Panel.AUDIO_FX) }
            }
        }
        is Selection.Adjustment -> if (vm.selectedEffect() != null) ToolRow {
            val fx = vm.selectedEffect()!!
            back()
            moveBtn()
            ToolButton(Icons.Default.FindReplace, "Replace") { vm.fxReplaceId = fx.id; open(Panel.FX_LIBRARY) }
            ToolButton(Icons.Default.Tune, "सेटिंग / समय") { open(Panel.FX_EDIT) }
            if (fx.needsMask) ToolButton(Icons.Default.PersonSearch, if (vm.fxTracking[fx.id] != null) "Tracking…" else "Re-track") { vm.retrackEffect(fx.id) }
            ToolButton(Icons.Default.LastPage, "Till end") { vm.extendItem(vm.selection, full = false) }
            ToolButton(Icons.Default.SettingsEthernet, "Full video") { vm.extendItem(vm.selection, full = true) }
            ToolButton(Icons.Default.ContentCut, "Split") { vm.splitGeneric() }
            ToolButton(Icons.Default.ContentCopy, "Copy") { vm.copySelected() }
            ToolButton(Icons.Default.LibraryAdd, "Duplicate") { vm.duplicateSelected() }
            ToolButton(Icons.Default.Delete, "Delete") { vm.deleteSelected() }
        } else ToolRow {
            back()
            moveBtn()
            ToolButton(Icons.Default.LastPage, "Till end") { vm.extendItem(vm.selection, full = false) }
            ToolButton(Icons.Default.SettingsEthernet, "Full video") { vm.extendItem(vm.selection, full = true) }
            ToolButton(Icons.Default.ContentCut, "Split") { vm.splitGeneric() }
            ToolButton(Icons.Default.Tune, "Adjust") { open(Panel.ADJUST) }
            ToolButton(Icons.Default.FilterVintage, "Filters") { open(Panel.FILTERS) }
            ToolButton(Icons.Default.ContentCopy, "Copy") { vm.copySelected() }
            ToolButton(Icons.Default.LibraryAdd, "Duplicate") { vm.duplicateSelected() }
            ToolButton(Icons.Default.Delete, "Delete") { vm.deleteSelected() }
        }
        is Selection.Text -> ToolRow {
            back()
            moveBtn()
            ToolButton(Icons.Default.Edit, "Edit") { open(Panel.TEXT) }
            ToolButton(Icons.Default.Face, "Face track") { open(Panel.FACE_TRACK) }
            ToolButton(Icons.Default.LastPage, "Till end") { vm.extendItem(vm.selection, full = false) }
            ToolButton(Icons.Default.SettingsEthernet, "Full video") { vm.extendItem(vm.selection, full = true) }
            ToolButton(Icons.Default.ContentCut, "Split") { vm.splitGeneric() }
            ToolButton(Icons.Default.ContentCopy, "Copy") { vm.copySelected() }
            ToolButton(Icons.Default.LibraryAdd, "Duplicate") { vm.duplicateSelected() }
            ToolButton(Icons.Default.Opacity, "Opacity") { open(Panel.OPACITY) }
            ToolButton(Icons.Default.Delete, "Delete") { vm.deleteSelected() }
        }
        is Selection.Overlay -> {
            val o = vm.selectedOverlay() ?: return
            ToolRow {
                back()
                moveBtn()
                ToolButton(Icons.Default.LastPage, "Till end") { vm.extendItem(vm.selection, full = false) }
                ToolButton(Icons.Default.SettingsEthernet, "Full video") { vm.extendItem(vm.selection, full = true) }
                ToolButton(Icons.Default.Face, "Face track") { open(Panel.FACE_TRACK) }
                ToolButton(Icons.Default.ContentCut, "Split") { vm.splitGeneric() }
                if (o.kind == OverlayKind.CUTOUT_SEQUENCE || o.kind == OverlayKind.STICKER_IMAGE || o.bgFor != null) ToolButton(Icons.Default.Landscape, "बैकग्राउंड") { open(Panel.BACKGROUND) }
                if (o.kind == OverlayKind.PHOTO || o.kind == OverlayKind.STICKER_IMAGE) ToolButton(Icons.Default.PersonOutline, "Cutout") { open(Panel.CUTOUT_MENU) }
                ToolButton(Icons.Default.Flip, "Mirror", active = o.mirror) { vm.updateOverlay(o.id) { it.copy(mirror = !it.mirror) } }
                ToolButton(Icons.Default.Animation, "Animation") { open(Panel.CLIP_ANIM) }
                ToolButton(Icons.Default.Opacity, "Opacity") { open(Panel.OPACITY) }
                if (o.kind == OverlayKind.PHOTO || o.kind == OverlayKind.VIDEO) ToolButton(Icons.Default.Wallpaper, "Chroma key") { open(Panel.GREEN_SCREEN) }
                ToolButton(Icons.Default.ContentCopy, "Copy") { vm.copySelected() }
                ToolButton(Icons.Default.LibraryAdd, "Duplicate") { vm.duplicateSelected() }
                ToolButton(Icons.Default.Delete, "Delete") { vm.deleteSelected() }
            }
        }
        is Selection.CaptionsTrack -> ToolRow {
            back()
            moveBtn()
            ToolButton(Icons.Default.Edit, "Edit") { open(Panel.CAPTION_EDIT) }
            ToolButton(Icons.Default.Style, "Styles") { open(Panel.CAPTIONS) }
            ToolButton(Icons.Default.Delete, "Delete") { vm.deleteSelected() }
        }
        Selection.None -> {}
    }
}

@Composable
private fun OnCanvasTextField(vm: EditorViewModel, id: String, onDone: () -> Unit) {
    val item = vm.project.texts.firstOrNull { it.id == id } ?: return
    var value by remember(id) { mutableStateOf(item.text) }
    val focus = remember { FocusRequester() }
    // Typing bar at the top of the preview. The text itself is drawn live on the video by the real
    // renderer, so every font / size / colour / style / animation change is visible immediately.
    Box(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp), contentAlignment = Alignment.TopCenter) {
        Row(
            Modifier.fillMaxWidth().background(Color(0xE6141416), RoundedCornerShape(12.dp)).border(1.dp, DkColors.Yellow.copy(alpha = 0.6f), RoundedCornerShape(12.dp))
                .padding(start = 12.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicTextField(
                value, {
                    value = it
                    vm.updateText(id, liveOnly = true) { t -> t.copy(text = it) }
                },
                textStyle = TextStyle(color = Color.White, fontSize = 16.sp),
                cursorBrush = SolidColor(DkColors.Yellow),
                decorationBox = { inner ->
                    Box(Modifier.padding(vertical = 10.dp)) {
                        if (value.isEmpty()) Text("Type your text…", color = Color(0x99FFFFFF), fontSize = 16.sp)
                        inner()
                    }
                },
                modifier = Modifier.weight(1f).focusRequester(focus),
            )
            IconButton(onClick = onDone) { Icon(Icons.Default.Check, "Done", tint = DkColors.Yellow) }
        }
    }
    LaunchedEffect(id) { focus.requestFocus() }
    DisposableEffect(id) { onDispose { vm.endLive() } }
}

@Composable
private fun ExportSheet(vm: EditorViewModel, onDismiss: () -> Unit) {
    val s = vm.project.settings
    Dialog(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().background(DkColors.Panel, RoundedCornerShape(18.dp)).verticalScroll(rememberScrollState()).padding(18.dp)) {
            Text("Export", color = DkColors.Text, fontWeight = FontWeight.Bold, fontSize = 18.sp)
            Spacer(Modifier.height(10.dp))
            Text("Quality", color = DkColors.Text, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            val fpsCheck = (if (s.fps > 0) s.fps.toDouble() else (vm.project.clips.maxOfOrNull { it.fps }?.toDouble()?.takeIf { it > 1 } ?: 30.0))
            // which sizes this phone's encoder can REALLY write (checked once per aspect / fps)
            val support = remember(s.aspect, fpsCheck) {
                Resolution.entries.associateWith { r -> val (w, h) = s.copy(resolution = r).outputSize(); com.dk.videoeditor.engine.media3.ExportQuality.support(w, h, fpsCheck) }
            }
            val No = com.dk.videoeditor.engine.media3.ExportQuality.Support.NO
            val Probed = com.dk.videoeditor.engine.media3.ExportQuality.Support.PROBED
            ChipRow { Resolution.entries.forEach { r -> Chip(if (support[r] == No) "${r.label} ✕" else r.label, s.resolution == r) { vm.setSettings(s.copy(resolution = r)) } } }
            val ok = support[s.resolution] != No
            val best = Resolution.entries.lastOrNull { support[it] != No }
            Text(
                if (support[s.resolution] == Probed) "✓ Real ${s.resolution.shortLabel}: this phone's encoder was opened and started at this exact size (its spec sheet lists less, like on many MediaTek tablets). After saving, the real size of the file is shown."
                else if (ok) "✓ Real ${s.resolution.shortLabel}: this phone's encoder writes this exact size. Editing uses a light preview, the export is rendered from the original files."
                else "✕ This phone's video encoder cannot write ${s.resolution.shortLabel}. Highest real quality here: ${best?.label ?: "-"}.",
                color = if (ok) DkColors.TextDim else DkColors.Danger, fontSize = 11.sp,
            )
            Spacer(Modifier.height(10.dp))
            Text("Frame rate", color = DkColors.Text, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            val src = vm.project.clips.maxOfOrNull { it.fps } ?: 0f
            val srcLabel = if (src > 0f) "${Math.round(src)}" else null
            ChipRow { ExportSettings.FPS_OPTIONS.forEach { f -> Chip(if (f == 0 && srcLabel != null) "Auto ($srcLabel)" else ExportSettings.fpsLabel(f), s.fps == f) { vm.setSettings(s.copy(fps = f)) } } }
            Text(
                if (srcLabel != null) "Video detected at $srcLabel fps. Auto keeps it. Choosing higher than $srcLabel keeps the source smoothness (no new frames are invented)."
                else "Auto keeps the source frame rate.",
                color = DkColors.TextDim, fontSize = 11.sp,
            )
            Spacer(Modifier.height(10.dp))
            val (w, h) = s.outputSize()
            Text("Output: ${w}×${h} · ${if (s.fps == 0) (srcLabel ?: "Auto") else s.fps} fps · MP4 (H.264 or HEVC) + AAC", color = DkColors.TextDim, fontSize = 12.sp)
            if (s.resolution == Resolution.K4 && vm.profile.tier == com.dk.videoeditor.data.DeviceProfile.Tier.LOW)
                Text("This phone may be slow to export 4K.", color = DkColors.Yellow, fontSize = 12.sp)
            Spacer(Modifier.height(14.dp))
            PrimaryButton("Export", onClick = { onDismiss(); vm.export() })
        }
    }
}

@Composable
private fun BusyOverlay(b: com.dk.videoeditor.editor.Busy, vm: EditorViewModel) {
    Dialog(onDismissRequest = {}) {
        Column(Modifier.width(280.dp).background(DkColors.Panel, RoundedCornerShape(18.dp)).padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            if (b.progress != null) {
                CircularProgressIndicator(progress = { b.progress.coerceIn(0f, 1f) }, color = DkColors.Yellow, trackColor = DkColors.Panel3, modifier = Modifier.size(56.dp))
                Spacer(Modifier.height(8.dp))
                Text("${(b.progress * 100).toInt()}%", color = DkColors.Text, fontWeight = FontWeight.Bold, fontSize = 18.sp)
            } else CircularProgressIndicator(color = DkColors.Yellow)
            Spacer(Modifier.height(8.dp))
            Text(b.label, color = DkColors.TextDim, fontSize = 13.sp)
            if (b.cancellable) {
                Spacer(Modifier.height(12.dp))
                TextButton(onClick = { vm.cancelBusy() }) { Text("रोकें (Cancel)", color = DkColors.Danger) }
            }
        }
    }
}

@Composable
private fun ExportDoneDialog(uri: Uri, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    Dialog(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().background(DkColors.Panel, RoundedCornerShape(18.dp)).padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Default.CheckCircle, null, tint = DkColors.Yellow, modifier = Modifier.size(48.dp))
            Spacer(Modifier.height(8.dp))
            Text("Video saved", color = DkColors.Text, fontWeight = FontWeight.Bold, fontSize = 18.sp)
            Text("Movies/DK Video Editor", color = DkColors.TextDim, fontSize = 13.sp)
            Spacer(Modifier.height(16.dp))
            PrimaryButton("Play") {
                runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "video/mp4").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) }
            }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = {
                runCatching {
                    ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("video/mp4").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Share video"))
                }
            }, modifier = Modifier.fillMaxWidth().height(46.dp), shape = RoundedCornerShape(12.dp)) { Text("Share", color = DkColors.Text) }
            TextButton(onClick = onDismiss) { Text("Keep editing", color = DkColors.TextDim) }
        }
    }
}


@Composable
private fun TimeLabel(t: State<Long>, durationMs: Long) {
    // only this text recomposes while playing (and only when the shown tenth of a second changes)
    val shown by remember { derivedStateOf { t.value / 1000 } }
    Text("${formatTime(shown * 1000)} / ${formatTime(durationMs)}", color = DkColors.Text, fontSize = 13.sp)
}


/** Asked after importing heavy (4K / 60fps / long) videos. Skip keeps editing on the original file. */
@Composable
private fun OptimizeDialog(vm: EditorViewModel) {
    var remember by remember { mutableStateOf(false) }
    val clips = vm.optimizeAsk
    AlertDialog(
        onDismissRequest = { vm.answerOptimize(false, false) },
        containerColor = DkColors.Panel,
        title = { Text("Optimize for smooth editing?", color = DkColors.Text, fontWeight = FontWeight.Bold) },
        text = {
            Column {
                val c = clips.first()
                Text(
                    "${if (clips.size > 1) "${clips.size} videos are" else "This video is"} heavy (${c.width}×${c.height}, ${c.fps.toInt()} fps). " +
                        "DK makes a light ${vm.proxyEdge}p / ${vm.proxyFps} fps copy only for the editing preview, so playback and scrubbing do not lag.",
                    color = DkColors.TextDim, fontSize = 13.sp,
                )
                Spacer(Modifier.height(8.dp))
                Text("Export is still rendered from your original files at the quality you choose (144p up to 4K / 8K). No quality is lost.", color = DkColors.Text, fontSize = 13.sp)
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { remember = !remember }) {
                    Checkbox(checked = remember, onCheckedChange = { remember = it }, colors = CheckboxDefaults.colors(checkedColor = DkColors.Yellow, checkmarkColor = Color.Black))
                    Text("Remember my choice", color = DkColors.TextDim, fontSize = 12.sp)
                }
            }
        },
        confirmButton = { TextButton(onClick = { vm.answerOptimize(true, remember) }) { Text("Optimize", color = DkColors.Yellow, fontWeight = FontWeight.Bold) } },
        dismissButton = { TextButton(onClick = { vm.answerOptimize(false, remember) }) { Text("Skip (use original)", color = DkColors.TextDim) } },
    )
}
