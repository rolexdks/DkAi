package com.dk.videoeditor.thumb

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.media.MediaMetadataRetriever
import android.net.Uri
import com.dk.videoeditor.engine.cutout.CutoutEngine
import com.dk.videoeditor.engine.render.FontLibrary
import com.dk.videoeditor.engine.render.TextRenderer
import com.dk.videoeditor.model.TextItem
import com.dk.videoeditor.model.Transform
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Draws a [ThumbProject] onto an Android canvas of the project's pixel size.
 * The same code draws the live editor preview (scaled) and the exported PNG / JPG,
 * so what you see is exactly what gets saved.
 *
 * Heavy photo work (art styles, background removal, brush masks, outline / glow) runs in the
 * background and is cached; while it runs the previous result (or the plain photo) is shown.
 */
class ThumbRenderer(private val context: Context) {

    /** Processed photo plus how far the outline / glow extends outside the photo box (fraction of the photo size). */
    class Processed(val bitmap: Bitmap, val padX: Float, val padY: Float)

    private data class Key(
        val uri: String, val videoMs: Long, val crop: CropBox, val removeBg: Boolean, val art: ArtStyle, val artAmount: Float,
        val pixel: PhotoAdjust, val mask: List<MaskStroke>, val outline: Outline, val maxPx: Int,
        val grade: com.dk.videoeditor.model.ColorGrade = com.dk.videoeditor.model.ColorGrade(),
        val hd: Boolean = false,
        val maskFile: String? = null,
    )

