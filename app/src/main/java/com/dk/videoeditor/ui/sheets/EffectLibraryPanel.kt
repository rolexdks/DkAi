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
import androidx.compose.material.icons.filled.Camera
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

private val TABS = listOf("video" to "Video", "body" to "Body", "photo" to "Photo")

/** Built-in DSLR bokeh shows as a normal tile in the Blur section of video effects. */
private const val BOKEH_GROUP = "Blur"

/**
 * CapCut-style effects library: Video / Body / Photo tabs, category pills, then the scrollable grid.
 * Effects download from the internet on tap; the DSLR bokeh engine is built in (Blur section).
 */
@Composable
fun EffectLibraryPanel(vm: EditorViewModel, onBokeh: () -> Unit = {}, onDone: () -> Unit) {
    val all by EffectLibrary.catalog.collectAsState()
    val installed by EffectLibrary.installed.collectAsState()
    val downloading by EffectLibrary.downloading.collectAsState()
    val status by EffectLibrary.status.collectAsState()
    val loading by EffectLibrary.loading.collectAsState()
    val scope = rememberCoroutineScope()
    val compact = isCompactWidth()
    var tab by rememberSaveable { mutableStateOf("video") }
    var group by rememberSaveable { mutableStateOf("All") }
    var bulk by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        // the area picker moved to the effect's own settings: new effects cover the whole video
        vm.fxArea = 0
        EffectLibrary.refresh()
    }
    val replacing = vm.fxReplaceId?.let { id -> vm.project.adjustments.firstOrNull { it.id == id && it.isEffect } }
    val selected = vm.selectedEffect()
    val selectedId = selected?.effectId
    val bokehSelected = selectedId == com.dk.videoeditor.engine.effects.BuiltinEffects.BOKEH

    ToolPanel(
        if (replacing != null) "Effects · replace \"${replacing.name}\"" else "Effects", onDone, scroll = false,
        // phone row 1: small Video / Body / Photo tabs (no "Effects" heading)
        phoneBar = {
            TABS.forEach { (id, label) -> MiniTab(label, tab == id) { tab = id; group = "All" } }
            if (replacing != null) Text("· replace \"${replacing.name}\"", color = DkColors.TextDim, fontSize = 11.sp, maxLines = 1, softWrap = false)
        },
    ) {
        // 1) tabs: Video | Body | Photo (tablet; phones have them in the top row)
        if (!compact) Row(Modifier.fillMaxWidth()) {
            TABS.forEach { (id, label) ->
                Column(
                    Modifier.weight(1f).clip(RoundedCornerShape(8.dp)).clickable { tab = id; group = "All" }.padding(vertical = if (compact) 3.dp else 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(label, color = if (tab == id) DkColors.Text else DkColors.TextDim, fontSize = if (compact) 13.sp else 14.sp, fontWeight = if (tab == id) FontWeight.Bold else FontWeight.Normal, maxLines = 1)
                    Box(Modifier.padding(top = 2.dp).width(24.dp).height(2.dp).background(if (tab == id) DkColors.Yellow else Color.Transparent))
                }
            }
        }
        if (!compact) Spacer(Modifier.height(6.dp))
        // 2) category pills (the built-in bokeh tile counts in All / Blur of the video tab)
        val inTab = all.filter { it.category == tab }
        val withBokeh = tab == "video"
        val groups = (listOf("All") + (inTab.flatMap { listOf(it.group) + it.also }) + (if (withBokeh) listOf(BOKEH_GROUP) else emptyList()))
            .distinct().sortedBy { g -> GROUP_ORDER.indexOf(g).let { if (it < 0) 99 else it } }
        val shown = if (group == "All") inTab else inTab.filter { it.inGroup(group) }
        val showBokeh = withBokeh && (group == "All" || group == BOKEH_GROUP)
        val missing = shown.count { it.id !in installed }
        val downloadAll: () -> Unit = {
            scope.launch {
                bulk = "Downloading 0/$missing"
                EffectLibrary.downloadAll(shown.map { it.id }) { d, t -> bulk = "Downloading $d/$t" }
                bulk = null
            }
        }
        if (compact) MiniChipRow {
            groups.forEach { g ->
                val n = inTab.count { it.inGroup(g) || g == "All" } + if (withBokeh && (g == "All" || g == BOKEH_GROUP)) 1 else 0
                MiniChip(groupLabel(g, n, true), g == group) { group = g }
            }
            if (missing > 0 && bulk == null && status == null) MiniChip("$missing", false, icon = Icons.Default.CloudDownload, onClick = downloadAll)
        } else ChipRow {
            groups.forEach { g ->
                val n = inTab.count { it.inGroup(g) || g == "All" } + if (withBokeh && (g == "All" || g == BOKEH_GROUP)) 1 else 0
                Chip(groupLabel(g, n, compact), g == group, compact = compact) { group = g }
            }
            if (missing > 0 && bulk == null && status == null) {
                Row(
                    Modifier.padding(bottom = 4.dp).clip(RoundedCornerShape(16.dp)).background(DkColors.Panel2).clickable {
                        scope.launch {
                            bulk = "Downloading 0/$missing"
                            EffectLibrary.downloadAll(shown.map { it.id }) { d, t -> bulk = "Downloading $d/$t" }
                            bulk = null
                        }
                    }.padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Default.CloudDownload, "Download all", tint = DkColors.Text, modifier = Modifier.size(14.dp))
                    Text(" $missing", color = DkColors.Text, fontSize = 12.sp)
                }
            }
        }
        // only when something needs attention (error / bulk download), no permanent help text
        if (status != null || bulk != null) Row(Modifier.fillMaxWidth().padding(bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(status ?: bulk ?: "", color = if (status != null) DkColors.Danger else DkColors.TextDim, fontSize = 11.sp, lineHeight = 13.sp, modifier = Modifier.weight(1f))
            if (status != null) Row(
                Modifier.clip(RoundedCornerShape(12.dp)).background(DkColors.Panel2).clickable { scope.launch { EffectLibrary.refresh(force = true) } }.padding(horizontal = 10.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) { Icon(Icons.Default.Refresh, null, tint = DkColors.Text, modifier = Modifier.size(14.dp)); Text(" Retry", color = DkColors.Text, fontSize = 12.sp) }
        }
        // 3) the scrollable grid
        if (all.isEmpty() && !showBokeh) {
            Box(Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) {
                if (loading) CircularProgressIndicator(color = DkColors.Yellow, strokeWidth = 2.dp, modifier = Modifier.size(28.dp))
                else Text("Connect to the internet to load effects", color = DkColors.TextDim, fontSize = 13.sp)
            }
            return@ToolPanel
        }
        LazyVerticalGrid(
            columns = GridCells.Adaptive(if (compact) 64.dp else 76.dp),
            modifier = Modifier.fillMaxWidth().weight(1f),
            contentPadding = PaddingValues(bottom = 8.dp),
        ) {
            if (showBokeh) item(key = "builtin_bokeh") { BokehTile(selected = bokehSelected, compact = compact, onClick = onBokeh) }
            if (all.isEmpty() && loading) item(key = "loading") {
                Box(Modifier.fillMaxWidth().aspectRatio(1f), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = DkColors.Yellow, strokeWidth = 2.dp, modifier = Modifier.size(22.dp))
                }
            }
            items(shown, key = { it.id }) { e ->
                EffectTile(
                    e, installed = e.id in installed, downloading = e.id in downloading,
                    selected = e.id == selectedId, broken = e.id in EffectLibrary.broken, compact = compact,
                ) {
                    scope.launch {
                        if (EffectLibrary.download(e.id)) vm.addEffect(e) else vm.toast("Download failed. Check internet.")
                    }
                }
            }
        }
    }
}

