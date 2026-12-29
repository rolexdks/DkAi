package com.dk.videoeditor.ui.sheets

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateRotation
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dk.videoeditor.editor.EditorViewModel
import com.dk.videoeditor.model.*
import com.dk.videoeditor.ui.*
import com.dk.videoeditor.ui.theme.DkColors

@Composable
fun ClipVolumePanel(vm: EditorViewModel, onDone: () -> Unit) {
    val c = vm.selectedClip() ?: run { onDone(); return }
    ToolPanel("Volume", onDone) {
        DkSlider("Volume", c.volume * 100f, 0f..200f, format = { "${it.toInt()}%" },
            onChange = { vm.updateClip(c.id, true) { x -> x.copy(volume = it / 100f) } }, onEnd = { vm.endLive() })
        ChipRow {
            Chip("Mute", c.volume == 0f) { vm.updateClip(c.id) { it.copy(volume = 0f) } }
            Chip("100%", c.volume == 1f) { vm.updateClip(c.id) { it.copy(volume = 1f) } }
        }
    }
}

private val SPEED_PRESETS = listOf(0.25f, 0.5f, 0.75f, 1f, 1.5f, 2f, 3f, 4f)

@Composable
fun SpeedPanel(vm: EditorViewModel, onDone: () -> Unit) {
    val c = vm.selectedClip()
    val a = vm.selectedAudio()
    val speed = c?.speed ?: a?.speed ?: run { onDone(); return }
    fun set(s: Float, live: Boolean) {
        c?.let { vm.updateClip(it.id, live) { x -> x.copy(speed = s) } }
        a?.let { vm.updateAudio(it.id, live) { x -> x.copy(speed = s) } }
    }
    ToolPanel("Speed", onDone) {
        DkSlider("Speed", speed, 0.1f..4f, format = { "%.2fx".format(it) }, onChange = { set((it * 20).toInt() / 20f, true) }, onEnd = { vm.endLive() })
        ChipRow { SPEED_PRESETS.forEach { s -> Chip("${s}x".replace(".0x", "x"), kotlin.math.abs(speed - s) < 0.01f) { set(s, false) } } }
        val dur = c?.durationMs ?: a!!.durationMs
        Text("New duration: ${formatSec(dur)} · pitch is kept natural", color = DkColors.TextDim, fontSize = 12.sp)
    }
}

@Composable
fun EffectsPanel(vm: EditorViewModel, onDone: () -> Unit) {
    val c = vm.selectedClip() ?: run { onDone(); return }
    ToolPanel("Effects", onDone) {
        @OptIn(ExperimentalLayoutApi::class)
        FlowRow { VideoFx.entries.forEach { f -> Chip(f.label, c.fx == f) { vm.updateClip(c.id) { it.copy(fx = f) } } } }
        if (c.fx != VideoFx.NONE) DkSlider("Intensity", c.fxIntensity * 100, 0f..100f,
            onChange = { vm.updateClip(c.id, true) { x -> x.copy(fxIntensity = it / 100f) } }, onEnd = { vm.endLive() })
    }
}

