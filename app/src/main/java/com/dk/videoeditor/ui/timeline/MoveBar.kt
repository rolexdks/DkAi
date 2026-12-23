package com.dk.videoeditor.ui.timeline

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Move tool for the selected timeline item: a back and a forward button.
 *  - tap  = one small step (0.1 s; for main-track clips one place in the order),
 *  - hold = keeps moving and gets faster the longer it is held, stops the moment the finger lifts.
 * The playhead follows the item so it never leaves the screen. One hold / tap = one undo step.
 */
@Composable
fun MoveBar(vm: EditorViewModel, onClose: () -> Unit) {
    val sel = vm.selection
    val isClip = sel is Selection.Clip
    val start = vm.layerStartMs(sel)
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onClose) { Icon(Icons.Default.KeyboardArrowDown, "Back", tint = DkColors.Text) }
        HoldMoveButton(vm, forward = false, isClip = isClip, modifier = Modifier.weight(1f))
        Column(Modifier.padding(horizontal = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Move", color = DkColors.Yellow, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            Text(
                if (isClip) "Clip ${vm.clipIndex(sel) + 1}/${vm.project.clips.size}" else start?.let { fmt(it) } ?: "-",
                color = DkColors.Text, fontSize = 12.sp,
            )
            Text(if (isClip) "tap = 1 place" else "tap = 0.1 s · hold = fast", color = DkColors.TextDim, fontSize = 10.sp)
        }
        HoldMoveButton(vm, forward = true, isClip = isClip, modifier = Modifier.weight(1f))
    }
}

private fun fmt(ms: Long): String {
    val s = ms / 1000; val t = (ms % 1000) / 100
    return "%d:%02d.%d".format(s / 60, s % 60, t)
}

@Composable
private fun HoldMoveButton(vm: EditorViewModel, forward: Boolean, isClip: Boolean, modifier: Modifier) {
    var pressed by remember { mutableStateOf(false) }
    val haptic = LocalHapticFeedback.current
    val dir = if (forward) 1 else -1
    Box(
        modifier
            .height(52.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(if (pressed) DkColors.Yellow else Color(0xFF1C1C1E))
            .border(1.dp, DkColors.Yellow.copy(alpha = 0.6f), RoundedCornerShape(14.dp))
            .pointerInput(isClip, forward) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false).consume()
                    pressed = true
                    val job = vm.uiScope.launch {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        if (isClip) {
                            vm.moveSelectedClip(dir)
                            delay(450)
                            while (isActive) { vm.moveSelectedClip(dir); delay(260) }
                        } else {
                            // tap: one 0.1 s step at once
                            vm.nudgeSelected(dir * 100L, live = true)
                            delay(280)
                            // hold: continuous, accelerating (0.5 s/s -> about 30 s of timeline per second)
                            val t0 = System.nanoTime()
                            var last = t0
                            var carry = 0.0
                            while (isActive) {
                                delay(16)
                                val now = System.nanoTime()
                                val held = (now - t0) / 1e9
                                val speed = (500.0 * (1.0 + held * 1.6) * (1.0 + held * 1.6)).coerceAtMost(30_000.0) // ms per second
                                carry += speed * (now - last) / 1e9
                                last = now
                                val step = carry.toLong()
                                if (step != 0L) { carry -= step; if (!vm.nudgeSelected(dir * step, live = true)) break }
                            }
                        }
                    }
                    waitForUpOrCancellation()
                    job.cancel()
                    pressed = false
                    if (!isClip) vm.endNudge()
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val tint = if (pressed) Color.Black else DkColors.Text
            if (!forward) Icon(Icons.Default.ChevronLeft, "Move back", tint = tint, modifier = Modifier.size(30.dp))
            Text(if (forward) "Forward" else "Back", color = tint, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            if (forward) Icon(Icons.Default.ChevronRight, "Move forward", tint = tint, modifier = Modifier.size(30.dp))
        }
    }
}
