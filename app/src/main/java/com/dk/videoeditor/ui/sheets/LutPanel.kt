package com.dk.videoeditor.ui.sheets

import com.dk.videoeditor.ui.isCompactWidth
import android.graphics.Bitmap
import android.graphics.Canvas as ACanvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dk.videoeditor.editor.EditorViewModel
import com.dk.videoeditor.engine.lut.LutInfo
import com.dk.videoeditor.engine.lut.LutLibrary
import com.dk.videoeditor.ui.Chip
import com.dk.videoeditor.ui.ChipRow
import com.dk.videoeditor.ui.DkSlider
import com.dk.videoeditor.ui.ToggleRow
import com.dk.videoeditor.ui.ToolPanel
import com.dk.videoeditor.ui.MiniSwitch
import com.dk.videoeditor.ui.MiniChip
import com.dk.videoeditor.ui.MiniChipRow
import com.dk.videoeditor.ui.MiniSlider
import com.dk.videoeditor.ui.MiniActionRow
import com.dk.videoeditor.ui.theme.DkColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Category the panel opens on (screenshot tests). */
val LocalLutCategory = staticCompositionLocalOf<String?> { null }

private const val ALL = "all"

/**
 * Cinematic colour grade panel (3D LUTs): 57 film / Hollywood / Bollywood / wedding / log looks, the user's
 * own .cube files, strength and "all clips". Cards show the user's own frame through the real LUT.
 */
