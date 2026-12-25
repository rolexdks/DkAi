package com.dk.videoeditor.ui

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dk.videoeditor.engine.opengl.FilterPresets
import com.dk.videoeditor.model.ColorGrade
import com.dk.videoeditor.ui.theme.DkColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Shared filter chooser (video editor + thumbnail maker): Hindi category chips and
 * a row of live preview cards. 170+ looks, all rendered by the GPU grading pass.
 */
@Composable
fun FilterGallery(frame: ImageBitmap?, chosen: String, onPick: (String) -> Unit) {
    var cat by rememberSaveable { mutableStateOf("trending") }
    val list = remember(cat) { FilterPresets.inCategory(cat) }
    Text("${FilterPresets.all.size - 1} फ़िल्टर - कैटेगरी चुनें, फिर फ़िल्टर पर टैप करें", color = DkColors.TextDim, fontSize = 11.sp)
    ChipRow { FilterPresets.categories.forEach { (id, label) -> Chip(label, cat == id) { cat = id } } }
    LazyRow(Modifier.fillMaxWidth()) {
        items(list, key = { it.id }) { f ->
            val sel = f.id == chosen
            Column(Modifier.padding(end = 8.dp).width(70.dp).clickable { onPick(f.id) }, horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(68.dp, 86.dp).clip(RoundedCornerShape(10.dp)).border(2.dp, if (sel) DkColors.Yellow else Color.Transparent, RoundedCornerShape(10.dp))) {
                    val graded = rememberGraded(frame, f.grade)
                    when {
                        graded != null -> Image(graded, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                        frame != null -> Image(frame, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, colorFilter = filterPreviewColorFilter(f.grade))
                        else -> Box(Modifier.fillMaxSize().background(DkColors.Panel3))
                    }
                }
                Text(f.name, color = if (sel) DkColors.Yellow else DkColors.Text, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** Small preview bitmap for a gallery photo (thumbnail filter cards). */
@Composable
fun rememberSmallBitmap(uri: String?, videoMs: Long = -1): ImageBitmap? {
    val ctx = LocalContext.current
    val bmp by produceState<ImageBitmap?>(null, uri, videoMs) {
        value = uri?.let { u ->
            withContext(Dispatchers.IO) {
                runCatching {
                    val parsed = Uri.parse(u)
                    if (videoMs >= 0) {
                        val r = android.media.MediaMetadataRetriever()
                        try {
                            r.setDataSource(ctx, parsed)
                            return@runCatching r.getScaledFrameAtTime(videoMs * 1000, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 220, 220)?.asImageBitmap()
                        } finally { r.release() }
                    }
                    val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    ctx.contentResolver.openInputStream(parsed)?.use { BitmapFactory.decodeStream(it, null, o) }
                    var s = 1
                    while (maxOf(o.outWidth, o.outHeight) / (s * 2) >= 220) s *= 2
                    ctx.contentResolver.openInputStream(parsed)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = s }) }?.asImageBitmap()
                }.getOrNull()
            }
        }
    }
    return bmp
}

/**
 * The card frame graded with the exact video maths (same boosted look as the preview / export),
 * so what you see on the card is what the video gets. Computed off the main thread and cached.
 */
@Composable
fun rememberGraded(frame: ImageBitmap?, look: ColorGrade, k: Float = 1f): ImageBitmap? {
    val st by produceState<ImageBitmap?>(null, frame, look, k) {
        value = frame?.let { f -> withContext(Dispatchers.Default) { runCatching { GradedCards.get(f, look, k) }.getOrNull() } }
    }
    return st
}

object GradedCards {
    private val small = java.util.WeakHashMap<ImageBitmap, android.graphics.Bitmap>()
    private val cache = android.util.LruCache<String, ImageBitmap>(160)

    fun get(frame: ImageBitmap, look: ColorGrade, k: Float): ImageBitmap {
        if (look.isIdentity) return frame
        val key = "${System.identityHashCode(frame)}_${look.hashCode()}_$k"
        cache.get(key)?.let { return it }
        val b = synchronized(small) {
            small.getOrPut(frame) {
                val src = frame.asAndroidBitmap().let { if (it.config == android.graphics.Bitmap.Config.HARDWARE) it.copy(android.graphics.Bitmap.Config.ARGB_8888, false) else it }
                val s = minOf(1f, 140f / maxOf(src.width, src.height))
                android.graphics.Bitmap.createScaledBitmap(src, (src.width * s).toInt().coerceAtLeast(2), (src.height * s).toInt().coerceAtLeast(2), true)
            }
        }
        val w = b.width; val h = b.height
        val px = IntArray(w * h); b.getPixels(px, 0, w, 0, 0, w, h)
        val g = com.dk.videoeditor.engine.opengl.LookGain.look(look, k)
        val out = com.dk.videoeditor.engine.opengl.CpuGrade.apply(px, w, h, g)
        val img = android.graphics.Bitmap.createBitmap(out, w, h, android.graphics.Bitmap.Config.ARGB_8888).asImageBitmap()
        cache.put(key, img)
        return img
    }
}

/** Instant approximation of a grade (shown for a moment until the exact card is ready). */
fun filterPreviewColorFilter(look: ColorGrade): ColorFilter? {
    if (look.isIdentity) return null
    val g = com.dk.videoeditor.engine.opengl.LookGain.look(look, 1f)
    val m = android.graphics.ColorMatrix()
    m.postConcat(android.graphics.ColorMatrix().apply { setSaturation((1f + g.saturation / 100f).coerceAtLeast(0f)) })
    val c = 1f + g.contrast / 100f - g.fade / 300f
    val b = (g.brightness + g.exposure * 0.6f) * 1.2f + (1 - c) * 128f + g.fade * 0.25f
    val t = g.temperature / 100f * 25f
    // colour wheels -> small RGB offsets
    val w = floatArrayOf(0f, 0f, 0f)
    listOf(g.wheelGlobal, g.wheelMidtones, g.wheelShadows.times(0.6f), g.wheelHighlights.times(0.6f)).forEach { wh ->
        val o = wh.toRgb(); for (i in 0..2) w[i] += o[i] * 255f * 0.5f
    }
    m.postConcat(android.graphics.ColorMatrix(floatArrayOf(
        c, 0f, 0f, 0f, b + t + w[0],
        0f, c, 0f, 0f, b + g.tint / 100f * -10f + w[1],
        0f, 0f, c, 0f, b - t + w[2],
        0f, 0f, 0f, 1f, 0f,
    )))
    return ColorFilter.colorMatrix(ColorMatrix(m.array))
}
