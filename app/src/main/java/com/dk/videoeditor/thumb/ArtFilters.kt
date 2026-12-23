package com.dk.videoeditor.thumb

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * On-device photo art filters (pure Kotlin on ARGB pixels, no internet, no AI service).
 * Every filter keeps the alpha channel, so PNG cut-outs stay transparent.
 *
 * Building blocks: edge-preserving Kuwahara smoothing (summed-area tables, O(1) per pixel),
 * soft tone quantisation, Sobel ink lines, colour-dodge sketch, halftone, relief shading.
 */
object ArtFilters {

    // ------------------------------------------------------------------ public API

    fun apply(src: IntArray, w: Int, h: Int, style: ArtStyle, amount: Float = 1f): IntArray {
        if (style == ArtStyle.NONE || amount <= 0.001f) return src
        val out = when (style) {
            ArtStyle.NONE -> src
            ArtStyle.CARTOON_2D -> cartoon2d(src, w, h)
            ArtStyle.CARTOON_3D -> cartoon3d(src, w, h)
            ArtStyle.ANIME -> anime(src, w, h)
            ArtStyle.COMIC -> comic(src, w, h)
            ArtStyle.OIL_PAINT -> oil(src, w, h)
            ArtStyle.WATERCOLOR -> watercolor(src, w, h)
            ArtStyle.PENCIL -> pencil(src, w, h, color = false)
            ArtStyle.COLOR_SKETCH -> pencil(src, w, h, color = true)
            ArtStyle.POP_ART -> popArt(src, w, h)
            ArtStyle.HDR -> hdr(src, w, h)
            ArtStyle.CINEMATIC -> grade(src) { r, g, b -> cinematic(r, g, b) }
            ArtStyle.VIVID -> grade(src) { r, g, b -> satContrast(r, g, b, 1.45f, 1.12f) }
            ArtStyle.WARM -> grade(src) { r, g, b -> warm(r, g, b, 1f) }
            ArtStyle.COOL -> grade(src) { r, g, b -> warm(r, g, b, -1f) }
            ArtStyle.VINTAGE -> vintage(src, w, h)
            ArtStyle.NOIR -> grade(src) { r, g, b -> val l = contrast(luma(r, g, b), 1.45f); floatArrayOf(l, l, l) }
            ArtStyle.DRAMATIC -> dramatic(src, w, h)
            ArtStyle.NEON -> neon(src, w, h)
            ArtStyle.DUOTONE -> duotone(src, 0xFF2B0B5E.toInt(), 0xFFFF8A00.toInt())
        }
        return if (amount >= 0.999f) out else mix(src, out, amount)
    }

    /** CPU part of the photo adjustments: highlights / shadows, sharpen, blur, vignette. */
    fun adjust(src: IntArray, w: Int, h: Int, a: PhotoAdjust): IntArray {
        var px = src
        if (a.blur > 0.5f) px = blurRgb(px, w, h, max(1, (min(w, h) * a.blur / 100f * 0.04f).roundToInt()))
        if (a.sharpen > 0.5f) px = unsharp(px, w, h, 2, a.sharpen / 100f * 1.6f)
        if (abs(a.highlights) > 0.5f || abs(a.shadows) > 0.5f) {
            val hi = a.highlights / 100f; val sh = a.shadows / 100f
            px = grade(px) { r, g, b ->
                val l = luma(r, g, b)
                val ws = (1f - l / 0.5f).coerceIn(0f, 1f); val wh = ((l - 0.5f) / 0.5f).coerceIn(0f, 1f)
                val d = sh * 0.35f * ws + hi * 0.35f * wh
                floatArrayOf(r + d, g + d, b + d)
            }
        }
        if (a.vignette > 0.5f) px = vignette(px, w, h, a.vignette / 100f)
        return px
    }

    // ------------------------------------------------------------------ styles

