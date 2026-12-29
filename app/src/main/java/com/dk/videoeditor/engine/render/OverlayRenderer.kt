package com.dk.videoeditor.engine.render

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.dk.videoeditor.model.CaptionStyle
import com.dk.videoeditor.model.DoodleStroke
import com.dk.videoeditor.model.OverlayItem
import com.dk.videoeditor.model.OverlayKind
import com.dk.videoeditor.model.Project
import com.dk.videoeditor.model.TextAlign
import com.dk.videoeditor.model.TextAnim
import com.dk.videoeditor.model.TextBg
import com.dk.videoeditor.model.TextItem
import com.dk.videoeditor.model.Transform
import com.dk.videoeditor.model.interpolate
import java.io.File
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** On-canvas bounds of an element (for selection box and hit testing), in px. */
data class ItemBounds(val cx: Float, val cy: Float, val w: Float, val h: Float, val rotation: Float)

/**
 * Draws everything that lives above the main video track:
 * overlays (PIP photo/video, cut-outs, stickers, doodles), texts and captions.
 * The same code renders the interactive preview and the exported frames, so what you see is what you export.
 */
class OverlayRenderer(private val context: Context, val frames: MediaFrameCache) {

    private val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val doodleCache = HashMap<String, Pair<Int, Bitmap>>()

    fun hasContentAt(p: Project, t: Long): Boolean =
        p.overlays.any { t >= it.startMs && t < it.endMs } ||
            p.texts.any { t >= it.startMs && t < it.endMs } ||
            p.captions.segments.any { t >= it.startMs && t < it.endMs }

    /** True if the content changes frame-to-frame (animations / video) in this range. */
    fun isAnimatedAt(p: Project, t: Long): Boolean =
        p.overlays.any { t >= it.startMs && t < it.endMs && (it.kind == OverlayKind.VIDEO || it.kind == OverlayKind.CUTOUT_SEQUENCE || it.keyframes.isNotEmpty()) } ||
            p.texts.any { t >= it.startMs && t < it.endMs && (it.style.isAnimated || it.keyframes.isNotEmpty()) } ||
            p.captions.segments.any { t >= it.startMs && t < it.endMs && p.captions.style == CaptionStyle.KARAOKE }

    fun draw(canvas: Canvas, p: Project, t: Long, w: Int, h: Int, sync: Boolean, skipTextId: String? = null) {
        // Overlay track (bottom-most of the upper layers, in list order)
        for (o in p.overlays) {
            if (t < o.startMs || t >= o.endMs) continue
            drawOverlay(canvas, o, t, w, h, sync)
        }
        for (tx in p.texts) {
            if (t < tx.startMs || t >= tx.endMs || tx.id == skipTextId) continue
            drawText(canvas, tx, t, w, h)
        }
        drawCaptions(canvas, p, t, w, h)
    }

    // ------------------------------------------------------------------ overlays

    fun overlayBounds(o: OverlayItem, t: Long, w: Int, h: Int): ItemBounds {
        val (tr, _) = interpolate(o.keyframes, o.transform, o.opacity, t - o.startMs)
        return when (o.kind) {
            OverlayKind.STICKER_EMOJI -> {
                val s = w * 0.28f * tr.scale
                ItemBounds(tr.x * w, tr.y * h, s, s, tr.rotation)
            }
            OverlayKind.DOODLE -> ItemBounds(w / 2f, h / 2f, w.toFloat(), h.toFloat(), 0f)
            else -> {
                val aspect = if (o.width > 0 && o.height > 0) o.height.toFloat() / o.width else 1f
                // a crop keeps the picture's scale: the box shrinks to the part that is kept
                val cw = (o.crop.right - o.crop.left).coerceIn(0.02f, 1f); val ch = (o.crop.bottom - o.crop.top).coerceIn(0.02f, 1f)
                val bw = w * tr.scale
                ItemBounds(tr.x * w, tr.y * h, bw * cw, bw * aspect * ch, tr.rotation)
            }
        }
    }

