package com.dk.videoeditor.engine.opengl

import com.dk.videoeditor.model.ColorGrade
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * CPU version of the video editor's GL colour grade (same maths as Shaders.kt), used for photos
 * in the Thumbnail Designer so a grade looks the same on a thumbnail as on a video clip.
 * The per-pixel colour part is baked into a 33³ 3D LUT (trilinear), the spatial part
 * (clarity, sharpen, noise reduction, vignette) runs on the pixels. Alpha is preserved.
 */
object CpuGrade {
    private const val N = 33

    private fun luma(r: Float, g: Float, b: Float) = 0.2126f * r + 0.7152f * g + 0.0722f * b
    private fun smooth(e0: Float, e1: Float, x: Float): Float { val t = ((x - e0) / (e1 - e0)).coerceIn(0f, 1f); return t * t * (3 - 2 * t) }
    private fun fract(x: Float) = x - kotlin.math.floor(x)

    /** Pointwise grade of one colour (0..1), exactly the order of the GL shader. */
    fun colour(g: ColorGrade, rgb: FloatArray, curve: ByteArray?) {
        fun n(v: Float) = (v / 100f).coerceIn(-1f, 1f)
        var r = rgb[0]; var gg = rgb[1]; var b = rgb[2]
        val ex = 2f.pow(n(g.exposure) * 2f); r *= ex; gg *= ex; b *= ex
        val temp = n(g.temperature); r += temp * 0.12f; b -= temp * 0.12f
        val tint = n(g.tint); gg -= tint * 0.10f; r += tint * 0.04f; b += tint * 0.04f
        val br = n(g.brightness) * 0.25f; r += br; gg += br; b += br
        val ct = 1f + n(g.contrast); r = (r - 0.5f) * ct + 0.5f; gg = (gg - 0.5f) * ct + 0.5f; b = (b - 0.5f) * ct + 0.5f
        val L = luma(r, gg, b).coerceIn(0f, 1f)
        val tone = n(g.shadows) * 0.3f * (1f - smooth(0f, 0.55f, L)) + n(g.highlights) * 0.3f * smooth(0.45f, 1f, L) +
            n(g.whites) * 0.2f * smooth(0.7f, 1f, L) + n(g.blacks) * 0.2f * (1f - smooth(0f, 0.3f, L))
        r += tone; gg += tone; b += tone
        val wg = g.wheelGlobal.toRgb(); val ws = g.wheelShadows.toRgb(); val wm = g.wheelMidtones.toRgb(); val wh = g.wheelHighlights.toRgb()
        val ks = 1f - smooth(0f, 0.5f, L); val km = 1f - abs(L - 0.5f) * 2f; val kh = smooth(0.5f, 1f, L)
        r += wg[0] + ws[0] * ks + wm[0] * km + wh[0] * kh
        gg += wg[1] + ws[1] * ks + wm[1] * km + wh[1] * kh
        b += wg[2] + ws[2] * ks + wm[2] * km + wh[2] * kh
        r = r.coerceIn(0f, 1f); gg = gg.coerceIn(0f, 1f); b = b.coerceIn(0f, 1f)
        val l2 = luma(r, gg, b); val s = 1f + n(g.saturation)
        r = (l2 + (r - l2) * s).coerceIn(0f, 1f); gg = (l2 + (gg - l2) * s).coerceIn(0f, 1f); b = (l2 + (b - l2) * s).coerceIn(0f, 1f)
        if (g.hsl.any { !it.isZero }) {
            // same rgb2hsv / hsv2rgb as the GL shader (pure Kotlin, so unit tests can run it too)
            val mx = max(r, max(gg, b)); val mn = min(r, min(gg, b)); val dd = mx - mn
            var h = when {
                dd < 1e-6f -> 0f
                mx == r -> fract(((gg - b) / dd) / 6f + 1f)
                mx == gg -> ((b - r) / dd + 2f) / 6f
                else -> ((r - gg) / dd + 4f) / 6f
            }
            var sa = if (mx > 1e-6f) dd / mx else 0f; var v = mx
            val w0 = smooth(0.02f, 0.2f, sa)
            var ah = 0f; var asat = 0f; var al = 0f
            val centers = floatArrayOf(0f, 30f, 60f, 120f, 180f, 230f, 275f, 315f)
            for (i in 0 until 8) {
                val d0 = abs(h - centers[i] / 360f); val d = min(d0, 1f - d0)
                val w = max(0f, 1f - d / 0.11f) * w0
                val band = g.hsl[i]
                ah += n(band.hue) * w; asat += n(band.saturation) * w; al += n(band.luminance) * w
            }
            h = fract(h + ah * (30f / 360f) + 1f)
            sa = (sa * (1f + asat)).coerceIn(0f, 1f)
            v = (v * (1f + al * 0.6f)).coerceIn(0f, 1f)
            fun ch(k: Float): Float { val p = abs(fract(h + k) * 6f - 3f); return v * (1f + ((p - 1f).coerceIn(0f, 1f) - 1f) * sa) }
            r = ch(1f); gg = ch(2f / 3f); b = ch(1f / 3f)
        }
        if (curve != null) {
            r = (curve[(r * 255f + 0.5f).toInt().coerceIn(0, 255) * 3].toInt() and 255) / 255f
            gg = (curve[(gg * 255f + 0.5f).toInt().coerceIn(0, 255) * 3 + 1].toInt() and 255) / 255f
            b = (curve[(b * 255f + 0.5f).toInt().coerceIn(0, 255) * 3 + 2].toInt() and 255) / 255f
        }
        val fade = n(g.fade).coerceAtLeast(0f)
        r = r * (1f - fade * 0.35f) + fade * 0.12f; gg = gg * (1f - fade * 0.35f) + fade * 0.12f; b = b * (1f - fade * 0.35f) + fade * 0.12f
        rgb[0] = r.coerceIn(0f, 1f); rgb[1] = gg.coerceIn(0f, 1f); rgb[2] = b.coerceIn(0f, 1f)
    }

