package com.dk.videoeditor.thumb

import android.graphics.Path
import android.graphics.RectF
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** Vector shapes / stickers for thumbnails (arrows, bursts, badges, bubbles ...), drawn in a w×h box at 0,0. */
object ThumbShapes {

    /** Shapes that read better with a text label inside. */
    val labelled = setOf(ShapeKind.BANNER, ShapeKind.TAG, ShapeKind.SUBSCRIBE, ShapeKind.BADGE, ShapeKind.BUBBLE, ShapeKind.BURST, ShapeKind.ROUNDED, ShapeKind.RECT)

    /** Default box aspect (height / width) for a new shape. */
    fun defaultAspect(k: ShapeKind) = when (k) {
        ShapeKind.ARROW, ShapeKind.LINE -> 0.32f
        ShapeKind.CURVED_ARROW -> 0.7f
        ShapeKind.BANNER, ShapeKind.TAG, ShapeKind.SUBSCRIBE -> 0.3f
        ShapeKind.GRADIENT_BAR -> 0.35f
        ShapeKind.RECT, ShapeKind.ROUNDED -> 0.45f
        ShapeKind.PLAY -> 0.72f
        ShapeKind.BUBBLE, ShapeKind.THOUGHT -> 0.75f
        ShapeKind.FIRE -> 1.25f
        ShapeKind.BOLT -> 1.4f
        ShapeKind.QUESTION, ShapeKind.EXCLAIM -> 1.5f
        else -> 1f
    }

