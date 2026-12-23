package com.dk.videoeditor.ui.timeline

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dk.videoeditor.editor.EditorViewModel
import com.dk.videoeditor.model.Selection
import com.dk.videoeditor.ui.theme.DkColors
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import androidx.compose.runtime.withFrameNanos

/**
 * Back / Forward hold buttons under the timeline.
 *  - "Timeline" mode (default): the timeline itself glides back / forward under the white cursor,
 *    so you can look how far the video, music or text goes. Nothing on the timeline is changed.
 *  - "Item" mode: the selected layer slides, the timeline glides with it by the same amount
 *    (it never jumps to the cursor).
 * Tap = a small step, hold = keeps going and speeds up the longer it is held, lift = stops there.
 */
@Composable
fun MoveBar(vm: EditorViewModel, onClose: () -> Unit) {
    val sel = vm.selection
    val canMoveItem = sel !is Selection.None && sel !is Selection.CaptionsTrack
    var itemMode by remember(sel) { mutableStateOf(false) }
    val pos by vm.preview.position.collectAsState()
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onClose) { Icon(Icons.Default.KeyboardArrowDown, "Back", tint = DkColors.Text) }
        HoldMoveButton(vm, forward = false, item = itemMode, modifier = Modifier.weight(1f))
        Column(Modifier.width(140.dp).padding(horizontal = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            if (canMoveItem) {
                Row(Modifier.clip(RoundedCornerShape(10.dp)).background(Color(0xFF1C1C1E))) {
                    ModeChip("Timeline", !itemMode) { itemMode = false }
                    ModeChip("Item", itemMode) { itemMode = true }
                }
            } else Text("Timeline", color = DkColors.Yellow, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            Spacer(Modifier.height(3.dp))
            val label = if (itemMode) {
                if (sel is Selection.Clip) "Clip ${vm.clipIndex(sel) + 1}/${vm.project.clips.size}" else vm.layerStartMs(sel)?.let { "starts " + fmt(it) } ?: "-"
            } else "${fmt(pos)} / ${fmt(vm.project.durationMs)}"
            Text(label, color = DkColors.Text, fontSize = 11.sp, maxLines = 1)
        }
        HoldMoveButton(vm, forward = true, item = itemMode, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun ModeChip(text: String, on: Boolean, onClick: () -> Unit) {
    Text(
        text,
        color = if (on) Color.Black else DkColors.Text,
        fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false,
        modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(if (on) DkColors.Yellow else Color.Transparent)
            .clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 5.dp),
    )
}

private fun fmt(ms: Long): String {
    val s = ms / 1000; val t = (ms % 1000) / 100
    return "%d:%02d.%d".format(s / 60, s % 60, t)
}

@Composable
private fun HoldMoveButton(vm: EditorViewModel, forward: Boolean, item: Boolean, modifier: Modifier) {
    var pressed by remember { mutableStateOf(false) }
    val haptic = LocalHapticFeedback.current
    // composition scope: has the display frame clock, so the glide runs once per screen refresh
    val scope = rememberCoroutineScope()
    val dir = if (forward) 1 else -1
    val isClip = vm.selection is Selection.Clip
    Box(
        modifier
            .height(52.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(if (pressed) DkColors.Yellow else Color(0xFF1C1C1E))
            .border(1.dp, DkColors.Yellow.copy(alpha = 0.6f), RoundedCornerShape(14.dp))
            .pointerInput(item, forward, isClip) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false).consume()
                    pressed = true
                    val job = scope.launch {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        if (item && isClip) {
                            // main-track clips keep their order: one place per step
                            vm.moveSelectedClip(dir)
                            delay(450)
                            while (isActive) { vm.moveSelectedClip(dir); delay(300) }
                            return@launch
                        }
                        // tap step: timeline 0.25 s, item 0.1 s
                        val tapMs = if (item) 100L else 250L
                        val ok = if (item) vm.nudgeSelected(dir * tapMs) else vm.glideTimeline(dir * tapMs)
                        if (!ok) return@launch
                        delay(260)
                        // hold: glide every display frame, accelerating smoothly
                        val base = if (item) 600.0 else 1500.0      // ms of timeline per second at the start
                        val cap = if (item) 30_000.0 else 60_000.0
                        var t0 = 0L; var last = 0L; var carry = 0.0
                        while (isActive) {
                            val now = withFrameNanos { it }
                            if (t0 == 0L) { t0 = now; last = now; continue }
                            val held = (now - t0) / 1e9
                            val speed = (base * (1.0 + held * 1.2) * (1.0 + held * 1.2)).coerceAtMost(cap)
                            carry += speed * (now - last) / 1e9
                            last = now
                            val step = carry.toLong()
                            if (step != 0L) {
                                carry -= step
                                val moved = if (item) vm.nudgeSelected(dir * step) else vm.glideTimeline(dir * step)
                                if (!moved) break
                            }
                        }
                    }
                    waitForUpOrCancellation()
                    job.cancel()
                    pressed = false
                    vm.endGlide()
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val tint = if (pressed) Color.Black else DkColors.Text
            if (!forward) Icon(Icons.Default.ChevronLeft, "Back", tint = tint, modifier = Modifier.size(30.dp))
            Text(if (forward) "Forward" else "Back", color = tint, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            if (forward) Icon(Icons.Default.ChevronRight, "Forward", tint = tint, modifier = Modifier.size(30.dp))
        }
    }
}
