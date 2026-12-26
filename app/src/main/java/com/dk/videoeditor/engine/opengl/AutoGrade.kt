package com.dk.videoeditor.engine.opengl

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import com.dk.videoeditor.model.ColorGrade
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Auto colour grading: looks at frames from the whole video (or the photo) and sets exposure,
 * contrast, blacks, whites, highlights, white balance and saturation so the picture looks
 * balanced - without killing the mood (a night shot stays a night shot).
 *
 * The maths is pure Kotlin (unit-tested): the grade is checked with [CpuGrade.colour], which is
 * exactly the GL shader, and corrected in a few steps until the stats hit the targets.
 */
object AutoGrade {

    /** Picture statistics (all 0..1). */
    data class Stats(
        val p1: Float, val p10: Float, val p50: Float, val p99: Float,
        val std: Float, val clip: Float,
        /** colour cast of the near-neutral pixels: red - blue, green - (red + blue) / 2 */
        val castRB: Float, val castG: Float,
        val sat: Float,
    )

    private fun luma(r: Float, g: Float, b: Float) = 0.2126f * r + 0.7152f * g + 0.0722f * b

    /** Stats of [rgb] (r, g, b, r, g, b ... 0..1). */
    fun stats(rgb: FloatArray): Stats {
        val n = rgb.size / 3
        if (n == 0) return Stats(0f, 0f, 0.5f, 1f, 0.2f, 0f, 0f, 0f, 0.3f)
        val hist = IntArray(256)
        var sum = 0.0; var sum2 = 0.0; var clip = 0
        var nr = 0.0; var ng = 0.0; var nb = 0.0; var nw = 0.0
        var sat = 0.0
        for (i in 0 until n) {
            val r = rgb[i * 3]; val g = rgb[i * 3 + 1]; val b = rgb[i * 3 + 2]
            val l = luma(r, g, b).coerceIn(0f, 1f)
            hist[(l * 255f + 0.5f).toInt()]++
            sum += l; sum2 += l * l
            if (max(r, max(g, b)) > 0.985f) clip++
            val mx = max(r, max(g, b)); val mn = min(r, min(g, b))
            val s = if (mx > 1e-4f) (mx - mn) / mx else 0f
            sat += s
            // grey-world on mid-tone, low-saturation pixels (walls, roads, clothes, sky haze)
            if (l in 0.12f..0.9f && s < 0.4f) {
                val w = (1f - s / 0.4f).toDouble()
                nr += r * w; ng += g * w; nb += b * w; nw += w
            }
        }
        fun pct(p: Float): Float {
            val target = p * n
            var acc = 0
            for (i in 0 until 256) { acc += hist[i]; if (acc >= target) return i / 255f }
            return 1f
        }
        val mean = sum / n
        val std = sqrt(max(0.0, sum2 / n - mean * mean)).toFloat()
        val castRB: Float; val castG: Float
        if (nw > n * 0.02) {
            val r = (nr / nw).toFloat(); val g = (ng / nw).toFloat(); val b = (nb / nw).toFloat()
            val l = max(0.05f, luma(r, g, b))
            // relative to brightness, so dark and bright scenes are judged alike
            castRB = (r - b) / l * 0.5f
            castG = (g - (r + b) / 2f) / l * 0.5f
        } else { castRB = 0f; castG = 0f }
        return Stats(pct(0.01f), pct(0.10f), pct(0.5f), pct(0.99f), std, clip.toFloat() / n, castRB, castG, (sat / n).toFloat())
    }

    /** Applies [g] to every colour of [rgb] (same maths as the GL shader). */
    fun graded(g: ColorGrade, rgb: FloatArray): FloatArray {
        val out = FloatArray(rgb.size)
        val c = FloatArray(3)
        var i = 0
        while (i < rgb.size) {
            c[0] = rgb[i]; c[1] = rgb[i + 1]; c[2] = rgb[i + 2]
            CpuGrade.colour(g, c, null)
            out[i] = c[0]; out[i + 1] = c[1]; out[i + 2] = c[2]
            i += 3
        }
        return out
    }

    /** Where a balanced version of this picture should land (keeps part of the original mood). */
    data class Targets(val p50: Float, val p1: Float, val p99: Float, val std: Float, val sat: Float)

    fun targets(s: Stats): Targets = Targets(
        p50 = (s.p50 + (0.45f - s.p50) * 0.65f).coerceIn(0.2f, 0.6f),
        p1 = min(s.p1, 0.035f),
        p99 = max(s.p99, 0.93f).coerceAtMost(0.985f),
        std = max(s.std, 0.19f).coerceAtMost(0.27f),
        sat = (s.sat + (0.36f - s.sat) * 0.5f).coerceIn(0.15f, 0.6f),
    )