@Composable
fun LutPanel(vm: EditorViewModel, onDone: () -> Unit) {
    val ctx = LocalContext.current
    LaunchedEffect(Unit) { LutLibrary.init(ctx) }
    val list by LutLibrary.list.collectAsState()
    val cats by LutLibrary.categories.collectAsState()
    val mine by LutLibrary.mine.collectAsState()
    val clip = vm.selectedClip() ?: vm.project.clipAt(vm.playhead)?.let { vm.project.clips[it.first] }
    if (clip == null) { ToolPanel("कलर ग्रेड (LUT)", onDone) { Text("पहले वीडियो या फ़ोटो जोड़ें", color = DkColors.TextDim) }; return }
    var toAll by remember { mutableStateOf(false) }
    var k by remember(clip.id) { mutableFloatStateOf(clip.lutIntensity) }
    val startCat = LocalLutCategory.current
    var cat by remember { mutableStateOf(startCat ?: ALL) }
    val current = clip.lutId?.let { LutLibrary.info(it) }

    val frame by produceState<Bitmap?>(null, clip.id) {
        value = runCatching { vm.thumbs.get(clip.uri, clip.trimStartMs + minOf(800L, clip.durationMs / 3), 220) }.getOrNull()
            ?: withContext(Dispatchers.Default) { demoScene() }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) { vm.importLut(uri, clip.id, k, toAll); cat = LutLibrary.MINE }
    }

    val compact = isCompactWidth()
    val setAll: (Boolean) -> Unit = { toAll = it; if (it && clip.lutId != null) vm.applyLut(clip.id, clip.lutId, k, true) }
    ToolPanel(
        "सिनेमैटिक कलर ग्रेड (LUT)", onDone, scroll = false,
        // phone row 1: all clips switch, + .cube, thin strength slider (no heading / strength label)
        phoneBar = {
            MiniSwitch("सभी क्लिप पर", toAll, setAll)
            MiniChip(".cube", false, icon = Icons.Default.Add) { picker.launch(arrayOf("*/*")) }
            MiniSlider(k, enabled = current != null, width = 104.dp, onChange = { k = it }, onEnd = { vm.setLutStrength(clip.id, k, toAll) })
        },
    ) {
        if (!compact) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                ToggleRow("सभी क्लिप पर", toAll) { toAll = it; if (it && clip.lutId != null) vm.applyLut(clip.id, clip.lutId, k, true) }
            }
            Spacer(Modifier.width(10.dp))
            Box(
                Modifier.clip(RoundedCornerShape(10.dp)).background(DkColors.Panel2)
                    .clickable { picker.launch(arrayOf("*/*")) }.padding(horizontal = 12.dp, vertical = 9.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Add, null, tint = DkColors.Yellow, modifier = Modifier.size(16.dp))
                    Text(" अपना .cube", color = DkColors.Text, fontSize = 13.sp)
                }
            }
        }
        if (current != null && !compact) {
            DkSlider(
                "तीव्रता - \"${current.name}\"", k * 100, 0f..100f,
                onChange = { k = it / 100f }, onEnd = { vm.setLutStrength(clip.id, k, toAll) },
            )
        }
        if (compact) MiniChipRow {
            MiniChip("सभी", cat == ALL) { cat = ALL }
            cats.forEach { c -> MiniChip(c.name, cat == c.id) { cat = c.id } }
            MiniChip("मेरे LUT" + if (mine.isNotEmpty()) " (${mine.size})" else "", cat == LutLibrary.MINE) { cat = LutLibrary.MINE }
        } else ChipRow {
            Chip("सभी", cat == ALL, isCompactWidth()) { cat = ALL }
            cats.forEach { c -> Chip(c.name, cat == c.id, isCompactWidth()) { cat = c.id } }
            Chip("मेरे LUT" + if (mine.isNotEmpty()) " (${mine.size})" else "", cat == LutLibrary.MINE) { cat = LutLibrary.MINE }
        }
        val shown = remember(cat, list, mine) {
            when (cat) { ALL -> list; LutLibrary.MINE -> mine; else -> list.filter { it.cat == cat } }
        }
        val catName = cats.firstOrNull { it.id == cat }?.name
        if (!compact) Text(
            (if (cat == LutLibrary.MINE) "${mine.size} आपके LUT" else "${shown.size} लुक" + (catName?.let { " · $it" } ?: "")) +
                (current?.let { "  ·  लगा है: ${it.name}" } ?: ""),
            color = DkColors.TextDim, fontSize = 11.sp, modifier = Modifier.padding(bottom = 4.dp),
        )
        LazyVerticalGrid(GridCells.Adaptive(104.dp), Modifier.fillMaxWidth().weight(1f)) {
            if (cat == LutLibrary.MINE) item(key = "add") { AddCubeCard { picker.launch(arrayOf("*/*")) } }
            items(shown, key = { it.id }) { l ->
                LutCard(
                    l, frame, selected = l.id == clip.lutId, busy = vm.lutBusy == l.id,
                    onDelete = if (LutLibrary.isMine(l.id)) ({ if (clip.lutId == l.id) vm.applyLut(clip.id, null, k, toAll); LutLibrary.deleteMine(l.id) }) else null,
                ) {
                    if (l.id == clip.lutId) return@LutCard
                    if (k < 0.05f) k = 1f
                    vm.applyLut(clip.id, l.id, k, toAll)
                }
            }
        }
        if (compact) MiniActionRow("कलर ग्रेड हटाएँ", current != null, { vm.applyLut(clip.id, null, k, toAll) }, "ठीक है, रखें", onDone)
        else Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(
                Modifier.weight(1f).height(42.dp).clip(RoundedCornerShape(12.dp)).background(DkColors.Panel2)
                    .clickable(enabled = current != null) { vm.applyLut(clip.id, null, k, toAll) },
                contentAlignment = Alignment.Center,
            ) { Text("कलर ग्रेड हटाएँ", color = if (current != null) DkColors.Text else DkColors.TextDim, fontSize = 14.sp) }
            Box(
                Modifier.weight(1f).height(42.dp).clip(RoundedCornerShape(12.dp)).background(DkColors.Yellow).clickable(onClick = onDone),
                contentAlignment = Alignment.Center,
            ) { Text("ठीक है, रखें", color = Color.Black, fontSize = 14.sp, fontWeight = FontWeight.Bold) }
        }
    }
}

