package com.dk.videoeditor.ui.timeline

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.zIndex
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dk.videoeditor.editor.EditorViewModel
import com.dk.videoeditor.model.*
import com.dk.videoeditor.ui.formatSec
import com.dk.videoeditor.ui.theme.DkColors
import kotlin.math.abs
import kotlin.math.roundToInt

private val TRACK_H = 44.dp
private val MAIN_H = 58.dp
private val HANDLE_W = 14.dp

/**
 * Multi-track timeline with a fixed centre playhead.
 * Unlimited lanes per track type; only visible items/thumbnails are composed (keeps it fast).
 */
@Composable
fun Timeline(vm: EditorViewModel, onAddAudio: () -> Unit, onAddClip: () -> Unit, onTransition: (Int) -> Unit = {}, modifier: Modifier = Modifier) {
    val p = vm.project
    val posState = vm.preview.position.collectAsState()
    val density = LocalDensity.current
    var pxPerSec by remember { mutableFloatStateOf(with(density) { 64.dp.toPx() }) }
    var widthPx by remember { mutableIntStateOf(0) }
    val pxPerMs = pxPerSec / 1000f
    val center = widthPx / 2f
    val sel = vm.selection
    // Anti-lag: the lanes are only re-composed when the playhead moves by a third of the screen.
    // In between, the whole strip is shifted on the GPU (graphicsLayer), so playback and scrubbing
    // stay smooth even with many layers, thumbnails and waveforms.
    val chunkPx = (widthPx / 3f).coerceAtLeast(1f)
    val chunkMs = (chunkPx / pxPerMs).toLong().coerceAtLeast(1L)
    val t by remember(chunkMs) { derivedStateOf { (posState.value / chunkMs) * chunkMs } }
    val shift: () -> Float = { (posState.value - t) * pxPerMs }
    val viewW = widthPx + chunkPx.toInt() + 2
    fun xOf(ms: Long) = center + (ms - t) * pxPerMs

    Box(
        modifier
            .fillMaxWidth()
            .background(DkColors.Bg)
            .onSizeChanged { widthPx = it.width }
            .pointerInput(Unit) {
                // one finger: scrub; two fingers: pinch zoom
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    vm.preview.pause()
                    do {
                        val e = awaitPointerEvent()
                        val pressed = e.changes.filter { it.pressed }
                        if (pressed.size >= 2) {
                            val z = e.calculateZoom()
                            if (z != 1f) pxPerSec = (pxPerSec * z).coerceIn(8f, 2400f)
                            e.changes.forEach { it.consume() }
                        } else if (pressed.size == 1) {
                            val ch = pressed.first()
                            if (!ch.isConsumed) {
                                val dx = ch.positionChange().x
                                if (dx != 0f) {
                                    val cur = vm.preview.position.value
                                    vm.preview.scrubTo((cur - dx / (pxPerSec / 1000f)).toLong())
                                }
                            }
                        }
                    } while (e.changes.any { it.pressed })
                    vm.preview.endScrub()
                }
            },
    ) {
        Column(Modifier.fillMaxSize()) {
            Ruler({ posState.value }, pxPerSec, widthPx)
            val vScroll = rememberScrollState()
            // keep the main video track (bottom lane) in view; extra lanes scroll up
            LaunchedEffect(vScroll.maxValue) { vScroll.scrollTo(vScroll.maxValue) }
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(vScroll).padding(bottom = 6.dp)) {
                // ---- overlay lanes (top)
                val overlayLanes = (p.overlays.maxOfOrNull { it.lane } ?: -1) + 1
                for (lane in overlayLanes - 1 downTo 0) {
                    Lane(TRACK_H, viewW, shift) {
                        p.overlays.filter { it.lane == lane }.forEach { o ->
                            val label = o.status ?: when (o.kind) {
                                OverlayKind.STICKER_EMOJI -> "${o.emoji} Sticker"
                                OverlayKind.DOODLE -> "Doodle"
                                OverlayKind.CUTOUT_SEQUENCE -> "Cutout"
                                OverlayKind.VIDEO -> "▶ ${o.name}"
                                else -> o.name
                            }
                            Item(vm, Selection.Overlay(o.id), sel, o.startMs, o.durationMs, xOf(o.startMs), pxPerMs, viewW, DkColors.Overlay, label, o.status != null) { w ->
                                if (o.kind == OverlayKind.PHOTO || o.kind == OverlayKind.VIDEO || o.kind == OverlayKind.STICKER_IMAGE) o.uri?.let { u ->
                                    if (o.kind == OverlayKind.VIDEO) Strip(vm, u, o.trimStartMs, 1f, w, pxPerMs, TRACK_H)
                                }
                            }
                        }
                    }
                }
                // ---- text lanes
                val textLanes = (p.texts.maxOfOrNull { it.lane } ?: -1) + 1
                for (lane in textLanes - 1 downTo 0) {
                    Lane(TRACK_H, viewW, shift) {
                        p.texts.filter { it.lane == lane }.forEach { x ->
                            Item(vm, Selection.Text(x.id), sel, x.startMs, x.durationMs, xOf(x.startMs), pxPerMs, viewW, DkColors.TextTrack, "T  ${x.text.ifBlank { "Text" }}") {}
                        }
                    }
                }
                // ---- captions
                if (p.captions.segments.isNotEmpty()) {
                    Lane(TRACK_H, viewW, shift) {
                        p.captions.segments.forEach { c ->
                            val x = xOf(c.startMs)
                            val w = (c.endMs - c.startMs) * pxPerMs
                            if (x + w < 0 || x > viewW) return@forEach
                            val selected = sel == Selection.CaptionsTrack
                            Box(
                                Modifier.offset { IntOffset(x.roundToInt(), 0) }
                                    .width(with(density) { w.coerceAtLeast(4f).toDp() }).fillMaxHeight().padding(vertical = 3.dp, horizontal = 1.dp)
                                    .clip(RoundedCornerShape(6.dp)).background(DkColors.Caption)
                                    .then(if (selected) Modifier.border(2.dp, DkColors.Yellow, RoundedCornerShape(6.dp)) else Modifier)
                                    .clickable { vm.selection = Selection.CaptionsTrack },
                            ) { Text(c.text.ifBlank { "…" }, color = Color.White, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 6.dp).align(Alignment.CenterStart)) }
                        }
                    }
                }
                // ---- adjustment lanes
                val adjLanes = (p.adjustments.maxOfOrNull { it.lane } ?: -1) + 1
                for (lane in adjLanes - 1 downTo 0) {
                    Lane(TRACK_H, viewW, shift) {
                        p.adjustments.filter { it.lane == lane }.forEach { a ->
                            Item(vm, Selection.Adjustment(a.id), sel, a.startMs, a.durationMs, xOf(a.startMs), pxPerMs, viewW, DkColors.Adjust, "◐ ${a.name}") {}
                        }
                    }
                }
                // ---- audio lanes
                val audioLanes = (p.audio.maxOfOrNull { it.lane } ?: -1) + 1
                if (audioLanes == 0) {
                    Lane(TRACK_H, viewW, shift) {
                        Row(
                            Modifier.offset { IntOffset(center.roundToInt() + 8, 0) }.padding(vertical = 5.dp).clip(RoundedCornerShape(8.dp))
                                .background(DkColors.Panel2).clickable(onClick = onAddAudio).padding(horizontal = 12.dp).fillMaxHeight(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Default.Add, null, tint = DkColors.Text, modifier = Modifier.size(16.dp))
                            Text(" Add audio", color = DkColors.Text, fontSize = 12.sp)
                        }
                    }
                }
                for (lane in 0 until audioLanes) {
                    Lane(TRACK_H, viewW, shift) {
                        p.audio.filter { it.lane == lane }.forEach { a ->
                            val status = vm.analysing[a.uri]
                            Item(vm, Selection.Audio(a.id), sel, a.startMs, a.durationMs, xOf(a.startMs), pxPerMs, viewW, DkColors.Audio, status ?: a.name, status != null, lanesDownward = true) { w ->
                                Waveform(vm, vm.waveforms[a.uri], a, w, pxPerMs)
                            }
                        }
                    }
                }
                // ---- main video track
                Lane(MAIN_H, viewW, shift) {
                    var acc = 0L
                    p.clips.forEach { c ->
                        val start = acc
                        acc += c.durationMs
                        Item(vm, Selection.Clip(c.id), sel, start, c.durationMs, xOf(start), pxPerMs, viewW, DkColors.Panel3, null, main = true, badge = if (c.durationMs >= 60_000) com.dk.videoeditor.ui.formatTime(c.durationMs) else formatSec(c.durationMs)) { w ->
                            Strip(vm, c.uri, 0, c.speed, w, pxPerMs, MAIN_H, c)
                        }
                    }
                    // transition buttons on every cut between two clips
                    var cutAt = 0L
                    p.clips.forEachIndexed { i, c ->
                        cutAt += c.durationMs
                        if (i == p.clips.lastIndex) return@forEachIndexed
                        val cx = xOf(cutAt)
                        if (cx < -40f || cx > viewW + 40f) return@forEachIndexed
                        val set = c.transition != com.dk.videoeditor.model.TransitionType.NONE
                        val btn = 26.dp
                        Box(
                            Modifier.offset { IntOffset((cx - btn.toPx() / 2).roundToInt(), ((MAIN_H - btn) / 2).roundToPx()) }
                                .zIndex(20f).size(btn).clip(RoundedCornerShape(6.dp))
                                .background(if (set) DkColors.Yellow else Color.White)
                                .border(1.5.dp, Color.Black, RoundedCornerShape(6.dp))
                                .clickable { vm.preview.pause(); onTransition(i) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                if (set) Icons.Default.AutoAwesome else Icons.Default.SwapHoriz,
                                "Transition", tint = Color.Black, modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                    val endX = xOf(acc)
                    Box(
                        Modifier.offset { IntOffset((if (p.clips.isEmpty()) center - with(density) { 22.dp.toPx() } else endX + 8f).roundToInt(), 0) }
                            .padding(vertical = 9.dp).size(40.dp).clip(RoundedCornerShape(8.dp)).background(Color.White).clickable(onClick = onAddClip),
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Default.Add, "Add clip", tint = Color.Black) }
                }
            }
        }
        // fixed centre playhead
        Box(Modifier.align(Alignment.TopCenter).padding(top = 2.dp).width(2.dp).fillMaxHeight().background(Color.White))
    }
}