    private fun cartoon2d(src: IntArray, w: Int, h: Int): IntArray {
        val r = radius(w, h, 0.006f, 2, 6)
        val smooth = kuwahara(kuwahara(src, w, h, r), w, h, max(1, r / 2))
        val edges = edgeMask(blurRgb(src, w, h, 1), w, h, 0.20f, thick = r >= 4)
        return mapPx(smooth) { i, rr, gg, bb ->
            val q = quantColor(satContrast(rr, gg, bb, 1.35f, 1.08f), 6, soft = 0.12f)
            val e = 1f - edges[i] * 0.92f
            floatArrayOf(q[0] * e, q[1] * e, q[2] * e)
        }
    }

    /** Smooth clay-like "3D animated film" look: very soft skin, toon shading with soft bands, bloom, rim light. */
    private fun cartoon3d(src: IntArray, w: Int, h: Int): IntArray {
        val r = radius(w, h, 0.009f, 3, 9)
        var s = kuwahara(src, w, h, r)
        s = kuwahara(s, w, h, max(2, r / 2))
        s = blurRgb(s, w, h, 1)
        val lumBlur = lumaArray(blurRgb(s, w, h, radius(w, h, 0.02f, 3, 24)), w, h)
        val edges = edgeMask(blurRgb(src, w, h, 2), w, h, 0.28f, thick = false)
        val bloomSrc = mapPx(s) { _, rr, gg, bb -> val l = luma(rr, gg, bb); val k = ((l - 0.62f) / 0.38f).coerceIn(0f, 1f); floatArrayOf(rr * k, gg * k, bb * k) }
        val bloom = blurRgb(bloomSrc, w, h, radius(w, h, 0.015f, 3, 18))
        return mapPx(s) { i, rr, gg, bb ->
            var c = satContrast(rr, gg, bb, 1.38f, 1.06f)
            c = quantColor(c, 7, soft = 0.35f)
            // volume: brighten areas lighter than their surroundings, deepen the others (fake 3D shading)
            val l = luma(c[0], c[1], c[2])
            val vol = ((l - lumBlur[i]) * 0.9f).coerceIn(-0.18f, 0.18f)
            val bl = bloom[i]
            val br = ((bl shr 16) and 255) / 255f; val bg = ((bl shr 8) and 255) / 255f; val bb2 = (bl and 255) / 255f
            val e = 1f - edges[i] * 0.35f
            floatArrayOf(
                (c[0] + vol + br * 0.35f) * e * 1.02f + 0.015f,
                (c[1] + vol + bg * 0.35f) * e + 0.01f,
                (c[2] + vol + bb2 * 0.35f) * e,
            )
        }
    }

    private fun anime(src: IntArray, w: Int, h: Int): IntArray {
        val r = radius(w, h, 0.007f, 2, 7)
        val s = kuwahara(kuwahara(src, w, h, r), w, h, max(1, r / 2))
        val edges = edgeMask(blurRgb(src, w, h, 1), w, h, 0.17f, thick = false)
        return mapPx(s) { i, rr, gg, bb ->
            var c = satContrast(rr, gg, bb, 1.5f, 1.05f)
            c = quantColor(c, 5, soft = 0.18f)
            val l = luma(c[0], c[1], c[2])
            // bright airy highlights, cool violet shadows
            val sh = (1f - l * 1.6f).coerceIn(0f, 1f)
            val e = 1f - edges[i] * 0.85f
            floatArrayOf((c[0] * 1.06f + 0.04f - sh * 0.05f) * e, (c[1] * 1.04f + 0.04f - sh * 0.03f) * e, (c[2] * 1.02f + 0.06f + sh * 0.07f) * e)
        }
    }