@Composable
fun CropPanel(vm: EditorViewModel, onDone: () -> Unit) {
    val c = vm.selectedClip() ?: run { onDone(); return }
    val cr = c.crop
    val srcW = c.width.coerceAtLeast(1).toFloat()
    val srcH = c.height.coerceAtLeast(1).toFloat()
    // locked ratio (w/h in source pixels), null = free
    var lock by remember(c.id) { mutableStateOf<Float?>(null) }
    var presetName by remember(c.id) { mutableStateOf(if (cr.isFull) "Original" else "Free") }
    fun set(n: CropRect, live: Boolean = true) = vm.updateClip(c.id, live) { it.copy(crop = n) }
    fun ratio(rw: Float, rh: Float) {
        // largest centred crop with the requested aspect
        val src = srcW / srcH
        val target = rw / rh
        val n = if (target < src) { val w = target / src; CropRect((1 - w) / 2, 0f, (1 + w) / 2, 1f) }
        else { val h = src / target; CropRect(0f, (1 - h) / 2, 1f, (1 + h) / 2) }
        set(n, false)
    }
    data class Preset(val name: String, val w: Float, val h: Float, val canvas: AspectRatio?)
    val presets = listOf(
        Preset("YouTube 16:9", 16f, 9f, AspectRatio.R16_9),
        Preset("Shorts 9:16", 9f, 16f, AspectRatio.R9_16),
        Preset("Instagram 4:5", 4f, 5f, null),
        Preset("Square 1:1", 1f, 1f, AspectRatio.R1_1),
        Preset("3:4", 3f, 4f, AspectRatio.R3_4),
        Preset("4:3", 4f, 3f, null),
        Preset("Cinema 21:9", 21f, 9f, null),
    )
    ToolPanel("Crop", onDone) {
        ChipRow {
            Chip("Free", presetName == "Free") { presetName = "Free"; lock = null }
            Chip("Original", presetName == "Original") { presetName = "Original"; lock = null; set(CropRect(), false) }
            presets.forEach { pr -> Chip(pr.name, presetName == pr.name) { presetName = pr.name; lock = pr.w / pr.h; ratio(pr.w, pr.h) } }
        }
        CropBox(vm, c, lock, onChange = { set(it) }, onEnd = { vm.endLive() })
        val pr = presets.firstOrNull { it.name == presetName }
        val s = vm.project.settings
        ChipRow {
            if (pr?.canvas != null && s.aspect != pr.canvas) {
                Chip("Set canvas to ${pr.canvas.label}", false) {
                    vm.setSettings(s.copy(aspect = pr.canvas))
                    vm.updateClip(c.id) { it.copy(transform = Transform()) }
                }
            }
            Chip("Reset", false) { presetName = "Original"; lock = null; set(CropRect(), false) }
        }
        Text("Drag the box to move it, drag a corner to resize. Free = any size.", color = DkColors.TextDim, fontSize = 11.sp)
    }
}

/** Visual crop editor: frame of the clip with a draggable/resizable crop rectangle. */
@Composable
private fun CropBox(vm: EditorViewModel, c: VideoClip, lock: Float?, onChange: (CropRect) -> Unit, onEnd: () -> Unit) {
    val idx = vm.project.clips.indexOfFirst { it.id == c.id }
    val rel = (vm.playhead - vm.project.clipStartMs(idx)).coerceIn(0, c.durationMs)
    val srcMs = c.sourceTimeAt(rel) / 500 * 500
    val img by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, c.uri, srcMs) {
        value = vm.thumbs.get(c.uri, srcMs, 480)?.asImageBitmap()
    }
    CropFrameBox(c.id, img, c.width.coerceAtLeast(1).toFloat(), c.height.coerceAtLeast(1).toFloat(), c.crop, lock, onChange, onEnd)
}

