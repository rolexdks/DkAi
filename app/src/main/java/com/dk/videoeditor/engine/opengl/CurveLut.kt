package com.dk.videoeditor.engine.opengl

import com.dk.videoeditor.model.CurvePoint
import com.dk.videoeditor.model.Curves

/** Monotone cubic (Fritsch-Carlson) tone curves -> 256 entry RGB LUT. */
object CurveLut {

    fun eval(points: List<CurvePoint>, x: Float): Float {
        val p = points.sortedBy { it.x }
        if (p.size < 2) return x
        if (x <= p.first().x) return p.first().y
        if (x >= p.last().x) return p.last().y
        val n = p.size
        val dx = FloatArray(n - 1) { p[it + 1].x - p[it].x }
        val slope = FloatArray(n - 1) { (p[it + 1].y - p[it].y) / dx[it].coerceAtLeast(1e-6f) }
        val m = FloatArray(n)
        m[0] = slope[0]
        m[n - 1] = slope[n - 2]
        for (i in 1 until n - 1) {
            m[i] = if (slope[i - 1] * slope[i] <= 0f) 0f else (slope[i - 1] + slope[i]) / 2f
        }
        for (i in 0 until n - 1) {
            if (slope[i] == 0f) { m[i] = 0f; m[i + 1] = 0f; continue }
            val a = m[i] / slope[i]
            val b = m[i + 1] / slope[i]
            val s = a * a + b * b
            if (s > 9f) {
                val t = 3f / kotlin.math.sqrt(s)
                m[i] = t * a * slope[i]
                m[i + 1] = t * b * slope[i]
            }
        }
        var k = 0
        while (k < n - 2 && x > p[k + 1].x) k++
        val h = dx[k]
        val t = (x - p[k].x) / h
        val t2 = t * t
        val t3 = t2 * t
        val h00 = 2 * t3 - 3 * t2 + 1
        val h10 = t3 - 2 * t2 + t
        val h01 = -2 * t3 + 3 * t2
        val h11 = t3 - t2
        return (h00 * p[k].y + h10 * h * m[k] + h01 * p[k + 1].y + h11 * h * m[k + 1]).coerceIn(0f, 1f)
    }

    /** Builds RGB bytes (256*3) composing all curve sets in order. */
    fun build(curveSets: List<Curves>): ByteArray {
        val out = ByteArray(256 * 3)
        for (i in 0 until 256) {
            var r = i / 255f
            var g = r
            var b = r
            for (c in curveSets) {
                r = eval(c.red, eval(c.master, r))
                g = eval(c.green, eval(c.master, g))
                b = eval(c.blue, eval(c.master, b))
            }
            out[i * 3] = (r * 255f + 0.5f).toInt().coerceIn(0, 255).toByte()
            out[i * 3 + 1] = (g * 255f + 0.5f).toInt().coerceIn(0, 255).toByte()
            out[i * 3 + 2] = (b * 255f + 0.5f).toInt().coerceIn(0, 255).toByte()
        }
        return out
    }
}