    private fun comic(src: IntArray, w: Int, h: Int): IntArray {
        val base = cartoon2d(src, w, h)
        val cell = max(4, min(w, h) / 110)
        return mapPx(base) { i, rr, gg, bb ->
            val x = i % w; val y = i / w
            val l = luma(rr, gg, bb)
            // halftone dots in the darker areas
            val cx = (x / cell) * cell + cell / 2f; val cy = (y / cell) * cell + cell / 2f
            val d = sqrt((x - cx) * (x - cx) + (y - cy) * (y - cy)) / (cell * 0.72f)
            val dot = if (d < (1f - l) * 0.95f) 0.72f else 1f
            val c = satContrast(rr, gg, bb, 1.25f, 1.15f)
            floatArrayOf(c[0] * dot, c[1] * dot, c[2] * dot)
        }
    }

    private fun oil(src: IntArray, w: Int, h: Int): IntArray {
        val r = radius(w, h, 0.011f, 3, 11)
        val s = kuwahara(kuwahara(src, w, h, r), w, h, max(2, r / 2))
        val lum = lumaArray(s, w, h)
        val noise = brushNoise(w, h, max(2, r / 2))
        return mapPx(s) { i, rr, gg, bb ->
            val x = i % w; val y = i / w
            val xl = if (x > 0) lum[i - 1] else lum[i]; val xr = if (x < w - 1) lum[i + 1] else lum[i]
            val yu = if (y > 0) lum[i - w] else lum[i]; val yd = if (y < h - 1) lum[i + w] else lum[i]
            // relief from paint thickness lit from the top-left + canvas brush texture
            val relief = ((xl - xr) + (yu - yd)) * 2.2f + (noise[i] - 0.5f) * 0.09f
            val c = satContrast(rr, gg, bb, 1.3f, 1.07f)
            floatArrayOf(c[0] + relief, c[1] + relief, c[2] + relief * 0.9f)
        }
    }

    private fun watercolor(src: IntArray, w: Int, h: Int): IntArray {
        val r = radius(w, h, 0.008f, 2, 8)
        val s = kuwahara(src, w, h, r)
        val b = blurRgb(s, w, h, max(2, r))
        val lumS = lumaArray(s, w, h); val lumB = lumaArray(b, w, h)
        val paper = brushNoise(w, h, 2)
        return mapPx(s) { i, rr, gg, bb ->
            var c = quantColor(floatArrayOf(rr, gg, bb), 8, soft = 0.5f)
            // pigment pools at colour edges, light washes elsewhere, paper grain
            val edge = ((lumB[i] - lumS[i]) * 2.2f).coerceIn(-0.25f, 0.25f)
            val wash = 0.12f
            val grain = (paper[i] - 0.5f) * 0.07f
            c = floatArrayOf(c[0] * (1 - wash) + wash, c[1] * (1 - wash) + wash, c[2] * (1 - wash) + wash)
            val k = 1f - max(0f, -edge) * 1.2f
            floatArrayOf(c[0] * k + grain, c[1] * k + grain, c[2] * k + grain)
        }
    }

    private fun pencil(src: IntArray, w: Int, h: Int, color: Boolean): IntArray {
        val gray = lumaArray(src, w, h)
        val inv = IntArray(src.size) { i -> val v = ((1f - gray[i]) * 255).toInt(); (0xFF shl 24) or (v shl 16) or (v shl 8) or v }
        val blurInv = lumaArray(blurRgb(inv, w, h, radius(w, h, 0.008f, 3, 14)), w, h)
        val soft = if (color) kuwahara(src, w, h, radius(w, h, 0.005f, 2, 5)) else src
        return mapPx(soft) { i, rr, gg, bb ->
            val dodge = (gray[i] / max(0.02f, 1f - blurInv[i])).coerceIn(0f, 1f)
            val v = dodge.pow(1.6f)
            if (!color) floatArrayOf(v, v, v)
            else { val c = satContrast(rr, gg, bb, 1.35f, 1f); floatArrayOf(c[0] * v + 0.04f, c[1] * v + 0.04f, c[2] * v + 0.04f) }
        }
    }