/** Frame of a picture with a draggable / resizable crop rectangle (main clips and overlays). */
@Composable
internal fun CropFrameBox(
    key: String, img: androidx.compose.ui.graphics.ImageBitmap?, srcW: Float, srcH: Float, cropNow: CropRect, lock: Float?,
    onChange: (CropRect) -> Unit, onEnd: () -> Unit,
) {
    val crop by rememberUpdatedState(cropNow)
    val lockState by rememberUpdatedState(lock)
    val density = androidx.compose.ui.platform.LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical = 6.dp), contentAlignment = Alignment.Center) {
        val conf = androidx.compose.ui.platform.LocalConfiguration.current
        val maxH = (conf.screenHeightDp * (if (conf.screenWidthDp > conf.screenHeightDp) 0.42f else 0.26f)).dp
        val ar = srcW / srcH
        val bw = minOf(maxWidth, maxH * ar)
        val bh = bw / ar
        Box(
            Modifier.size(bw, bh).background(Color(0xFF0B0B0C))
                .pointerInput(key) {
                    var mode = -1 // 0..3 corners (TL,TR,BL,BR), 4 move
                    var cur = crop
                    val hit = with(density) { 28.dp.toPx() }
                    detectDragGestures(
                        onDragStart = { o ->
                            cur = crop
                            val W = size.width.toFloat(); val H = size.height.toFloat()
                            val corners = listOf(
                                Offset(cur.left * W, cur.top * H), Offset(cur.right * W, cur.top * H),
                                Offset(cur.left * W, cur.bottom * H), Offset(cur.right * W, cur.bottom * H),
                            )
                            val ci = corners.indexOfFirst { (it - o).getDistance() < hit }
                            mode = when {
                                ci >= 0 -> ci
                                o.x in cur.left * W..cur.right * W && o.y in cur.top * H..cur.bottom * H -> 4
                                else -> -1
                            }
                        },
                        onDragEnd = { if (mode >= 0) onEnd(); mode = -1 },
                        onDragCancel = { if (mode >= 0) onEnd(); mode = -1 },
                        onDrag = { ch, d ->
                            if (mode < 0) return@detectDragGestures
                            ch.consume()
                            val dx = d.x / size.width; val dy = d.y / size.height
                            cur = if (mode == 4) {
                                val w = cur.right - cur.left; val h = cur.bottom - cur.top
                                val l = (cur.left + dx).coerceIn(0f, 1f - w); val t = (cur.top + dy).coerceIn(0f, 1f - h)
                                CropRect(l, t, l + w, t + h)
                            } else cropResize(cur, mode, dx, dy, lockState?.let { it * srcH / srcW })
                            onChange(cur)
                        },
                    )
                },
        ) {
            (img ?: com.dk.videoeditor.ui.canvas.LocalPreviewPlaceholder.current)?.let { androidx.compose.foundation.Image(it, null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.FillBounds) }
            androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
                val W = size.width; val H = size.height
                val l = crop.left * W; val t = crop.top * H; val r = crop.right * W; val b = crop.bottom * H
                val dim = Color.Black.copy(alpha = 0.6f)
                drawRect(dim, Offset.Zero, Size(W, t))
                drawRect(dim, Offset(0f, b), Size(W, H - b))
                drawRect(dim, Offset(0f, t), Size(l, b - t))
                drawRect(dim, Offset(r, t), Size(W - r, b - t))
                val y = DkColors.Yellow
                for (k in 1..2) {
                    drawLine(Color.White.copy(alpha = 0.35f), Offset(l + (r - l) * k / 3, t), Offset(l + (r - l) * k / 3, b), 1f)
                    drawLine(Color.White.copy(alpha = 0.35f), Offset(l, t + (b - t) * k / 3), Offset(r, t + (b - t) * k / 3), 1f)
                }
                drawRect(y, Offset(l, t), Size(r - l, b - t), style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
                val len = 14.dp.toPx(); val sw = 4.dp.toPx()
                listOf(Offset(l, t) to Offset(1f, 1f), Offset(r, t) to Offset(-1f, 1f), Offset(l, b) to Offset(1f, -1f), Offset(r, b) to Offset(-1f, -1f)).forEach { (pt, dir) ->
                    drawLine(y, pt, Offset(pt.x + dir.x * len, pt.y), sw)
                    drawLine(y, pt, Offset(pt.x, pt.y + dir.y * len), sw)
                }
            }
        }
    }
}

/**
 * Resizes [cr] by dragging corner [corner] (0 TL, 1 TR, 2 BL, 3 BR) by (dx, dy) in normalized units.
 * [k] = locked width/height ratio in normalized units (null = free).
 */
internal fun cropResize(cr: CropRect, corner: Int, dx: Float, dy: Float, k: Float?): CropRect {
    val left = corner == 0 || corner == 2
    val top = corner == 0 || corner == 1
    val ax = if (left) cr.right else cr.left
    val ay = if (top) cr.bottom else cr.top
    val nx = (if (left) cr.left else cr.right) + dx
    val ny = (if (top) cr.top else cr.bottom) + dy
    val minS = 0.08f
    var w = (if (left) ax - nx else nx - ax).coerceAtLeast(minS)
    var h = (if (top) ay - ny else ny - ay).coerceAtLeast(minS)
    if (k != null) { if (w / h > k) w = k * h else h = w / k }
    val maxW = if (left) ax else 1f - ax
    val maxH = if (top) ay else 1f - ay
    if (w > maxW) { val s = maxW / w; w *= s; if (k != null) h *= s }
    if (h > maxH) { val s = maxH / h; h *= s; if (k != null) w *= s }
    val l = if (left) ax - w else ax
    val t = if (top) ay - h else ay
    return CropRect(l, t, l + w, t + h)
}