@Composable
private fun Ruler(pos: () -> Long, pxPerSec: Float, widthPx: Int) {
    Canvas(Modifier.fillMaxWidth().height(22.dp)) {
        val t = pos()
        val center = size.width / 2f
        val stepSec = when { pxPerSec > 600 -> 0.25f; pxPerSec > 250 -> 0.5f; pxPerSec > 90 -> 1f; pxPerSec > 40 -> 2f; pxPerSec > 18 -> 5f; else -> 10f }
        val startSec = ((t / 1000f) - center / pxPerSec).coerceAtLeast(0f)
        val endSec = (t / 1000f) + center / pxPerSec
        var s = (kotlin.math.floor(startSec / stepSec) * stepSec)
        val paint = android.graphics.Paint().apply { color = 0xFF9A9AA2.toInt(); textSize = 10.sp.toPx(); isAntiAlias = true; textAlign = android.graphics.Paint.Align.CENTER }
        while (s <= endSec) {
            val x = center + (s - t / 1000f) * pxPerSec
            val major = (s / stepSec).roundToInt() % 2 == 1 || stepSec < 1f
            drawLine(Color(0xFF55555C), Offset(x, size.height - if (major) 7.dp.toPx() else 4.dp.toPx()), Offset(x, size.height), 1.dp.toPx())
            if ((s / stepSec).roundToInt() % 2 == 1) {
                val label = if (stepSec < 1f) "%.2fs".format(s).trimEnd('0').trimEnd('.') + "" else "${s.roundToInt()}s"
                drawContext.canvas.nativeCanvas.drawText(label, x, size.height - 9.dp.toPx(), paint)
            }
            s += stepSec
        }
    }
}