    fun lut(g: ColorGrade): FloatArray {
        val curve = if (g.curves.isIdentity) null else CurveLut.build(listOf(g.curves))
        val out = FloatArray(N * N * N * 3)
        val c = FloatArray(3)
        var i = 0
        for (bi in 0 until N) for (gi in 0 until N) for (ri in 0 until N) {
            c[0] = ri / (N - 1f); c[1] = gi / (N - 1f); c[2] = bi / (N - 1f)
            colour(g, c, curve)
            out[i++] = c[0]; out[i++] = c[1]; out[i++] = c[2]
        }
        return out
    }

    private fun boxBlur(src: IntArray, w: Int, h: Int, rad: Int): IntArray {
        // separable box blur on RGB (two passes), alpha ignored
        val tmp = IntArray(src.size); val out = IntArray(src.size)
        fun pass(a: IntArray, o: IntArray, horizontal: Boolean) {
            val len = if (horizontal) w else h; val lines = if (horizontal) h else w
            for (line in 0 until lines) {
                var sr = 0; var sg = 0; var sb = 0
                fun at(k: Int): Int { val kk = k.coerceIn(0, len - 1); return if (horizontal) a[line * w + kk] else a[kk * w + line] }
                for (k in -rad..rad) { val p = at(k); sr += (p shr 16) and 255; sg += (p shr 8) and 255; sb += p and 255 }
                val div = 2 * rad + 1
                for (k in 0 until len) {
                    val idx = if (horizontal) line * w + k else k * w + line
                    o[idx] = (0xFF shl 24) or ((sr / div) shl 16) or ((sg / div) shl 8) or (sb / div)
                    val pin = at(k + rad + 1); val pout = at(k - rad)
                    sr += ((pin shr 16) and 255) - ((pout shr 16) and 255)
                    sg += ((pin shr 8) and 255) - ((pout shr 8) and 255)
                    sb += (pin and 255) - (pout and 255)
                }
            }
        }
        pass(src, tmp, true); pass(tmp, out, false)
        return out
    }

