package com.dk.videoeditor.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dk.videoeditor.ui.theme.DkColors
import com.dk.videoeditor.voice.*
import kotlin.math.abs
import kotlin.math.hypot

internal val SelBlue = Color(0xFF0A84FF)
internal val SilenceRed = Color(0xFFFF453A)

/**
 * Peaks of the whole track (10 ms each) built from the parts' source peaks, plus a 16x smaller level
 * so a zoomed-out 2-hour track still draws in a fraction of a millisecond (lag-free while pinching).
 */
class TrackPeaks(val fine: FloatArray) {
    val coarse = FloatArray((fine.size + 15) / 16).also { c -> for (i in fine.indices) if (fine[i] > c[i / 16]) c[i / 16] = fine[i] }

    fun max(a: Int, b: Int): Float {
        var m = 0f
        val lo = a.coerceAtLeast(0); val hi = b.coerceAtMost(fine.size)
        if (hi - lo > 64) {
            var i = lo
            while (i < hi && i % 16 != 0) { if (fine[i] > m) m = fine[i]; i++ }
            while (i + 16 <= hi) { val v = coarse[i / 16]; if (v > m) m = v; i += 16 }
            while (i < hi) { if (fine[i] > m) m = fine[i]; i++ }
        } else for (i in lo until hi) if (fine[i] > m) m = fine[i]
        return m
    }

    companion object {
        fun build(p: VoiceProject, peaks: Map<String, FloatArray>): TrackPeaks {
            val pf = VoiceRender.PEAK_FRAMES
            val total = ((p.durationFrames + pf - 1) / pf).toInt()
            val out = FloatArray(total)
            var t = 0L
            for (c in p.clips) {
                val src = peaks[c.sourceId]
                if (src != null) {
                    var f = 0L
                    while (f < c.lengthFrames) {
                        val oi = ((t + f) / pf).toInt(); val si = ((c.startFrame + f) / pf).toInt()
                        if (oi < out.size && si < src.size && src[si] > out[oi]) out[oi] = src[si]
                        f += pf
                    }
                }
                t += c.lengthFrames
            }
            return TrackPeaks(out)
        }
    }
}

/** Zoom / scroll of the editor waveform (frames per pixel and the first visible frame). */
@Stable
class WaveView {
    var fpp by mutableFloatStateOf(0f)
    var left by mutableFloatStateOf(0f)
    var widthPx by mutableFloatStateOf(1f)

    fun fit(total: Long) { fpp = maxFpp(total); left = 0f }
    fun maxFpp(total: Long) = (total.toFloat() / widthPx).coerceAtLeast(MIN_FPP)
    fun clamp(total: Long) {
        fpp = fpp.coerceIn(MIN_FPP, maxFpp(total))
        left = left.coerceIn(0f, (total - fpp * widthPx).coerceAtLeast(0f))
    }
    fun zoomAround(factor: Float, px: Float, total: Long) {
        val anchor = left + px * fpp
        fpp = (fpp / factor).coerceIn(MIN_FPP, maxFpp(total))
        left = anchor - px * fpp
        clamp(total)
    }
    fun frameAt(px: Float) = (left + px * fpp).toLong()
    fun pxOf(frame: Long) = (frame - left) / fpp

    companion object { const val MIN_FPP = 60f } // 1.25 ms per pixel at the closest zoom
}

internal fun androidx.compose.ui.graphics.drawscope.DrawScope.drawFade(x0: Float, x1: Float, h: Float, rising: Boolean) {
    val path = Path()
    val n = 24
    for (i in 0..n) {
        val t = i / n.toFloat()
        val g = ClipStream.fadeCurve(if (rising) t else 1f - t)
        val x = x0 + (x1 - x0) * t
        val y = h - g * h
        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    drawPath(path, Color.White, style = Stroke(width = 2f))
}

@Composable
internal fun ToolBtn(icon: ImageVector, label: String, enabled: Boolean, onClick: () -> Unit) {
    val fg = if (enabled) DkColors.Text else DkColors.TextDim.copy(alpha = 0.45f)
    Column(
        Modifier.width(74.dp).clip(RoundedCornerShape(10.dp)).background(DkColors.Panel2).clickable(enabled = enabled, onClick = onClick).padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, null, tint = fg, modifier = Modifier.size(20.dp))
        Text(label, color = fg, fontSize = 11.sp, maxLines = 1)
    }
}

@Composable
internal fun MiniIcon(icon: ImageVector, desc: String, enabled: Boolean, onClick: () -> Unit) {
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(36.dp).clip(RoundedCornerShape(8.dp)).background(DkColors.Panel2)) {
        Icon(icon, desc, tint = if (enabled) DkColors.Text else DkColors.TextDim, modifier = Modifier.size(20.dp))
    }
}

@Composable
internal fun ToggleChip(label: String, on: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(16.dp)).background(if (on) DkColors.Yellow else DkColors.Panel2).clickable(enabled = enabled, onClick = onClick).padding(horizontal = 12.dp, vertical = 7.dp),
    ) { Text(label, color = when { on -> Color.Black; enabled -> DkColors.Text; else -> DkColors.TextDim }, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }
}

/** 1:23.4 style time (tenths of a second) for editing. */
fun fmtPrecise(frames: Long): String {
    val t = frames.coerceAtLeast(0) / (VoiceFormat.SR / 10)
    val s = t / 10
    return "%d:%02d.%d".format(s / 60, s % 60, t % 10)
}