@Composable
private fun Lane(h: Dp, innerW: Int, shift: () -> Float, content: @Composable BoxScope.() -> Unit) {
    val d = LocalDensity.current
    Box(Modifier.fillMaxWidth().height(h).clipToBounds()) {
        Box(
            Modifier.wrapContentWidth(Alignment.Start, unbounded = true)
                .requiredWidth(with(d) { innerW.coerceAtLeast(1).toDp() }).fillMaxHeight()
                .graphicsLayer { translationX = -shift() },
            content = content,
        )
    }
}

/** Part of an item that is on screen: [from] = px from the item's start, [width] = visible px. */
data class ItemWindow(val from: Float, val width: Float, val full: Float)

@Composable
private fun Item(
    vm: EditorViewModel,
    me: Selection,
    sel: Selection,
    startMs: Long,
    durationMs: Long,
    x: Float,
    pxPerMs: Float,
    viewW: Int,
    color: Color,
    label: String?,
    busy: Boolean = false,
    main: Boolean = false,
    badge: String? = null,
    lanesDownward: Boolean = false,
    content: @Composable BoxScope.(ItemWindow) -> Unit,
) {
    val w = durationMs * pxPerMs
    if (x + w < 0 || x > viewW) return
    // Only the on-screen part is laid out. A 50 minute clip at high zoom is millions of px wide,
    // which Compose would otherwise clamp to the screen width (the old "only a few seconds" bug).
    val visL = maxOf(x, 0f)
    val visR = minOf(x + w, viewW.toFloat())
    val win = ItemWindow(visL - x, (visR - visL).coerceAtLeast(2f), w)
    val showLeftEdge = x >= -2f
    val showRightEdge = x + w <= viewW + 2f
    val density = LocalDensity.current
    val selected = me == sel
    val shape = RoundedCornerShape(
        topStart = if (showLeftEdge) 6.dp else 0.dp, bottomStart = if (showLeftEdge) 6.dp else 0.dp,
        topEnd = if (showRightEdge) 6.dp else 0.dp, bottomEnd = if (showRightEdge) 6.dp else 0.dp,
    )
    val laneH = with(density) { TRACK_H.toPx() }
    val startState = rememberUpdatedState(startMs)
    val pxState = rememberUpdatedState(pxPerMs)
    var coords by remember { mutableStateOf<androidx.compose.ui.layout.LayoutCoordinates?>(null) }
    var dragging by remember { mutableStateOf(false) }
    var dragDy by remember { mutableFloatStateOf(0f) }
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    Box(
        Modifier
            .offset { IntOffset(visL.roundToInt(), 0) }
            .width(with(density) { win.width.toDp() })
            .fillMaxHeight()
            .zIndex(if (dragging) 10f else 0f)
            .graphicsLayer { translationY = dragDy; if (dragging) { scaleY = 1.06f; alpha = 0.92f } }
            .onGloballyPositioned { coords = it }
            .padding(vertical = 3.dp, horizontal = 0.5.dp),
    ) {
        Box(
            Modifier.fillMaxSize().clip(shape).background(color.copy(alpha = if (busy) 0.5f else 1f))
                .clickable { vm.selection = if (selected) Selection.None else me }
                .then(
                    if (!main) Modifier.pointerInput(me) {
                        // Press & hold (no need to select first), then drag left/right to move in time,
                        // up/down to move to another lane. Uses root coordinates because the item itself
                        // moves under the finger while dragging.
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val c0 = coords ?: return@awaitEachGesture
                            val startRoot = c0.localToRoot(down.position)
                            val long = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                                while (true) {
                                    val e = awaitPointerEvent()
                                    val ch = e.changes.firstOrNull { it.id == down.id } ?: return@withTimeoutOrNull false
                                    if (!ch.pressed) return@withTimeoutOrNull false
                                    if ((ch.position - down.position).getDistance() > viewConfiguration.touchSlop * 1.5f) return@withTimeoutOrNull false
                                }
                                @Suppress("UNREACHABLE_CODE")
                                false
                            }
                            if (long != null) return@awaitEachGesture // released or moved: normal tap / timeline scroll
                            haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                            vm.preview.pause()
                            vm.selection = me
                            dragging = true
                            val origin = startState.value
                            try {
                                while (true) {
                                    val e = awaitPointerEvent()
                                    val ch = e.changes.firstOrNull { it.id == down.id } ?: break
                                    if (!ch.pressed) { ch.consume(); break }
                                    val c = coords ?: break
                                    val root = c.localToRoot(ch.position)
                                    e.changes.forEach { it.consume() }
                                    val dxMs = ((root.x - startRoot.x) / pxState.value).toLong()
                                    val ns = (origin + dxMs).coerceAtLeast(0)
                                    if (ns != startState.value) vm.moveItem(me, ns, 0, liveOnly = true)
                                    dragDy = root.y - startRoot.y
                                }
                            } finally {
                                val steps = (dragDy / laneH).roundToInt()
                                val laneDelta = if (lanesDownward) steps else -steps
                                if (laneDelta != 0) vm.moveItem(me, startState.value, laneDelta, liveOnly = true)
                                dragging = false
                                dragDy = 0f
                                vm.endLive()
                            }
                        }
                    } else Modifier,
                ),
        ) {
            content(win)
            val pad = if (selected && showLeftEdge) HANDLE_W + 2.dp else 6.dp
            if (label != null) Text(
                label, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.align(Alignment.CenterStart).padding(start = pad, end = 6.dp),
            )
            if (main) Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(3.dp).background(DkColors.Magenta))
            if (badge != null) Text(
                badge, color = Color.White, fontSize = 10.sp,
                modifier = Modifier.align(Alignment.TopStart).padding(start = if (selected && showLeftEdge) HANDLE_W + 2.dp else 4.dp, top = 2.dp)
                    .background(Color(0x99000000), RoundedCornerShape(4.dp)).padding(horizontal = 4.dp),
            )
        }
        if (selected) {
            Box(Modifier.fillMaxSize().border(2.dp, DkColors.Yellow, shape))
            if (showLeftEdge) TrimHandle(Modifier.align(Alignment.CenterStart), true) { dx, end ->
                if (end) { vm.endLive(); return@TrimHandle }
                val dMs = (dx / pxPerMs).toLong()
                if (dMs != 0L) trim(vm, me, true, dMs)
            }
            if (showRightEdge) TrimHandle(Modifier.align(Alignment.CenterEnd), false) { dx, end ->
                if (end) { vm.endLive(); return@TrimHandle }
                val dMs = (dx / pxPerMs).toLong()
                if (dMs != 0L) trim(vm, me, false, dMs)
            }
        }
    }
}

