package com.dk.videoeditor.engine.render

import android.graphics.Matrix
import android.graphics.Path
import com.dk.videoeditor.model.Mask
import com.dk.videoeditor.model.MaskShape
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * Mask shapes of an overlay, in the overlay's own box: (0,0) is the box centre, the box is [bw] x [bh] px, y down.
 * One function for the renderer (preview + export) and for the outline in the mask editor, so they always match.
 */
object OverlayMask {
    /** Path of the visible area (before invert / feather), or null for no mask. */
    fun path(m: Mask, bw: Float, bh: Float): Path? {
        if (m.shape == MaskShape.NONE) return null
        // same units as the main-track mask shader: radius = size / 2 of the box height
        val small = bh
        val r = (m.size * 0.5f * small).coerceAtLeast(1f)
        val big = 4f * max(bw, bh) + r
        val p = Path()
        when (m.shape) {
            MaskShape.LINEAR -> p.addRect(-big, -big, big, 0f, Path.Direction.CW)
            MaskShape.MIRROR -> { val hw = (m.size * small * 0.5f).coerceAtLeast(1f); p.addRect(-big, -hw, big, hw, Path.Direction.CW) }
            MaskShape.CIRCLE -> p.addCircle(0f, 0f, r, Path.Direction.CW)
            MaskShape.RECTANGLE -> {
                val hy = r; val hx = r * bw / bh.coerceAtLeast(1f)
                p.addRect(-hx, -hy, hx, hy, Path.Direction.CW)
            }
            MaskShape.HEART -> {
                val k = r / 16f
                for (i in 0..72) {
                    val t = 2 * PI * i / 72
                    val x = (16 * sin(t).pow(3)).toFloat() * k
                    val y = -(13 * cos(t) - 5 * cos(2 * t) - 2 * cos(3 * t) - cos(4 * t)).toFloat() * k
                    if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
                }
                p.close()
            }
            MaskShape.STAR -> {
                for (i in 0 until 10) {
                    val rr = if (i % 2 == 0) r else r * 0.45f
                    val a = -PI / 2 + PI * i / 5
                    val x = (cos(a) * rr).toFloat(); val y = (sin(a) * rr).toFloat()
                    if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
                }
                p.close()
            }
            MaskShape.NONE -> return null
        }
        val mx = Matrix()
        mx.postRotate(m.rotation)
        mx.postTranslate((m.centerX - 0.5f) * bw, (m.centerY - 0.5f) * bh)
        p.transform(mx)
        return p
    }

    /** Soft edge width in px for the box. */
    fun featherPx(m: Mask, bw: Float, bh: Float): Float = m.feather.coerceIn(0f, 1f) * 0.5f * bh * 0.6f
}
