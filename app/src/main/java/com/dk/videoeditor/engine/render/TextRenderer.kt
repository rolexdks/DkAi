package com.dk.videoeditor.engine.render

import android.content.Context
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ComposeShader
import android.graphics.LinearGradient
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.RadialGradient
import android.graphics.SweepGradient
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
import com.dk.videoeditor.model.TextLight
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
        /** Bright edge of a light wipe (0..1 across the text, -1 = off), white flash 0..1, bloom glow 0..1. */
        var edge = -1f; var flash = 0f; var bloom = 0f
        /** Random-order letters, word-by-word, springy letters (0..1, -1 = off); mask rise 0..1 (-1 = off). */
        var randLetters = -1f; var words = -1f; var springLetters = -1f; var maskRise = -1f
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
        const val TAU = 6.2831855f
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
                TextMotion.LIGHT_WIPE -> {
                    if (!out) { m.revealTo = min(m.revealTo, e); m.edge = e } else { m.revealFrom = max(m.revealFrom, 1f - e); m.edge = 1f - e }
                    if (k >= 1f) m.edge = -1f
                }
                TextMotion.FLASH_IN -> { m.alpha *= min(1f, k * 5f); m.flash = max(m.flash, if (k < 0.2f) k * 5f else (1f - (k - 0.2f) / 0.8f)); m.scale *= 1f + 0.08f * q }
                TextMotion.FOCUS_PULL -> { m.blur += q * 1.6f; m.scale *= 1f + 0.05f * q; m.alpha *= min(1f, k * 2.5f) }
                TextMotion.TRACK_IN -> { m.spacing += q * 1.1f; m.alpha *= e; m.blur += q * 0.2f }
                TextMotion.EPIC_RISE -> { m.dy += q * h * 0.06f * dir; m.scale *= 1f + 0.18f * q; m.blur += q * 0.8f; m.alpha *= e }
                TextMotion.SLAM -> {
                    val inK = (k / 0.6f).coerceIn(0f, 1f)
                    m.scale *= 1f + 2.2f * (1f - inK) * (1f - inK); m.alpha *= min(1f, k * 4f)
                    if (k in 0.6f..0.95f) { val sh = (0.95f - k) / 0.35f; m.dx += (noise(rel / 30f) - 0.5f) * w * 0.03f * sh; m.dy += (noise(rel / 30f + 3f) - 0.5f) * h * 0.02f * sh }
                }
                TextMotion.CHROMA -> { m.glitch = max(m.glitch, q * 3f); m.alpha *= e; m.sx *= 1f + 0.15f * q }
                TextMotion.CURTAIN -> { m.revealFrom = max(m.revealFrom, 0.5f - 0.5f * e); m.revealTo = min(m.revealTo, 0.5f + 0.5f * e) }
                TextMotion.BLOOM -> { m.bloom = max(m.bloom, q); m.alpha *= min(1f, k * 2f); m.blur += q * 0.5f }
                TextMotion.RANDOM_LETTERS -> m.randLetters = k
                TextMotion.WORDS -> m.words = k
                TextMotion.LETTER_BOUNCE -> m.springLetters = k
                TextMotion.MASK_RISE -> m.maskRise = if (m.maskRise < 0f) e else min(m.maskRise, e)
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
                // rolls up from the bottom of the frame, ~11% of the height per second
                TextLoop.CREDITS -> m.dy += h * 0.62f - lt * h * 0.11f
                // runs right-to-left across the frame and wraps around
                TextLoop.TICKER -> m.dx += w * (0.75f - ((lt * 0.18f) % 1.5f))
                TextLoop.SPIN3D -> { val cs = kotlin.math.cos(tau * lt * 0.4f); m.sx *= if (kotlin.math.abs(cs) < 0.04f) (if (cs < 0f) -0.04f else 0.04f) else cs }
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
        val lt = rel / 1000f * st.lightSpeed.coerceIn(0.2f, 4f)
        val neon = if (st.light == TextLight.NEON_ON) neonLevel(lt, rel) else 1f
        val a255 = ((op * m.alpha * (if (st.light == TextLight.NEON_ON) 0.3f + 0.7f * neon else 1f)).coerceIn(0f, 1f) * 255).toInt()
        if (a255 <= 0) return
        val text = displayText(st, tx.text)
        val full = layoutFor(st, text, w, m.spacing)
        val size = st.sizeSp * (w / 360f)
        // per-letter effects need a spanned layout of the same width
        val perLetter = m.chars >= 0f || m.letters >= 0f || m.wave > 0f || m.randLetters >= 0f || m.words >= 0f || m.springLetters >= 0f
        val l = if (!perLetter) full else {
            val sp = SpannableString(text.ifEmpty { " " })
            val n = sp.length.coerceAtLeast(1)
            // word index of every character (spaces belong to the word before them)
            val wordIdx = IntArray(sp.length); var wc = 0
            for (i in 0 until sp.length) { if (i > 0 && sp[i - 1].isWhitespace() && !sp[i].isWhitespace()) wc++; wordIdx[i] = wc }
            val nWords = wc + 1
            for (i in 0 until sp.length) {
                var a = 1f; var lift = 0f
                if (m.chars >= 0f) a *= if (i < (m.chars * n).roundToInt()) 1f else 0f
                if (m.letters >= 0f) {
                    val start = i.toFloat() / n * 0.7f
                    val loc = ((m.letters - start) / 0.3f).coerceIn(0f, 1f)
                    a *= easeOut(loc); lift += (1f - easeOut(loc)) * size * (if (m.lettersOut) -0.35f else 0.35f)
                }
                if (m.randLetters >= 0f) {
                    val start = noise(i.toFloat() + 7f) * 0.75f
                    a *= easeOut(((m.randLetters - start) / 0.25f).coerceIn(0f, 1f))
                }
                if (m.words >= 0f) {
                    val wi = wordIdx[i]; val start = wi.toFloat() / nWords * 0.8f
                    val loc = ((m.words - start) / (0.8f / nWords + 0.12f)).coerceIn(0f, 1f)
                    a *= min(1f, loc * 3f); lift += (1f - backOut(loc)) * size * 0.3f
                }
                if (m.springLetters >= 0f) {
                    val start = i.toFloat() / n * 0.6f
                    val loc = ((m.springLetters - start) / 0.4f).coerceIn(0f, 1f)
                    a *= min(1f, loc * 4f); lift += (1f - elasticOut(loc)) * size * 0.6f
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
        val clipped = m.revealFrom > 0f || m.revealTo < 1f || (m.maskRise in 0f..0.999f)
        if (clipped) {
            c.save()
            val span = full.width + pad * 2
            if (m.maskRise in 0f..0.999f) {
                // text slides up from behind an invisible line under it
                c.clipRect(-pad + span * m.revealFrom, -size * 0.4f, -pad + span * m.revealTo, full.height + size * 0.15f)
                c.translate(0f, (1f - m.maskRise) * (full.height + size * 0.4f))
            } else c.clipRect(-pad + span * m.revealFrom, -size * 2, -pad + span * m.revealTo, full.height + size * 2)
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
        // lights that glow behind the letters
        val lc = st.lightColor or 0xFF000000.toInt()
        val W = full.width.toFloat(); val H = full.height.toFloat()
        fun blurM(f: Float) = BlurMaskFilter(max(0.5f, size * f), BlurMaskFilter.Blur.NORMAL)
        fun al(f: Float) = (a255 * f.coerceIn(0f, 1f)).toInt()
        if (m.bloom > 0.01f) {
            layer(lc, al(m.bloom), mask = blurM(0.3f + m.bloom * 0.8f))
            layer(Color.WHITE, al(m.bloom * 0.8f), mask = blurM(0.12f))
        }
        when (st.light) {
            TextLight.GLOW_PULSE -> {
                val a = 0.45f + 0.55f * (0.5f + 0.5f * sin(TAU * lt * 0.8f))
                layer(lc, al(a * 0.9f), mask = blurM(0.45f)); layer(lc, al(a * 0.7f), mask = blurM(0.14f))
            }
            TextLight.NEON_ON -> {
                layer(lc, al(neon), mask = blurM(0.6f)); layer(lc, al(neon), mask = blurM(0.2f))
                layer(lc, al(neon), Paint.Style.STROKE, size * 0.05f, mask = blurM(0.03f))
            }
            TextLight.BACKLIGHT -> {
                val pulse = 0.8f + 0.2f * sin(TAU * lt * 0.5f)
                fx.reset(); fx.isAntiAlias = true
                fx.shader = RadialGradient(W / 2, H / 2, max(W, H) * 0.75f + size, intArrayOf(withA(lc, 0.55f * pulse), withA(lc, 0.12f), 0), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
                fx.alpha = a255; c.drawCircle(W / 2, H / 2, max(W, H) * 0.75f + size, fx)
                c.save(); c.scale(1.06f, 1.12f, W / 2, H / 2); layer(lc, al(0.9f * pulse), mask = blurM(0.55f)); c.restore()
            }
            TextLight.RAYS -> {
                val r = max(W, H) * 0.85f + size * 1.5f
                val n = 36
                val cols = IntArray(n + 1) { if (it % 3 == 0) withA(lc, 0.55f) else 0 }
                val sweep = SweepGradient(W / 2, H / 2, cols, null)
                val mtx = android.graphics.Matrix(); mtx.setRotate(lt * 14f, W / 2, H / 2); sweep.setLocalMatrix(mtx)
                val fade = RadialGradient(W / 2, H / 2, r, intArrayOf(Color.WHITE, 0x66FFFFFF, 0), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
                fx.reset(); fx.isAntiAlias = true; fx.shader = ComposeShader(sweep, fade, PorterDuff.Mode.DST_IN)
                fx.alpha = al(0.75f + 0.25f * sin(TAU * lt * 0.4f)); fx.maskFilter = blurM(0.08f)
                c.drawCircle(W / 2, H / 2, r, fx)
                layer(lc, al(0.7f), mask = blurM(0.4f))
            }
            TextLight.HALO -> for (i in 0..1) {
                val p = (lt * 0.5f + i * 0.5f) % 1f
                fx.reset(); fx.isAntiAlias = true; fx.style = Paint.Style.STROKE; fx.color = lc
                fx.strokeWidth = size * 0.09f * (1f - p) + 1f; fx.alpha = al((1f - p) * 0.85f); fx.maskFilter = blurM(0.06f)
                val rr = (0.25f + p) * (max(W, H) * 0.55f + size * 0.5f)
                c.drawOval(W / 2 - rr, H / 2 - rr * 0.55f, W / 2 + rr, H / 2 + rr * 0.55f, fx)
            }
            TextLight.FIRE -> {
                val f = 0.6f + 0.4f * noise(rel / 70f)
                layer(0xFFFF4A00.toInt(), al(0.85f * f), mask = blurM(0.45f), dy = -size * 0.1f * f)
                layer(0xFFFFC400.toInt(), al(0.65f * f), mask = blurM(0.15f), dy = -size * 0.03f)
            }
            TextLight.ELECTRIC -> {
                layer(lc, al(0.55f), mask = blurM(0.3f))
                if (noise(rel / 50f) > 0.68f) layer(lc, a255, mask = blurM(0.1f), dx = (noise(rel / 20f) - 0.5f) * size * 0.15f)
            }
            else -> {}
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
        // lights on the letters (the text itself is the mask)
        val period = { len: Float -> (lt / len) % 1f }
        when (st.light) {
            TextLight.SWEEP -> {
                val x = -W * 0.3f - size + period(2.6f) * (W * 1.6f + size * 2)
                val sh = LinearGradient(x - size * 1.2f, 0f, x + size * 1.2f, size * 0.7f, intArrayOf(0, withA(lc, 0.85f), 0), null, Shader.TileMode.CLAMP)
                layer(Color.WHITE, a255, shader = sh, mask = null); layer(Color.WHITE, al(0.6f), shader = sh, mask = blurM(0.15f))
            }
            TextLight.GLINT -> {
                val p = (lt % 3f) / 0.7f
                if (p < 1f) {
                    val x = -size + p * (W + size * 2)
                    val sh = LinearGradient(x - size * 0.25f, 0f, x + size * 0.25f, size * 0.9f, intArrayOf(0, withA(lc, 1f), 0), null, Shader.TileMode.CLAMP)
                    layer(Color.WHITE, a255, shader = sh, mask = null)
                    star(c, x.coerceIn(0f, W), H * 0.25f, size * 0.55f, lc, al(sin(PI.toFloat() * p)))
                }
            }
            TextLight.GOLD_SHINE -> {
                val p = period(2.2f); val x = -size + p * (W + size * 2)
                val sh = LinearGradient(x - size * 0.8f, 0f, x + size * 0.8f, size * 0.5f,
                    intArrayOf(0, 0xCCFFE9A8.toInt(), 0xFFFFFFFF.toInt(), 0xCCFFE9A8.toInt(), 0), null, Shader.TileMode.CLAMP)
                layer(Color.WHITE, a255, shader = sh, mask = null)
                if (p in 0.2f..0.8f) star(c, x, H * 0.2f, size * 0.4f, 0xFFFFF4C2.toInt(), al(sin(PI.toFloat() * (p - 0.2f) / 0.6f)))
            }
            TextLight.SCAN -> {
                val y = period(1.8f) * (H + size) - size * 0.5f
                val sh = LinearGradient(0f, y - size * 0.22f, 0f, y + size * 0.22f, intArrayOf(0, withA(lc, 1f), 0), null, Shader.TileMode.CLAMP)
                layer(Color.WHITE, a255, shader = sh, mask = null)
                fx.reset(); fx.isAntiAlias = true; fx.color = lc; fx.alpha = al(0.5f); fx.strokeWidth = max(1.5f, size * 0.025f)
                c.drawLine(-W * 0.12f, y, W * 1.12f, y, fx); fx.maskFilter = blurM(0.12f); fx.strokeWidth = size * 0.12f; fx.alpha = al(0.3f); c.drawLine(-W * 0.12f, y, W * 1.12f, y, fx)
            }
            TextLight.LEAK -> {
                val x1 = W * (0.5f + 0.6f * sin(lt * 0.7f)); val x2 = W * (0.5f + 0.6f * sin(lt * 0.5f + 2f))
                val r = max(W * 0.45f, size * 1.5f)
                layer(Color.WHITE, al(0.8f), shader = RadialGradient(x1, H * 0.3f, r, intArrayOf(0xFFFF8A1E.toInt(), 0), null, Shader.TileMode.CLAMP), mask = null)
                layer(Color.WHITE, al(0.7f), shader = RadialGradient(x2, H * 0.8f, r, intArrayOf(0xFFFF2D78.toInt(), 0), null, Shader.TileMode.CLAMP), mask = null)
                fx.reset(); fx.isAntiAlias = true; fx.alpha = al(0.25f)
                fx.shader = RadialGradient(x1, H * 0.4f, r * 2f, intArrayOf(0xFFFF9A3C.toInt(), 0), null, Shader.TileMode.CLAMP)
                c.drawCircle(x1, H * 0.4f, r * 2f, fx)
            }
            TextLight.SPOT -> {
                val x = W * (0.5f + 0.45f * sin(lt * 0.9f)); val y = H * 0.45f; val r = max(H * 1.3f, W * 0.38f)
                layer(Color.BLACK, al(0.85f), shader = RadialGradient(x, y, r, intArrayOf(0, 0, 0xFF000000.toInt()), floatArrayOf(0f, 0.35f, 1f), Shader.TileMode.CLAMP), mask = null)
                layer(Color.WHITE, al(0.6f), shader = RadialGradient(x, y, r * 0.6f, intArrayOf(withA(lc, 1f), 0), null, Shader.TileMode.CLAMP), mask = null)
                fx.reset(); fx.isAntiAlias = true; fx.alpha = al(0.22f)
                fx.shader = RadialGradient(x, y, r * 1.3f, intArrayOf(lc, 0), null, Shader.TileMode.CLAMP); c.drawCircle(x, y, r * 1.3f, fx)
            }
            TextLight.FLARE -> {
                val p = period(3.2f); val x = -W * 0.2f + p * W * 1.4f; val y = H * 0.38f
                fx.reset(); fx.isAntiAlias = true
                fx.shader = LinearGradient(x - W * 0.9f - size, 0f, x + W * 0.9f + size, 0f, intArrayOf(0, withA(lc, 0.9f), 0), null, Shader.TileMode.CLAMP)
                fx.alpha = a255; c.drawRect(x - W - size, y - size * 0.025f, x + W + size, y + size * 0.025f, fx)
                fx.maskFilter = blurM(0.1f); fx.alpha = al(0.45f); c.drawRect(x - W - size, y - size * 0.12f, x + W + size, y + size * 0.12f, fx)
                fx.maskFilter = null; fx.alpha = a255
                fx.shader = RadialGradient(x, y, size * 0.8f, intArrayOf(0xFFFFFFFF.toInt(), withA(lc, 0.5f), 0), floatArrayOf(0f, 0.25f, 1f), Shader.TileMode.CLAMP)
                c.drawCircle(x, y, size * 0.8f, fx)
                val ghosts = intArrayOf(0xFF7FDBFF.toInt(), 0xFFB388FF.toInt(), 0xFFFFD27F.toInt())
                for ((i, k) in floatArrayOf(0.5f, 0.9f, 1.4f).withIndex()) {
                    val gx = W / 2 + (W / 2 - x) * k; val gy = H / 2 + (H / 2 - y) * k; val gr = size * (0.18f + 0.14f * i)
                    fx.shader = RadialGradient(gx, gy, gr, intArrayOf(withA(ghosts[i], 0.35f), withA(ghosts[i], 0.12f), 0), floatArrayOf(0f, 0.7f, 1f), Shader.TileMode.CLAMP)
                    c.drawCircle(gx, gy, gr, fx)
                }
                layer(Color.WHITE, al(0.7f), shader = RadialGradient(x, y, size * 1.6f, intArrayOf(withA(lc, 1f), 0), null, Shader.TileMode.CLAMP), mask = null)
            }
            TextLight.SPARKLE -> for (i in 0 until 8) {
                val ph = (lt * 0.9f + noise(i * 1.37f + 0.5f)) % 1f
                val tw = sin(PI.toFloat() * ph).pow(3)
                if (tw > 0.02f) star(c, noise(i * 3.1f + 0.2f) * W, noise(i * 7.7f + 0.9f) * H, size * (0.18f + 0.25f * noise(i * 5.3f)), lc, al(tw))
            }
            TextLight.STROBE -> {
                val p = period(1.6f)
                val f = when { p < 0.06f -> 1f; p < 0.12f -> 0f; p < 0.18f -> 0.7f; else -> 0f }
                if (f > 0f) { layer(lc, al(f), mask = null); layer(lc, al(f * 0.8f), mask = blurM(0.35f)) }
            }
            TextLight.RIM -> {
                val mtx = android.graphics.Matrix(); mtx.setRotate(sin(lt * 0.8f) * 70f, W / 2, H / 2)
                val sh = LinearGradient(0f, -size * 0.1f, 0f, H, intArrayOf(withA(lc, 1f), withA(lc, 0.25f), 0, 0), floatArrayOf(0f, 0.18f, 0.4f, 1f), Shader.TileMode.CLAMP)
                sh.setLocalMatrix(mtx)
                layer(Color.WHITE, a255, shader = sh, mask = null)
                layer(Color.WHITE, a255, Paint.Style.STROKE, size * 0.035f, shader = sh, mask = null)
            }
            TextLight.ELECTRIC -> if (noise(rel / 50f) > 0.8f) layer(Color.WHITE, al(0.6f), mask = null)
            else -> {}
        }
        if (m.flash > 0.01f) { layer(Color.WHITE, al(m.flash), mask = null); layer(Color.WHITE, al(m.flash * 0.8f), mask = blurM(0.4f)) }
        if (clipped) c.restore()
        if (m.edge in 0f..1f) {
            val span = full.width + pad * 2; val x = -pad + span * m.edge
            fx.reset(); fx.isAntiAlias = true; fx.color = lc; fx.alpha = a255
            c.drawRect(x - size * 0.03f, -size * 0.35f, x + size * 0.03f, H + size * 0.35f, fx)
            fx.maskFilter = blurM(0.25f); fx.alpha = al(0.8f); c.drawRect(x - size * 0.2f, -size * 0.5f, x + size * 0.2f, H + size * 0.5f, fx)
        }
        c.restore()
    }

    private val fx = Paint(Paint.ANTI_ALIAS_FLAG)

    /** Four-point star / sparkle of light. */
    private fun star(c: Canvas, x: Float, y: Float, r: Float, color: Int, alpha: Int) {
        if (alpha <= 0) return
        fx.reset(); fx.isAntiAlias = true; fx.color = color or 0xFF000000.toInt(); fx.alpha = alpha
        val p = Path()
        p.moveTo(x - r, y); p.lineTo(x, y - r * 0.07f); p.lineTo(x + r, y); p.lineTo(x, y + r * 0.07f); p.close()
        p.moveTo(x, y - r); p.lineTo(x + r * 0.07f, y); p.lineTo(x, y + r); p.lineTo(x - r * 0.07f, y); p.close()
        c.drawPath(p, fx)
        fx.shader = RadialGradient(x, y, r * 0.45f, intArrayOf(0xFFFFFFFF.toInt(), withA(color, 0.5f), 0), floatArrayOf(0f, 0.3f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(x, y, r * 0.45f, fx)
    }

    private fun withA(c: Int, a: Float): Int = (c and 0x00FFFFFF) or ((a.coerceIn(0f, 1f) * 255).toInt() shl 24)

    /** Neon tube turning on: random flicker for the first 1.4 s, then a steady hum. */
    private fun neonLevel(lt: Float, rel: Long): Float = when {
        lt < 1.4f -> if (noise(rel / 55f) < 0.25f + lt * 0.5f) (0.5f + lt * 0.35f).coerceAtMost(1f) else 0.05f
        else -> 0.9f + 0.1f * noise(rel / 90f)
    }

    private fun darker(c: Int, f: Float): Int =
        Color.argb(255, (Color.red(c) * f).toInt(), (Color.green(c) * f).toInt(), (Color.blue(c) * f).toInt())
}
