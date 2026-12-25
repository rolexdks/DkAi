package com.dk.videoeditor.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dk.videoeditor.engine.backgrounds.BackgroundLibrary
import com.dk.videoeditor.engine.backgrounds.BgFile
import com.dk.videoeditor.ui.theme.DkColors
import kotlinx.coroutines.launch
import kotlin.math.cos
import kotlin.math.sin

/**
 * Background chooser used by the video editor (behind a cut-out) and the thumbnail maker.
 *
 *  - "मेरे / अपलोड": upload your own picture (or video in the editor) from the gallery; last 30 stay here
 *  - real HD photos by category (nature, city, animals, houses ...), downloaded only when tapped
 *  - "एनिमेटेड इंट्रो": cinematic looping videos for logo intros (video editor only)
 *  - "रंग": pick any colour yourself
 *  - "ग्रेडिएंट": build your own gradient (2-3 colours, angle or radial)
 *
 * [onSolid] / [onGradient] let the thumbnail maker use its own sharp background instead of a picture.
 */
@Composable
fun BackgroundPicker(
    onGallery: () -> Unit,
    onPick: (BgFile) -> Unit,
    onRemove: (() -> Unit)? = null,
    gridHeight: Int = 230,
    allowVideo: Boolean = false,
    onGalleryVideo: (() -> Unit)? = null,
    outW: Int = 1080,
    outH: Int = 1920,
    onSolid: ((Int) -> Unit)? = null,
    onGradient: ((List<Int>, Float, Boolean) -> Unit)? = null,
    maxStops: Int = 3,
) {
    val ctx = LocalContext.current
    LaunchedEffect(Unit) { BackgroundLibrary.init(ctx) }
    val all by BackgroundLibrary.list.collectAsState()
    val cats by BackgroundLibrary.categories.collectAsState()
    val mine by BackgroundLibrary.mine.collectAsState()
    val downloading by BackgroundLibrary.downloading.collectAsState()
    var tab by rememberSaveable { mutableStateOf("all") }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val photoCats = cats.filter { it != "intro" }

    Column {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            UploadButton(Modifier.weight(1f), Icons.Default.AddPhotoAlternate, "गैलरी से फ़ोटो अपलोड", onGallery)
            if (allowVideo && onGalleryVideo != null) UploadButton(Modifier.weight(1f), Icons.Default.VideoLibrary, "गैलरी से वीडियो", onGalleryVideo)
            if (onRemove != null) TextButton(onClick = onRemove) { Text("हटाएँ", color = DkColors.Danger, fontSize = 13.sp) }
        }
        Spacer(Modifier.height(6.dp))
        ChipRow {
            Chip("मेरे (${mine.size})", tab == "mine") { tab = "mine" }
            Chip("सभी HD", tab == "all") { tab = "all" }
            photoCats.forEach { c -> Chip(BackgroundLibrary.categoryHindi[c] ?: c, tab == c) { tab = c } }
            if (allowVideo && "intro" in cats) Chip("एनिमेटेड इंट्रो", tab == "intro") { tab = "intro" }
            Chip("रंग चुनें", tab == "colour") { tab = "colour" }
            Chip("ग्रेडिएंट बनाएँ", tab == "gradient") { tab = "gradient" }
        }
        when (tab) {
            "colour" -> CustomColour(onApply = { c ->
                if (onSolid != null) onSolid(c) else scope.launch { onPick(BackgroundLibrary.gradient(ctx, listOf(c), w = outW, h = outH)) }
            })
            "gradient" -> GradientBuilder(maxStops) { cs, angle, radial ->
                if (onGradient != null) onGradient(cs, angle, radial) else scope.launch { onPick(BackgroundLibrary.gradient(ctx, cs, angle, radial, outW, outH)) }
            }
            "mine" -> {
                Text(
                    if (mine.isEmpty()) "अभी कोई अपलोड नहीं। ऊपर \"गैलरी से फ़ोटो अपलोड\" दबाएँ, आपकी फ़ोटो यहाँ सेव रहेगी।" else "आपकी अपलोड की हुई फ़ोटो। टैप = लगाएँ, × = हटाएँ",
                    color = DkColors.TextDim, fontSize = 11.sp, modifier = Modifier.padding(vertical = 4.dp),
                )
                LazyVerticalGrid(GridCells.Fixed(4), Modifier.fillMaxWidth().height(gridHeight.dp)) {
                    item(key = "up") { UploadTile(onGallery) }
                    items(mine, key = { it.absolutePath }) { f ->
                        var bmp by remember(f) { mutableStateOf<android.graphics.Bitmap?>(null) }
                        LaunchedEffect(f) {
                            bmp = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                runCatching { android.graphics.BitmapFactory.decodeFile(f.absolutePath, android.graphics.BitmapFactory.Options().apply { inSampleSize = 8 }) }.getOrNull()
                            }
                        }
                        Box(Modifier.padding(3.dp).aspectRatio(1f).clip(RoundedCornerShape(8.dp)).background(DkColors.Panel2).clickable { onPick(BackgroundLibrary.mineFile(f)) }) {
                            bmp?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                            Box(Modifier.align(Alignment.TopEnd).padding(2.dp).size(20.dp).clip(CircleShape).background(Color(0xAA000000)).clickable { BackgroundLibrary.deleteMine(f) }, contentAlignment = Alignment.Center) {
                                Icon(Icons.Default.Close, "हटाएँ", tint = Color.White, modifier = Modifier.size(14.dp))
                            }
                        }
                    }
                }
            }
            else -> {
                val isIntro = tab == "intro"
                Text(
                    error ?: if (isIntro) "10-20 सेकंड के सिनेमैटिक वीडियो (लोगो इंट्रो के लिए)। कटआउट हो तो उसके पीछे लूप में चलेगा, नहीं तो वीडियो में जुड़ जाएगा।"
                    else "असली HD फ़ोटो - टैप करते ही डाउनलोड होकर लग जाएगी (एक बार के बाद बिना इंटरनेट भी)",
                    color = if (error != null) DkColors.Danger else DkColors.TextDim, fontSize = 11.sp, modifier = Modifier.padding(vertical = 4.dp),
                )
                val items = remember(tab, all) {
                    when (tab) {
                        "all" -> all.filter { !it.isVideo }
                        else -> all.filter { it.cat == tab && (allowVideo || !it.isVideo) }
                    }
                }
                LazyVerticalGrid(GridCells.Fixed(if (isIntro) 2 else 3), Modifier.fillMaxWidth().height(gridHeight.dp)) {
                    if (!isIntro) item(key = "up") { UploadTile(onGallery) }
                    items(items, key = { it.id }) { b ->
                        var bmp by remember(b.id) { mutableStateOf<android.graphics.Bitmap?>(null) }
                        LaunchedEffect(b.id) { bmp = BackgroundLibrary.preview(b.id) }
                        Box(
                            Modifier.padding(3.dp).aspectRatio(16f / 10f).clip(RoundedCornerShape(8.dp)).background(DkColors.Panel2)
                                .clickable {
                                    scope.launch {
                                        val f = BackgroundLibrary.file(b.id)
                                        if (f == null) error = "डाउनलोड नहीं हुआ। इंटरनेट चेक करें।" else { error = null; onPick(f) }
                                    }
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            val im = bmp
                            if (im != null) Image(im.asImageBitmap(), b.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            else Icon(Icons.Default.Download, null, tint = DkColors.TextDim, modifier = Modifier.size(16.dp))
                            if (b.isVideo) {
                                Icon(Icons.Default.PlayArrow, null, tint = Color.White, modifier = Modifier.size(26.dp))
                                Text(
                                    "${b.name} · ${b.durMs / 1000}s", color = Color.White, fontSize = 10.sp, maxLines = 1,
                                    modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth().background(Color(0x88000000)).padding(horizontal = 4.dp, vertical = 1.dp),
                                )
                            }
                            if (downloading == b.id) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = DkColors.Yellow)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun UploadButton(modifier: Modifier, icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    Row(
        modifier.clip(RoundedCornerShape(12.dp)).background(DkColors.Yellow).clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = Color.Black, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, color = Color.Black, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, maxLines = 1)
    }
}

@Composable
private fun UploadTile(onClick: () -> Unit) {
    Column(
        Modifier.padding(3.dp).aspectRatio(16f / 10f).clip(RoundedCornerShape(8.dp)).border(1.5.dp, DkColors.Yellow, RoundedCornerShape(8.dp))
            .background(DkColors.Panel2).clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        Icon(Icons.Default.Add, null, tint = DkColors.Yellow, modifier = Modifier.size(22.dp))
        Text("अपनी फ़ोटो", color = DkColors.Yellow, fontSize = 10.sp, maxLines = 1)
    }
}

// ------------------------------------------------------------------ custom colour
@Composable
private fun CustomColour(onApply: (Int) -> Unit) {
    var c by rememberSaveable { mutableIntStateOf(0xFF1E88E5.toInt()) }
    Text("कोई भी रंग चुनें: ऊपर रंग की पट्टी, नीचे बॉक्स में हल्का/गहरा", color = DkColors.TextDim, fontSize = 11.sp, modifier = Modifier.padding(vertical = 4.dp))
    HsvColorPicker(c) { c = it }
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(40.dp).clip(RoundedCornerShape(8.dp)).background(Color(c)).border(1.dp, DkColors.Panel3, RoundedCornerShape(8.dp)))
        Text("#" + String.format("%06X", c and 0xFFFFFF), color = DkColors.Text, fontSize = 13.sp, modifier = Modifier.padding(start = 10.dp).weight(1f))
        ApplyButton { onApply(c) }
    }
}

@Composable
private fun ApplyButton(onClick: () -> Unit) {
    Box(Modifier.clip(RoundedCornerShape(12.dp)).background(DkColors.Yellow).clickable(onClick = onClick).padding(horizontal = 18.dp, vertical = 10.dp)) {
        Text("लगाएँ", color = Color.Black, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
    }
}

/** Hue strip + saturation/brightness box. Works for every colour (no fixed list). */
@Composable
fun HsvColorPicker(color: Int, onChange: (Int) -> Unit) {
    val hsv = remember(color) { FloatArray(3).also { android.graphics.Color.colorToHSV(color, it) } }
    var hue by remember { mutableFloatStateOf(hsv[0]) }
    var sat by remember { mutableFloatStateOf(hsv[1]) }
    var value by remember { mutableFloatStateOf(hsv[2]) }
    val cb by rememberUpdatedState(onChange)
    fun emit() = cb(android.graphics.Color.HSVToColor(floatArrayOf(hue, sat, value)))
    val hues = remember { (0..6).map { Color(android.graphics.Color.HSVToColor(floatArrayOf(it * 60f, 1f, 1f))) } }
    // hue strip
    Canvas(
        Modifier.fillMaxWidth().height(26.dp).clip(RoundedCornerShape(13.dp))
            .pointerInput(Unit) {
                detectTapGestures { o -> hue = (o.x / size.width * 360f).coerceIn(0f, 359.9f); emit() }
            }
            .pointerInput(Unit) {
                detectDragGestures { ch, _ -> hue = (ch.position.x / size.width * 360f).coerceIn(0f, 359.9f); emit() }
            },
    ) {
        drawRect(Brush.horizontalGradient(hues))
        val x = hue / 360f * size.width
        drawCircle(Color.White, radius = size.height / 2.2f, center = Offset(x, size.height / 2), style = Stroke(3.dp.toPx()))
    }
    Spacer(Modifier.height(8.dp))
    // saturation (x) / brightness (y)
    val pure = Color(android.graphics.Color.HSVToColor(floatArrayOf(hue, 1f, 1f)))
    Canvas(
        Modifier.fillMaxWidth().height(130.dp).clip(RoundedCornerShape(10.dp))
            .pointerInput(Unit) {
                detectTapGestures { o -> sat = (o.x / size.width).coerceIn(0f, 1f); value = (1f - o.y / size.height).coerceIn(0f, 1f); emit() }
            }
            .pointerInput(Unit) {
                detectDragGestures { ch, _ -> sat = (ch.position.x / size.width).coerceIn(0f, 1f); value = (1f - ch.position.y / size.height).coerceIn(0f, 1f); emit() }
            },
    ) {
        drawRect(Brush.horizontalGradient(listOf(Color.White, pure)))
        drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
        drawCircle(Color.White, radius = 9.dp.toPx(), center = Offset(sat * size.width, (1f - value) * size.height), style = Stroke(3.dp.toPx()))
    }
    // quick neutrals (white / grey / black are hard to hit on the box)
    Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("जल्दी:", color = DkColors.TextDim, fontSize = 11.sp)
        listOf(0xFFFFFFFF, 0xFFBDBDBD, 0xFF616161, 0xFF000000, 0xFF00B140, 0xFF0047BB).forEach { n ->
            ColorDot(Color(n.toInt()), false, 24) {
                val h2 = FloatArray(3).also { android.graphics.Color.colorToHSV(n.toInt(), it) }
                if (h2[1] > 0.05f) hue = h2[0]
                sat = h2[1]; value = h2[2]; emit()
            }
        }
    }
}

// ------------------------------------------------------------------ gradient builder
@Composable
private fun GradientBuilder(maxStops: Int, onApply: (List<Int>, Float, Boolean) -> Unit) {
    val stops = remember { mutableStateListOf(0xFFFF7E5F.toInt(), 0xFF6A3093.toInt()) }
    var edit by remember { mutableIntStateOf(0) }
    var angle by rememberSaveable { mutableFloatStateOf(90f) }
    var radial by rememberSaveable { mutableStateOf(false) }
    Text("अपना ग्रेडिएंट बनाएँ: रंग के डिब्बे पर टैप करके उसका रंग बदलें, दिशा चुनें", color = DkColors.TextDim, fontSize = 11.sp, modifier = Modifier.padding(vertical = 4.dp))
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        // live preview
        Canvas(Modifier.size(64.dp, 90.dp).clip(RoundedCornerShape(10.dp))) {
            val cs = stops.map { Color(it) }
            if (radial) drawRect(Brush.radialGradient(cs, center = Offset(size.width / 2, size.height / 2), radius = maxOf(size.width, size.height) * 0.75f))
            else {
                val r = Math.toRadians(angle.toDouble())
                val dx = (cos(r) * size.width / 2).toFloat(); val dy = (sin(r) * size.height / 2).toFloat()
                drawRect(Brush.linearGradient(cs, start = Offset(size.width / 2 - dx, size.height / 2 - dy), end = Offset(size.width / 2 + dx, size.height / 2 + dy)))
            }
        }
        Column(Modifier.weight(1f).padding(start = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                stops.forEachIndexed { i, c ->
                    Box(
                        Modifier.padding(end = 6.dp).size(34.dp).clip(RoundedCornerShape(8.dp)).background(Color(c))
                            .border(if (edit == i) 3.dp else 1.dp, if (edit == i) DkColors.Yellow else DkColors.Panel3, RoundedCornerShape(8.dp))
                            .clickable { edit = i },
                    )
                }
                if (stops.size < maxStops) Box(
                    Modifier.size(34.dp).clip(RoundedCornerShape(8.dp)).border(1.dp, DkColors.TextDim, RoundedCornerShape(8.dp))
                        .clickable { stops.add(stops.last()); edit = stops.lastIndex },
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Default.Add, "रंग जोड़ें", tint = DkColors.Text) }
                if (stops.size > 2) TextButton(onClick = { stops.removeAt(edit.coerceIn(0, stops.lastIndex)); edit = 0 }) { Text("हटाएँ", color = DkColors.Danger, fontSize = 12.sp) }
            }
            Row(Modifier.padding(top = 4.dp)) {
                Chip("सीधा", !radial) { radial = false }
                Chip("गोल (बीच से)", radial) { radial = true }
            }
        }
    }
    if (!radial) DkSlider("दिशा (कोण)", angle, 0f..360f, format = { "${it.toInt()}°" }, onChange = { angle = it })
    key(edit) { HsvColorPicker(stops[edit.coerceIn(0, stops.lastIndex)]) { stops[edit.coerceIn(0, stops.lastIndex)] = it } }
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End) { ApplyButton { onApply(stops.toList(), angle, radial) } }
}
