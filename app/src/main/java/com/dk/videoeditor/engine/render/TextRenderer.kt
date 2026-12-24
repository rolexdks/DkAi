package com.dk.videoeditor.engine.render

import android.content.Context
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.SpannableString
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.CharacterStyle
import android.text.style.UpdateAppearance
import com.dk.videoeditor.model.TextAlign
import com.dk.videoeditor.model.TextBg
import com.dk.videoeditor.model.TextItem
import com.dk.videoeditor.model.TextLoop
import com.dk.videoeditor.model.TextMotion
import com.dk.videoeditor.model.TextStyle
import com.dk.videoeditor.model.interpolate
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Draws text layers for both the live preview and the export (same code = what you see is what
 * you get). Handles fonts, cinematic styles (gradient, outline, glow, 3D, gold, chrome, bars),
 * separate In / Out motions with their own duration, looping motions and per-letter effects.
 * Layouts are cached so a still text costs almost nothing per frame.
 */
class TextRenderer(private val context: Context) {

    /** Animation state for one frame. */
    class Motion {
        var alpha = 1f; var scale = 1f; var sx = 1f; var sy = 1f
        var dx = 0f; var dy = 0f; var rot = 0f; var blur = 0f
        var revealFrom = 0f; var revealTo = 1f
        var chars = -1f; var letters = -1f; var spacing = 0f; var glitch = 0f
        var wave = 0f; var shimmer = -1f; var lettersOut = false
    }

    private data class Key(val text: String, val font: String, val bold: Boolean, val size: Float, val spacing: Float,
                           val skew: Float, val align: TextAlign, val maxW: Int, val lh: Float)