    private fun popArt(src: IntArray, w: Int, h: Int): IntArray {
        val s = kuwahara(src, w, h, radius(w, h, 0.005f, 2, 5))
        val pal = intArrayOf(0xFF1B1464.toInt(), 0xFFE8175D.toInt(), 0xFF00B5D8.toInt(), 0xFFFFE135.toInt())
        val edges = edgeMask(s, w, h, 0.22f, thick = true)
        return mapPx(s) { i, rr, gg, bb ->
            val l = contrast(luma(rr, gg, bb), 1.3f)
            val c = pal[(l * pal.size).toInt().coerceIn(0, pal.size - 1)]
            val e = 1f - edges[i]
            floatArrayOf(((c shr 16) and 255) / 255f * e, ((c shr 8) and 255) / 255f * e, (c and 255) / 255f * e)
        }
    }

    private fun hdr(src: IntArray, w: Int, h: Int): IntArray {
        val local = unsharp(src, w, h, radius(w, h, 0.02f, 4, 30), 0.9f)
        return grade(local) { r, g, b -> satContrast(r, g, b, 1.3f, 1.05f) }
    }

    private fun dramatic(src: IntArray, w: Int, h: Int): IntArray {
        val local = unsharp(src, w, h, radius(w, h, 0.02f, 4, 30), 1.1f)
        val g = grade(local) { r, gg, b -> satContrast(r, gg, b, 0.7f, 1.25f) }
        return vignette(g, w, h, 0.65f)
    }

    private fun vintage(src: IntArray, w: Int, h: Int): IntArray {
        val noise = brushNoise(w, h, 1)
        val g = mapPx(src) { i, r, gg, b ->
            val sr = r * 0.393f + gg * 0.769f + b * 0.189f
            val sg = r * 0.349f + gg * 0.686f + b * 0.168f
            val sb = r * 0.272f + gg * 0.534f + b * 0.131f
            val n = (noise[i] - 0.5f) * 0.08f
            // faded blacks
            floatArrayOf(sr * 0.8f + r * 0.15f + 0.07f + n, sg * 0.8f + gg * 0.15f + 0.06f + n, sb * 0.8f + b * 0.15f + 0.08f + n)
        }
        return vignette(g, w, h, 0.5f)
    }

    private fun neon(src: IntArray, w: Int, h: Int): IntArray {
        val e = edgeStrength(blurRgb(src, w, h, 1), w, h)
        val glow = blurFloat(e, w, h, radius(w, h, 0.006f, 2, 10))
        return mapPx(src) { i, r, g, b ->
            val c = satContrast(r, g, b, 1.8f, 1f)
            val k = (e[i] * 2.6f + glow[i] * 2f).coerceIn(0f, 1.4f)
            val dark = 0.18f
            floatArrayOf(r * dark + c[0] * k + 0.15f * k, g * dark + c[1] * k, b * dark + c[2] * k + 0.25f * k)
        }
    }

    private fun duotone(src: IntArray, dark: Int, light: Int): IntArray = grade(src) { r, g, b ->
        val l = contrast(luma(r, g, b), 1.2f).coerceIn(0f, 1f)
        floatArrayOf(lerpC(dark, light, l, 16), lerpC(dark, light, l, 8), lerpC(dark, light, l, 0))
    }

    // ------------------------------------------------------------------ colour helpers

    private fun lerpC(a: Int, b: Int, t: Float, sh: Int) = (((a shr sh) and 255) * (1 - t) + ((b shr sh) and 255) * t) / 255f
    fun luma(r: Float, g: Float, b: Float) = 0.299f * r + 0.587f * g + 0.114f * b
    private fun contrast(v: Float, k: Float) = (v - 0.5f) * k + 0.5f

    private fun satContrast(r: Float, g: Float, b: Float, sat: Float, con: Float): FloatArray {
        val l = luma(r, g, b)
        return floatArrayOf(contrast(l + (r - l) * sat, con), contrast(l + (g - l) * sat, con), contrast(l + (b - l) * sat, con))
    }