/** The built-in DSLR bokeh engine as a regular grid tile (works offline, no download). */
@Composable
private fun BokehTile(selected: Boolean, compact: Boolean, onClick: () -> Unit) {
    Column(Modifier.padding(3.dp).clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(8.dp))
                .background(androidx.compose.ui.graphics.Brush.radialGradient(listOf(Color(0xFF6B5A2A), Color(0xFF1C1C1E))))
                .border(if (selected) 2.dp else 0.dp, if (selected) DkColors.Yellow else Color.Transparent, RoundedCornerShape(8.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.fillMaxSize()) {
                // a few soft glowing discs, like real lens bokeh
                val r = size.minDimension
                listOf(Triple(0.28f, 0.30f, 0.16f), Triple(0.70f, 0.38f, 0.12f), Triple(0.50f, 0.70f, 0.18f), Triple(0.22f, 0.72f, 0.09f), Triple(0.80f, 0.76f, 0.10f))
                    .forEach { (x, y, k) -> drawCircle(Color(0x99FFD27A), r * k, androidx.compose.ui.geometry.Offset(size.width * x, size.height * y)) }
            }
            Icon(Icons.Default.Camera, null, tint = Color.White, modifier = Modifier.size(if (compact) 18.dp else 22.dp))
        }
        Text(
            "DSLR बोके", color = if (selected) DkColors.Yellow else DkColors.Text, fontSize = 11.sp, lineHeight = 12.sp, textAlign = TextAlign.Center,
            maxLines = if (compact) 1 else 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 3.dp).then(if (compact) Modifier else Modifier.height(26.dp)),
        )
    }
}

