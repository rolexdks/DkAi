package com.dk.videoeditor.ui.sheets

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BlurCircular
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dk.videoeditor.editor.EditorViewModel
import com.dk.videoeditor.engine.effects.EffectInfo
import com.dk.videoeditor.engine.effects.EffectLibrary
import com.dk.videoeditor.ui.*
import com.dk.videoeditor.ui.theme.DkColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Effect area labels: index = AdjustmentLayer.area */
private val AREAS = listOf("पूरा", "बैकग्राउंड", "बॉडी")

private val TABS = listOf("video" to "Video effects", "body" to "Body effects", "photo" to "Photo effects")

/** CapCut-style effects library: Video / Body / Photo tabs, downloaded from the internet on tap. */
@Composable
fun EffectLibraryPanel(vm: EditorViewModel, onBgBlur: () -> Unit = {}, onDone: () -> Unit) {
    val all by EffectLibrary.catalog.collectAsState()
    val installed by EffectLibrary.installed.collectAsState()
    val downloading by EffectLibrary.downloading.collectAsState()
    val status by EffectLibrary.status.collectAsState()
    val loading by EffectLibrary.loading.collectAsState()
    val scope = rememberCoroutineScope()
    var tab by rememberSaveable { mutableStateOf("video") }
    var group by rememberSaveable { mutableStateOf("All") }
    var bulk by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { EffectLibrary.refresh() }
    val replacing = vm.fxReplaceId?.let { id -> vm.project.adjustments.firstOrNull { it.id == id && it.isEffect } }
    val selectedId = vm.selectedEffect()?.effectId

    ToolPanel(if (replacing != null) "Effects · replace \"${replacing.name}\"" else "Effects", onDone, scroll = false) {
        // tabs
        Row(Modifier.fillMaxWidth()) {
            TABS.forEach { (id, label) ->
                val n = all.count { it.category == id }
                Column(Modifier.weight(1f).clickable { tab = id; group = "All" }.padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(label, color = if (tab == id) DkColors.Text else DkColors.TextDim, fontSize = 13.sp, fontWeight = if (tab == id) FontWeight.Bold else FontWeight.Normal, maxLines = 1)
                    Text(if (n > 0) "$n" else " ", color = DkColors.TextDim, fontSize = 10.sp)
                    Box(Modifier.padding(top = 2.dp).width(28.dp).height(2.dp).background(if (tab == id) DkColors.Yellow else Color.Transparent))
                }
            }
        }
        // one tap DSLR background blur (built in, works offline) + where new effects go
        Row(Modifier.fillMaxWidth().padding(bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.clip(RoundedCornerShape(14.dp)).background(DkColors.Yellow).clickable { onBgBlur() }.padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Default.BlurCircular, null, tint = Color.Black, modifier = Modifier.size(16.dp))
                Text(" बैकग्राउंड ब्लर (DSLR)", color = Color.Black, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            }
            if (tab != "body") {
                Text("  कहाँ:", color = DkColors.TextDim, fontSize = 11.sp)
                AREAS.forEachIndexed { i, label ->
                    Box(
                        Modifier.padding(start = 4.dp).clip(RoundedCornerShape(12.dp)).background(if (vm.fxArea == i) DkColors.Panel3 else DkColors.Panel2)
                            .border(1.dp, if (vm.fxArea == i) DkColors.Yellow else Color.Transparent, RoundedCornerShape(12.dp))
                            .clickable { vm.fxArea = i }.padding(horizontal = 8.dp, vertical = 5.dp),
                    ) { Text(label, color = DkColors.Text, fontSize = 11.sp, maxLines = 1) }
                }
            }
        }
        val inTab = all.filter { it.category == tab }
        val groups = listOf("All") + (inTab.flatMap { listOf(it.group) + it.also }).distinct().sortedBy { g -> GROUP_ORDER.indexOf(g).let { if (it < 0) 99 else it } }
        ChipRow { groups.forEach { g -> Chip(groupLabel(g, inTab.count { it.inGroup(g) || g == "All" }), g == group) { group = g } } }
        val shown = if (group == "All") inTab else inTab.filter { it.inGroup(group) }
        val missing = shown.count { it.id !in installed }
        Row(Modifier.fillMaxWidth().padding(bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                status ?: bulk ?: if (tab == "body") "Body effects find the person in your video automatically" else "Tap an effect to download and add it at the playhead",
                color = if (status != null) DkColors.Danger else DkColors.TextDim, fontSize = 11.sp, lineHeight = 13.sp, modifier = Modifier.weight(1f),
            )
            if (status != null || (all.isEmpty() && !loading)) {
                Row(Modifier.clip(RoundedCornerShape(12.dp)).background(DkColors.Panel2).clickable { scope.launch { EffectLibrary.refresh(force = true) } }.padding(horizontal = 10.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Refresh, null, tint = DkColors.Text, modifier = Modifier.size(14.dp)); Text(" Retry", color = DkColors.Text, fontSize = 12.sp)
                }
            } else if (missing > 0 && bulk == null) {
                Row(
                    Modifier.clip(RoundedCornerShape(12.dp)).background(DkColors.Panel2).clickable {
                        scope.launch {
                            bulk = "Downloading 0/$missing"
                            EffectLibrary.downloadAll(shown.map { it.id }) { d, t -> bulk = "Downloading $d/$t" }
                            bulk = null
                        }
                    }.padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Default.CloudDownload, null, tint = DkColors.Text, modifier = Modifier.size(14.dp))
                    Text(" Download all ($missing)", color = DkColors.Text, fontSize = 12.sp)
                }
            }
        }
        if (all.isEmpty()) {
            Box(Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) {
                if (loading) CircularProgressIndicator(color = DkColors.Yellow, strokeWidth = 2.dp, modifier = Modifier.size(28.dp))
                else Text("Connect to the internet to load effects", color = DkColors.TextDim, fontSize = 13.sp)
            }
            return@ToolPanel
        }
        LazyVerticalGrid(
            columns = GridCells.Adaptive(76.dp),
            modifier = Modifier.fillMaxWidth().weight(1f),
            contentPadding = PaddingValues(bottom = 8.dp),
        ) {
            items(shown, key = { it.id }) { e ->
                EffectTile(
                    e, installed = e.id in installed, downloading = e.id in downloading,
                    selected = e.id == selectedId, broken = e.id in EffectLibrary.broken,
                ) {
                    scope.launch {
                        if (EffectLibrary.download(e.id)) vm.addEffect(e) else vm.toast("Download failed. Check internet.")
                    }
                }
            }
        }
    }
}