    private fun cinematic(r: Float, g: Float, b: Float): FloatArray {
        val l = luma(r, g, b)
        val sh = (1f - l * 2f).coerceIn(0f, 1f); val hi = ((l - 0.5f) * 2f).coerceIn(0f, 1f)
        val c = satContrast(r, g, b, 1.1f, 1.12f)
        return floatArrayOf(c[0] - sh * 0.06f + hi * 0.07f, c[1] + sh * 0.03f + hi * 0.02f, c[2] + sh * 0.09f - hi * 0.06f)
    }

    private fun warm(r: Float, g: Float, b: Float, k: Float): FloatArray {
        val c = satContrast(r, g, b, 1.12f, 1.04f)
        return floatArrayOf(c[0] + 0.07f * k, c[1] + 0.02f * k, c[2] - 0.08f * k)
    }

    /** Quantises brightness into [levels] bands (soft = smooth band edges, like toon shading) but keeps the hue. */
    private fun quantColor(c: FloatArray, levels: Int, soft: Float): FloatArray {
        val l = luma(c[0], c[1], c[2]).coerceIn(0.0001f, 1f)
        val x = l * levels
        val base = kotlin.math.floor(x)
        val f = x - base
        val t = if (soft <= 0f) 0f else smooth(((f - (1f - soft)) / soft).coerceIn(0f, 1f))
        val q = ((base + t + 0.5f * (1f - soft)) / levels).coerceIn(0f, 1f)
        val k = q / l
        return floatArrayOf(c[0] * k, c[1] * k, c[2] * k)
    }

    private fun smooth(x: Float) = x * x * (3 - 2 * x)

    private inline fun mapPx(src: IntArray, f: (Int, Float, Float, Float) -> FloatArray): IntArray {
        val out = IntArray(src.size)
        for (i in src.indices) {
            val p = src[i]
            val a = p ushr 24
            if (a == 0) { out[i] = 0; continue }
            val c = f(i, ((p shr 16) and 255) / 255f, ((p shr 8) and 255) / 255f, (p and 255) / 255f)
            out[i] = (a shl 24) or (clamp(c[0]) shl 16) or (clamp(c[1]) shl 8) or clamp(c[2])
        }
        return out
    }

    private inline fun grade(src: IntArray, f: (Float, Float, Float) -> FloatArray) = mapPx(src) { _, r, g, b -> f(r, g, b) }

    private fun clamp(v: Float): Int = (v * 255f + 0.5f).toInt().coerceIn(0, 255)

    fun mix(a: IntArray, b: IntArray, t: Float): IntArray = IntArray(a.size) { i ->
        val p = a[i]; val q = b[i]
        val r = (((p shr 16) and 255) * (1 - t) + ((q shr 16) and 255) * t).toInt()
        val g = (((p shr 8) and 255) * (1 - t) + ((q shr 8) and 255) * t).toInt()
        val bl = ((p and 255) * (1 - t) + (q and 255) * t).toInt()
        (p and 0xFF000000.toInt()) or (r shl 16) or (g shl 8) or bl
    }

    private fun radius(w: Int, h: Int, frac: Float, lo: Int, hi: Int) = (max(w, h) * frac).roundToInt().coerceIn(lo, hi)

    private fun lumaArray(px: IntArray, w: Int, h: Int) = FloatArray(w * h) { i ->
        val p = px[i]; luma(((p shr 16) and 255) / 255f, ((p shr 8) and 255) / 255f, (p and 255) / 255f)
    }

    // ------------------------------------------------------------------ filters

