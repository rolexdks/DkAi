package com.dk.videoeditor.thumb

import android.graphics.Bitmap
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * High-quality enlargement for photos that are smaller than their place on the exported thumbnail.
 * Plain bilinear stretching makes blocky / mushy pixels when you zoom in the gallery; this uses a
 * separable bicubic (Catmull-Rom) filter with premultiplied alpha, then a gentle edge-aware sharpen,
 * so edges stay smooth and detailed. Runs on all CPU cores.
 */
object Upscale {
    private fun cubic(x0: Float): Float {
        val x = abs(x0)
        return when {
            x < 1f -> 1.5f * x * x * x - 2.5f * x * x + 1f
            x < 2f -> -0.5f * x * x * x + 2.5f * x * x - 4f * x + 2f
            else -> 0f
        }
    }

    private fun parallel(n: Int, body: (Int, Int) -> Unit) {
        val t = Runtime.getRuntime().availableProcessors().coerceIn(1, 8)
        val per = (n + t - 1) / t
        (0 until t).map { k -> Thread { body(k * per, min(n, (k + 1) * per)) }.also { it.start() } }.forEach { it.join() }
    }

    /** Resamples premultiplied float RGBA planes along one axis. */
    private fun pass(src: FloatArray, sw: Int, sh: Int, dw: Int, dh: Int, horizontal: Boolean): FloatArray {
        val out = FloatArray(dw * dh * 4)
        val srcLen = if (horizontal) sw else sh
        val dstLen = if (horizontal) dw else dh
        val lines = if (horizontal) sh else sw
        val scale = srcLen.toFloat() / dstLen
        // precompute taps
        val start = IntArray(dstLen); val wts = FloatArray(dstLen * 4)
        for (d in 0 until dstLen) {
            val c = (d + 0.5f) * scale - 0.5f
            val i0 = floor(c).toInt() - 1
            start[d] = i0
            var sum = 0f
            for (k in 0 until 4) { val w = cubic(c - (i0 + k)); wts[d * 4 + k] = w; sum += w }
            for (k in 0 until 4) wts[d * 4 + k] /= sum
        }
        parallel(lines) { a, b ->
            for (line in a until b) for (d in 0 until dstLen) {
                var r = 0f; var g = 0f; var bl = 0f; var al = 0f
                for (k in 0 until 4) {
                    val s = (start[d] + k).coerceIn(0, srcLen - 1)
                    val si = (if (horizontal) line * sw + s else s * sw + line) * 4
                    val w = wts[d * 4 + k]
                    r += src[si] * w; g += src[si + 1] * w; bl += src[si + 2] * w; al += src[si + 3] * w
                }
                val di = (if (horizontal) line * dw + d else d * dw + line) * 4
                out[di] = r; out[di + 1] = g; out[di + 2] = bl; out[di + 3] = al
            }
        }
        return out
    }

    fun bicubic(src: Bitmap, targetLong: Int): Bitmap {
        val sw = src.width; val sh = src.height
        val s = targetLong.toFloat() / max(sw, sh)
        if (s <= 1.05f) return src
        val dw = (sw * s).roundToInt().coerceAtLeast(1); val dh = (sh * s).roundToInt().coerceAtLeast(1)
        val px = IntArray(sw * sh).also { src.getPixels(it, 0, sw, 0, 0, sw, sh) }
        val f = FloatArray(sw * sh * 4)
        for (i in px.indices) {
            val p = px[i]; val a = (p ushr 24) / 255f
            f[i * 4] = ((p shr 16) and 255) / 255f * a; f[i * 4 + 1] = ((p shr 8) and 255) / 255f * a
            f[i * 4 + 2] = (p and 255) / 255f * a; f[i * 4 + 3] = a
        }
        val h1 = pass(f, sw, sh, dw, sh, horizontal = true)
        val v = pass(h1, dw, sh, dw, dh, horizontal = false)
        val out = IntArray(dw * dh)
        // gentle edge-aware sharpen: 3x3 unsharp, weaker on flat areas (no noise boost)
        val amount = (0.25f + 0.12f * min(4f, s)).coerceAtMost(0.7f)
        parallel(dh) { a, b ->
            for (y in a until b) for (x in 0 until dw) {
                val i = (y * dw + x) * 4
                val alpha = v[i + 3].coerceIn(0f, 1f)
                if (alpha <= 0.001f) { out[y * dw + x] = 0; continue }
                var rr = 0f; var gg = 0f; var bb = 0f
                for (oy in -1..1) for (ox in -1..1) {
                    val j = ((y + oy).coerceIn(0, dh - 1) * dw + (x + ox).coerceIn(0, dw - 1)) * 4
                    rr += v[j]; gg += v[j + 1]; bb += v[j + 2]
                }
                rr /= 9f; gg /= 9f; bb /= 9f
                val dr = v[i] - rr; val dg = v[i + 1] - gg; val db = v[i + 2] - bb
                val edge = ((abs(dr) + abs(dg) + abs(db)) * 12f).coerceIn(0f, 1f)
                val k = amount * edge
                val r = ((v[i] + dr * k) / alpha).coerceIn(0f, 1f)
                val g = ((v[i + 1] + dg * k) / alpha).coerceIn(0f, 1f)
                val bl = ((v[i + 2] + db * k) / alpha).coerceIn(0f, 1f)
                out[y * dw + x] = ((alpha * 255f + 0.5f).toInt() shl 24) or ((r * 255f + 0.5f).toInt() shl 16) or ((g * 255f + 0.5f).toInt() shl 8) or (bl * 255f + 0.5f).toInt()
            }
        }
        return Bitmap.createBitmap(dw, dh, Bitmap.Config.ARGB_8888).apply { setPixels(out, 0, dw, 0, 0, dw, dh) }
    }
}
