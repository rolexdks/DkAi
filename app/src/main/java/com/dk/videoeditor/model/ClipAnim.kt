package com.dk.videoeditor.model

import kotlinx.serialization.Serializable
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin

/**
 * Clip / overlay animation (CapCut style "Animation" tab).
 * In plays at the clip start, Out plays at the end (same motion, mirrored in time),
 * Combo loops over the whole clip. Everything works on Transform + opacity, so it costs nothing at render time.
 */
@Serializable
enum class ClipMotion(val label: String, val hi: String) {
    NONE("None", "कोई नहीं"),
    FADE("Fade", "फेड"),
    ZOOM_IN("Zoom in", "ज़ूम इन"),
    ZOOM_OUT("Zoom out", "ज़ूम आउट"),
    SLIDE_LEFT("Slide left", "बाएँ से स्लाइड"),
    SLIDE_RIGHT("Slide right", "दाएँ से स्लाइड"),
    SLIDE_UP("Slide up", "नीचे से ऊपर"),
    SLIDE_DOWN("Slide down", "ऊपर से नीचे"),
    ROTATE("Rotate", "घुमाव"),
    SPIN("Spin", "स्पिन"),
    POP("Pop", "पॉप"),
    BOUNCE("Bounce", "बाउंस"),
    ELASTIC("Elastic", "इलास्टिक"),
    SWING("Swing", "स्विंग"),
    DROP("Drop", "ऊपर से गिरना"),
    RISE("Rise", "उठना"),
    WHIP("Whip", "व्हिप"),
    SHAKE_IN("Shake", "शेक"),
    TWIST("Twist zoom", "ट्विस्ट ज़ूम"),
    PUNCH("Punch zoom", "पंच ज़ूम"),
    FLOAT_IN("Float in", "हल्का तैरता"),
}

@Serializable
enum class ClipCombo(val label: String, val hi: String) {
    NONE("None", "कोई नहीं"),
    PULSE("Pulse", "पल्स"),
    HEARTBEAT("Heartbeat", "धड़कन"),
    WOBBLE("Wobble", "वॉबल"),
    SWAY("Sway", "झूलना"),
    FLOAT("Float", "तैरना"),
    SHAKE("Shake", "शेक"),
    ZOOM_IN_OUT("Zoom in-out", "ज़ूम इन-आउट"),
    ROTATE_ZOOM("Rotate & zoom", "घुमाव + ज़ूम"),
    KEN_BURNS("Ken Burns", "केन बर्न्स"),
    DRIFT("Drift", "धीमा खिसकना"),
    BEAT_BOUNCE("Beat bounce", "बीट बाउंस"),
    TILT("Tilt", "टिल्ट"),
}

/** Settings stored on a clip / overlay. Durations in ms. */
@Serializable
data class ClipAnimation(
    val inMotion: ClipMotion = ClipMotion.NONE,
    val inMs: Long = 500,
    val outMotion: ClipMotion = ClipMotion.NONE,
    val outMs: Long = 500,
    val combo: ClipCombo = ClipCombo.NONE,
    /** One loop of the combo in ms. */
    val comboMs: Long = 1200,
    /** Combo strength 0..1. */
    val comboK: Float = 0.6f,
) {
    val isNone: Boolean get() = inMotion == ClipMotion.NONE && outMotion == ClipMotion.NONE && combo == ClipCombo.NONE
}

object ClipAnimator {
    // cubic-bezier-like curves (no linear motion)
    fun easeOutExpo(t: Float): Float = if (t >= 1f) 1f else 1f - 2f.pow(-10f * t)
    fun easeOutCubic(t: Float): Float = 1f - (1f - t).pow(3)
    fun easeOutBack(t: Float, s: Float = 1.70158f): Float { val u = t - 1f; return 1f + (s + 1f) * u * u * u + s * u * u }
    fun easeOutBounce(t: Float): Float {
        val n = 7.5625f; val d = 2.75f
        return when {
            t < 1f / d -> n * t * t
            t < 2f / d -> { val u = t - 1.5f / d; n * u * u + 0.75f }
            t < 2.5f / d -> { val u = t - 2.25f / d; n * u * u + 0.9375f }
            else -> { val u = t - 2.625f / d; n * u * u + 0.984375f }
        }
    }
    fun easeOutElastic(t: Float): Float = if (t <= 0f) 0f else if (t >= 1f) 1f else
        (2f.pow(-10f * t) * sin((t * 10f - 0.75f) * (2f * PI.toFloat() / 3f)) + 1f)

