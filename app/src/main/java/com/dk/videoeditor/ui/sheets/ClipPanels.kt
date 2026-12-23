package com.dk.videoeditor.ui.sheets

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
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
    fun set(n: CropRect, live: Boolean = true) = vm.updateClip(c.id, live) { it.copy(crop = n) }
    fun ratio(rw: Float, rh: Float) {
        // largest centred crop with the requested aspect
        val src = c.width.toFloat() / c.height
        val target = rw / rh
        val n = if (target < src) { val w = target / src; CropRect((1 - w) / 2, 0f, (1 + w) / 2, 1f) }
        else { val h = src / target; CropRect(0f, (1 - h) / 2, 1f, (1 + h) / 2) }
        set(n, false)
    }
    ToolPanel("Crop", onDone) {
        ChipRow {
            Chip("Original", cr.isFull) { set(CropRect(), false) }
            Chip("9:16", false) { ratio(9f, 16f) }
            Chip("1:1", false) { ratio(1f, 1f) }
            Chip("4:5", false) { ratio(4f, 5f) }
            Chip("3:4", false) { ratio(3f, 4f) }
            Chip("16:9", false) { ratio(16f, 9f) }
        }
        Column(Modifier.verticalScroll(rememberScrollState())) {
            DkSlider("Left", cr.left * 100, 0f..90f, onChange = { set(cr.copy(left = (it / 100f).coerceAtMost(cr.right - 0.1f))) }, onEnd = { vm.endLive() })
            DkSlider("Right", cr.right * 100, 10f..100f, onChange = { set(cr.copy(right = (it / 100f).coerceAtLeast(cr.left + 0.1f))) }, onEnd = { vm.endLive() })
            DkSlider("Top", cr.top * 100, 0f..90f, onChange = { set(cr.copy(top = (it / 100f).coerceAtMost(cr.bottom - 0.1f))) }, onEnd = { vm.endLive() })
            DkSlider("Bottom", cr.bottom * 100, 10f..100f, onChange = { set(cr.copy(bottom = (it / 100f).coerceAtLeast(cr.top + 0.1f))) }, onEnd = { vm.endLive() })
        }
    }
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
        if (m.shape != MaskShape.NONE) Column(Modifier.verticalScroll(rememberScrollState())) {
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