private fun trim(vm: EditorViewModel, me: Selection, left: Boolean, dMs: Long) {
    when (me) {
        is Selection.Clip -> {
            val c = vm.project.clips.firstOrNull { it.id == me.id } ?: return
            val dSrc = (dMs * c.speed).toLong()
            if (!c.reversed) {
                if (left) vm.trimClip(c.id, c.trimStartMs + dSrc, null) else vm.trimClip(c.id, null, c.trimEndMs + dSrc)
            } else {
                if (left) vm.trimClip(c.id, null, c.trimEndMs - dSrc) else vm.trimClip(c.id, c.trimStartMs - dSrc, null)
            }
        }
        else -> vm.trimItem(me, left, dMs, liveOnly = true)
    }
}

@Composable
private fun TrimHandle(modifier: Modifier, left: Boolean, onDrag: (Float, Boolean) -> Unit) {
    Box(
        modifier.width(HANDLE_W).fillMaxHeight()
            .clip(if (left) RoundedCornerShape(topStart = 6.dp, bottomStart = 6.dp) else RoundedCornerShape(topEnd = 6.dp, bottomEnd = 6.dp))
            .background(DkColors.Yellow)
            .pointerInput(left) {
                detectDragGestures(
                    onDragEnd = { onDrag(0f, true) },
                    onDragCancel = { onDrag(0f, true) },
                ) { ch, d ->
                    ch.consume()
                    onDrag(d.x, false)
                }
            },
        contentAlignment = Alignment.Center,
    ) { Box(Modifier.width(2.dp).height(16.dp).background(Color.Black.copy(alpha = 0.6f))) }
}