    /**
     * Pose for motion [m] at progress [p] (0 = fully hidden/away, 1 = resting).
     * Returns offsets: dx, dy (frame units), scale multiplier, rotation (deg), opacity multiplier.
     */
    fun pose(m: ClipMotion, p: Float): FloatArray {
        val t = p.coerceIn(0f, 1f)
        val e = easeOutExpo(t)
        val q = 1f - e
        return when (m) {
            ClipMotion.NONE -> floatArrayOf(0f, 0f, 1f, 0f, 1f)
            ClipMotion.FADE -> floatArrayOf(0f, 0f, 1f, 0f, easeOutCubic(t))
            ClipMotion.ZOOM_IN -> floatArrayOf(0f, 0f, 0.6f + 0.4f * e, 0f, easeOutCubic(t))
            ClipMotion.ZOOM_OUT -> floatArrayOf(0f, 0f, 1f + 0.6f * q, 0f, easeOutCubic(t))
            ClipMotion.SLIDE_LEFT -> floatArrayOf(-q, 0f, 1f, 0f, 1f)
            ClipMotion.SLIDE_RIGHT -> floatArrayOf(q, 0f, 1f, 0f, 1f)
            ClipMotion.SLIDE_UP -> floatArrayOf(0f, q, 1f, 0f, 1f)
            ClipMotion.SLIDE_DOWN -> floatArrayOf(0f, -q, 1f, 0f, 1f)
            ClipMotion.ROTATE -> floatArrayOf(0f, 0f, 0.8f + 0.2f * e, -45f * q, easeOutCubic(t))
            ClipMotion.SPIN -> floatArrayOf(0f, 0f, 0.3f + 0.7f * e, -360f * q, easeOutCubic(t))
            ClipMotion.POP -> floatArrayOf(0f, 0f, easeOutBack(t, 2.4f).coerceAtLeast(0.01f), 0f, (t * 3f).coerceAtMost(1f))
            ClipMotion.BOUNCE -> floatArrayOf(0f, -(1f - easeOutBounce(t)) * 0.8f, 1f, 0f, (t * 4f).coerceAtMost(1f))
            ClipMotion.ELASTIC -> floatArrayOf(0f, 0f, easeOutElastic(t).coerceAtLeast(0.01f), 0f, (t * 4f).coerceAtMost(1f))
            ClipMotion.SWING -> floatArrayOf(0f, 0f, 1f, 30f * exp(-5f * t) * cos(t * 14f) * (1f - t), (t * 3f).coerceAtMost(1f))
            ClipMotion.DROP -> floatArrayOf(0f, -(1f - easeOutBack(t, 1.2f)) * 0.9f, 1f, 0f, (t * 3f).coerceAtMost(1f))
            ClipMotion.RISE -> floatArrayOf(0f, 0.25f * q, 1f, 0f, easeOutCubic(t))
            ClipMotion.WHIP -> floatArrayOf(-1.2f * (1f - easeOutExpo(t)).pow(2), 0f, 1f + 0.15f * q, 0f, 1f)
            ClipMotion.SHAKE_IN -> { val a = (1f - t) * 0.06f; floatArrayOf(a * sin(t * 70f), a * cos(t * 53f), 1f + 0.05f * (1f - t), a * 60f * sin(t * 41f), (t * 5f).coerceAtMost(1f)) }
            ClipMotion.TWIST -> floatArrayOf(0f, 0f, 1f + 0.5f * q, 90f * q, easeOutCubic(t))
            ClipMotion.PUNCH -> floatArrayOf(0f, 0f, 1f + 0.25f * exp(-6f * t) * (if (t < 0.08f) t / 0.08f else 1f), 0f, 1f)
            ClipMotion.FLOAT_IN -> floatArrayOf(0f, 0.06f * q, 1f + 0.06f * q, 0f, easeOutCubic(t))
        }
    }