    /** Auto grade for the colours [rgb] (r, g, b ... 0..1, a sample of the whole video). */
    fun compute(rgb: FloatArray): ColorGrade {
        if (rgb.size < 30) return ColorGrade()
        val s0 = stats(rgb)
        val t = targets(s0)
        var exposure = 0f; var contrast = 0f; var blacks = 0f; var whites = 0f; var highlights = 0f
        var temperature = 0f; var tint = 0f; var saturation = 0f
        fun grade() = ColorGrade(
            exposure = exposure, contrast = contrast, blacks = blacks, whites = whites, highlights = highlights,
            temperature = temperature, tint = tint, saturation = saturation,
        )
        repeat(6) {
            val s = if (it == 0) s0 else stats(graded(grade(), rgb))
            val d = 0.8f // damping: converge without overshoot
            // exposure: median brightness (multiplier 2^(2n))
            if (s.p50 > 0.01f) exposure += (ln(t.p50 / s.p50) / ln(2f)) / 2f * 100f * d
            // contrast: spread of the tones
            if (s.std > 0.01f) contrast += (t.std / s.std - 1f) * 100f * d * 0.7f
            // blacks: deepest tones near black
            blacks += (t.p1 - s.p1) / 0.2f * 100f * d * 0.6f
            // whites: brightest tones near white (no clipping)
            whites += (t.p99 - s.p99) / 0.2f * 100f * d * 0.6f
            // recover blown highlights
            if (s.clip > 0.02f) highlights -= (s.clip - 0.02f) * 300f * d
            // white balance (grey world on neutral pixels), keep 25% of the original cast as mood
            temperature -= (s.castRB - s0.castRB * 0.25f) / 0.24f * 100f * d * 0.5f
            tint += (s.castG - s0.castG * 0.25f) / 0.14f * 100f * d * 0.5f
            // saturation
            if (s.sat > 0.01f) saturation += (t.sat / s.sat - 1f) * 100f * d * 0.6f
            exposure = exposure.coerceIn(-45f, 45f)
            contrast = contrast.coerceIn(-20f, 35f)
            blacks = blacks.coerceIn(-40f, 20f)
            whites = whites.coerceIn(-30f, 40f)
            highlights = highlights.coerceIn(-45f, 0f)
            temperature = temperature.coerceIn(-35f, 35f)
            tint = tint.coerceIn(-30f, 30f)
            saturation = saturation.coerceIn(-25f, 30f)
        }
        fun r(v: Float) = Math.round(v).toFloat()
        return ColorGrade(
            exposure = r(exposure), contrast = r(contrast), blacks = r(blacks), whites = r(whites), highlights = r(highlights),
            temperature = r(temperature), tint = r(tint), saturation = r(saturation),
        )
    }

    // ------------------------------------------------------------------ sampling

    /** Colours of a bitmap, down-sampled to about [maxPx] pixels. */
    fun pixels(b: Bitmap, maxPx: Int = 3000): FloatArray {
        val step = max(1, sqrt(b.width.toDouble() * b.height / maxPx).toInt())
        val w = b.width / step; val h = b.height / step
        if (w <= 0 || h <= 0) return FloatArray(0)
        val px = IntArray(b.width * b.height)
        b.getPixels(px, 0, b.width, 0, 0, b.width, b.height)
        val out = FloatArray(w * h * 3)
        var k = 0
        for (y in 0 until h) for (x in 0 until w) {
            val p = px[(y * step) * b.width + x * step]
            out[k++] = ((p shr 16) and 255) / 255f; out[k++] = ((p shr 8) and 255) / 255f; out[k++] = (p and 255) / 255f
        }
        return out
    }

    /** Samples [frames] frames spread over the whole clip ([startMs]..[endMs]). */
    fun sampleVideo(context: Context, uri: String, startMs: Long, endMs: Long, frames: Int = 10): FloatArray {
        val mmr = MediaMetadataRetriever()
        val parts = ArrayList<FloatArray>()
        try {
            val u = Uri.parse(uri)
            if (u.scheme == null || u.scheme == "file") mmr.setDataSource(u.path ?: uri) else mmr.setDataSource(context, u)
            val len = (endMs - startMs).coerceAtLeast(1)
            for (i in 0 until frames) {
                val t = startMs + len * (2 * i + 1) / (2 * frames)
                val bmp = if (android.os.Build.VERSION.SDK_INT >= 27)
                    mmr.getScaledFrameAtTime(t * 1000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 160, 160)
                else mmr.getFrameAtTime(t * 1000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                if (bmp != null) { parts += pixels(bmp, 2500); bmp.recycle() }
            }
        } catch (_: Throwable) {
        } finally { runCatching { mmr.release() } }
        val out = FloatArray(parts.sumOf { it.size })
        var o = 0
        parts.forEach { System.arraycopy(it, 0, out, o, it.size); o += it.size }
        return out
    }

    /** Samples a photo. */
    fun samplePhoto(context: Context, uri: String): FloatArray = runCatching {
        val u = Uri.parse(uri)
        val opts = BitmapFactory.Options().apply { inSampleSize = 8 }
        val bmp = if (u.scheme == null || u.scheme == "file") BitmapFactory.decodeFile(u.path ?: uri, opts)
        else context.contentResolver.openInputStream(u)?.use { BitmapFactory.decodeStream(it, null, opts) }
        bmp?.let { val p = pixels(it, 6000); it.recycle(); p } ?: FloatArray(0)
    }.getOrDefault(FloatArray(0))

    /** Short Hindi summary of what auto changed (shown under the button). */
    fun describe(g: ColorGrade): String {
        val parts = ArrayList<String>()
        if (abs(g.exposure) >= 4) parts += if (g.exposure > 0) "रोशनी बढ़ाई" else "रोशनी कम की"
        if (g.contrast >= 5) parts += "कंट्रास्ट बढ़ाया"
        if (g.highlights <= -5) parts += "चमक वाले हिस्से बचाए"
        if (abs(g.temperature) >= 4 || abs(g.tint) >= 4) parts += "व्हाइट बैलेंस ठीक किया"
        if (g.saturation >= 4) parts += "रंग गहरे किए" else if (g.saturation <= -4) parts += "रंग हल्के किए"
        if (g.blacks <= -5) parts += "काला गहरा किया"
        return if (parts.isEmpty()) "वीडियो पहले से संतुलित है, हल्का सुधार किया" else parts.joinToString(", ")
    }
}