/** Card: the user's frame through the LUT (small 17^3 LUT, ~6 KB, downloaded the first time it is seen). */
@Composable
private fun LutCard(l: LutInfo, frame: Bitmap?, selected: Boolean, busy: Boolean, onDelete: (() -> Unit)?, onClick: () -> Unit) {
    val img by produceState<ImageBitmap?>(null, l.id, frame) {
        value = frame?.let { f -> LutLibrary.preview(l.id)?.let { lut -> withContext(Dispatchers.Default) { lut.applyTo(f).asImageBitmap() } } }
    }
    val shape = RoundedCornerShape(12.dp)
    Column(
        Modifier.padding(4.dp).clip(shape).background(DkColors.Panel2)
            .border(2.dp, if (selected) DkColors.Yellow else Color.Transparent, shape).clickable(onClick = onClick),
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(1.25f).background(DkColors.Panel3)) {
            val shown = img ?: frame?.asImageBitmap()
            if (shown != null) Image(shown, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alpha = if (img == null) 0.35f else 1f)
            if (busy || (img == null && frame != null)) CircularProgressIndicator(Modifier.align(Alignment.Center).size(22.dp), color = DkColors.Yellow, strokeWidth = 2.dp)
            if (selected) Text(
                "लगा है", color = Color.Black, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.align(Alignment.TopEnd).padding(5.dp).background(DkColors.Yellow, RoundedCornerShape(6.dp)).padding(horizontal = 5.dp, vertical = 1.dp),
            )
            if (onDelete != null) Box(
                Modifier.align(Alignment.TopStart).padding(4.dp).size(22.dp).clip(RoundedCornerShape(11.dp)).background(Color.Black.copy(alpha = 0.6f)).clickable(onClick = onDelete),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Default.Close, "हटाएँ", tint = Color.White, modifier = Modifier.size(14.dp)) }
        }
        Column(Modifier.padding(horizontal = 7.dp, vertical = 5.dp)) {
            Text(l.name, color = if (selected) DkColors.Yellow else DkColors.Text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(l.desc, color = DkColors.TextDim, fontSize = 10.sp, lineHeight = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.heightIn(min = 26.dp))
        }
    }
}

@Composable
private fun AddCubeCard(onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Column(
        Modifier.padding(4.dp).clip(shape).background(DkColors.Panel2).clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(1.25f).background(DkColors.Panel3), contentAlignment = Alignment.Center) {
            Icon(Icons.Default.Add, null, tint = DkColors.Yellow, modifier = Modifier.size(34.dp))
        }
        Column(Modifier.padding(horizontal = 7.dp, vertical = 5.dp)) {
            Text("LUT जोड़ें (.cube)", color = DkColors.Text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            Text("फ़ोन से अपनी .cube फ़ाइल चुनें", color = DkColors.TextDim, fontSize = 10.sp, lineHeight = 13.sp, maxLines = 2, modifier = Modifier.heightIn(min = 26.dp))
        }
    }
}

/**
 * Small natural test scene (sky, sun, hills, a warm skin-tone face, green field) used for the cards when the
 * clip frame is not ready yet, so every look can still be judged on sky, skin and greens.
 */
fun demoScene(w: Int = 220, h: Int = 176): Bitmap {
    val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val c = ACanvas(b)
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    p.shader = LinearGradient(0f, 0f, 0f, h * 0.62f, intArrayOf(0xFF5D8CC4.toInt(), 0xFFA9C6E4.toInt(), 0xFFF2CFA0.toInt()), null, Shader.TileMode.CLAMP)
    c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
    p.shader = RadialGradient(w * 0.78f, h * 0.36f, h * 0.2f, intArrayOf(0xFFFFF4D6.toInt(), 0x00FFE0A0), null, Shader.TileMode.CLAMP)
    c.drawCircle(w * 0.78f, h * 0.36f, h * 0.2f, p)
    p.shader = null
    p.color = 0xFF55667A.toInt()
    c.drawPath(Path().apply { moveTo(0f, h * 0.62f); lineTo(w * 0.22f, h * 0.38f); lineTo(w * 0.45f, h * 0.58f); lineTo(w * 0.7f, h * 0.42f); lineTo(w.toFloat(), h * 0.6f); lineTo(w.toFloat(), h.toFloat()); lineTo(0f, h.toFloat()); close() }, p)
    p.shader = LinearGradient(0f, h * 0.6f, 0f, h.toFloat(), intArrayOf(0xFF5E8F3A.toInt(), 0xFF2F5320.toInt()), null, Shader.TileMode.CLAMP)
    c.drawRect(0f, h * 0.64f, w.toFloat(), h.toFloat(), p)
    // person: dark hair, warm skin, red top
    p.shader = null
    p.color = 0xFFB0312F.toInt()
    c.drawRoundRect(w * 0.2f, h * 0.68f, w * 0.48f, h * 1.05f, 30f, 30f, p)
    p.color = 0xFF1B1512.toInt()
    c.drawCircle(w * 0.34f, h * 0.5f, h * 0.15f, p)
    p.shader = RadialGradient(w * 0.32f, h * 0.52f, h * 0.14f, intArrayOf(0xFFE7B48F.toInt(), 0xFFB97A55.toInt()), null, Shader.TileMode.CLAMP)
    c.drawOval(w * 0.27f, h * 0.42f, w * 0.41f, h * 0.66f, p)
    return b
}