@Composable
private fun EffectTile(e: EffectInfo, installed: Boolean, downloading: Boolean, selected: Boolean, broken: Boolean, onClick: () -> Unit) {
    val sprite by produceState<Bitmap?>(null, e.id) { value = EffectLibrary.preview(e.id) }
    var frame by remember { mutableIntStateOf(1) }
    LaunchedEffect(sprite) {
        if (sprite == null) return@LaunchedEffect
        while (true) { delay(420); frame = (frame + 1) % EffectLibrary.PREVIEW_FRAMES }
    }
    Column(Modifier.padding(3.dp).clickable(onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(8.dp)).background(DkColors.Panel2)
                .border(if (selected) 2.dp else 0.dp, if (selected) DkColors.Yellow else Color.Transparent, RoundedCornerShape(8.dp)),
            contentAlignment = Alignment.Center,
        ) {
            val b = sprite
            if (b != null) {
                val img = remember(b) { b.asImageBitmap() }
                val fw = b.width / EffectLibrary.PREVIEW_FRAMES
                Canvas(Modifier.fillMaxSize()) {
                    drawImage(img, srcOffset = IntOffset(fw * frame, 0), srcSize = IntSize(fw, b.height), dstSize = IntSize(size.width.toInt(), size.height.toInt()))
                }
            }
            if (downloading) {
                Box(Modifier.fillMaxSize().background(Color(0x88000000)), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = DkColors.Yellow, strokeWidth = 2.dp, modifier = Modifier.size(22.dp))
                }
            } else if (!installed) {
                Box(Modifier.align(Alignment.BottomEnd).padding(3.dp).clip(RoundedCornerShape(6.dp)).background(Color(0xAA000000)).padding(2.dp)) {
                    Icon(Icons.Default.CloudDownload, "Download", tint = Color.White, modifier = Modifier.size(14.dp))
                }
            }
            if (broken) Text("Not supported", color = DkColors.Danger, fontSize = 9.sp, modifier = Modifier.align(Alignment.TopCenter).background(Color(0xAA000000)))
        }
        Text(e.name, color = if (selected) DkColors.Yellow else DkColors.Text, fontSize = 11.sp, lineHeight = 12.sp, maxLines = 2, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 3.dp).height(26.dp))
    }
}