    fun path(k: ShapeKind, w: Float, h: Float): Path {
        val p = Path()
        val r = RectF(0f, 0f, w, h)
        when (k) {
            ShapeKind.RECT, ShapeKind.GRADIENT_BAR, ShapeKind.SPOTLIGHT -> p.addRect(r, Path.Direction.CW)
            ShapeKind.ROUNDED -> p.addRoundRect(r, min(w, h) * 0.25f, min(w, h) * 0.25f, Path.Direction.CW)
            ShapeKind.CIRCLE -> p.addOval(r, Path.Direction.CW)
            ShapeKind.RING -> { p.addOval(r, Path.Direction.CW); val t = min(w, h) * 0.12f; p.addOval(RectF(t, t, w - t, h - t), Path.Direction.CCW) }
            ShapeKind.TRIANGLE -> { p.moveTo(w / 2, 0f); p.lineTo(w, h); p.lineTo(0f, h); p.close() }
            ShapeKind.STAR -> star(p, w, h, 5, 0.45f)
            ShapeKind.BURST -> star(p, w, h, 14, 0.72f)
            ShapeKind.SPLASH -> splash(p, w, h)
            ShapeKind.HEXAGON -> poly(p, w, h, 6)
            ShapeKind.BADGE -> star(p, w, h, 24, 0.88f)
            ShapeKind.ARROW -> {
                val sh = h * 0.36f; val head = w * 0.3f
                p.moveTo(0f, h / 2 - sh / 2); p.lineTo(w - head, h / 2 - sh / 2); p.lineTo(w - head, 0f); p.lineTo(w, h / 2)
                p.lineTo(w - head, h); p.lineTo(w - head, h / 2 + sh / 2); p.lineTo(0f, h / 2 + sh / 2); p.close()
            }
            ShapeKind.CURVED_ARROW -> {
                val t = min(w, h) * 0.13f
                // a thick arc from bottom-left curving up to the right, with a head
                p.moveTo(0f, h); p.quadTo(w * 0.15f, h * 0.25f, w * 0.68f, h * 0.22f)
                p.lineTo(w * 0.66f, 0f); p.lineTo(w, h * 0.3f); p.lineTo(w * 0.7f, h * 0.6f); p.lineTo(w * 0.69f, h * 0.22f + t * 1.4f)
                p.quadTo(w * 0.25f + t, h * 0.42f, t * 1.6f, h); p.close()
            }
            ShapeKind.LINE -> p.addRoundRect(RectF(0f, h * 0.35f, w, h * 0.65f), h, h, Path.Direction.CW)
            ShapeKind.HEART -> {
                p.moveTo(w / 2, h * 0.95f)
                p.cubicTo(-w * 0.15f, h * 0.45f, w * 0.12f, -h * 0.1f, w / 2, h * 0.25f)
                p.cubicTo(w * 0.88f, -h * 0.1f, w * 1.15f, h * 0.45f, w / 2, h * 0.95f); p.close()
            }
            ShapeKind.BUBBLE -> {
                p.addRoundRect(RectF(0f, 0f, w, h * 0.78f), min(w, h) * 0.3f, min(w, h) * 0.3f, Path.Direction.CW)
                val tail = Path(); tail.moveTo(w * 0.22f, h * 0.7f); tail.lineTo(w * 0.12f, h); tail.lineTo(w * 0.42f, h * 0.72f); tail.close()
                p.op(tail, Path.Op.UNION)
            }
            ShapeKind.THOUGHT -> {
                p.addOval(RectF(0f, 0f, w, h * 0.75f), Path.Direction.CW)
                p.addOval(RectF(w * 0.12f, h * 0.76f, w * 0.26f, h * 0.88f), Path.Direction.CW)
                p.addOval(RectF(w * 0.04f, h * 0.9f, w * 0.12f, h), Path.Direction.CW)
            }
            ShapeKind.BANNER -> {
                val n = h * 0.3f
                p.moveTo(0f, 0f); p.lineTo(w, 0f); p.lineTo(w - n, h / 2); p.lineTo(w, h); p.lineTo(0f, h); p.lineTo(n, h / 2); p.close()
            }
            ShapeKind.TAG -> { val n = h * 0.45f; p.moveTo(0f, 0f); p.lineTo(w - n, 0f); p.lineTo(w, h / 2); p.lineTo(w - n, h); p.lineTo(0f, h); p.close() }
            ShapeKind.SUBSCRIBE -> p.addRoundRect(r, h * 0.18f, h * 0.18f, Path.Direction.CW)
            ShapeKind.BOLT -> {
                p.moveTo(w * 0.62f, 0f); p.lineTo(w * 0.08f, h * 0.58f); p.lineTo(w * 0.46f, h * 0.58f)
                p.lineTo(w * 0.3f, h); p.lineTo(w * 0.94f, h * 0.38f); p.lineTo(w * 0.55f, h * 0.38f); p.close()
            }
            ShapeKind.CHECK -> {
                p.moveTo(0f, h * 0.55f); p.lineTo(w * 0.18f, h * 0.38f); p.lineTo(w * 0.38f, h * 0.6f)
                p.lineTo(w * 0.82f, h * 0.05f); p.lineTo(w, h * 0.22f); p.lineTo(w * 0.38f, h * 0.95f); p.close()
            }
            ShapeKind.CROSS -> {
                val t = min(w, h) * 0.18f
                val a = Path(); a.addRoundRect(RectF(-w * 0.1f, h / 2 - t, w * 1.1f, h / 2 + t), t, t, Path.Direction.CW)
                val m = android.graphics.Matrix(); m.setRotate(45f, w / 2, h / 2); a.transform(m)
                val b = Path(); b.addRoundRect(RectF(-w * 0.1f, h / 2 - t, w * 1.1f, h / 2 + t), t, t, Path.Direction.CW)
                val m2 = android.graphics.Matrix(); m2.setRotate(-45f, w / 2, h / 2); b.transform(m2)
                p.op(a, b, Path.Op.UNION)
            }
            ShapeKind.PLAY -> {
                p.addRoundRect(r, h * 0.28f, h * 0.28f, Path.Direction.CW)
                val tri = Path(); tri.moveTo(w * 0.4f, h * 0.3f); tri.lineTo(w * 0.66f, h / 2); tri.lineTo(w * 0.4f, h * 0.7f); tri.close()
                p.op(tri, Path.Op.DIFFERENCE)
            }
            ShapeKind.BELL -> {
                p.moveTo(w * 0.5f, h * 0.05f)
                p.cubicTo(w * 0.2f, h * 0.05f, w * 0.18f, h * 0.35f, w * 0.18f, h * 0.55f)
                p.lineTo(w * 0.05f, h * 0.78f); p.lineTo(w * 0.95f, h * 0.78f); p.lineTo(w * 0.82f, h * 0.55f)
                p.cubicTo(w * 0.82f, h * 0.35f, w * 0.8f, h * 0.05f, w * 0.5f, h * 0.05f); p.close()
                p.addOval(RectF(w * 0.38f, h * 0.8f, w * 0.62f, h), Path.Direction.CW)
            }
            ShapeKind.FIRE -> {
                p.moveTo(w * 0.5f, h)
                p.cubicTo(w * 0.05f, h, -w * 0.05f, h * 0.55f, w * 0.25f, h * 0.3f)
                p.cubicTo(w * 0.25f, h * 0.48f, w * 0.35f, h * 0.55f, w * 0.42f, h * 0.55f)
                p.cubicTo(w * 0.3f, h * 0.3f, w * 0.45f, h * 0.1f, w * 0.6f, 0f)
                p.cubicTo(w * 0.6f, h * 0.2f, w * 1.05f, h * 0.4f, w * 0.95f, h * 0.7f)
                p.cubicTo(w * 0.9f, h * 0.9f, w * 0.75f, h, w * 0.5f, h); p.close()
            }
            ShapeKind.QUESTION -> {
                val t = w * 0.24f
                p.addArc(RectF(t / 2, t / 2, w - t / 2, h * 0.55f), 160f, 260f)
                val s = Path(); s.addOval(RectF(w / 2 - t * 0.6f, h * 0.84f, w / 2 + t * 0.6f, h), Path.Direction.CW)
                val stroke = android.graphics.Paint().apply { style = android.graphics.Paint.Style.STROKE; strokeWidth = t; strokeCap = android.graphics.Paint.Cap.ROUND }
                val arcPath = Path(); arcPath.addArc(RectF(t / 2, t / 2, w - t / 2, h * 0.55f), 160f, 270f)
                arcPath.lineTo(w / 2, h * 0.7f)
                val out = Path(); stroke.getFillPath(arcPath, out)
                p.reset(); p.op(out, s, Path.Op.UNION)
            }
            ShapeKind.EXCLAIM -> {
                p.addRoundRect(RectF(w * 0.3f, 0f, w * 0.7f, h * 0.7f), w * 0.2f, w * 0.2f, Path.Direction.CW)
                p.addOval(RectF(w * 0.3f, h * 0.78f, w * 0.7f, h * 0.78f + w * 0.4f), Path.Direction.CW)
            }
            ShapeKind.BRACKET -> {
                val t = min(w, h) * 0.06f; val l = min(w, h) * 0.28f
                fun corner(x: Float, y: Float, sx: Float, sy: Float) {
                    p.addRect(RectF(min(x, x + sx * l), min(y, y + sy * t), maxOf(x, x + sx * l), maxOf(y, y + sy * t)), Path.Direction.CW)
                    p.addRect(RectF(min(x, x + sx * t), min(y, y + sy * l), maxOf(x, x + sx * t), maxOf(y, y + sy * l)), Path.Direction.CW)
                }
                corner(0f, 0f, 1f, 1f); corner(w, 0f, -1f, 1f); corner(0f, h, 1f, -1f); corner(w, h, -1f, -1f)
            }
        }
        return p
    }