/** Filmstrip: only thumbnails inside the visible window are composed and loaded. */
@Composable
private fun BoxScope.Strip(vm: EditorViewModel, uri: String, srcStartMs: Long, speed: Float, win: ItemWindow, pxPerMs: Float, h: Dp, clip: VideoClip? = null) {
    val density = LocalDensity.current
    val hPx = with(density) { h.toPx() }
    val thumbW = hPx * 0.75f
    val first = (win.from / thumbW).toInt()
    val last = ((win.from + win.width) / thumbW).toInt()
    val thumbH = vm.profile.thumbHeightPx
    // quantise thumbnail times so zooming re-uses cached frames
    val stepMs = when { pxPerMs > 0.2f -> 250L; pxPerMs > 0.05f -> 1000L; pxPerMs > 0.01f -> 5000L; else -> 20000L }
    for (i in first..last) {
        val rel = (i * thumbW / pxPerMs).toLong()
        val srcMs = clip?.sourceTimeAt(rel) ?: (srcStartMs + (rel * speed).toLong())
        key(i) {
            Thumb(
                vm, uri, (srcMs / stepMs) * stepMs, thumbH,
                Modifier.offset { IntOffset((i * thumbW - win.from).roundToInt(), 0) }.width(with(density) { thumbW.toDp() }).fillMaxHeight(),
            )
        }
    }
}