    /** Edge-preserving smoothing: each pixel takes the mean of the least-varying of its 4 quadrants. */
    fun kuwahara(src: IntArray, w: Int, h: Int, r: Int): IntArray {
        if (r < 1) return src
        val W = w + 1
        val sr = IntArray(W * (h + 1)); val sg = IntArray(W * (h + 1)); val sb = IntArray(W * (h + 1))
        val sl = IntArray(W * (h + 1)); val sl2 = LongArray(W * (h + 1))
        for (y in 0 until h) {
            var ar = 0; var ag = 0; var ab = 0; var al = 0; var al2 = 0L
            val row = (y + 1) * W; val prev = y * W
            for (x in 0 until w) {
                val p = src[y * w + x]
                val r0 = (p shr 16) and 255; val g0 = (p shr 8) and 255; val b0 = p and 255
                val l = (r0 * 77 + g0 * 150 + b0 * 29) shr 8
                ar += r0; ag += g0; ab += b0; al += l; al2 += (l * l).toLong()
                val i = row + x + 1
                sr[i] = sr[prev + x + 1] + ar; sg[i] = sg[prev + x + 1] + ag; sb[i] = sb[prev + x + 1] + ab
                sl[i] = sl[prev + x + 1] + al; sl2[i] = sl2[prev + x + 1] + al2
            }
        }
        val out = IntArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            var bestVar = Long.MAX_VALUE; var br = 0; var bg = 0; var bb = 0
            for (q in 0 until 4) {
                val x0 = if (q and 1 == 0) max(0, x - r) else x
                val x1 = if (q and 1 == 0) x else min(w - 1, x + r)
                val y0 = if (q < 2) max(0, y - r) else y
                val y1 = if (q < 2) y else min(h - 1, y + r)
                val a = y0 * W + x0; val b = y0 * W + x1 + 1; val c = (y1 + 1) * W + x0; val d = (y1 + 1) * W + x1 + 1
                val n = (x1 - x0 + 1) * (y1 - y0 + 1)
                val sumL = (sl[d] - sl[b] - sl[c] + sl[a]).toLong()
                val sumL2 = sl2[d] - sl2[b] - sl2[c] + sl2[a]
                val v = sumL2 * n - sumL * sumL // n² · variance
                val vn = v / n
                if (vn < bestVar) {
                    bestVar = vn
                    br = (sr[d] - sr[b] - sr[c] + sr[a]) / n
                    bg = (sg[d] - sg[b] - sg[c] + sg[a]) / n
                    bb = (sb[d] - sb[b] - sb[c] + sb[a]) / n
                }
            }
            val i = y * w + x
            out[i] = (src[i] and 0xFF000000.toInt()) or (br shl 16) or (bg shl 8) or bb
        }
        return out
    }

    /** 3× box blur ≈ gaussian, separable, alpha kept. */
    fun blurRgb(src: IntArray, w: Int, h: Int, r: Int): IntArray {
        if (r < 1) return src
        val rr = IntArray(src.size) { (src[it] shr 16) and 255 }
        val gg = IntArray(src.size) { (src[it] shr 8) and 255 }
        val bb = IntArray(src.size) { src[it] and 255 }
        val tmp = IntArray(src.size)
        repeat(3) { for (ch in arrayOf(rr, gg, bb)) { boxH(ch, tmp, w, h, r); boxV(tmp, ch, w, h, r) } }
        return IntArray(src.size) { i -> (src[i] and 0xFF000000.toInt()) or (rr[i] shl 16) or (gg[i] shl 8) or bb[i] }
    }

    private fun boxH(s: IntArray, d: IntArray, w: Int, h: Int, r: Int) {
        val n = 2 * r + 1
        for (y in 0 until h) {
            val o = y * w
            var acc = 0
            for (k in -r..r) acc += s[o + k.coerceIn(0, w - 1)]
            for (x in 0 until w) {
                d[o + x] = acc / n
                acc += s[o + min(w - 1, x + r + 1)] - s[o + max(0, x - r)]
            }
        }
    }

    private fun boxV(s: IntArray, d: IntArray, w: Int, h: Int, r: Int) {
        val n = 2 * r + 1
        for (x in 0 until w) {
            var acc = 0
            for (k in -r..r) acc += s[k.coerceIn(0, h - 1) * w + x]
            for (y in 0 until h) {
                d[y * w + x] = acc / n
                acc += s[min(h - 1, y + r + 1) * w + x] - s[max(0, y - r) * w + x]
            }
        }
    }

    private fun blurFloat(src: FloatArray, w: Int, h: Int, r: Int): FloatArray {
        val a = IntArray(src.size) { (src[it].coerceIn(0f, 1f) * 1000).toInt() }
        val t = IntArray(src.size)
        repeat(2) { boxH(a, t, w, h, r); boxV(t, a, w, h, r) }
        return FloatArray(src.size) { a[it] / 1000f }
    }

    fun unsharp(src: IntArray, w: Int, h: Int, r: Int, amount: Float): IntArray {
        val b = blurRgb(src, w, h, r)
        return IntArray(src.size) { i ->
            val p = src[i]; val q = b[i]
            fun ch(sh: Int): Int { val v = (p shr sh) and 255; val bv = (q shr sh) and 255; return (v + (v - bv) * amount).roundToInt().coerceIn(0, 255) }
            (p and 0xFF000000.toInt()) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
        }
    }

    fun vignette(src: IntArray, w: Int, h: Int, k: Float): IntArray {
        val cx = w / 2f; val cy = h / 2f; val maxD = sqrt(cx * cx + cy * cy)
        return mapPx(src) { i, r, g, b ->
            val x = i % w; val y = i / w
            val d = sqrt((x - cx) * (x - cx) + (y - cy) * (y - cy)) / maxD
            val f = 1f - k * smooth(((d - 0.45f) / 0.55f).coerceIn(0f, 1f)) * 0.85f
            floatArrayOf(r * f, g * f, b * f)
        }
    }

    private fun edgeStrength(src: IntArray, w: Int, h: Int): FloatArray {
        val l = lumaArray(src, w, h)
        val out = FloatArray(w * h)
        for (y in 1 until h - 1) for (x in 1 until w - 1) {
            val i = y * w + x
            val gx = -l[i - w - 1] - 2 * l[i - 1] - l[i + w - 1] + l[i - w + 1] + 2 * l[i + 1] + l[i + w + 1]
            val gy = -l[i - w - 1] - 2 * l[i - w] - l[i - w + 1] + l[i + w - 1] + 2 * l[i + w] + l[i + w + 1]
            out[i] = sqrt(gx * gx + gy * gy) / 4f
        }
        return out
    }

    /** 0..1 ink-line mask from Sobel edges. */
    fun edgeMask(src: IntArray, w: Int, h: Int, threshold: Float, thick: Boolean): FloatArray {
        val e = edgeStrength(src, w, h)
        val m = FloatArray(w * h) { i -> ((e[i] - threshold * 0.5f) / (threshold * 0.5f)).coerceIn(0f, 1f) }
        if (!thick) return m
        val o = m.copyOf()
        for (y in 1 until h - 1) for (x in 1 until w - 1) {
            val i = y * w + x
            o[i] = max(max(max(m[i], m[i - 1]), max(m[i + 1], m[i - w])), m[i + w])
        }
        return o
    }

    /** Deterministic brush / paper texture (value noise). */
    private fun brushNoise(w: Int, h: Int, scale: Int): FloatArray {
        fun hash(x: Int, y: Int): Float { var n = x * 374761393 + y * 668265263; n = (n xor (n shr 13)) * 1274126177; return ((n xor (n shr 16)) and 0xFFFF) / 65535f }
        val s = max(1, scale)
        return FloatArray(w * h) { i ->
            val x = i % w; val y = i / w
            val fx = x.toFloat() / s; val fy = y.toFloat() / (s * 3) // elongated strokes
            val x0 = fx.toInt(); val y0 = fy.toInt(); val tx = smooth(fx - x0); val ty = smooth(fy - y0)
            val a = hash(x0, y0) * (1 - tx) + hash(x0 + 1, y0) * tx
            val b = hash(x0, y0 + 1) * (1 - tx) + hash(x0 + 1, y0 + 1) * tx
            a * (1 - ty) + b * ty
        }
    }

    @Suppress("unused") private fun gauss(x: Float, s: Float) = exp(-(x * x) / (2 * s * s))
}