    private fun star(p: Path, w: Float, h: Float, n: Int, inner: Float) {
        val cx = w / 2; val cy = h / 2
        for (i in 0 until n * 2) {
            val a = -PI / 2 + i * PI / n
            val rr = if (i % 2 == 0) 1f else inner
            val x = cx + cos(a).toFloat() * w / 2 * rr; val y = cy + sin(a).toFloat() * h / 2 * rr
            if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
        }
        p.close()
    }

    private fun poly(p: Path, w: Float, h: Float, n: Int) {
        for (i in 0 until n) {
            val a = -PI / 2 + i * 2 * PI / n
            val x = w / 2 + cos(a).toFloat() * w / 2; val y = h / 2 + sin(a).toFloat() * h / 2
            if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
        }
        p.close()
    }

    private fun splash(p: Path, w: Float, h: Float) {
        val n = 11
        val rnd = floatArrayOf(1f, 0.7f, 0.95f, 0.62f, 1f, 0.75f, 0.9f, 0.58f, 1f, 0.7f, 0.86f)
        for (i in 0..n) {
            val a = -PI / 2 + i * 2 * PI / n
            val rr = rnd[i % n]
            val x = w / 2 + cos(a).toFloat() * w / 2 * rr; val y = h / 2 + sin(a).toFloat() * h / 2 * rr
            if (i == 0) p.moveTo(x, y) else {
                val am = a - PI / n
                val cx = w / 2 + cos(am).toFloat() * w / 2 * 0.45f; val cy = h / 2 + sin(am).toFloat() * h / 2 * 0.45f
                p.quadTo(cx, cy, x, y)
            }
        }
        p.close()
    }
}
