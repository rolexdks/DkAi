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
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.drawscope.clipRect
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
    // "Before / After" floating pill over the preview (press-and-hold the compare icon)
    var compareLabel by remember { mutableStateOf<String?>(null) }
    var compareTick by remember { mutableIntStateOf(0) }
    val onCompare: (Boolean) -> Unit = { down ->
        vm.preview.compareOriginal = down
        compareLabel = if (down) "Before" else "After"
        compareTick++
    }
    LaunchedEffect(compareTick) {
        if (compareLabel == "After") { kotlinx.coroutines.delay(800); if (compareLabel == "After") compareLabel = null }
    }
    DisposableEffect(Unit) { onDispose { vm.preview.compareOriginal = false } }
    val preview: @Composable (Modifier) -> Unit = { m ->
        Box(m) {
            PreviewCanvas(vm, Modifier.fillMaxSize(), null, if (panel == Panel.DOODLE) doodle else null)
            if (editingTextId != null) OnCanvasTextField(vm, editingTextId!!) { editingTextId = null }
            androidx.compose.animation.AnimatedVisibility(
                visible = compareLabel != null,
                enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(150)),
                exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(250)),
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 10.dp),
            ) {
                var last by remember { mutableStateOf("Before") }
                compareLabel?.let { last = it }
                Text(
                    last, color = if (last == "Before") Color.Black else Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.clip(RoundedCornerShape(14.dp)).background(if (last == "Before") Color.White.copy(alpha = 0.92f) else Color(0xCC161616))
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                )
            }
        }
    }
    val panelOpen = panel != Panel.NONE
    val panelContent: @Composable (Modifier, Boolean) -> Unit = { m, allowExpand ->
        Box(m.background(DkColors.Panel)) {
            androidx.compose.runtime.CompositionLocalProvider(LocalPanelExpand provides (if (allowExpand) (panelExpanded to { panelExpanded = !panelExpanded }) else null)) {
                PanelHost(vm, panel, { panel = it }, pickers, doodle, onEditText = { editingTextId = it })
            }
        }
    }
    val toolbar: @Composable () -> Unit = {
        if (vm.selection == Selection.None) MainToolbar(vm, pickers, openPanel) else ContextToolbar(vm, pickers, openPanel)
    }
    val timeline: @Composable (Modifier, MutableFloatState?) -> Unit = { m, z ->
        Timeline(vm, onAddAudio = { panel = Panel.AUDIO_ADD }, onAddClip = pickers.media, onTransition = { vm.transitionCut = it; panel = Panel.TRANSITION }, modifier = m, zoom = z)
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(DkColors.Bg).systemBarsPadding().imePadding()) {
        val landscape = maxWidth > maxHeight
        val h = maxHeight
        val w = maxWidth
        val tablet = minOf(w, h) >= 600.dp
        when {
            fullscreen -> Column(Modifier.fillMaxSize()) {
                preview(Modifier.weight(1f).fillMaxWidth())
                ControlsBar(vm, Modifier.height(52.dp), onCompare, onFullscreen = { fullscreen = false }, fullscreenOn = true)
            }
            // TABLET LANDSCAPE: top 7% · middle 50% (side panel 30% | preview + controls 70%) · bottom 43% timeline
            landscape && tablet -> Column(Modifier.fillMaxSize()) {
                TopBar(vm, h * 0.07f, onNext = { showSettings = true })
                Row(Modifier.fillMaxWidth().height(h * 0.50f)) {
                    SidePanel(vm, panel, { panel = it }, pickers, Modifier.weight(0.30f).fillMaxHeight()) { panelContent(Modifier.fillMaxSize(), false) }
                    Column(Modifier.weight(0.70f).fillMaxHeight()) {
                        preview(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 4.dp))
                        ControlsBar(vm, Modifier.height(48.dp), onCompare, onFullscreen = { fullscreen = true })
                    }
                }
                Column(Modifier.fillMaxWidth().height(h * 0.43f)) {
                    val zoom = remember { mutableFloatStateOf(64f * 2f) }
                    TimelineToolbar(vm, zoom)
                    timeline(Modifier.weight(1f), zoom)
                    toolbar()
                }
            }
            // PHONE LANDSCAPE + tool open: video on the left, the full tool panel on the right.
            landscape && panelOpen && panel != Panel.SLIP -> Column(Modifier.fillMaxSize()) {
                TopBar(vm, 42.dp, onNext = { showSettings = true })
                Row(Modifier.weight(1f).fillMaxWidth()) {
                    Column(Modifier.weight(1f).fillMaxHeight()) {
                        preview(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 4.dp))
                        ControlsBar(vm, Modifier.height(46.dp), onCompare, onFullscreen = { fullscreen = true })
                    }
                    panelContent(Modifier.weight(1f).fillMaxHeight(), true)
                }
            }
            // PHONE LANDSCAPE: video on top, timeline below
            landscape -> Column(Modifier.fillMaxSize()) {
                TopBar(vm, 42.dp, onNext = { showSettings = true })
                preview(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 2.dp))
                ControlsBar(vm, Modifier.height(46.dp), onCompare, onFullscreen = { fullscreen = true })
                Column(Modifier.fillMaxWidth().height(if (panelExpanded && panelOpen) h * 0.86f else h * 0.45f)) {
                    if (panelOpen) {
                        if (panel == Panel.SLIP) timeline(Modifier.weight(0.45f), null)
                        panelContent(Modifier.weight(1f).fillMaxWidth(), true)
                    } else { timeline(Modifier.weight(1f), null); toolbar() }
                }
            }
            // PORTRAIT (phone 8/45/7/40, tablet 6/48/6/40): the preview height is locked, tools open only in the bottom zone
            else -> Column(Modifier.fillMaxSize()) {
                val (topF, prevF, ctrlF) = if (tablet) Triple(0.06f, 0.48f, 0.06f) else Triple(0.08f, 0.45f, 0.07f)
                TopBar(vm, h * topF, onNext = { showSettings = true })
                preview(Modifier.fillMaxWidth().height(h * prevF).padding(horizontal = 2.dp))
                ControlsBar(vm, Modifier.height(h * ctrlF), onCompare, onFullscreen = { fullscreen = true })
                Column(Modifier.fillMaxWidth().weight(1f)) {
                    if (panelOpen) {
                        // tool panel replaces the timeline (Slip keeps a small timeline to see the clip)
                        if (panel == Panel.SLIP) timeline(Modifier.weight(0.45f), null)
                        panelContent(Modifier.weight(1f).fillMaxWidth(), false)
                    } else {
                        timeline(Modifier.weight(1f), null)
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
private fun TopBar(vm: EditorViewModel, height: androidx.compose.ui.unit.Dp, onNext: () -> Unit) {
    // Project name lives on the Home screen; resolution / fps are on the export screen after "Next".
    Row(Modifier.fillMaxWidth().height(height.coerceIn(40.dp, 60.dp)).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { vm.closeEditor() }) { Icon(Icons.Default.Close, "Close", tint = DkColors.Text) }
        Spacer(Modifier.weight(1f))
        AspectButton(vm)
        Spacer(Modifier.width(8.dp))
        Row(
            Modifier.clip(RoundedCornerShape(20.dp)).background(DkColors.Yellow).clickable(onClick = onNext)
                .padding(start = 16.dp, end = 10.dp, top = 7.dp, bottom = 7.dp),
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

/**
 * Controls bar under the preview: play + time on the left; undo, redo, compare (hold), preview quality,
 * Fit/Fill and quick split on the right. Nothing sits on top of the video any more.
 */
@Composable
private fun ControlsBar(vm: EditorViewModel, modifier: Modifier, onCompare: (Boolean) -> Unit, onFullscreen: (() -> Unit)? = null, fullscreenOn: Boolean = false) {
    val playing by vm.preview.playing.collectAsState()
    val tState = vm.preview.position.collectAsState()
    val hasKey by remember(vm.project, vm.selection) { derivedStateOf { tState.value; vm.keyframeAtPlayhead() } }
    val hasClips = vm.project.clips.isNotEmpty()
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val roomy = maxWidth >= 440.dp
        val wide = maxWidth >= 560.dp
        Row(Modifier.fillMaxSize().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            val buffering by vm.preview.buffering.collectAsState()
            Box(
                Modifier.size(38.dp).clip(CircleShape).background(DkColors.Yellow).clickable { vm.preview.toggle() },
                contentAlignment = Alignment.Center,
            ) {
                Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, if (playing) "Pause" else "Play", tint = Color.Black, modifier = Modifier.size(26.dp))
                if (buffering) CircularProgressIndicator(color = Color.Black, strokeWidth = 2.dp, modifier = Modifier.size(36.dp))
            }
            Column(Modifier.weight(1f).padding(start = 8.dp)) {
                TimeLabel(tState, vm.project.durationMs)
                val problem by vm.preview.problem.collectAsState()
                problem?.let { Text(it, color = Color(0xFFFF6B6B), fontSize = 9.sp, lineHeight = 10.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.clickable { vm.preview.dismissProblem() }) }
                vm.optimizeStatus?.let { st ->
                    Text(st + "  ✕", color = DkColors.Yellow, fontSize = 9.sp, maxLines = 1, modifier = Modifier.clickable { vm.cancelOptimize() })
                }
            }
            BarIcon(Icons.AutoMirrored.Filled.Undo, "Undo", vm.canUndo) { vm.undo() }
            BarIcon(Icons.AutoMirrored.Filled.Redo, "Redo", vm.canRedo) { vm.redo() }
            CompareButton(hasClips, onCompare)
            if (hasClips) {
                QualityPill(vm)
                Spacer(Modifier.width(4.dp))
                FitFillPill(vm)
            }
            if (roomy && hasClips) BarIcon(Icons.Default.ContentCut, "Split", true) { vm.splitGeneric() }
            if (wide && hasClips) BarIcon(Icons.Default.Diamond, "Keyframe", true, tint = if (hasKey) DkColors.Yellow else null) { vm.toggleKeyframe() }
            if (wide && onFullscreen != null) BarIcon(if (fullscreenOn) Icons.Default.FullscreenExit else Icons.Default.Fullscreen, "Fullscreen", true, onClick = onFullscreen)
        }
    }
}

@Composable
private fun BarIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, desc: String, enabled: Boolean, tint: Color? = null, onClick: () -> Unit) {
    Box(
        Modifier.size(34.dp).clip(RoundedCornerShape(8.dp)).clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, desc, tint = tint ?: if (enabled) DkColors.Text else DkColors.TextDim.copy(alpha = 0.4f), modifier = Modifier.size(20.dp)) }
}

/**
 * Before/After compare: a 21 dp rounded square split down the middle, left half filled, right half dashed.
 * Press and hold = original video (all effects, filters and colour bypassed); release = edited again.
 */
@Composable
private fun CompareButton(enabled: Boolean, onCompare: (Boolean) -> Unit) {
    var held by remember { mutableStateOf(false) }
    val tint = if (!enabled) DkColors.TextDim.copy(alpha = 0.4f) else if (held) DkColors.Yellow else DkColors.Text
    Box(
        Modifier.size(34.dp).clip(RoundedCornerShape(8.dp)).then(
            if (enabled) Modifier.pointerInput(Unit) {
                detectTapGestures(onPress = {
                    held = true; onCompare(true)
                    try { tryAwaitRelease() } finally { held = false; onCompare(false) }
                })
            } else Modifier,
        ),
        contentAlignment = Alignment.Center,
    ) {
        androidx.compose.foundation.Canvas(Modifier.size(21.dp).semantics { contentDescription = "Before / After" }) {
            val r = 4.dp.toPx()
            val sw = 1.6.dp.toPx()
            val half = size.width / 2
            // left half: solid
            val left = androidx.compose.ui.graphics.Path().apply {
                addRoundRect(androidx.compose.ui.geometry.RoundRect(0f, 0f, size.width, size.height, androidx.compose.ui.geometry.CornerRadius(r)))
            }
            clipRect(right = half) { drawPath(left, tint) }
            // right half: dashed outline
            clipRect(left = half) {
                drawRoundRect(
                    tint, topLeft = androidx.compose.ui.geometry.Offset(sw / 2, sw / 2),
                    size = androidx.compose.ui.geometry.Size(size.width - sw, size.height - sw),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(r),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(width = sw, pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(2.5.dp.toPx(), 2.dp.toPx()))),
                )
            }
            drawRect(tint, topLeft = androidx.compose.ui.geometry.Offset(half - sw / 2, 0f), size = androidx.compose.ui.geometry.Size(sw, size.height))
        }
    }
}