@Composable
fun TransformPanel(vm: EditorViewModel, onDone: () -> Unit) {
    val c = vm.selectedClip() ?: run { onDone(); return }
    val rel = (vm.playhead - vm.project.clipStartMs(vm.project.clips.indexOfFirst { it.id == c.id })).coerceIn(0, c.durationMs)
    val tr = interpolate(c.keyframes, c.transform, c.opacity, rel).first
    fun t(live: Boolean = true, f: (Transform) -> Transform) = vm.transformSelected(live, f)
    ToolPanel("Transform", onDone) {
        Text("Tip: drag, pinch and twist with two fingers on the preview.", color = DkColors.TextDim, fontSize = 11.sp)
        DkSlider("Position X", (tr.x - 0.5f) * 200, -100f..100f, onChange = { v -> t { it.copy(x = 0.5f + v / 200f) } }, onEnd = { vm.endLive() })
        DkSlider("Position Y", (tr.y - 0.5f) * 200, -100f..100f, onChange = { v -> t { it.copy(y = 0.5f + v / 200f) } }, onEnd = { vm.endLive() })
        DkSlider("Scale", tr.scale * 100, 10f..500f, format = { "${it.toInt()}%" }, onChange = { v -> t { it.copy(scale = v / 100f) } }, onEnd = { vm.endLive() })
        DkSlider("Rotation", tr.rotation, -180f..180f, format = { "${it.toInt()}°" }, onChange = { v -> t { it.copy(rotation = v) } }, onEnd = { vm.endLive() })
        ChipRow {
            Chip("Rotate 90°", false) { t(false) { it.copy(rotation = ((it.rotation + 90f + 180f) % 360f) - 180f) } }
            Chip("Fill canvas", false) {
                val (W, H) = vm.project.settings.outputSize()
                val cw = c.width * (c.crop.right - c.crop.left); val ch = c.height * (c.crop.bottom - c.crop.top)
                val fit = minOf(W / cw, H / ch); val fill = maxOf(W / cw, H / ch)
                t(false) { it.copy(scale = fill / fit, x = 0.5f, y = 0.5f, rotation = 0f) }
            }
            Chip("Reset", false) { t(false) { Transform() } }
        }
    }
}

@Composable
fun MaskPanel(vm: EditorViewModel, onDone: () -> Unit) {
    val c = vm.selectedClip() ?: run { onDone(); return }
    val m = c.mask
    fun set(n: Mask, live: Boolean = true) = vm.updateClip(c.id, live) { it.copy(mask = n) }
    ToolPanel("Mask", onDone) {
        ChipRow { MaskShape.entries.forEach { s -> Chip(s.label, m.shape == s) { set(m.copy(shape = s), false) } } }
        if (m.shape != MaskShape.NONE) Column {
            DkSlider("Center X", m.centerX * 100, 0f..100f, onChange = { set(m.copy(centerX = it / 100f)) }, onEnd = { vm.endLive() })
            DkSlider("Center Y", m.centerY * 100, 0f..100f, onChange = { set(m.copy(centerY = it / 100f)) }, onEnd = { vm.endLive() })
            DkSlider("Size", m.size * 100, 2f..150f, onChange = { set(m.copy(size = it / 100f)) }, onEnd = { vm.endLive() })
            DkSlider("Feather", m.feather * 100, 0f..100f, onChange = { set(m.copy(feather = it / 100f)) }, onEnd = { vm.endLive() })
            DkSlider("Rotation", m.rotation, -180f..180f, format = { "${it.toInt()}°" }, onChange = { set(m.copy(rotation = it)) }, onEnd = { vm.endLive() })
            ToggleRow("Invert", m.invert) { set(m.copy(invert = it), false) }
        }
    }
}

@Composable
fun OpacityPanel(vm: EditorViewModel, onDone: () -> Unit) {
    val c = vm.selectedClip(); val tx = vm.selectedText(); val o = vm.selectedOverlay()
    val v = c?.opacity ?: tx?.opacity ?: o?.opacity ?: run { onDone(); return }
    ToolPanel("Opacity", onDone) {
        DkSlider("Opacity", v * 100, 0f..100f, format = { "${it.toInt()}%" }, onChange = { n ->
            val f = n / 100f
            c?.let { vm.updateClip(it.id, true) { x -> x.copy(opacity = f) } }
            tx?.let { vm.updateText(it.id, true) { x -> x.copy(opacity = f) } }
            o?.let { vm.updateOverlay(it.id, true) { x -> x.copy(opacity = f) } }
        }, onEnd = { vm.endLive() })
    }
}