@Composable
private fun EffectTile(e: EffectInfo, installed: Boolean, downloading: Boolean, selected: Boolean, broken: Boolean, compact: Boolean = false, onClick: () -> Unit) {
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
        Text(
            e.name, color = if (selected) DkColors.Yellow else DkColors.Text, fontSize = 11.sp, lineHeight = 12.sp, maxLines = if (compact) 1 else 2, textAlign = TextAlign.Center,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 3.dp).then(if (compact) Modifier else Modifier.height(26.dp)),
        )
    }
}

/** Intensity / speed / body tracking of the selected effect layer. */
@Composable
fun EffectEditPanel(vm: EditorViewModel, onDone: () -> Unit, onReplace: () -> Unit) {
    val fx = vm.selectedEffect()
    if (fx == null) { ToolPanel("Effect", onDone) { Text("Select an effect on the timeline", color = DkColors.TextDim) }; return }
    ToolPanel(fx.name, onDone) {
        val bgBlur = fx.effectId == com.dk.videoeditor.engine.effects.BuiltinEffects.BG_BLUR
        val isBokeh = fx.effectId == com.dk.videoeditor.engine.effects.BuiltinEffects.BOKEH
        if (isBokeh) BokehControls(vm, fx)
        if (!isBokeh) DkSlider(if (bgBlur) "ब्लर कितना" else "Intensity", fx.intensity * 100f, 0f..100f, onChange = { v -> vm.updateAdjustment(fx.id, liveOnly = true) { it.copy(intensity = v / 100f) } }, onEnd = { vm.endLive() })
        DkSlider("Opacity", fx.opacity * 100f, 0f..100f, onChange = { v -> vm.updateAdjustment(fx.id, liveOnly = true) { it.copy(opacity = v / 100f) } }, onEnd = { vm.endLive() })
        // how long the effect runs (also changes on the timeline; body effects are re-tracked on their own)
        val maxDur = maxOf(fx.durationMs, (vm.project.durationMs - fx.startMs).coerceAtLeast(500), 1000L)
        DkSlider(
            "कितनी देर तक (Duration)", fx.durationMs.toFloat(), 500f..maxDur.toFloat(),
            format = { "%.1f सेकंड".format(it / 1000f) },
            onChange = { v -> vm.updateAdjustment(fx.id, liveOnly = true) { it.copy(durationMs = v.toLong().coerceAtLeast(500)) } },
            onEnd = { vm.endLive() },
        )
        Text(
            "शुरू: ${"%.1f".format(fx.startMs / 1000f)} सेकंड · खत्म: ${"%.1f".format(fx.endMs / 1000f)} सेकंड",
            color = DkColors.TextDim, fontSize = 11.sp,
        )
        ChipRow {
            Chip("प्लेहेड से शुरू", false) {
                val t = vm.playhead.coerceIn(0, maxOf(0, vm.project.durationMs - 500))
                vm.updateAdjustment(fx.id) { it.copy(startMs = t, durationMs = it.durationMs.coerceAtMost(maxOf(500, vm.project.durationMs - t))) }
            }
            Chip("प्लेहेड तक", false) {
                val e = vm.playhead
                if (e - fx.startMs >= 500) vm.updateAdjustment(fx.id) { it.copy(durationMs = e - it.startMs) } else vm.toast("प्लेहेड को effect के शुरू से आगे ले जाएँ")
            }
            Chip("वीडियो के अंत तक", false) { vm.extendItem(vm.selection, full = false) }
            Chip("पूरे वीडियो पर", false) { vm.extendItem(vm.selection, full = true) }
        }
        if (!bgBlur && (!isBokeh || fx.bokeh.mode == 2)) DkSlider(if (isBokeh) "गोलों की रफ़्तार" else "Speed", fx.speed, 0.25f..3f, format = { "%.2fx".format(it) }, onChange = { v -> vm.updateAdjustment(fx.id, liveOnly = true) { it.copy(speed = v) } }, onEnd = { vm.endLive() })
        if (!bgBlur && !isBokeh && fx.effectCategory != "body") {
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
            Chip("Reset", false) {
                if (isBokeh) vm.updateBokeh(fx.id) { com.dk.videoeditor.model.BokehSettings(mode = it.mode) }
                vm.updateAdjustment(fx.id) { it.copy(intensity = if (bgBlur) 0.55f else 0.8f, speed = 1f, opacity = 1f) }
            }
        }
        if (isBokeh) {
            Text(
                com.dk.videoeditor.engine.bokeh.BokehSegmentationHelper.status(fx, vm.fxTracking[fx.id]),
                color = if (vm.fxTracking[fx.id] != null) DkColors.Yellow else DkColors.TextDim, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp),
            )
        } else if (fx.needsMask) {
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
private fun groupLabel(g: String, n: Int, compact: Boolean = false) =
    if (compact) (GROUP_HI[g] ?: g) + " $n" else (GROUP_HI[g]?.let { "$it · $g" } ?: g) + " ($n)"


/** DSLR bokeh engine controls (dark panel): mode, aperture, glow, shape, chromatic edge, floating orbs. */
@Composable
private fun BokehControls(vm: EditorViewModel, fx: com.dk.videoeditor.model.AdjustmentLayer) {
    val b = fx.bokeh
    val H = com.dk.videoeditor.engine.bokeh.BokehSegmentationHelper
    val O = com.dk.videoeditor.engine.bokeh.BokehOverlayBlender
    fun live(f: (com.dk.videoeditor.model.BokehSettings) -> com.dk.videoeditor.model.BokehSettings) = vm.updateBokeh(fx.id, liveOnly = true, f = f)
    fun set(f: (com.dk.videoeditor.model.BokehSettings) -> com.dk.videoeditor.model.BokehSettings) = vm.updateBokeh(fx.id, f = f)
    Text("मोड", color = DkColors.TextDim, fontSize = 12.sp)
    ChipRow { H.modeHindi.forEachIndexed { i, n -> Chip(n, b.mode == i) { set { it.copy(mode = i) } } } }
    if (b.mode != H.MODE_OVERLAY) {
        // f/1.4 on the left = strongest blur, like a real lens ring
        DkSlider(
            "बोके ताकत · Aperture", 9.4f - b.aperture, 1.4f..8f, format = { "f/%.1f".format(9.4f - it) },
            onChange = { v -> live { it.copy(aperture = (9.4f - v).coerceIn(1.4f, 8f)) } }, onEnd = { vm.endLive() },
        )
        DkSlider("रोशनी की चमक · Bloom", b.glow * 100f, 0f..100f, onChange = { v -> live { it.copy(glow = v / 100f) } }, onEnd = { vm.endLive() })
        DkSlider(
            "कितनी तेज़ रोशनी चमके · Threshold", b.threshold * 100f, 50f..95f, format = { "${it.toInt()}%" },
            onChange = { v -> live { it.copy(threshold = v / 100f) } }, onEnd = { vm.endLive() },
        )
    } else {
        DkSlider("गोलों की चमक", fx.intensity * 100f, 0f..100f, onChange = { v -> vm.updateAdjustment(fx.id, liveOnly = true) { it.copy(intensity = v / 100f) } }, onEnd = { vm.endLive() })
        DkSlider("ओवरले Opacity", b.overlayOpacity * 100f, 0f..100f, format = { "${it.toInt()}%" }, onChange = { v -> live { it.copy(overlayOpacity = v / 100f) } }, onEnd = { vm.endLive() })
        DkSlider("गोले कितने", b.density * 100f, 0f..100f, onChange = { v -> live { it.copy(density = v / 100f) } }, onEnd = { vm.endLive() })
        Text("रंग", color = DkColors.TextDim, fontSize = 12.sp)
        ChipRow { O.tintNames.forEachIndexed { i, n -> Chip(n, b.tint == i) { set { it.copy(tint = i) } } } }
        Text("ब्लेंड", color = DkColors.TextDim, fontSize = 12.sp)
        ChipRow { O.blendNames.forEachIndexed { i, n -> Chip(n, b.blend == i) { set { it.copy(blend = i) } } } }
    }
    Text("बोके का आकार · Shape", color = DkColors.TextDim, fontSize = 12.sp)
    ChipRow { listOf("गोल", "षट्कोण", "दिल", "तारा").forEachIndexed { i, n -> Chip(n, b.shape == i) { set { it.copy(shape = i) } } } }
    DkSlider(
        "किनारे पर रंग · Chromatic", b.chromatic * 100f, 0f..30f, format = { "${it.toInt()}%" },
        onChange = { v -> live { it.copy(chromatic = v / 100f) } }, onEnd = { vm.endLive() },
    )
}