/** Preview quality: one tap steps 360p → 540p → 720p (playback only; paused frames are always sharp). */
@Composable
private fun QualityPill(vm: EditorViewModel) {
    val steps = listOf(com.dk.videoeditor.model.PreviewQuality.LOW, com.dk.videoeditor.model.PreviewQuality.MEDIUM, com.dk.videoeditor.model.PreviewQuality.HIGH)
    val q = vm.previewQuality
    Text(
        "${q.edge}p", color = DkColors.Text, fontSize = 11.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier.clip(RoundedCornerShape(10.dp)).border(1.dp, DkColors.Panel3, RoundedCornerShape(10.dp)).background(DkColors.Panel2)
            .clickable { vm.choosePreviewQuality(steps[(steps.indexOf(q) + 1).mod(steps.size)]) }.padding(horizontal = 7.dp, vertical = 4.dp),
    )
}

@Composable
private fun FitFillPill(vm: EditorViewModel) {
    val filled = vm.isClipFilled()
    Row(
        Modifier.clip(RoundedCornerShape(10.dp)).border(1.dp, DkColors.Panel3, RoundedCornerShape(10.dp)).background(DkColors.Panel2)
            .clickable { vm.toggleFit() }.padding(horizontal = 6.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(if (filled) Icons.Default.FitScreen else Icons.Default.Fullscreen, null, tint = DkColors.Yellow, modifier = Modifier.size(13.dp))
        Text(if (filled) " Fit" else " Fill", color = DkColors.Text, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** Tablet landscape: always-visible side panel with tabs (never covers the preview or the timeline). */
@Composable
private fun SidePanel(vm: EditorViewModel, panel: Panel, setPanel: (Panel) -> Unit, pickers: Pickers, modifier: Modifier, content: @Composable () -> Unit) {
    val tabs = listOf(
        Triple("Media", Icons.Default.PermMedia, Panel.NONE),
        Triple("Effects", Icons.Default.AutoAwesome, Panel.FX_LIBRARY),
        Triple("Transitions", Icons.Default.Animation, Panel.TRANSITION),
        Triple("Filters", Icons.Default.Filter, Panel.FILTERS),
        Triple("Adjust", Icons.Default.Tune, Panel.ADJUST),
    )
    Column(modifier.padding(start = 6.dp, end = 2.dp).clip(RoundedCornerShape(12.dp)).background(DkColors.Panel)) {
        // five equal tabs (icon over label): all of them always visible, nothing scrolls away
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            tabs.forEach { (label, icon, target) ->
                val on = panel == target
                Column(
                    Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).background(if (on) DkColors.Yellow else DkColors.Panel2)
                        .clickable { if (target == Panel.TRANSITION && vm.transitionCut < 0) vm.transitionCut = 0; setPanel(target) }
                        .padding(vertical = 5.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(icon, null, tint = if (on) Color.Black else DkColors.TextDim, modifier = Modifier.size(16.dp))
                    Text(label, color = if (on) Color.Black else DkColors.Text, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
                }
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (panel == Panel.NONE) MediaTab(vm, pickers) else content()
        }
    }
}

@Composable
private fun MediaTab(vm: EditorViewModel, pickers: Pickers) {
    val items = listOf(
        Triple("Video / Photo", Icons.Default.VideoLibrary, pickers.media),
        Triple("Overlay", Icons.Default.PictureInPicture, pickers.overlay),
        Triple("Music", Icons.Default.MusicNote, pickers.audio),
        Triple("Sound FX", Icons.Default.GraphicEq, pickers.sfx),
        Triple("Sticker", Icons.Default.EmojiEmotions, pickers.sticker),
        Triple("Audio from video", Icons.Default.Movie, pickers.videoForAudio),
    )
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(8.dp)) {
        Text("${vm.project.clips.size} clips · ${formatTime(vm.project.durationMs)}", color = DkColors.TextDim, fontSize = 11.sp, modifier = Modifier.padding(start = 2.dp, bottom = 6.dp))
        items.chunked(2).forEach { row ->
            Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { (label, icon, action) ->
                    Column(
                        Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).background(DkColors.Panel2).clickable { runCatching { action() } }.padding(vertical = 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(icon, null, tint = DkColors.Yellow, modifier = Modifier.size(20.dp))
                        Text(label, color = DkColors.Text, fontSize = 11.sp, maxLines = 1)
                    }
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

/** Tablet landscape timeline toolbar: Split, Delete and a zoom slider. */
@Composable
private fun TimelineToolbar(vm: EditorViewModel, zoom: MutableFloatState) {
    Row(Modifier.fillMaxWidth().height(36.dp).padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        SmallTool(Icons.Default.ContentCut, "Split") { vm.splitGeneric() }
        Spacer(Modifier.width(6.dp))
        SmallTool(Icons.Default.Delete, "Delete", enabled = vm.selection != Selection.None) { vm.deleteSelected() }
        Spacer(Modifier.weight(1f))
        Icon(Icons.Default.ZoomOut, null, tint = DkColors.TextDim, modifier = Modifier.size(16.dp))
        // log scale 8..2400 px/s
        val lo = kotlin.math.ln(8f); val hi = kotlin.math.ln(2400f)
        Slider(
            value = ((kotlin.math.ln(zoom.floatValue.coerceIn(8f, 2400f)) - lo) / (hi - lo)),
            onValueChange = { zoom.floatValue = kotlin.math.exp(lo + it * (hi - lo)) },
            modifier = Modifier.width(220.dp).height(28.dp),
            colors = SliderDefaults.colors(thumbColor = DkColors.Yellow, activeTrackColor = DkColors.Yellow, inactiveTrackColor = DkColors.Panel3),
        )
        Icon(Icons.Default.ZoomIn, null, tint = DkColors.TextDim, modifier = Modifier.size(16.dp))
    }
}

@Composable
private fun SmallTool(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, enabled: Boolean = true, onClick: () -> Unit) {
    Row(
        Modifier.clip(RoundedCornerShape(8.dp)).background(DkColors.Panel2).clickable(enabled = enabled, onClick = onClick).padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = if (enabled) DkColors.Text else DkColors.TextDim, modifier = Modifier.size(15.dp))
        Text(" $label", color = if (enabled) DkColors.Text else DkColors.TextDim, fontSize = 12.sp)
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