@Composable
fun SlipPanel(vm: EditorViewModel, onDone: () -> Unit) {
    val c = vm.selectedClip(); val a = vm.selectedAudio()
    if (c == null && a == null) { onDone(); return }
    val start = c?.trimStartMs ?: a!!.trimStartMs
    ToolPanel("Slip", onDone) {
        Text("Drag left/right to change which part of the source plays, keeping the same length.", color = DkColors.TextDim, fontSize = 12.sp)
        Spacer(Modifier.height(8.dp))
        Box(
            Modifier.fillMaxWidth().height(54.dp).background(DkColors.Panel2, RoundedCornerShape(10.dp))
                .pointerInput(c?.id ?: a?.id) {
                    detectHorizontalDragGestures(onDragEnd = { vm.endLive() }) { ch, dx ->
                        ch.consume()
                        val ms = (-dx * 12).toLong() // 12 ms of source per pixel
                        c?.let { vm.slipClip(it.id, ms, true) }
                        a?.let { vm.slipAudio(it.id, ms, true) }
                    }
                },
            contentAlignment = Alignment.Center,
        ) { Text("◀  Source start ${formatSec(start)}  ▶", color = DkColors.Text) }
    }
}

@Composable
fun AudioFxPanel(vm: EditorViewModel, onDone: () -> Unit) {
    val c = vm.selectedClip(); val a = vm.selectedAudio()
    val cur = c?.audioFx ?: a?.audioFx ?: run { onDone(); return }
    ToolPanel("Audio FX", onDone) {
        @OptIn(ExperimentalLayoutApi::class)
        FlowRow { AudioFx.entries.forEach { f -> Chip(f.label, cur == f) {
            c?.let { vm.updateClip(it.id) { x -> x.copy(audioFx = f) } }
            a?.let { vm.updateAudio(it.id) { x -> x.copy(audioFx = f) } }
        } } }
        Text("Preview audio refreshes in a moment after a change.", color = DkColors.TextDim, fontSize = 11.sp)
    }
}

@Composable
fun FadeClipPanel(vm: EditorViewModel, onDone: () -> Unit) {
    val c = vm.selectedClip() ?: run { onDone(); return }
    val maxFade = (c.durationMs / 2f / 1000f).coerceIn(0.1f, 10f)
    ToolPanel("Fade audio", onDone) {
        DkSlider("Fade in", c.fadeInMs / 1000f, 0f..maxFade, format = { "%.1fs".format(it) },
            onChange = { vm.updateClip(c.id, true) { x -> x.copy(fadeInMs = (it * 1000).toLong()) } }, onEnd = { vm.endLive() })
        DkSlider("Fade out", c.fadeOutMs / 1000f, 0f..maxFade, format = { "%.1fs".format(it) },
            onChange = { vm.updateClip(c.id, true) { x -> x.copy(fadeOutMs = (it * 1000).toLong()) } }, onEnd = { vm.endLive() })
    }
}

@Composable
fun GreenScreenPanel(vm: EditorViewModel, onDone: () -> Unit) {
    val c = vm.selectedClip(); val o = vm.selectedOverlay()
    val k = c?.chroma ?: o?.chroma ?: run { onDone(); return }
    fun set(n: ChromaKey, live: Boolean = true) {
        c?.let { vm.updateClip(it.id, live) { x -> x.copy(chroma = n) } }
        o?.let { vm.updateOverlay(it.id, live) { x -> x.copy(chroma = n) } }
    }
    ToolPanel("Green screen", onDone) {
        ToggleRow("Remove background colour", k.enabled) { set(k.copy(enabled = it), false) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Key colour", color = DkColors.TextDim, fontSize = 12.sp, modifier = Modifier.padding(end = 8.dp))
            listOf(0xFF00FF00.toInt(), 0xFF00B140.toInt(), 0xFF0047BB.toInt(), 0xFF0000FF.toInt(), 0xFFFFFFFF.toInt(), 0xFF000000.toInt())
                .forEach { col -> ColorDot(Color(col), k.color == col, 26) { set(k.copy(color = col, enabled = true), false) } }
        }
        DkSlider("Strength", k.strength * 100, 0f..100f, onChange = { set(k.copy(strength = it / 100f)) }, onEnd = { vm.endLive() })
        DkSlider("Smoothness", k.smoothness * 100, 0f..100f, onChange = { set(k.copy(smoothness = it / 100f)) }, onEnd = { vm.endLive() })
    }
}