@Composable
private fun Thumb(vm: EditorViewModel, uri: String, ms: Long, h: Int, modifier: Modifier) {
    val img by produceState<ImageBitmap?>(vm.thumbs.cached(uri, ms, h)?.asImageBitmap(), uri, ms) {
        if (value == null) {
            kotlinx.coroutines.delay(30) // skip thumbs that fly past during a fast scroll
            value = vm.thumbs.get(uri, ms, h)?.asImageBitmap()
        }
    }
    val b = img
    if (b != null) Image(b, null, modifier, contentScale = ContentScale.Crop) else Box(modifier.background(Color(0xFF26262B)))
}

/**
 * Audio track look: a smooth glowing "current" envelope. When ducking is on a "water" layer
 * shows the music level: tall bright flowing water where the music is up (no dialogue) and a
 * low dim stream where it is lowered under speech. While playing the water flows left -> right.
 * The playhead position is read only while drawing, so playback does not recompose the timeline.
 */
@Composable
private fun BoxScope.Waveform(vm: EditorViewModel, peaks: FloatArray?, a: AudioClip, win: ItemWindow, pxPerMs: Float) {
    val playing by vm.preview.playing.collectAsState()
    val posState = vm.preview.position.collectAsState()
    val duck = a.gainKeys.isNotEmpty() && a.duckOn
    val flowState: State<Float>? = if (playing) {
        val tr = rememberInfiniteTransition(label = "flow")
        tr.animateFloat(0f, 1f, infiniteRepeatable(tween(1400, easing = LinearEasing)), label = "phase")
    } else null
    val textPaint = remember { android.graphics.Paint().apply { isAntiAlias = true; isFakeBoldText = true } }
    // ducked (dialogue) ranges in clip-relative ms, for labels
    val lowRanges = remember(a.gainKeys) { duckedRanges(a.gainKeys) }
    Canvas(Modifier.fillMaxSize()) {
        val t = posState.value
        val flow = flowState?.value ?: 0f
        val hh = size.height
        val mid = hh / 2
        val step = 4f
        val relNow = (t - a.startMs).toFloat()
        val headX = relNow * pxPerMs - win.from
        fun gain(x: Float): Float = com.dk.videoeditor.model.gainAt(a.gainKeys, ((x + win.from) / pxPerMs).toLong())
        fun level(x: Float): Float {
            if (peaks == null || peaks.isEmpty()) return 0.15f
            val rel = (x + win.from) / pxPerMs
            val src = a.trimStartMs + rel * a.speed
            val idx = (src / 20f).toInt().coerceIn(0, peaks.lastIndex)
            var v = 0f
            val span = (step / pxPerMs * a.speed / 20f).toInt().coerceIn(0, 50)
            for (k in idx - span..idx + span) v = maxOf(v, peaks[k.coerceIn(0, peaks.lastIndex)])
            val g = if (a.duckActive) gain(x) else 1f
            return (v * a.volume.coerceAtMost(2f) * g).coerceIn(0f, 1.2f)
        }
        // ---- water layer (ducking)
        if (duck) {
            val water = Path(); val surface = Path()
            val period = 46.dp.toPx()
            var x = 0f
            water.moveTo(0f, hh)
            while (x <= size.width + step) {
                val g = gain(x)
                val amp = (1.2f + 3.2f * g).dp.toPx() * 0.5f
                val y = hh - hh * (0.12f + 0.7f * g) + amp * kotlin.math.sin(((x + win.from) / period + flow) * 2f * Math.PI.toFloat())
                water.lineTo(x, y)
                if (x == 0f) surface.moveTo(x, y) else surface.lineTo(x, y)
                x += step
            }
            water.lineTo(size.width, hh); water.close()
            drawPath(water, Brush.verticalGradient(listOf(Color(0xCC3EDCFF), Color(0x5530A0FF), Color(0x22104080)), startY = hh * 0.15f, endY = hh))
            drawPath(surface, Color(0xFFBFF6FF), style = Stroke(width = 1.6.dp.toPx()))
            // ducked parts: darker stream + label
            textPaint.textSize = 9.sp.toPx()
            for ((s0, e0) in lowRanges) {
                val l = s0 * pxPerMs - win.from; val r = e0 * pxPerMs - win.from
                if (r < 0f || l > size.width) continue
                clipRect(left = l.coerceAtLeast(0f), right = r.coerceAtMost(size.width)) {
                    drawPath(water, Color(0x99061226))
                    drawPath(surface, Color(0xFFFFD60A).copy(alpha = 0.9f), style = Stroke(width = 1.6.dp.toPx()))
                }
                val g = com.dk.videoeditor.model.gainAt(a.gainKeys, (s0 + e0) / 2)
                val label = "▼ Dialogue ${(g * 100).toInt()}%"
                val tw = textPaint.measureText(label)
                if (r - l > tw + 8f) {
                    val cx = ((maxOf(l, 0f) + minOf(r, size.width)) / 2f).coerceIn(l + tw / 2, r - tw / 2)
                    textPaint.color = 0xFFFFD60A.toInt()
                    drawContext.canvas.nativeCanvas.drawText(label, cx - tw / 2, hh - 3.dp.toPx(), textPaint)
                }
            }
            // flowing bubbles: faster/brighter where the music is up
            if (flowState != null) {
                val sp = 28.dp.toPx()
                var bx = -sp + (flow * sp * 2f) % sp
                while (bx < size.width + sp) {
                    val g = gain(bx.coerceIn(0f, size.width))
                    val y = hh - hh * (0.12f + 0.7f * g) * 0.55f
                    drawCircle(Color.White.copy(alpha = 0.25f + 0.5f * g), (1.2f + 1.8f * g).dp.toPx(), Offset(bx, y))
                    bx += sp
                }
            }
        }
        // ---- envelope path (mirrored, filled) = the "wire"
        val top = Path(); val bottom = ArrayList<Offset>()
        var x = 0f
        top.moveTo(0f, mid)
        while (x <= size.width) {
            val ph = (level(x) * hh * 0.42f).coerceAtLeast(1.2f)
            top.lineTo(x, mid - ph); bottom += Offset(x, mid + ph)
            x += step
        }
        for (i in bottom.indices.reversed()) top.lineTo(bottom[i].x, bottom[i].y)
        top.close()
        val base = Color(0xFFB9A6FF)
        drawPath(top, Brush.verticalGradient(listOf(base.copy(alpha = 0.35f), Color.White.copy(alpha = if (duck) 0.55f else 0.75f), base.copy(alpha = 0.35f))))
        drawLine(Color.White.copy(alpha = 0.55f), Offset(0f, mid), Offset(size.width, mid), 1.2f)
        if (headX > 0f) clipRect(right = headX.coerceAtMost(size.width)) { drawPath(top, Color.White.copy(alpha = 0.22f)) }
        if (flowState != null) {
            val period = 90.dp.toPx()
            var px = -period + flow * period
            while (px < size.width + period) {
                val w = 34.dp.toPx()
                clipRect(left = px - w, right = px + w) {
                    drawPath(top, Brush.horizontalGradient(listOf(Color.Transparent, DkColors.Yellow.copy(alpha = 0.55f), Color.Transparent), startX = px - w, endX = px + w))
                }
                px += period
            }
            if (headX in 0f..size.width) {
                val lv = level(headX)
                val r = 3.dp.toPx() + lv * 7.dp.toPx()
                drawCircle(DkColors.Yellow.copy(alpha = 0.35f), r * 1.8f, Offset(headX, mid))
                drawCircle(DkColors.Yellow, r * 0.6f, Offset(headX, mid))
            }
        }
        if (a.gainKeys.isNotEmpty() && !a.duckOn) {
            val path = Path()
            a.gainKeys.forEachIndexed { i, k ->
                val px = k.timeMs * pxPerMs - win.from
                val py = hh * (1f - k.gain) * 0.8f + hh * 0.1f
                if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
            }
            drawPath(path, Color.White.copy(alpha = 0.3f), style = Stroke(width = 2f))
        }
        a.beats.forEach { b ->
            val rel = (b - a.trimStartMs) / a.speed
            val px = rel * pxPerMs - win.from
            if (px in -5f..size.width + 5f) drawCircle(DkColors.Yellow, 3.dp.toPx(), Offset(px, 5.dp.toPx()))
        }
    }
    DuckBadge(vm, a)
    if (peaks == null) Icon(Icons.Default.MusicNote, null, tint = Color.White.copy(alpha = 0.5f), modifier = Modifier.align(Alignment.CenterEnd).padding(end = 6.dp).size(14.dp))
}