    private val cutout by lazy { CutoutEngine(context) }
    private val text = TextRenderer(context)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val processed = ConcurrentHashMap<String, Pair<Key, Processed>>()
    private val pending = ConcurrentHashMap<String, Pair<Key, Job>>()
    private val sources = object : LinkedHashMap<String, Bitmap>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Bitmap>?) = size > 8
    }
    private val cutCache = object : LinkedHashMap<String, Bitmap>(4, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Bitmap>?) = size > 4
    }
    private val lock = Mutex()
    /** Keys that failed once (e.g. unreadable file): not retried on every frame. */
    private val failed = ConcurrentHashMap<String, Key>()

    /** Called on a background thread whenever a processed photo became ready (redraw the preview). */
    var onReady: (() -> Unit)? = null
    /** Number of photos still being processed (for a "Processing…" hint). */
    val busyCount: Int get() = pending.size
    var lastError: String? = null; private set

    var previewMaxPx = 1280

    // ------------------------------------------------------------------ drawing

    fun draw(c: Canvas, p: ThumbProject, forExport: Boolean = false, hideId: String? = null) {
        val w = p.w; val h = p.h
        drawBackground(c, p.background, w, h)
        for (l in p.layers) {
            if (l.hidden || l.id == hideId) continue
            drawLayer(c, l, w, h, forExport)
        }
    }

    fun drawBackground(c: Canvas, bg: ThumbBackground, w: Int, h: Int) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        if (bg.color2 != 0) {
            paint.shader = if (bg.radial) RadialGradient(w / 2f, h / 2f, hypot(w.toFloat(), h.toFloat()) / 2f, bg.color, bg.color2, Shader.TileMode.CLAMP)
            else {
                val a = Math.toRadians(bg.angle.toDouble())
                val dx = (cos(a) * w / 2).toFloat(); val dy = (sin(a) * h / 2).toFloat()
                LinearGradient(w / 2f - dx, h / 2f - dy, w / 2f + dx, h / 2f + dy, bg.color, bg.color2, Shader.TileMode.CLAMP)
            }
        } else paint.color = bg.color
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), paint)
        val pp = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = bg.patternColor }
        val u = min(w, h) / 18f
        when (bg.pattern) {
            "rays" -> {
                val cx = w / 2f; val cy = h / 2f; val r = hypot(w.toFloat(), h.toFloat())
                val n = 18
                for (i in 0 until n) {
                    val a0 = (i * 2.0 * Math.PI / n); val a1 = a0 + Math.PI / n
                    val path = Path().apply {
                        moveTo(cx, cy)
                        lineTo(cx + (cos(a0) * r).toFloat(), cy + (sin(a0) * r).toFloat())
                        lineTo(cx + (cos(a1) * r).toFloat(), cy + (sin(a1) * r).toFloat()); close()
                    }
                    c.drawPath(path, pp)
                }
            }
            "dots" -> { var y = u / 2; while (y < h) { var x = u / 2; while (x < w) { c.drawCircle(x, y, u * 0.16f, pp); x += u }; y += u } }
            "grid" -> {
                pp.strokeWidth = max(1f, u * 0.05f)
                var x = 0f; while (x < w) { c.drawLine(x, 0f, x, h.toFloat(), pp); x += u }
                var y = 0f; while (y < h) { c.drawLine(0f, y, w.toFloat(), y, pp); y += u }
            }
            "stripes" -> {
                pp.strokeWidth = u * 0.45f
                var x = -h.toFloat(); while (x < w) { c.drawLine(x, h.toFloat(), x + h, 0f, pp); x += u * 1.4f }
            }
            "halftone" -> {
                var y = u / 2; while (y < h) {
                    var x = u / 2; while (x < w) { c.drawCircle(x, y, u * 0.45f * (x / w), pp); x += u * 0.9f }
                    y += u * 0.9f
                }
            }
            "vignette" -> {
                pp.shader = RadialGradient(w / 2f, h / 2f, hypot(w.toFloat(), h.toFloat()) / 2f, intArrayOf(0, 0, 0xCC000000.toInt()), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
                c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), pp)
            }
        }
    }

    /** Pixel box (centre + size) of a layer on a canvas of [w]×[h]. Text boxes come from the text engine. */
    fun boxOf(l: ThumbLayer, w: Int, h: Int): RectF {
        val cx = l.x * w; val cy = l.y * h
        return when (l.type) {
            LayerType.TEXT -> {
                val b = l.text?.let { text.bounds(textItem(l), 0, w, h) }
                if (b == null) RectF(cx, cy, cx, cy) else RectF(cx - b.w / 2, cy - b.h / 2, cx + b.w / 2, cy + b.h / 2)
            }
            LayerType.DRAW -> RectF(0f, 0f, w.toFloat(), h.toFloat())
            else -> { val bw = l.w * w; val bh = bw * l.aspect; RectF(cx - bw / 2, cy - bh / 2, cx + bw / 2, cy + bh / 2) }
        }
    }

    /** Text layers keep the editor's TextItem; the layer's x / y / w(scale) / rotation / opacity drive its transform. */
    fun textItem(l: ThumbLayer): TextItem {
        val t = l.text ?: TextItem(text = "", startMs = 0)
        return t.copy(
            startMs = 0, durationMs = 3_600_000, keyframes = emptyList(), opacity = l.opacity,
            transform = Transform(l.x, l.y, l.w, l.rotation),
            style = t.style.copy(animIn = com.dk.videoeditor.model.TextMotion.NONE, animOut = com.dk.videoeditor.model.TextMotion.NONE,
                loop = com.dk.videoeditor.model.TextLoop.NONE, anim = com.dk.videoeditor.model.TextAnim.NONE),
        )
    }

    private fun blendPaint(l: ThumbLayer): Paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
        alpha = (l.opacity.coerceIn(0f, 1f) * 255).roundToInt()
        val mode = when (l.blend) {
            Blend.NORMAL -> null; Blend.MULTIPLY -> PorterDuff.Mode.MULTIPLY; Blend.SCREEN -> PorterDuff.Mode.SCREEN
            Blend.OVERLAY -> PorterDuff.Mode.OVERLAY; Blend.LIGHTEN -> PorterDuff.Mode.LIGHTEN; Blend.DARKEN -> PorterDuff.Mode.DARKEN
            Blend.ADD -> PorterDuff.Mode.ADD
        }
        if (mode != null) xfermode = PorterDuffXfermode(mode)
    }

    private fun drawLayer(c: Canvas, l: ThumbLayer, w: Int, h: Int, forExport: Boolean) {
        if (l.type == LayerType.TEXT) {
            if (l.blend == Blend.NORMAL && !l.flipX && !l.flipY) { text.draw(c, textItem(l), 0, w, h); return }
            val save = c.saveLayer(0f, 0f, w.toFloat(), h.toFloat(), blendPaint(l).apply { alpha = 255 })
            if (l.flipX || l.flipY) c.scale(if (l.flipX) -1f else 1f, if (l.flipY) -1f else 1f, l.x * w, l.y * h)
            text.draw(c, textItem(l), 0, w, h)
            c.restoreToCount(save)
            return
        }
        val box = boxOf(l, w, h)
        val save = c.saveLayer(null, blendPaint(l))
        c.translate(box.centerX(), box.centerY())
        c.rotate(l.rotation)
        c.scale(if (l.flipX) -1f else 1f, if (l.flipY) -1f else 1f)
        val bw = box.width(); val bh = box.height()
        when (l.type) {
            LayerType.PHOTO -> drawPhoto(c, l, bw, bh, forExport)
            LayerType.SHAPE -> drawShape(c, l, bw, bh)
            LayerType.DRAW -> { c.translate(-w / 2f, -h / 2f); drawStrokes(c, l.strokes, w, h) }
            LayerType.TEXT -> {}
        }
        c.restoreToCount(save)
    }

    private fun colorFilter(a: PhotoAdjust): ColorMatrixColorFilter? {
        if (a.brightness == 0f && a.contrast == 0f && a.saturation == 0f && a.warmth == 0f && a.tint == 0f) return null
        val m = ColorMatrix()
        m.setSaturation(1f + a.saturation / 100f)
        val k = 1f + a.contrast / 100f
        val off = 128f * (1 - k) + a.brightness * 1.1f
        m.postConcat(ColorMatrix(floatArrayOf(k, 0f, 0f, 0f, off, 0f, k, 0f, 0f, off, 0f, 0f, k, 0f, off, 0f, 0f, 0f, 1f, 0f)))
        val wr = a.warmth * 0.35f; val tg = a.tint * 0.3f
        m.postConcat(ColorMatrix(floatArrayOf(1f, 0f, 0f, 0f, wr, 0f, 1f, 0f, 0f, -tg, 0f, 0f, 1f, 0f, -wr, 0f, 0f, 0f, 1f, 0f)))
        return ColorMatrixColorFilter(m)
    }

    private fun drawPhoto(c: Canvas, l: ThumbLayer, bw: Float, bh: Float, forExport: Boolean) {
        val maxPx = if (forExport) exportPx(bw, bh) else previewMaxPx
        val pr = processedFor(l, maxPx, allowAsync = !forExport) ?: run {
            // first load still running: show a subtle placeholder box
            c.drawRect(-bw / 2, -bh / 2, bw / 2, bh / 2, Paint().apply { color = 0x33FFFFFF })
            return
        }
        val b = pr.bitmap
        val pw = bw * (1 + 2 * pr.padX); val ph = bh * (1 + 2 * pr.padY)
        val dst = RectF(-pw / 2, -ph / 2, pw / 2, ph / 2)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { colorFilter = colorFilter(l.adjust) }
        if (l.cornerRadius > 0f && pr.padX == 0f) {
            val r = min(bw, bh) * l.cornerRadius.coerceIn(0f, 0.5f)
            val path = Path().apply { addRoundRect(RectF(-bw / 2, -bh / 2, bw / 2, bh / 2), r, r, Path.Direction.CW) }
            c.save(); c.clipPath(path); c.drawBitmap(b, null, dst, paint); c.restore()
        } else c.drawBitmap(b, null, dst, paint)
    }

    /** Output size multiplier of the running export (2 = twice the design size, for crisp gallery zoom). */
    @Volatile var exportScale = 1f
    private fun exportPx(bw: Float, bh: Float) = (max(bw, bh) * exportScale * 1.1f).roundToInt().coerceIn(512, 7680)

    private fun drawShape(c: Canvas, l: ThumbLayer, bw: Float, bh: Float) {
        c.translate(-bw / 2, -bh / 2)
        val path = ThumbShapes.path(l.shape, bw, bh)
        val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        when (l.shape) {
            ShapeKind.SPOTLIGHT -> fill.shader = RadialGradient(bw / 2, bh / 2, max(bw, bh) / 2, intArrayOf(l.fill, l.fill and 0x00FFFFFF), null, Shader.TileMode.CLAMP)
            ShapeKind.GRADIENT_BAR -> fill.shader = LinearGradient(0f, 0f, 0f, bh, l.fill and 0x00FFFFFF, l.fill, Shader.TileMode.CLAMP)
            else -> if (l.fill2 != 0) fill.shader = LinearGradient(0f, 0f, 0f, bh, l.fill, l.fill2, Shader.TileMode.CLAMP) else fill.color = l.fill
        }
        if (l.outline.shadow > 0f) {
            val sh = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = l.outline.shadowColor
                maskFilter = BlurMaskFilter(max(1f, min(bw, bh) * 0.08f * l.outline.shadow), BlurMaskFilter.Blur.NORMAL)
            }
            c.save(); c.translate(min(bw, bh) * 0.04f, min(bw, bh) * 0.06f); c.drawPath(path, sh); c.restore()
        }
        if (l.outline.glow > 0f) {
            val g = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = l.outline.glowColor
                maskFilter = BlurMaskFilter(max(1f, min(bw, bh) * 0.15f * l.outline.glow), BlurMaskFilter.Blur.OUTER)
            }
            c.drawPath(path, g)
        }
        c.drawPath(path, fill)
        if (l.strokeW > 0f) {
            val st = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE; color = l.stroke; strokeWidth = l.strokeW * bw; strokeJoin = Paint.Join.ROUND
            }
            c.drawPath(path, st)
        }
        if (l.label.isNotBlank()) {
            val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = FontLibrary.typeface(context, "anton")
                color = if (luminance(l.fill) > 0.6f) Color.BLACK else Color.WHITE
                textAlign = Paint.Align.CENTER
                textSize = bh * 0.5f
            }
            val maxW = bw * 0.82f
            val tw = tp.measureText(l.label)
            if (tw > maxW) tp.textSize *= maxW / tw
            val fm = tp.fontMetrics
            c.drawText(l.label, bw / 2, bh / 2 - (fm.ascent + fm.descent) / 2, tp)
        }
    }

    fun drawStrokes(c: Canvas, strokes: List<DrawStroke>, w: Int, h: Int) {
        for (s in strokes) {
            if (s.pts.size < 2) continue
            val path = Path()
            path.moveTo(s.pts[0] * w, s.pts[1] * h)
            var i = 2
            while (i + 1 < s.pts.size) {
                val px = s.pts[i - 2] * w; val py = s.pts[i - 1] * h
                val x = s.pts[i] * w; val y = s.pts[i + 1] * h
                path.quadTo(px, py, (px + x) / 2, (py + y) / 2)
                i += 2
            }
            if (s.pts.size == 2) path.lineTo(s.pts[0] * w + 0.1f, s.pts[1] * h)
            val pw = s.width * w
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
                strokeWidth = pw; color = s.color
            }
            if (s.neon) {
                c.drawPath(path, Paint(p).apply { strokeWidth = pw * 2.2f; maskFilter = BlurMaskFilter(pw * 1.4f, BlurMaskFilter.Blur.NORMAL) })
                c.drawPath(path, Paint(p).apply { color = Color.WHITE; strokeWidth = pw * 0.45f })
            } else c.drawPath(path, p)
        }
    }

    // ------------------------------------------------------------------ photo pipeline

    private fun keyOf(l: ThumbLayer, maxPx: Int) = Key(l.uri ?: "", l.videoMs, l.crop, l.removeBg, l.art, l.artAmount, l.adjust.pixelPart, l.mask, l.outline, maxPx, l.fullGrade, l.removeBg && com.dk.videoeditor.engine.cutout.HdSegmenter.isReady, l.maskFile)

    /** Cached processed photo. In the preview a missing / outdated one is (re)made in the background. */
    fun processedFor(l: ThumbLayer, maxPx: Int, allowAsync: Boolean): Processed? {
        val uri = l.uri ?: return null
        val key = keyOf(l, maxPx)
        val cacheId = if (allowAsync) l.id else "${l.id}@export"
        val have = processed[cacheId]
        if (have?.first == key) return have.second
        if (!allowAsync) return null
        val p = pending[cacheId]
        if (p?.first != key && failed[cacheId] != key) {
            p?.second?.cancel()
            val job = scope.launch {
                try {
                    val r = lock.withLock { process(l, uri, maxPx) }
                    if (r != null) { processed[cacheId] = key to r; failed.remove(cacheId) } else { failed[cacheId] = key; lastError = "Could not read photo" }
                } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Throwable) {
                    lastError = "${e.javaClass.simpleName}: ${e.message}"
                    failed[cacheId] = key
                    // keep the photo visible even if the effect failed
                    if (have == null) loadSource(uri, l.videoMs, maxPx)?.let { processed[cacheId] = key to Processed(it, 0f, 0f) }
                } finally {
                    if (pending[cacheId]?.first == key) pending.remove(cacheId)
                    onReady?.invoke()
                }
            }
            pending[cacheId] = key to job
        }
        // while processing: the previous result, else the plain photo
        have?.let { return it.second }
        return synchronized(sources) { sources["$uri#${l.videoMs}#$maxPx"] }?.let { Processed(it, 0f, 0f) }
    }

    /** Makes sure every photo is processed at full export quality (call before [draw] with forExport). */
    suspend fun prepareExport(p: ThumbProject, scale: Float = 1f) = withContext(Dispatchers.Default) {
        exportScale = scale.coerceIn(1f, 4f)
        for (l in p.layers) {
            if (l.type != LayerType.PHOTO || l.hidden || l.uri == null) continue
            val box = boxOf(l, p.w, p.h)
            val maxPx = exportPx(box.width(), box.height())
            val key = keyOf(l, maxPx)
            if (processed["${l.id}@export"]?.first == key) continue
            val r = lock.withLock { process(l, l.uri, maxPx) } ?: continue
            processed["${l.id}@export"] = key to r
        }
    }

    fun forget(id: String) { processed.remove(id); processed.remove("$id@export"); pending.remove(id)?.second?.cancel() }

    /** Loads a photo (or a video frame) scaled so its longer side is at most [maxPx]. */
    /** Auto background cut of one picture (for the select & remove editor). */
    suspend fun autoCut(b: Bitmap): Bitmap = cutout.autoCut(b)

    fun loadSource(uri: String, videoMs: Long, maxPx: Int): Bitmap? {
        val k = "$uri#$videoMs#$maxPx"
        synchronized(sources) { sources[k] }?.let { return it }
        val b = if (videoMs >= 0) videoFrame(uri, videoMs, maxPx) else decodeScaled(uri, maxPx)
        if (b != null) synchronized(sources) { sources[k] = b }
        return b
    }

    private fun decodeScaled(uri: String, maxPx: Int): Bitmap? {
        val open = { if (uri.startsWith("/")) java.io.FileInputStream(uri) else context.contentResolver.openInputStream(Uri.parse(uri)) }
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        open()?.use { BitmapFactory.decodeStream(it, null, o) }
        if (o.outWidth <= 0) return null
        var sample = 1
        while (max(o.outWidth, o.outHeight) / (sample * 2) >= maxPx) sample *= 2
        val raw = open()?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample; inPreferredConfig = Bitmap.Config.ARGB_8888 }) } ?: return null
        val rot = runCatching {
            open()?.use { ThumbRenderer.exifRotation(it) } ?: 0
        }.getOrDefault(0)
        var b = raw
        val s = maxPx.toFloat() / max(b.width, b.height)
        if (s < 1f || rot != 0) {
            val m = Matrix().apply { if (s < 1f) postScale(s, s); if (rot != 0) postRotate(rot.toFloat()) }
            b = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true)
        }
        return if (b.config == Bitmap.Config.ARGB_8888) b else b.copy(Bitmap.Config.ARGB_8888, false)
    }

    fun videoFrame(uri: String, ms: Long, maxPx: Int): Bitmap? {
        val r = MediaMetadataRetriever()
        return try {
            if (uri.startsWith("/")) r.setDataSource(uri) else r.setDataSource(context, Uri.parse(uri))
            val f = r.getFrameAtTime(ms * 1000, MediaMetadataRetriever.OPTION_CLOSEST) ?: return null
            val s = maxPx.toFloat() / max(f.width, f.height)
            val b = if (s < 1f) Bitmap.createScaledBitmap(f, (f.width * s).roundToInt(), (f.height * s).roundToInt(), true) else f
            if (b.config == Bitmap.Config.ARGB_8888) b else b.copy(Bitmap.Config.ARGB_8888, false)
        } catch (_: Exception) { null } finally { r.release() }
    }

    private suspend fun process(l: ThumbLayer, uri: String, maxPx: Int): Processed? {
        val src0 = loadSource(uri, l.videoMs, maxPx) ?: return null
        // crop
        val cr = l.crop
        val src1 = if (cr.isFull) src0 else {
            val x = (cr.left * src0.width).roundToInt().coerceIn(0, src0.width - 1)
            val y = (cr.top * src0.height).roundToInt().coerceIn(0, src0.height - 1)
            val cw = ((cr.right - cr.left) * src0.width).roundToInt().coerceIn(1, src0.width - x)
            val ch = ((cr.bottom - cr.top) * src0.height).roundToInt().coerceIn(1, src0.height - y)
            Bitmap.createBitmap(src0, x, y, cw, ch)
        }
        // export: a photo smaller than its place on the thumbnail is enlarged with bicubic + edge-aware
        // sharpening instead of a blocky stretch, so it does not break into pixels when zoomed
        val target = (maxPx / 1.1f).roundToInt()
        val src = if (maxPx != previewMaxPx && max(src1.width, src1.height) * 1.15f < target) Upscale.bicubic(src1, target) else src1
        val w = src.width; val h = src.height
        var px = IntArray(w * h).also { src.getPixels(it, 0, w, 0, 0, w, h) }
        // art style + pixel adjustments (alpha preserved, so PNG stickers stay transparent)
        px = ArtFilters.apply(px, w, h, l.art, l.artAmount)
        if (!l.adjust.pixelPart.isIdentity) px = ArtFilters.adjust(px, w, h, l.adjust.pixelPart)
        // full colour grade (same maths as the video editor's Adjust / Curves / Wheels / HSL)
        l.fullGrade.let { fg -> if (!fg.isIdentity) px = com.dk.videoeditor.engine.opengl.CpuGrade.apply(px, w, h, fg) }
        val base = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { setPixels(px, 0, w, 0, 0, w, h) }
        // remove background (HD model if downloaded, else ML Kit; the same engine as the video cut-out)
        var out = base
        val mf = l.maskFile?.takeIf { java.io.File(it).exists() }
        if (mf != null) {
            // manual "select & remove" mask (made on the whole photo): crop like the photo, then apply
            val ck = "mask#$mf#$w#$h#${l.crop}"
            val mk = synchronized(cutCache) { cutCache[ck] } ?: run {
                val full = android.graphics.BitmapFactory.decodeFile(mf) ?: return@run null
                val mx = (cr.left * full.width).roundToInt().coerceIn(0, full.width - 1)
                val my = (cr.top * full.height).roundToInt().coerceIn(0, full.height - 1)
                val mw = ((cr.right - cr.left) * full.width).roundToInt().coerceIn(1, full.width - mx)
                val mh = ((cr.bottom - cr.top) * full.height).roundToInt().coerceIn(1, full.height - my)
                val part = if (cr.isFull) full else Bitmap.createBitmap(full, mx, my, mw, mh)
                Bitmap.createScaledBitmap(part, w, h, true).also { s -> synchronized(cutCache) { cutCache[ck] = s } }
            }
            if (mk != null) {
                val alpha = IntArray(w * h).also { mk.getPixels(it, 0, w, 0, 0, w, h) }
                for (i in px.indices) {
                    val a = ((px[i] ushr 24) * (alpha[i] ushr 24)) / 255
                    px[i] = (px[i] and 0x00FFFFFF) or (a shl 24)
                }
                out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { setPixels(px, 0, w, 0, 0, w, h) }
            }
        } else if (l.removeBg) {
            val ck = "$uri#${l.videoMs}#$maxPx#${l.crop}#hd=${com.dk.videoeditor.engine.cutout.HdSegmenter.isReady}"
            val cut = synchronized(cutCache) { cutCache[ck] } ?: cutout.autoCut(src).let {
                val s = if (it.width != w || it.height != h) Bitmap.createScaledBitmap(it, w, h, true) else it
                synchronized(cutCache) { cutCache[ck] = s }; s
            }
            val alpha = IntArray(w * h).also { cut.getPixels(it, 0, w, 0, 0, w, h) }
            for (i in px.indices) {
                val a = ((px[i] ushr 24) * (alpha[i] ushr 24)) / 255
                px[i] = (px[i] and 0x00FFFFFF) or (a shl 24)
            }
            out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { setPixels(px, 0, w, 0, 0, w, h) }
        }
        // erase / restore brush
        if (l.mask.isNotEmpty()) {
            if (!out.isMutable) out = out.copy(Bitmap.Config.ARGB_8888, true)
            val c = Canvas(out)
            val restoreShader = BitmapShader(base, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            for (m in l.mask) {
                val path = Path()
                if (m.pts.size >= 2) {
                    path.moveTo(m.pts[0] * w, m.pts[1] * h)
                    var i = 2
                    while (i + 1 < m.pts.size) { path.lineTo(m.pts[i] * w, m.pts[i + 1] * h); i += 2 }
                    if (m.pts.size == 2) path.lineTo(m.pts[0] * w + 0.5f, m.pts[1] * h)
                }
                val r = m.radius * w
                val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND; strokeWidth = r * 2
                    if (m.soft) maskFilter = BlurMaskFilter(max(1f, r * 0.35f), BlurMaskFilter.Blur.NORMAL)
                }
                if (m.erase) { p.xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT); p.color = Color.BLACK }
                else {
                    // restore: put the original pixels back (DST_OVER keeps what is already visible untouched)
                    p.shader = restoreShader; p.xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OVER)
                }
                c.drawPath(path, p)
            }
        }
        // outline / glow / shadow around the visible pixels
        val o = l.outline
        if (o.width <= 0f && o.glow <= 0f && o.shadow <= 0f) return Processed(out, 0f, 0f)
        val short = min(w, h).toFloat()
        val ow = o.width * short
        val gr = o.glow * short * 0.08f
        val sr = o.shadow * short * 0.05f
        val pad = (ow + max(gr * 2, sr * 3) + 2).roundToInt()
        val res = Bitmap.createBitmap(w + pad * 2, h + pad * 2, Bitmap.Config.ARGB_8888)
        val c = Canvas(res)
        val alphaMask = out.extractAlpha()
        if (o.shadow > 0f) {
            val sp = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = o.shadowColor; maskFilter = BlurMaskFilter(max(1f, sr * 1.5f), BlurMaskFilter.Blur.NORMAL); alpha = (min(1f, o.shadow * 1.4f) * 255).toInt() }
            c.drawBitmap(alphaMask, pad + sr, pad + sr * 1.4f, sp)
        }
        if (o.glow > 0f) {
            val gp = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = o.glowColor; maskFilter = BlurMaskFilter(max(1f, gr), BlurMaskFilter.Blur.NORMAL) }
            c.drawBitmap(alphaMask, pad.toFloat(), pad.toFloat(), gp)
            c.drawBitmap(alphaMask, pad.toFloat(), pad.toFloat(), gp)
        }
        if (ow > 0f) {
            // dilate the alpha by stamping it around a circle (classic sticker border)
            val sp = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = o.color }
            val steps = (ow * 1.2f).roundToInt().coerceIn(12, 48)
            for (s in 0 until steps) {
                val a = s * 2 * Math.PI / steps
                c.drawBitmap(alphaMask, pad + (cos(a) * ow).toFloat(), pad + (sin(a) * ow).toFloat(), sp)
            }
            if (ow > 4) c.drawBitmap(alphaMask, pad.toFloat(), pad.toFloat(), sp.apply { maskFilter = BlurMaskFilter(ow, BlurMaskFilter.Blur.SOLID) })
        }
        c.drawBitmap(out, pad.toFloat(), pad.toFloat(), null)
        return Processed(res, pad.toFloat() / w, pad.toFloat() / h)
    }

    // ------------------------------------------------------------------ export

    fun render(p: ThumbProject, maxW: Int = p.w, scale: Float = 1f): Bitmap {
        val s = if (scale > 1f) scale else min(1f, maxW.toFloat() / p.w)
        val b = Bitmap.createBitmap((p.w * s).roundToInt().coerceAtLeast(1), (p.h * s).roundToInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        c.scale(s, s)
        draw(c, p, forExport = s >= 1f)
        return b
    }

    fun release() { scope.coroutineContext[Job]?.cancel() }

    companion object {
        fun exifRotation(ins: java.io.InputStream): Int = when (android.media.ExifInterface(ins).getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1)) {
            android.media.ExifInterface.ORIENTATION_ROTATE_90, android.media.ExifInterface.ORIENTATION_TRANSPOSE -> 90
            android.media.ExifInterface.ORIENTATION_ROTATE_180 -> 180
            android.media.ExifInterface.ORIENTATION_ROTATE_270, android.media.ExifInterface.ORIENTATION_TRANSVERSE -> 270
            else -> 0
        }
        fun luminance(c: Int): Float = (0.299f * Color.red(c) + 0.587f * Color.green(c) + 0.114f * Color.blue(c)) / 255f
    }
}