@Composable
fun PhotoDurationPanel(vm: EditorViewModel, onDone: () -> Unit) {
    val c = vm.selectedClip() ?: run { onDone(); return }
    ToolPanel("Duration", onDone) {
        DkSlider("Photo duration", c.durationMs / 1000f, 0.5f..(c.sourceDurationMs / 1000f).coerceAtLeast(1f), format = { "%.1fs".format(it) },
            onChange = { v -> vm.updateClip(c.id, true) { it.copy(trimEndMs = (it.trimStartMs + v * 1000 * it.speed).toLong().coerceAtMost(it.sourceDurationMs)) } },
            onEnd = { vm.endLive() })
    }
}

/** Ken Burns style auto motion: writes a start and an end keyframe (rendered + exported by the normal keyframe engine). */
private enum class AutoMotion(val label: String) {
    ZOOM_IN("Zoom in"), ZOOM_OUT("Zoom out"), PAN_LEFT("Pan left"), PAN_RIGHT("Pan right"), PAN_UP("Pan up"), PAN_DOWN("Pan down"),
    ZOOM_ROTATE("Zoom + tilt"), PUNCH("Punch-in"),
}

@Composable
fun AutoMotionPanel(vm: EditorViewModel, onDone: () -> Unit) {
    val c = vm.selectedClip() ?: run { onDone(); return }
    var strength by remember { mutableFloatStateOf(40f) }
    var last by remember { mutableStateOf<AutoMotion?>(null) }
    fun apply(m: AutoMotion) {
        last = m
        val k = strength / 100f
        val base = c.transform
        val zoom = 1f + 0.35f * k
        val pan = 0.12f * k
        val (a, b) = when (m) {
            AutoMotion.ZOOM_IN -> base.copy(scale = base.scale) to base.copy(scale = base.scale * zoom)
            AutoMotion.ZOOM_OUT -> base.copy(scale = base.scale * zoom) to base.copy(scale = base.scale)
            AutoMotion.PAN_LEFT -> base.copy(scale = base.scale * (1f + pan * 2.2f), x = base.x + pan) to base.copy(scale = base.scale * (1f + pan * 2.2f), x = base.x - pan)
            AutoMotion.PAN_RIGHT -> base.copy(scale = base.scale * (1f + pan * 2.2f), x = base.x - pan) to base.copy(scale = base.scale * (1f + pan * 2.2f), x = base.x + pan)
            AutoMotion.PAN_UP -> base.copy(scale = base.scale * (1f + pan * 2.2f), y = base.y + pan) to base.copy(scale = base.scale * (1f + pan * 2.2f), y = base.y - pan)
            AutoMotion.PAN_DOWN -> base.copy(scale = base.scale * (1f + pan * 2.2f), y = base.y - pan) to base.copy(scale = base.scale * (1f + pan * 2.2f), y = base.y + pan)
            AutoMotion.ZOOM_ROTATE -> base.copy(rotation = base.rotation - 3f * k) to base.copy(scale = base.scale * zoom, rotation = base.rotation + 3f * k)
            AutoMotion.PUNCH -> base to base.copy(scale = base.scale * zoom)
        }
        val d = c.durationMs
        val keys = if (m == AutoMotion.PUNCH) listOf(
            com.dk.videoeditor.model.Keyframe(0, a, c.opacity),
            com.dk.videoeditor.model.Keyframe((d * 0.45f).toLong(), a, c.opacity),
            com.dk.videoeditor.model.Keyframe((d * 0.55f).toLong(), b, c.opacity),
            com.dk.videoeditor.model.Keyframe(d, b, c.opacity),
        ) else listOf(com.dk.videoeditor.model.Keyframe(0, a, c.opacity), com.dk.videoeditor.model.Keyframe(d, b, c.opacity))
        vm.updateClip(c.id) { it.copy(keyframes = keys) }
    }
    ToolPanel("Auto motion", onDone) {
        Text("Smooth zoom / pan over the whole clip (Ken Burns), great for photos. It writes normal keyframes, so you can still edit them.", color = DkColors.TextDim, fontSize = 11.sp)
        ChipRow { AutoMotion.entries.forEach { m -> Chip(m.label, last == m) { apply(m) } } }
        DkSlider("Strength", strength, 5f..100f, format = { "${it.toInt()}%" }, onChange = { strength = it }, onEnd = { last?.let { apply(it) } })
        ChipRow { Chip("Remove motion", false) { last = null; vm.updateClip(c.id) { it.copy(keyframes = emptyList()) } } }
    }
}