/** Live badge: only this small text recomposes with the playhead. */
@Composable
private fun BoxScope.DuckBadge(vm: EditorViewModel, a: AudioClip) {
    if (!a.duckActive) return
    val t by vm.preview.position.collectAsState()
    val g = vm.duckGainAt(a, t)
    val up = g == null && t in a.startMs..a.endMs
    if (g == null && !up) return
    Text(
        if (g != null) "Ducking ${(g * 100).toInt()}%" else "Music ▲ 100%",
        color = Color.Black, fontSize = 10.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier.align(Alignment.TopEnd).padding(2.dp)
            .background(if (g != null) DkColors.Yellow else Color(0xFF3EDCFF), RoundedCornerShape(4.dp)).padding(horizontal = 4.dp),
    )
}

/** Clip-relative ms ranges where the gain is lowered (speech). */
fun duckedRanges(keys: List<com.dk.videoeditor.model.GainKey>): List<Pair<Long, Long>> {
    if (keys.size < 2) return emptyList()
    val out = ArrayList<Pair<Long, Long>>()
    var s = -1L
    for (k in keys) {
        val low = k.gain < 0.97f
        if (low && s < 0) s = k.timeMs
        if (!low && s >= 0) { out += s to k.timeMs; s = -1 }
    }
    if (s >= 0) out += s to keys.last().timeMs
    return out.filter { it.second > it.first }
}