    /** Grades ARGB pixels (not premultiplied) of a [w]×[h] image. */
    fun apply(px: IntArray, w: Int, h: Int, g: ColorGrade): IntArray {
        if (g.isIdentity) return px
        fun n(v: Float) = (v / 100f).coerceIn(-1f, 1f)
        val out = px.copyOf()
        val clarity = n(g.clarity); val sharpen = n(g.sharpen).coerceAtLeast(0f); val nr = n(g.noiseReduction).coerceAtLeast(0f)
        val scale = max(w, h) / 1280f
        val step = max(1, (scale + 0.5f).toInt())
        val b1 = if (sharpen > 0.001f || nr > 0.001f) boxBlur(px, w, h, step) else null
        // clarity works on the mid-frequency band only (small blur minus large blur) so fine detail stays sharp
        val bS = if (abs(clarity) > 0.001f) boxBlur(px, w, h, max(1, (1.5f * scale + 0.5f).toInt())) else null
        val b2 = if (abs(clarity) > 0.001f) boxBlur(px, w, h, max(3, (6f * scale).toInt())) else null
        val lut = lut(g)
        val vg = n(g.vignette)
        val aspect = w.toFloat() / h
        val threads = Runtime.getRuntime().availableProcessors().coerceIn(1, 8)
        val rowsPer = (h + threads - 1) / threads
        val jobs = (0 until threads).map { t ->
            Thread {
                for (y in t * rowsPer until min(h, (t + 1) * rowsPer)) for (x in 0 until w) {
                    val i = y * w + x
                    val p = px[i]
                    val a = p ushr 24
                    if (a == 0) continue
                    var r = ((p shr 16) and 255) / 255f; var gg = ((p shr 8) and 255) / 255f; var b = (p and 255) / 255f
                    if (b1 != null) {
                        val q = b1[i]; val br = ((q shr 16) and 255) / 255f; val bg = ((q shr 8) and 255) / 255f; val bb = (q and 255) / 255f
                        val r0c = r; val g0c = gg; val b0c = b
                        if (nr > 0.001f) {
                            // edge-preserving (same as the GL shader): only similar neighbours are averaged
                            val sig = 0.02f + 0.045f * nr; val kk = 1f / (2f * sig * sig)
                            var ar = r; var ag = gg; var ab = b; var ws = 1f
                            for (oy in -1..1) for (ox in -1..1) {
                                if (ox == 0 && oy == 0) continue
                                val xx = (x + ox * step).coerceIn(0, w - 1); val yy = (y + oy * step).coerceIn(0, h - 1)
                                val q = px[yy * w + xx]
                                val sr = ((q shr 16) and 255) / 255f; val sg = ((q shr 8) and 255) / 255f; val sb = (q and 255) / 255f
                                val dd = (sr - r0c) * (sr - r0c) + (sg - g0c) * (sg - g0c) + (sb - b0c) * (sb - b0c)
                                val wt = kotlin.math.exp(-dd * kk)
                                ar += sr * wt; ag += sg * wt; ab += sb * wt; ws += wt
                            }
                            val k = min(1f, nr * 1.2f)
                            r += (ar / ws - r) * k; gg += (ag / ws - gg) * k; b += (ab / ws - b) * k
                        }
                        if (sharpen > 0.001f) { r += (r0c - br) * sharpen * 2f; gg += (g0c - bg) * sharpen * 2f; b += (b0c - bb) * sharpen * 2f }
                    }
                    if (b2 != null && bS != null) {
                        val q = b2[i]; val qs = bS[i]
                        val l = luma(r, gg, b)
                        val ls = luma(((qs shr 16) and 255) / 255f, ((qs shr 8) and 255) / 255f, (qs and 255) / 255f)
                        val lb = luma(((q shr 16) and 255) / 255f, ((q shr 8) and 255) / 255f, (q and 255) / 255f)
                        val mid = 1f - abs(l - 0.5f) * 2f
                        val d = (ls - lb) * clarity * 2f * mid
                        r += d; gg += d; b += d
                    }
                    r = r.coerceIn(0f, 1f); gg = gg.coerceIn(0f, 1f); b = b.coerceIn(0f, 1f)
                    // trilinear 3D LUT
                    val fr = r * (N - 1); val fg = gg * (N - 1); val fb = b * (N - 1)
                    val r0 = min(fr.toInt(), N - 2); val g0 = min(fg.toInt(), N - 2); val b0 = min(fb.toInt(), N - 2)
                    val dr = fr - r0; val dg = fg - g0; val db = fb - b0
                    var rr = 0f; var go = 0f; var bo = 0f
                    for (k in 0 until 8) {
                        val ir = r0 + (k and 1); val ig = g0 + ((k shr 1) and 1); val ib = b0 + ((k shr 2) and 1)
                        val wgt = (if (k and 1 == 1) dr else 1 - dr) * (if ((k shr 1) and 1 == 1) dg else 1 - dg) * (if ((k shr 2) and 1 == 1) db else 1 - db)
                        val li = ((ib * N + ig) * N + ir) * 3
                        rr += lut[li] * wgt; go += lut[li + 1] * wgt; bo += lut[li + 2] * wgt
                    }
                    if (abs(vg) > 0.001f) {
                        var dx = x.toFloat() / w - 0.5f; val dy = y.toFloat() / h - 0.5f
                        dx *= aspect
                        val vig = smooth(0.3f, 0.95f, kotlin.math.sqrt(dx * dx + dy * dy) * 1.35f)
                        if (vg > 0) { val k = 1f - vg * vig; rr *= k; go *= k; bo *= k } else { val k = -vg * vig; rr += (1 - rr) * k; go += (1 - go) * k; bo += (1 - bo) * k }
                    }
                    out[i] = (a shl 24) or ((rr * 255f + 0.5f).toInt().coerceIn(0, 255) shl 16) or ((go * 255f + 0.5f).toInt().coerceIn(0, 255) shl 8) or (bo * 255f + 0.5f).toInt().coerceIn(0, 255)
                }
            }.also { it.start() }
        }
        jobs.forEach { it.join() }
        return out
    }
}