// ------------------------------------------------------------------ overlay crop & mask

/** Frame of the selected overlay at the playhead (video) or the picture itself (photo / sticker). */
@Composable
private fun overlayFrame(vm: EditorViewModel, o: OverlayItem): androidx.compose.ui.graphics.ImageBitmap? {
    val rel = (vm.playhead - o.startMs).coerceIn(0, o.durationMs)
    val srcMs = if (o.kind == OverlayKind.VIDEO) {
        val span = (o.sourceDurationMs - o.trimStartMs).coerceAtLeast(1)
        (if (o.loop && rel >= span) o.trimStartMs + rel % span else o.trimStartMs + rel) / 500 * 500
    } else 0L
    val img by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, o.uri, srcMs, o.kind) {
        val u = o.uri ?: return@produceState
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                if (o.kind == OverlayKind.VIDEO) vm.thumbs.get(u, srcMs, 480) else vm.frames.photo(u, 720, ChromaKey(), true)
            }.getOrNull()
        }?.asImageBitmap()
    }
    return img
}

/** Source size of an overlay (falls back to the loaded frame, then square). */
private fun overlaySrc(o: OverlayItem, img: androidx.compose.ui.graphics.ImageBitmap?): Pair<Float, Float> = when {
    o.width > 0 && o.height > 0 -> o.width.toFloat() to o.height.toFloat()
    img != null -> img.width.toFloat() to img.height.toFloat()
    else -> 1f to 1f
}

@Composable
fun OverlayCropPanel(vm: EditorViewModel, onDone: () -> Unit) {
    val o = vm.selectedOverlay() ?: run { onDone(); return }
    val img = overlayFrame(vm, o)
    val (srcW, srcH) = overlaySrc(o, img)
    var lock by remember(o.id) { mutableStateOf<Float?>(null) }
    var preset by remember(o.id) { mutableStateOf(if (o.crop.isFull) "Original" else "Free") }
    fun set(n: CropRect, live: Boolean = true) = vm.updateOverlay(o.id, live) { it.copy(crop = n) }
    fun ratio(rw: Float, rh: Float) {
        val src = srcW / srcH; val target = rw / rh
        set(if (target < src) { val w = target / src; CropRect((1 - w) / 2, 0f, (1 + w) / 2, 1f) }
            else { val h = src / target; CropRect(0f, (1 - h) / 2, 1f, (1 + h) / 2) }, false)
    }
    val presets = listOf("1:1" to (1f to 1f), "16:9" to (16f to 9f), "9:16" to (9f to 16f), "4:5" to (4f to 5f))
    ToolPanel("Crop", onDone) {
        ChipRow {
            Chip("Free", preset == "Free", isCompactWidth()) { preset = "Free"; lock = null }
            Chip("Original", preset == "Original", isCompactWidth()) { preset = "Original"; lock = null; set(CropRect(), false) }
            presets.forEach { (n, r) -> Chip(n, preset == n, isCompactWidth()) { preset = n; lock = r.first / r.second; ratio(r.first, r.second) } }
        }
        CropFrameBox(o.id, img, srcW, srcH, o.crop, lock, onChange = { set(it) }, onEnd = { vm.endLive() })
        Text("Corner kheencho = size, box kheencho = jagah. Crop pehle lagta hai, phir Mask.", color = DkColors.TextDim, fontSize = 11.sp)
    }
}