/** Intensity / speed / body tracking of the selected effect layer. */
@Composable
fun EffectEditPanel(vm: EditorViewModel, onDone: () -> Unit, onReplace: () -> Unit) {
    val fx = vm.selectedEffect()
    if (fx == null) { ToolPanel("Effect", onDone) { Text("Select an effect on the timeline", color = DkColors.TextDim) }; return }
    ToolPanel(fx.name, onDone) {
        val bgBlur = fx.effectId == com.dk.videoeditor.engine.effects.BuiltinEffects.BG_BLUR
        DkSlider(if (bgBlur) "ब्लर कितना" else "Intensity", fx.intensity * 100f, 0f..100f, onChange = { v -> vm.updateAdjustment(fx.id, liveOnly = true) { it.copy(intensity = v / 100f) } }, onEnd = { vm.endLive() })
        DkSlider("Opacity", fx.opacity * 100f, 0f..100f, onChange = { v -> vm.updateAdjustment(fx.id, liveOnly = true) { it.copy(opacity = v / 100f) } }, onEnd = { vm.endLive() })
        if (!bgBlur) DkSlider("Speed", fx.speed, 0.25f..3f, format = { "%.2fx".format(it) }, onChange = { v -> vm.updateAdjustment(fx.id, liveOnly = true) { it.copy(speed = v) } }, onEnd = { vm.endLive() })
        if (!bgBlur && fx.effectCategory != "body") {
            Text("कहाँ लगाएँ", color = DkColors.TextDim, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
            ChipRow {
                AREAS.forEachIndexed { i, label ->
                    Chip(when (i) { 0 -> "पूरा वीडियो"; 1 -> "सिर्फ़ बैकग्राउंड"; else -> "सिर्फ़ बॉडी" }, fx.area == i) {
                        vm.updateAdjustment(fx.id) { it.copy(area = i) }
                    }
                }
            }
        }
        ChipRow {
            Chip("Replace effect", false) { vm.fxReplaceId = fx.id; onReplace() }
            if (fx.needsMask) Chip("Re-track body", false) { vm.retrackEffect(fx.id) }
            Chip("Reset", false) { vm.updateAdjustment(fx.id) { it.copy(intensity = if (bgBlur) 0.55f else 0.8f, speed = 1f, opacity = 1f) } }
        }
        if (fx.needsMask) {
            val p = vm.fxTracking[fx.id]
            Text(
                when {
                    p != null -> "Tracking body… ${(p * 100).toInt()}%"
                    fx.masksValid -> "Body tracked ✓ (effect follows the person)"
                    else -> "Body not tracked yet"
                },
                color = if (p != null) DkColors.Yellow else DkColors.TextDim, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

/** Section order + Hindi names: every kind of effect has its own section. */
private val GROUP_ORDER = listOf("All", "Trending", "Blur", "Glitch", "Lighting", "Cartoon", "2D Animation", "3D Animation", "Cinematic", "Retro", "Motion", "Shake",
    "Lens", "Distort", "Dreamy", "Nature", "Party", "Split", "Frame", "Stylize", "Pro", "Basic", "Background", "Outline", "Clone", "Style", "Wedding")
private val GROUP_HI = mapOf("All" to "सभी", "Trending" to "ट्रेंडिंग", "Blur" to "ब्लर", "Glitch" to "ग्लिच", "Lighting" to "लाइटिंग", "Cartoon" to "कार्टून",
    "2D Animation" to "2D एनीमेशन", "3D Animation" to "3D एनीमेशन", "Cinematic" to "सिनेमैटिक", "Retro" to "रेट्रो", "Motion" to "मोशन", "Shake" to "शेक", "Stylize" to "आर्ट / स्टाइल", "Pro" to "प्रो टूल", "Lens" to "लेंस",
    "Distort" to "डिस्टॉर्ट", "Dreamy" to "ड्रीमी", "Nature" to "नेचर", "Party" to "पार्टी", "Split" to "स्प्लिट", "Frame" to "फ्रेम", "Basic" to "बेसिक",
    "Background" to "बैकग्राउंड", "Outline" to "आउटलाइन", "Clone" to "क्लोन", "Style" to "स्टाइल", "Wedding" to "शादी")
private fun groupLabel(g: String, n: Int) = (GROUP_HI[g]?.let { "$it · $g" } ?: g) + " ($n)"