    /** Loop offsets for [c] at time [ms] (same layout as [pose]). */
    fun combo(c: ClipCombo, ms: Long, periodMs: Long, k: Float): FloatArray {
        val ph = (ms % periodMs.coerceAtLeast(100)).toFloat() / periodMs.coerceAtLeast(100)
        val w = 2f * PI.toFloat() * ph
        val kk = k.coerceIn(0f, 1f)
        return when (c) {
            ClipCombo.NONE -> floatArrayOf(0f, 0f, 1f, 0f, 1f)
            ClipCombo.PULSE -> floatArrayOf(0f, 0f, 1f + 0.06f * kk * (0.5f - 0.5f * cos(w)), 0f, 1f)
            ClipCombo.HEARTBEAT -> { val b = exp(-12f * ph) + 0.6f * exp(-12f * abs(ph - 0.22f)); floatArrayOf(0f, 0f, 1f + 0.07f * kk * b, 0f, 1f) }
            ClipCombo.WOBBLE -> floatArrayOf(0f, 0f, 1f + 0.02f * kk, 6f * kk * sin(w), 1f)
            ClipCombo.SWAY -> floatArrayOf(0.03f * kk * sin(w), 0f, 1f + 0.03f * kk, 3f * kk * sin(w), 1f)
            ClipCombo.FLOAT -> floatArrayOf(0f, 0.02f * kk * sin(w), 1f + 0.02f * kk, 0f, 1f)
            ClipCombo.SHAKE -> floatArrayOf(0.012f * kk * sin(w * 9f), 0.012f * kk * cos(w * 7f), 1f + 0.03f * kk, 1.5f * kk * sin(w * 5f), 1f)
            ClipCombo.ZOOM_IN_OUT -> floatArrayOf(0f, 0f, 1f + 0.08f * kk * (0.5f - 0.5f * cos(w)), 0f, 1f)
            ClipCombo.ROTATE_ZOOM -> floatArrayOf(0f, 0f, 1f + 0.08f * kk * (0.5f - 0.5f * cos(w)), 4f * kk * sin(w), 1f)
            // slow push over one period, then holds (period = whole clip works best)
            ClipCombo.KEN_BURNS -> floatArrayOf(0.02f * kk * ph, -0.015f * kk * ph, 1f + 0.06f * kk * easeOutCubic(ph), 0f, 1f)
            ClipCombo.DRIFT -> floatArrayOf(0.025f * kk * sin(w), 0.015f * kk * sin(w * 0.5f), 1f + 0.05f * kk, 0f, 1f)
            ClipCombo.BEAT_BOUNCE -> { val b = exp(-9f * ph); floatArrayOf(0f, -0.02f * kk * b, 1f + 0.05f * kk * b, 0f, 1f) }
            ClipCombo.TILT -> floatArrayOf(0f, 0f, 1f + 0.04f * kk, 5f * kk * sin(w) * sin(w), 1f)
        }
    }

    /** Applies [a] to the keyframed pose of an item that lasts [durMs], at [relMs] from its start. */
    fun apply(a: ClipAnimation, tr: Transform, op: Float, relMs: Long, durMs: Long): Pair<Transform, Float> {
        if (a.isNone) return tr to op
        var dx = 0f; var dy = 0f; var sc = 1f; var rot = 0f; var o = 1f
        fun add(p: FloatArray) { dx += p[0]; dy += p[1]; sc *= p[2]; rot += p[3]; o *= p[4] }
        val dur = durMs.coerceAtLeast(1)
        // keep In + Out inside the clip
        val inMs = if (a.inMotion == ClipMotion.NONE) 0L else a.inMs.coerceIn(50, dur)
        val outMs = if (a.outMotion == ClipMotion.NONE) 0L else a.outMs.coerceIn(50, (dur - inMs).coerceAtLeast(50))
        if (inMs > 0 && relMs < inMs) add(pose(a.inMotion, relMs.toFloat() / inMs))
        if (outMs > 0 && relMs > dur - outMs) add(pose(a.outMotion, (dur - relMs).toFloat() / outMs))
        if (a.combo != ClipCombo.NONE) {
            val period = if (a.combo == ClipCombo.KEN_BURNS) dur else a.comboMs
            add(combo(a.combo, relMs.coerceAtLeast(0), period, a.comboK))
        }
        val out = Transform(tr.x + dx, tr.y + dy, tr.scale * sc, tr.rotation + rot)
        return out to (op * o).coerceIn(0f, 1f)
    }
}