@Composable
fun OverlayMaskPanel(vm: EditorViewModel, onDone: () -> Unit) {
    val o = vm.selectedOverlay() ?: run { onDone(); return }
    val m = o.mask
    fun set(n: Mask, live: Boolean = true) = vm.updateOverlay(o.id, live) { it.copy(mask = n) }
    val img = overlayFrame(vm, o)
    val (srcW0, srcH0) = overlaySrc(o, img)
    // the mask lives in the cropped box
    val cw = (o.crop.right - o.crop.left).coerceIn(0.02f, 1f); val ch = (o.crop.bottom - o.crop.top).coerceIn(0.02f, 1f)
    val boxW = srcW0 * cw; val boxH = srcH0 * ch
    ToolPanel("Mask", onDone) {
        ChipRow { MaskShape.entries.forEach { s -> Chip(s.label, m.shape == s, isCompactWidth()) { set(m.copy(shape = s), false) } } }
        if (m.shape != MaskShape.NONE) {
            MaskFrameBox(o.id, img, o.crop, boxW, boxH, m, onChange = { set(it) }, onEnd = { vm.endLive() })
            DkSlider("Feather", m.feather * 100, 0f..100f, onChange = { set(m.copy(feather = it / 100f)) }, onEnd = { vm.endLive() })
            DkSlider("Size", m.size * 100, 2f..200f, onChange = { set(m.copy(size = it / 100f)) }, onEnd = { vm.endLive() })
            DkSlider("Rotation", m.rotation, -180f..180f, format = { "${it.toInt()}°" }, onChange = { set(m.copy(rotation = it)) }, onEnd = { vm.endLive() })
            DkSlider("Position X", m.centerX * 100, 0f..100f, onChange = { set(m.copy(centerX = it / 100f)) }, onEnd = { vm.endLive() })
            DkSlider("Position Y", m.centerY * 100, 0f..100f, onChange = { set(m.copy(centerY = it / 100f)) }, onEnd = { vm.endLive() })
            ToggleRow("Invert mask", m.invert) { set(m.copy(invert = it), false) }
        }
    }
}

/** Cropped overlay frame with the mask outline: drag = move, pinch = size, twist = rotate. */
@Composable
private fun MaskFrameBox(
    key: String, img: androidx.compose.ui.graphics.ImageBitmap?, crop: CropRect, boxW: Float, boxH: Float, mask: Mask,
    onChange: (Mask) -> Unit, onEnd: () -> Unit,
) {
    val cur by rememberUpdatedState(mask)
    val shown = img ?: com.dk.videoeditor.ui.canvas.LocalPreviewPlaceholder.current
    BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical = 6.dp), contentAlignment = Alignment.Center) {
        val conf = androidx.compose.ui.platform.LocalConfiguration.current
        val maxH = (conf.screenHeightDp * (if (conf.screenWidthDp > conf.screenHeightDp) 0.36f else 0.22f)).dp
        val ar = (boxW / boxH.coerceAtLeast(1f)).coerceIn(0.2f, 5f)
        val bw = minOf(maxWidth, maxH * ar)
        val bh = bw / ar
        Box(
            Modifier.size(bw, bh).background(Color(0xFF0B0B0C)).clipToBounds()
                .pointerInput(key) {
                    val box = size
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        var moved = false
                        do {
                            val ev = awaitPointerEvent()
                            val pan = ev.calculatePan()
                            val zoom = ev.calculateZoom()
                            val rot = ev.calculateRotation()
                            if (pan != Offset.Zero || zoom != 1f || rot != 0f) {
                                moved = true
                                val m = cur
                                onChange(m.copy(
                                    centerX = (m.centerX + pan.x / box.width).coerceIn(0f, 1f),
                                    centerY = (m.centerY + pan.y / box.height).coerceIn(0f, 1f),
                                    size = (m.size * zoom).coerceIn(0.02f, 2f),
                                    rotation = (((m.rotation + rot) + 540f) % 360f) - 180f,
                                ))
                                ev.changes.forEach { it.consume() }
                            }
                        } while (ev.changes.any { it.pressed })
                        if (moved) onEnd()
                    }
                },
        ) {
            androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
                val W = size.width; val H = size.height
                shown?.let { im ->
                    val sl = (crop.left * im.width).toInt(); val st = (crop.top * im.height).toInt()
                    val sw = ((crop.right - crop.left) * im.width).toInt().coerceAtLeast(1)
                    val sh = ((crop.bottom - crop.top) * im.height).toInt().coerceAtLeast(1)
                    drawImage(im, androidx.compose.ui.unit.IntOffset(sl, st), androidx.compose.ui.unit.IntSize(sw, sh),
                        dstSize = androidx.compose.ui.unit.IntSize(W.toInt(), H.toInt()))
                }
                val p = com.dk.videoeditor.engine.render.OverlayMask.path(mask, W, H) ?: return@Canvas
                val path = p.asComposePath()
                withTransform({ translate(W / 2f, H / 2f) }) {
                    clipPath(path, if (mask.invert) androidx.compose.ui.graphics.ClipOp.Intersect else androidx.compose.ui.graphics.ClipOp.Difference) {
                        drawRect(Color.Black.copy(alpha = 0.62f), Offset(-W, -H), Size(W * 2, H * 2))
                    }
                    drawPath(path, DkColors.Yellow, style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
                }
            }
        }
    }
}