    private val cache = object : LinkedHashMap<Key, StaticLayout>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Key, StaticLayout>?) = size > 48
    }
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    fun displayText(st: TextStyle, text: String) = if (st.caps) text.uppercase() else text

    private fun paintFor(st: TextStyle, w: Int, extraSpacing: Float): TextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        val base = FontLibrary.typeface(context, st.fontId)
        typeface = if (st.bold) Typeface.create(base, Typeface.BOLD) else base
        textSize = st.sizeSp * (w / 360f)
        letterSpacing = (st.letterSpacing + extraSpacing).coerceIn(-0.1f, 2f)
        textSkewX = if (st.italic) -0.22f else 0f
        color = st.color
    }

    private fun build(text: CharSequence, paint: TextPaint, maxW: Int, st: TextStyle, width: Int? = null): StaticLayout {
        val a = when (st.align) {
            TextAlign.LEFT -> Layout.Alignment.ALIGN_NORMAL
            TextAlign.CENTER -> Layout.Alignment.ALIGN_CENTER
            TextAlign.RIGHT -> Layout.Alignment.ALIGN_OPPOSITE
        }
        val t = if (text.isEmpty()) " " else text
        val wd = width ?: min(maxW, max(1, StaticLayout.getDesiredWidth(t, paint).toInt() + 2 + (paint.textSize * 0.1f).toInt()))
        return StaticLayout.Builder.obtain(t, 0, t.length, paint, wd)
            .setAlignment(a).setIncludePad(false).setLineSpacing(0f, st.lineHeight.coerceIn(0.6f, 2.5f)).build()
    }

    private fun layoutFor(st: TextStyle, text: String, w: Int, extraSpacing: Float): StaticLayout {
        val maxW = (w * 0.9f).toInt()
        val k = Key(text, st.fontId + "#" + FontLibrary.version.value, st.bold, st.sizeSp * (w / 360f), st.letterSpacing + extraSpacing, if (st.italic) 1f else 0f, st.align, maxW, st.lineHeight)
        cache[k]?.let { return it }
        val l = build(text, paintFor(st, w, extraSpacing), maxW, st)
        cache[k] = l
        return l
    }

    /** Size of the text box (without animation), used for the selection frame and hit testing. */
    fun bounds(tx: TextItem, t: Long, w: Int, h: Int): ItemBounds {
        val (tr, _) = interpolate(tx.keyframes, tx.transform, tx.opacity, t - tx.startMs)
        val l = layoutFor(tx.style, displayText(tx.style, tx.text), w, 0f)
        val pad = w * 0.03f
        return ItemBounds(tr.x * w, tr.y * h, (l.width + pad * 2) * tr.scale, (l.height + pad * 2) * tr.scale, tr.rotation)
    }

    // ------------------------------------------------------------------ motion maths

    companion object {
        fun easeOut(x: Float) = 1f - (1f - x).pow(3)
        fun backOut(x: Float): Float { val c1 = 1.70158f; val c3 = c1 + 1; return 1 + c3 * (x - 1).pow(3) + c1 * (x - 1).pow(2) }
        fun elasticOut(x: Float): Float = when {
            x <= 0f -> 0f; x >= 1f -> 1f
            else -> (2.0.pow(-10.0 * x) * sin((x * 10 - 0.75) * (2 * PI / 3)) + 1).toFloat()
        }
        fun bounceOut(x0: Float): Float {
            val n1 = 7.5625f; val d1 = 2.75f; var x = x0
            return when {
                x < 1 / d1 -> n1 * x * x
                x < 2 / d1 -> { x -= 1.5f / d1; n1 * x * x + 0.75f }
                x < 2.5 / d1 -> { x -= 2.25f / d1; n1 * x * x + 0.9375f }
                else -> { x -= 2.625f / d1; n1 * x * x + 0.984375f }
            }
        }
        fun noise(x: Float): Float { val s = sin(floor(x) * 12.9898f) * 43758.547f; return s - floor(s) }

        /** Visibility progress of the In (or Out) phase at [rel] ms, or null when that phase is not running. */
        fun phase(st: TextStyle, rel: Long, dur: Long): Pair<Float?, Float?> {
            var inMs = if (st.inMotion != TextMotion.NONE) st.inMs.coerceAtLeast(50) else 0
            var outMs = if (st.outMotion != TextMotion.NONE) st.outMs.coerceAtLeast(50) else 0
            if (inMs + outMs > dur && inMs + outMs > 0) {
                val f = dur.toFloat() / (inMs + outMs)
                inMs = (inMs * f).toInt(); outMs = (outMs * f).toInt()
            }
            val kin = if (inMs > 0 && rel < inMs) rel.toFloat() / inMs else null
            val kout = if (outMs > 0 && rel > dur - outMs) ((dur - rel).toFloat() / outMs).coerceIn(0f, 1f) else null
            return kin?.coerceIn(0f, 1f) to kout
        }

        /** Applies one In/Out motion; [k] = 0 hidden .. 1 fully shown. */
        fun apply(m: Motion, motion: TextMotion, k: Float, out: Boolean, w: Int, h: Int, rel: Long) {
            val e = easeOut(k); val q = 1f - e; val dir = if (out) -1f else 1f
            when (motion) {
                TextMotion.NONE -> {}
                TextMotion.FADE -> m.alpha *= e
                TextMotion.POP -> { m.scale *= 0.3f + 0.7f * backOut(k); m.alpha *= min(1f, k * 3f) }
                TextMotion.ZOOM_IN -> { m.scale *= 0.3f + 0.7f * e; m.alpha *= e }
                TextMotion.ZOOM_OUT -> { m.scale *= 1f + 1.2f * q; m.alpha *= e }
                TextMotion.SLIDE_UP -> { m.dy += q * h * 0.18f * dir; m.alpha *= min(1f, k * 2f) }
                TextMotion.SLIDE_DOWN -> { m.dy -= q * h * 0.18f * dir; m.alpha *= min(1f, k * 2f) }
                TextMotion.SLIDE_LEFT -> { m.dx += q * w * 0.45f * dir; m.alpha *= min(1f, k * 2f) }
                TextMotion.SLIDE_RIGHT -> { m.dx -= q * w * 0.45f * dir; m.alpha *= min(1f, k * 2f) }
                TextMotion.RISE -> { m.dy += q * h * 0.05f * dir; m.alpha *= e; m.blur += q * 0.4f }
                TextMotion.DROP -> {
                    if (!out) m.dy -= (1f - bounceOut(k)) * h * 0.3f else m.dy += (1f - k) * (1f - k) * h * 0.35f
                    m.alpha *= min(1f, k * 2.5f)
                }
                TextMotion.BOUNCE -> { m.scale *= elasticOut(k).coerceAtLeast(0.01f); m.alpha *= min(1f, k * 4f) }
                TextMotion.SPIN -> { m.rot += q * 270f * dir; m.scale *= 0.4f + 0.6f * e; m.alpha *= e }
                TextMotion.FLIP -> { m.sy *= sin(e * PI.toFloat() / 2f).coerceAtLeast(0.01f); m.alpha *= min(1f, k * 2f) }
                TextMotion.SWING -> { m.rot += sin(k * PI.toFloat() * 2.5f) * (1f - k) * 35f; m.alpha *= min(1f, k * 3f) }
                TextMotion.BLUR -> { m.blur += q; m.alpha *= 0.2f + 0.8f * e }
                TextMotion.WIPE -> if (!out) m.revealTo = min(m.revealTo, e) else m.revealFrom = max(m.revealFrom, 1f - e)
                TextMotion.TYPEWRITER -> m.chars = k
                TextMotion.LETTERS -> { m.letters = k; m.lettersOut = out }
                TextMotion.CINEMATIC -> { m.spacing += q * 0.5f; m.alpha *= e; m.blur += q * 0.3f; m.scale *= 1f + 0.06f * q }
                TextMotion.STRETCH -> { m.sx *= 1f + 2f * q; m.sy *= 0.3f + 0.7f * e; m.alpha *= e }
                TextMotion.FLICKER -> if (k < 1f) { if (noise(rel / 45f) > k * 1.1f) m.alpha *= 0.08f }
                TextMotion.GLITCH -> {
                    m.glitch = max(m.glitch, 1f - k)
                    m.dx += (noise(rel / 30f) - 0.5f) * w * 0.05f * (1f - k)
                    m.alpha *= min(1f, k * 2f)
                }
                TextMotion.ELASTIC -> { m.sx *= elasticOut(k).coerceAtLeast(0.01f); m.sy *= (0.6f + 0.4f * e); m.alpha *= min(1f, k * 3f) }
                TextMotion.ROLL -> { m.dx += q * w * 0.4f * dir; m.rot += q * -360f * dir; m.alpha *= min(1f, k * 2f) }
                TextMotion.UNFOLD -> { m.sy *= e.coerceAtLeast(0.01f); m.alpha *= min(1f, k * 3f) }
                TextMotion.SKEW -> { m.dx += q * w * 0.3f * dir; m.sx *= 1f + 0.5f * q; m.rot += q * 8f; m.alpha *= e }
                TextMotion.SQUEEZE -> { m.sx *= (0.05f + 0.95f * backOut(k)).coerceAtLeast(0.01f); m.alpha *= min(1f, k * 3f) }
                TextMotion.FALL -> {
                    if (!out) { m.dy -= (1f - bounceOut(k)) * h * 0.5f; m.rot += (1f - k) * 12f } else m.dy += (1f - k) * (1f - k) * h * 0.5f
                    m.alpha *= min(1f, k * 3f)
                }
                TextMotion.ZOOM_BLUR -> { m.scale *= 1f + 2.5f * q * q; m.blur += q * 1.2f; m.alpha *= e }
                TextMotion.WAVE_IN -> { m.letters = k; m.lettersOut = out; m.wave = max(m.wave, (1f - k) * 0.6f + 0.001f) }
                TextMotion.SHUTTER -> { m.sy *= (if (k < 0.5f) 0.04f + k * 0.6f else 0.34f + 0.66f * backOut((k - 0.5f) * 2f)).coerceAtLeast(0.01f); m.sx *= 1f + 0.3f * q; m.alpha *= min(1f, k * 4f) }
            }
        }

        fun applyLoop(m: Motion, loop: TextLoop, rel: Long, w: Int, h: Int) {
            val lt = rel / 1000f
            val tau = 2f * PI.toFloat()
            when (loop) {
                TextLoop.NONE -> {}
                TextLoop.PULSE -> m.scale *= 1f + 0.06f * sin(tau * lt * 1.2f)
                TextLoop.HEARTBEAT -> {
                    val b = lt % 1f
                    m.scale *= 1f + 0.09f * (exp(-((b - 0.1f) / 0.05f).pow(2)) + 0.7f * exp(-((b - 0.3f) / 0.05f).pow(2)))
                }
                TextLoop.BREATHE -> m.alpha *= 0.6f + 0.4f * (0.5f + 0.5f * sin(tau * lt * 0.6f))
                TextLoop.FLOAT -> m.dy += sin(tau * lt * 0.5f) * h * 0.012f
                TextLoop.WIGGLE -> m.rot += sin(tau * lt * 2.5f) * 4f
                TextLoop.SWAY -> m.rot += sin(tau * lt * 0.6f) * 7f
                TextLoop.SHAKE -> { m.dx += (noise(rel / 40f) - 0.5f) * w * 0.014f; m.dy += (noise(rel / 40f + 7f) - 0.5f) * h * 0.008f }
                TextLoop.BLINK -> if ((lt * 1.5f) % 1f >= 0.75f) m.alpha *= 0.15f
                TextLoop.WAVE -> m.wave = lt
                TextLoop.SHIMMER -> m.shimmer = (lt / 1.6f) % 1f
                TextLoop.ROTATE -> m.rot += (lt * 90f) % 360f
                TextLoop.JELLY -> { val j = sin(tau * lt * 1.6f); m.sx *= 1f + 0.07f * j; m.sy *= 1f - 0.07f * j }
                TextLoop.BOUNCE -> m.dy -= kotlin.math.abs(sin(tau * lt * 0.9f)) * h * 0.03f
                TextLoop.SWING3D -> m.sx *= (0.75f + 0.25f * kotlin.math.cos(tau * lt * 0.5f))
                TextLoop.GLITCH -> { val g = noise(rel / 90f); if (g > 0.82f) { m.glitch = max(m.glitch, (g - 0.82f) * 5f); m.dx += (noise(rel / 25f) - 0.5f) * w * 0.03f } }
                TextLoop.ZOOM -> m.scale *= 1f + 0.08f * ((lt / 6f) % 1f)
                TextLoop.TILT -> m.rot += sin(tau * lt * 0.35f) * 3f
            }
        }

        /** Full motion for [tx] at [rel] ms. */
        fun motionAt(tx: TextItem, rel: Long, w: Int, h: Int): Motion {
            val m = Motion()
            val st = tx.style
            val (kin, kout) = phase(st, rel, tx.durationMs)
            if (kin != null) apply(m, st.inMotion, kin, false, w, h, rel)
            if (kout != null) apply(m, st.outMotion, kout, true, w, h, rel)
            applyLoop(m, st.loop, rel, w, h)
            return m
        }
    }

    /** Per-letter alpha and lift, works for every layer (fill, outline, glow). */
    private class LetterSpan(val a: Float, val shift: Int) : CharacterStyle(), UpdateAppearance {
        override fun updateDrawState(tp: TextPaint) {
            tp.alpha = (tp.alpha * a).roundToInt().coerceIn(0, 255)
            tp.baselineShift += shift
        }
    }

    // ------------------------------------------------------------------ drawing

    fun draw(c: Canvas, tx: TextItem, t: Long, w: Int, h: Int) {
        val rel = t - tx.startMs
        val (tr, op) = interpolate(tx.keyframes, tx.transform, tx.opacity, rel)
        val st = tx.style
        val m = motionAt(tx, rel, w, h)
        val a255 = ((op * m.alpha).coerceIn(0f, 1f) * 255).toInt()
        if (a255 <= 0) return
        val text = displayText(st, tx.text)
        val full = layoutFor(st, text, w, m.spacing)
        val size = st.sizeSp * (w / 360f)
        // per-letter effects need a spanned layout of the same width
        val perLetter = m.chars >= 0f || m.letters >= 0f || m.wave > 0f
        val l = if (!perLetter) full else {
            val sp = SpannableString(text.ifEmpty { " " })
            val n = sp.length.coerceAtLeast(1)
            for (i in 0 until sp.length) {
                var a = 1f; var lift = 0f
                if (m.chars >= 0f) a *= if (i < (m.chars * n).roundToInt()) 1f else 0f
                if (m.letters >= 0f) {
                    val start = i.toFloat() / n * 0.7f
                    val loc = ((m.letters - start) / 0.3f).coerceIn(0f, 1f)
                    a *= easeOut(loc); lift += (1f - easeOut(loc)) * size * (if (m.lettersOut) -0.35f else 0.35f)
                }
                if (m.wave > 0f) lift += sin((m.wave * 2.2f - i * 0.18f) * 2f * PI.toFloat()) * size * 0.12f
                if (a < 1f || lift != 0f) sp.setSpan(LetterSpan(a, lift.roundToInt()), i, i + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            build(sp, paintFor(st, w, m.spacing), full.width, st, full.width)
        }
        val paint = l.paint
        val pad = w * 0.03f
        c.save()
        c.translate(tr.x * w + m.dx, tr.y * h + m.dy)
        c.rotate(tr.rotation + m.rot)
        c.scale(tr.scale * m.scale * m.sx, tr.scale * m.scale * m.sy)
        c.translate(-full.width / 2f, -full.height / 2f)
        if (m.revealFrom > 0f || m.revealTo < 1f) {
            val span = full.width + pad * 2
            c.clipRect(-pad + span * m.revealFrom, -size * 2, -pad + span * m.revealTo, full.height + size * 2)
        }
        val blur = if (m.blur > 0.01f) BlurMaskFilter(m.blur * size * 0.25f + 0.5f, BlurMaskFilter.Blur.NORMAL) else null

        fun layer(color: Int, alpha: Int, style: Paint.Style = Paint.Style.FILL, stroke: Float = 0f, shader: Shader? = null,
                  mask: android.graphics.MaskFilter? = blur, dx: Float = 0f, dy: Float = 0f) {
            paint.reset()
            paint.isAntiAlias = true
            val base = FontLibrary.typeface(context, st.fontId)
            paint.typeface = if (st.bold) Typeface.create(base, Typeface.BOLD) else base
            paint.textSize = size
            paint.letterSpacing = (st.letterSpacing + m.spacing).coerceIn(-0.1f, 2f)
            paint.textSkewX = if (st.italic) -0.22f else 0f
            paint.color = color
            paint.alpha = (Color.alpha(color) * alpha / 255)
            paint.style = style
            if (style != Paint.Style.FILL) { paint.strokeWidth = stroke; paint.strokeJoin = Paint.Join.ROUND; paint.strokeMiter = 2f }
            paint.shader = shader
            paint.maskFilter = mask
            if (dx != 0f || dy != 0f) { c.save(); c.translate(dx, dy); l.draw(c); c.restore() } else l.draw(c)
        }

        val box = RectF(-pad, -pad * 0.6f, full.width + pad, full.height + pad * 0.6f)
        bgPaint.reset(); bgPaint.isAntiAlias = true; bgPaint.color = st.bgColor
        bgPaint.alpha = Color.alpha(st.bgColor) * a255 / 255
        val opaqueBg = st.bgColor or 0xFF000000.toInt()
        var fillShader: Shader? = if (st.gradientColor != 0) LinearGradient(0f, 0f, 0f, full.height.toFloat(), st.color, st.gradientColor, Shader.TileMode.CLAMP) else null
        when (st.bg) {
            TextBg.NONE -> {}
            TextBg.BOX -> c.drawRect(box, bgPaint)
            TextBg.ROUNDED -> c.drawRoundRect(box, pad, pad, bgPaint)
            TextBg.OUTLINE -> layer(opaqueBg, a255, Paint.Style.STROKE, size * 0.12f)
            TextBg.SHADOW -> layer(Color.BLACK, a255 * 200 / 255, mask = BlurMaskFilter(size * 0.1f, BlurMaskFilter.Blur.NORMAL), dx = size * 0.05f, dy = size * 0.06f)
            TextBg.NEON -> layer(opaqueBg, a255, mask = BlurMaskFilter(size * 0.25f, BlurMaskFilter.Blur.NORMAL))
            TextBg.GLOW -> {
                layer(opaqueBg, a255 * 150 / 255, mask = BlurMaskFilter(size * 0.5f, BlurMaskFilter.Blur.NORMAL))
                layer(opaqueBg, a255 * 120 / 255, mask = BlurMaskFilter(size * 0.15f, BlurMaskFilter.Blur.NORMAL))
            }
            TextBg.EXTRUDE -> {
                val steps = 7
                for (i in steps downTo 1) {
                    val o = i * size * 0.012f
                    layer(darker(opaqueBg, 0.55f + 0.45f * (steps - i) / steps), a255, dx = o, dy = o)
                }
            }
            TextBg.BAR -> c.drawRect(RectF(-pad * 6, -pad * 0.9f, full.width + pad * 6, full.height + pad * 0.9f), bgPaint)
            TextBg.LINES -> {
                bgPaint.color = st.color; bgPaint.alpha = a255; bgPaint.strokeWidth = max(1f, size * 0.04f)
                val ext = full.width * 0.08f
                c.drawLine(-ext, -pad * 0.5f, full.width + ext, -pad * 0.5f, bgPaint)
                c.drawLine(-ext, full.height + pad * 0.5f, full.width + ext, full.height + pad * 0.5f, bgPaint)
            }
            TextBg.GOLD -> {
                layer(Color.BLACK, a255 * 170 / 255, mask = BlurMaskFilter(size * 0.12f, BlurMaskFilter.Blur.NORMAL), dx = size * 0.03f, dy = size * 0.05f)
                layer(0xFF5A3A00.toInt(), a255, Paint.Style.STROKE, size * 0.06f)
                fillShader = LinearGradient(0f, 0f, 0f, full.height.toFloat(),
                    intArrayOf(0xFFFFF2B0.toInt(), 0xFFE8B23A.toInt(), 0xFF9C6A10.toInt(), 0xFFF6D46A.toInt()), floatArrayOf(0f, 0.45f, 0.55f, 1f), Shader.TileMode.CLAMP)
            }
            TextBg.PILL -> c.drawRoundRect(RectF(-pad * 1.6f, -pad * 0.6f, full.width + pad * 1.6f, full.height + pad * 0.6f), full.height.toFloat(), full.height.toFloat(), bgPaint)
            TextBg.HIGHLIGHT -> {
                bgPaint.color = opaqueBg; bgPaint.alpha = a255 * 230 / 255
                for (i in 0 until l.lineCount) {
                    val lt = l.getLineTop(i).toFloat(); val lb = l.getLineBottom(i).toFloat()
                    val r = RectF(l.getLineLeft(i) - pad * 0.4f, lt + (lb - lt) * 0.45f, l.getLineRight(i) + pad * 0.4f, lb - (lb - lt) * 0.05f)
                    c.save(); c.rotate(-1.2f, r.centerX(), r.centerY()); c.drawRoundRect(r, pad * 0.3f, pad * 0.3f, bgPaint); c.restore()
                }
            }
            TextBg.RAINBOW -> {
                layer(Color.BLACK, a255 * 150 / 255, mask = BlurMaskFilter(size * 0.1f, BlurMaskFilter.Blur.NORMAL), dx = size * 0.03f, dy = size * 0.05f)
                fillShader = LinearGradient(0f, 0f, full.width.toFloat(), 0f,
                    intArrayOf(0xFFFF3B30.toInt(), 0xFFFF9500.toInt(), 0xFFFFD60A.toInt(), 0xFF34C759.toInt(), 0xFF0A84FF.toInt(), 0xFFBF5AF2.toInt()), null, Shader.TileMode.CLAMP)
            }
            TextBg.FIRE -> {
                layer(0xFFFF3D00.toInt(), a255 * 200 / 255, mask = BlurMaskFilter(size * 0.35f, BlurMaskFilter.Blur.NORMAL), dy = -size * 0.06f)
                layer(0xFFFFB300.toInt(), a255 * 160 / 255, mask = BlurMaskFilter(size * 0.12f, BlurMaskFilter.Blur.NORMAL))
                fillShader = LinearGradient(0f, 0f, 0f, full.height.toFloat(), intArrayOf(0xFFFFF59D.toInt(), 0xFFFFC107.toInt(), 0xFFFF5722.toInt(), 0xFFB71C1C.toInt()), null, Shader.TileMode.CLAMP)
            }
            TextBg.ICE -> {
                layer(0xFF00B0FF.toInt(), a255 * 170 / 255, mask = BlurMaskFilter(size * 0.25f, BlurMaskFilter.Blur.NORMAL))
                layer(0xFF01579B.toInt(), a255, Paint.Style.STROKE, size * 0.05f)
                fillShader = LinearGradient(0f, 0f, 0f, full.height.toFloat(), intArrayOf(0xFFFFFFFF.toInt(), 0xFFB3E5FC.toInt(), 0xFF4FC3F7.toInt(), 0xFFE1F5FE.toInt()), floatArrayOf(0f, 0.45f, 0.6f, 1f), Shader.TileMode.CLAMP)
            }
            TextBg.LONG_SHADOW -> {
                val steps = 40
                for (i in steps downTo 1) { val o = i * size * 0.012f; layer(opaqueBg, a255 * (255 - i * 4) / 255, dx = o, dy = o, mask = null) }
            }
            TextBg.STICKER -> {
                layer(Color.BLACK, a255 * 140 / 255, Paint.Style.FILL_AND_STROKE, size * 0.3f, mask = BlurMaskFilter(size * 0.08f, BlurMaskFilter.Blur.NORMAL), dx = size * 0.02f, dy = size * 0.05f)
                layer(opaqueBg, a255, Paint.Style.FILL_AND_STROKE, size * 0.3f, mask = null)
            }
            TextBg.SPLIT -> {
                fillShader = LinearGradient(0f, 0f, 0f, full.height.toFloat(), intArrayOf(st.color, st.color, opaqueBg, opaqueBg), floatArrayOf(0f, 0.52f, 0.52f, 1f), Shader.TileMode.CLAMP)
            }
            TextBg.RETRO -> {
                for (i in 6 downTo 1) { val o = i * size * 0.018f; layer(if (i % 2 == 0) 0xFFFF2D95.toInt() else 0xFF00E5FF.toInt(), a255, dx = o, dy = o, mask = null) }
                fillShader = LinearGradient(0f, 0f, 0f, full.height.toFloat(), intArrayOf(0xFFFFF176.toInt(), 0xFFFF8A65.toInt(), 0xFFE040FB.toInt()), null, Shader.TileMode.CLAMP)
            }
            TextBg.COMIC -> {
                layer(Color.BLACK, a255, Paint.Style.FILL_AND_STROKE, size * 0.16f, dx = size * 0.06f, dy = size * 0.07f, mask = null)
                layer(Color.BLACK, a255, Paint.Style.STROKE, size * 0.16f, mask = null)
                layer(opaqueBg, a255, Paint.Style.STROKE, size * 0.08f, mask = null)
            }
            TextBg.CHROME -> {
                layer(Color.BLACK, a255 * 170 / 255, mask = BlurMaskFilter(size * 0.12f, BlurMaskFilter.Blur.NORMAL), dx = size * 0.03f, dy = size * 0.05f)
                layer(0xFF1A1E26.toInt(), a255, Paint.Style.STROKE, size * 0.06f)
                fillShader = LinearGradient(0f, 0f, 0f, full.height.toFloat(),
                    intArrayOf(0xFFFFFFFF.toInt(), 0xFFB8C2CC.toInt(), 0xFF4A5560.toInt(), 0xFFE6EEF5.toInt()), floatArrayOf(0f, 0.48f, 0.52f, 1f), Shader.TileMode.CLAMP)
            }
        }
        // glitch: red / cyan split copies
        if (m.glitch > 0.01f) {
            val o = m.glitch * size * 0.08f
            layer(0xFFFF2D55.toInt(), a255 * 180 / 255, dx = -o)
            layer(0xFF00E5FF.toInt(), a255 * 180 / 255, dx = o)
        }
        // outline widths: the outer outline sits around the inner one
        val inner = if (st.strokeWidth > 0f) size * st.strokeWidth * 2f else 0f
        val outer = if (st.outline2Width > 0f) inner + size * st.outline2Width * 2f else 0f
        val silhouette = max(inner, outer)
        // 3D extrusion: many stacked copies along the depth direction, the whole silhouette (incl. outlines)
        val depthPx = st.depth3d.coerceIn(0f, 1f) * size * 0.45f
        val ang = Math.toRadians(st.depthAngle.toDouble())
        val ddx = (kotlin.math.cos(ang) * depthPx).toFloat(); val ddy = (kotlin.math.sin(ang) * depthPx).toFloat()
        // drop shadow of the whole (3D) text
        if (st.shadowAlpha > 0f) {
            val sa = Math.toRadians(st.shadowAngle.toDouble()); val dist = st.shadowDistance * size
            val sx = (kotlin.math.cos(sa) * dist).toFloat() + ddx; val sy = (kotlin.math.sin(sa) * dist).toFloat() + ddy
            val sm = if (st.shadowBlur > 0.01f) BlurMaskFilter(st.shadowBlur * size * 0.5f + 0.5f, BlurMaskFilter.Blur.NORMAL) else blur
            val sAlpha = (a255 * st.shadowAlpha.coerceIn(0f, 1f)).toInt()
            if (silhouette > 0f) layer(st.shadowColor or 0xFF000000.toInt(), sAlpha, Paint.Style.FILL_AND_STROKE, silhouette, mask = sm, dx = sx, dy = sy)
            else layer(st.shadowColor or 0xFF000000.toInt(), sAlpha, mask = sm, dx = sx, dy = sy)
        }
        if (depthPx > 0.5f) {
            val steps = (depthPx / max(0.8f, size * 0.008f)).toInt().coerceIn(4, 60)
            val sideBase = if (st.depthColor != 0) st.depthColor or 0xFF000000.toInt()
                else darker(if (outer > 0f) st.outline2Color else if (inner > 0f) st.strokeColor or 0xFF000000.toInt() else st.color, 0.55f)
            for (i in steps downTo 1) {
                val k = i.toFloat() / steps
                val col = if (st.depthShade) darker(sideBase, 1f - 0.55f * k) else sideBase
                if (silhouette > 0f) layer(col, a255, Paint.Style.FILL_AND_STROKE, silhouette, dx = ddx * k, dy = ddy * k)
                else layer(col, a255, dx = ddx * k, dy = ddy * k)
            }
        }
        if (outer > 0f) layer(st.outline2Color or 0xFF000000.toInt(), a255, Paint.Style.STROKE, outer)
        if (inner > 0f) layer(st.strokeColor or 0xFF000000.toInt(), a255, Paint.Style.STROKE, inner)
        layer(if (fillShader != null) Color.WHITE else st.color, a255, shader = fillShader)
        if (m.shimmer >= 0f) {
            val x = -full.width * 0.4f + m.shimmer * full.width * 1.8f
            val sh = LinearGradient(x - size, 0f, x + size, size * 0.5f,
                intArrayOf(0x00FFFFFF, 0xCCFFFFFF.toInt(), 0x00FFFFFF), null, Shader.TileMode.CLAMP)
            layer(Color.WHITE, a255, shader = sh, mask = null)
        }
        c.restore()
    }

    private fun darker(c: Int, f: Float): Int =
        Color.argb(255, (Color.red(c) * f).toInt(), (Color.green(c) * f).toInt(), (Color.blue(c) * f).toInt())
}