    private fun drawOverlay(c: Canvas, o: OverlayItem, t: Long, w: Int, h: Int, sync: Boolean) {
        val rel = t - o.startMs
        val (tr0, op0) = interpolate(o.keyframes, o.transform, o.opacity, rel)
        val (tr, op) = com.dk.videoeditor.model.ClipAnimator.apply(o.anim, tr0, op0, rel, o.durationMs)
        val alpha = (op.coerceIn(0f, 1f) * 255).toInt()
        when (o.kind) {
            OverlayKind.DOODLE -> {
                val bmp = doodleBitmap(o, w, h)
                bmpPaint.alpha = alpha
                c.drawBitmap(bmp, 0f, 0f, bmpPaint)
            }
            OverlayKind.STICKER_EMOJI -> {
                val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = w * 0.22f * tr.scale; this.alpha = alpha; textAlign = Paint.Align.CENTER }
                c.save()
                c.translate(tr.x * w, tr.y * h)
                c.rotate(tr.rotation)
                if (o.mirror) c.scale(-1f, 1f)
                val fm = paint.fontMetrics
                c.drawText(o.emoji ?: "⭐", 0f, -(fm.ascent + fm.descent) / 2f, paint)
                c.restore()
            }
            else -> {
                val maxSize = max(w, h).coerceAtMost(1280)
                val bmp: Bitmap? = when (o.kind) {
                    OverlayKind.PHOTO, OverlayKind.STICKER_IMAGE -> o.uri?.let { frames.photo(it, maxSize, o.chroma, sync) }
                    OverlayKind.VIDEO -> o.uri?.let {
                        val span = (o.sourceDurationMs - o.trimStartMs).coerceAtLeast(1)
                        val t = if (o.loop && rel >= span) o.trimStartMs + rel % span else o.trimStartMs + rel
                        frames.videoFrame(it, t, maxSize.coerceAtMost(960), o.chroma, sync)
                    }
                    OverlayKind.CUTOUT_SEQUENCE -> o.frameDir?.let { dir ->
                        if (o.frameCount <= 0) null else {
                            val idx = ((rel / 1000f) * o.frameFps).toInt().coerceIn(0, o.frameCount - 1)
                            val path = MediaFrameCache.cutoutFramePath(dir, idx)
                            // preview: read the next frames ahead (about 0.6 s) so playback stays smooth
                            if (!sync) {
                                val n = (o.frameFps * 0.6f).toInt().coerceIn(3, 12)
                                for (k in 1..n) { val j = idx + k; if (j < o.frameCount) frames.prefetchPng(MediaFrameCache.cutoutFramePath(dir, j), o.chroma) }
                            }
                            if (File(path).exists()) frames.pngFrame(path, o.chroma, sync, "c|" + o.id) else null
                        }
                    }
                    else -> null
                }
                if (bmp != null) drawPicture(c, o, bmp, overlayBounds(o, t, w, h), tr.rotation, alpha)
            }
        }
    }

    private val maskPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val layerPaint = Paint()
    private val srcRect = android.graphics.Rect()
    private val dstRect = RectF()

    /**
     * Picture overlay: crop first (source rect), then the mask (DST_IN / DST_OUT on a layer), in the overlay's
     * rotated box. The exporter draws with this same function, so the export matches the preview 1:1.
     */
    private fun drawPicture(c: Canvas, o: OverlayItem, bmp: Bitmap, b: ItemBounds, rotation: Float, alpha: Int) {
        val cr = o.crop
        val l = (cr.left.coerceIn(0f, 1f) * bmp.width).toInt()
        val t = (cr.top.coerceIn(0f, 1f) * bmp.height).toInt()
        val r = (cr.right.coerceIn(0f, 1f) * bmp.width).toInt().coerceAtLeast(l + 1).coerceAtMost(bmp.width)
        val btm = (cr.bottom.coerceIn(0f, 1f) * bmp.height).toInt().coerceAtLeast(t + 1).coerceAtMost(bmp.height)
        srcRect.set(l, t, r, btm)
        val bw = b.w
        // unknown source size (old projects): keep the picture's own aspect
        val bh = if (o.width > 0) b.h else bw * srcRect.height() / srcRect.width().coerceAtLeast(1)
        dstRect.set(-bw / 2f, -bh / 2f, bw / 2f, bh / 2f)
        val maskPath = OverlayMask.path(o.mask, bw, bh)
        c.save()
        c.translate(b.cx, b.cy)
        c.rotate(rotation)
        if (maskPath != null) c.saveLayer(dstRect, null)
        c.save()
        if (o.mirror) c.scale(-1f, 1f)
        bmpPaint.alpha = alpha
        c.drawBitmap(bmp, srcRect, dstRect, bmpPaint)
        c.restore()
        if (maskPath != null) {
            val f = OverlayMask.featherPx(o.mask, bw, bh)
            val soft = if (f >= 0.5f) BlurMaskFilter(f, BlurMaskFilter.Blur.NORMAL) else null
            maskPaint.reset(); maskPaint.isAntiAlias = true; maskPaint.color = Color.BLACK; maskPaint.maskFilter = soft
            if (o.mask.invert) {
                // cut the shape out of the picture
                maskPaint.xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
                c.drawPath(maskPath, maskPaint)
            } else {
                // keep only what the (soft) shape covers: draw the shape on its own layer, merged with DST_IN
                layerPaint.xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
                c.saveLayer(dstRect, layerPaint)
                c.drawPath(maskPath, maskPaint)
                c.restore()
            }
            c.restore()
        }
        c.restore()
    }

    private fun doodleBitmap(o: OverlayItem, w: Int, h: Int): Bitmap {
        val key = o.strokes.hashCode() * 31 + w * 7 + h
        doodleCache[o.id]?.let { (k, b) -> if (k == key) return b }
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        drawStrokes(Canvas(bmp), o.strokes, w, h)
        doodleCache[o.id] = key to bmp
        return bmp
    }

    // ------------------------------------------------------------------ text

    private fun textPaint(tx: TextItem, w: Int): TextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = FontLibrary.typeface(context, tx.style.fontId).let { if (tx.style.bold) Typeface.create(it, Typeface.BOLD) else it }
        textSize = tx.style.sizeSp * (w / 360f)
        color = tx.style.color
    }

    private fun layout(text: String, paint: TextPaint, maxW: Int, align: TextAlign): StaticLayout {
        val a = when (align) {
            TextAlign.LEFT -> Layout.Alignment.ALIGN_NORMAL
            TextAlign.CENTER -> Layout.Alignment.ALIGN_CENTER
            TextAlign.RIGHT -> Layout.Alignment.ALIGN_OPPOSITE
        }
        val width = min(maxW, max(1, StaticLayout.getDesiredWidth(text.ifEmpty { " " }, paint).toInt() + 2))
        return StaticLayout.Builder.obtain(text.ifEmpty { " " }, 0, text.ifEmpty { " " }.length, paint, width)
            .setAlignment(a).setIncludePad(false).build()
    }

    val text = TextRenderer(context)

    fun textBounds(tx: TextItem, t: Long, w: Int, h: Int): ItemBounds = text.bounds(tx, t, w, h)

    private fun drawText(c: Canvas, tx: TextItem, t: Long, w: Int, h: Int) = text.draw(c, tx, t, w, h)

    // ------------------------------------------------------------------ captions

    private fun drawCaptions(c: Canvas, p: Project, t: Long, w: Int, h: Int) {
        val seg = p.captions.segments.firstOrNull { t >= it.startMs && t < it.endMs } ?: return
        if (seg.text.isBlank()) return
        val style = p.captions.style
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = w * when (style) { CaptionStyle.MINIMAL -> 0.045f; CaptionStyle.BOLD_YELLOW -> 0.075f; else -> 0.058f }
            typeface = FontLibrary.typeface(context, when (style) { CaptionStyle.BOLD_YELLOW -> "anton"; CaptionStyle.NEON -> "righteous"; else -> "poppins" })
            color = when (style) { CaptionStyle.BOLD_YELLOW -> 0xFFFFD60A.toInt(); else -> Color.WHITE }
        }
        val maxW = (w * 0.86f).toInt()
        val l = layout(seg.text, paint, maxW, TextAlign.CENTER)
        c.save()
        c.translate(w / 2f - l.width / 2f, p.captions.y * h - l.height / 2f)
        val pad = w * 0.02f
        when (style) {
            CaptionStyle.BOX -> c.drawRoundRect(RectF(-pad * 1.5f, -pad, l.width + pad * 1.5f, l.height + pad), pad, pad, Paint().apply { color = 0xCC000000.toInt() })
            CaptionStyle.CLASSIC, CaptionStyle.BOLD_YELLOW, CaptionStyle.KARAOKE -> {
                val sp = TextPaint(paint).apply { this.style = Paint.Style.STROKE; strokeWidth = paint.textSize * 0.14f; color = Color.BLACK; strokeJoin = Paint.Join.ROUND }
                layout(seg.text, sp, l.width, TextAlign.CENTER).draw(c)
            }
            CaptionStyle.NEON -> {
                val glow = TextPaint(paint).apply { maskFilter = BlurMaskFilter(paint.textSize * 0.3f, BlurMaskFilter.Blur.NORMAL); color = 0xFF00E5FF.toInt() }
                layout(seg.text, glow, l.width, TextAlign.CENTER).draw(c)
            }
            CaptionStyle.MINIMAL -> paint.setShadowLayer(paint.textSize * 0.15f, 0f, paint.textSize * 0.05f, Color.argb(220, 0, 0, 0))
        }
        if (style == CaptionStyle.KARAOKE) {
            // progressively highlight words
            val words = seg.text.split(" ")
            val k = ((t - seg.startMs).toFloat() / (seg.endMs - seg.startMs).coerceAtLeast(1)).coerceIn(0f, 1f)
            val n = (words.size * k).toInt() + 1
            val sb = android.text.SpannableStringBuilder()
            words.forEachIndexed { i, wd ->
                val start = sb.length
                sb.append(wd)
                if (i < n) sb.setSpan(android.text.style.ForegroundColorSpan(0xFFFFD60A.toInt()), start, sb.length, 0)
                if (i < words.lastIndex) sb.append(" ")
            }
            StaticLayout.Builder.obtain(sb, 0, sb.length, paint, l.width).setAlignment(Layout.Alignment.ALIGN_CENTER).setIncludePad(false).build().draw(c)
        } else {
            l.draw(c)
        }
        c.restore()
    }

    companion object {
        fun drawStrokes(c: Canvas, strokes: List<DoodleStroke>, w: Int, h: Int) {
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
            for (s in strokes) {
                if (s.points.isEmpty()) continue
                p.strokeWidth = s.width * w
                if (s.eraser) { p.xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR); p.color = Color.TRANSPARENT } else { p.xfermode = null; p.color = s.color }
                val path = Path()
                val first = s.points.first()
                path.moveTo(first.first * w, first.second * h)
                if (s.points.size == 1) path.lineTo(first.first * w + 0.1f, first.second * h)
                for (i in 1 until s.points.size) {
                    val (x0, y0) = s.points[i - 1]
                    val (x1, y1) = s.points[i]
                    path.quadTo(x0 * w, y0 * h, (x0 + x1) / 2 * w, (y0 + y1) / 2 * h)
                }
                c.drawPath(path, p)
            }
        }

        @Suppress("unused")
        fun identity() = Transform()
    }
}
