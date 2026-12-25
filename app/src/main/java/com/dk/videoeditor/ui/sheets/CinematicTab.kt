package com.dk.videoeditor.ui.sheets

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dk.videoeditor.engine.render.FontLibrary
import com.dk.videoeditor.engine.render.TextRenderer
import com.dk.videoeditor.model.TextItem
import com.dk.videoeditor.model.TextLight
import com.dk.videoeditor.model.TextStyle
import com.dk.videoeditor.ui.Chip
import com.dk.videoeditor.ui.ChipRow
import com.dk.videoeditor.ui.ColorDot
import com.dk.videoeditor.ui.DkSlider
import com.dk.videoeditor.ui.theme.DkColors

private const val TILE_LOOP_MS = 3600f

/** Shared animation clock for the live tiles (fixed in screenshot tests). */
@Composable
internal fun tileClock(): State<Float> {
    val fixed = LocalTextAnimClock.current
    return if (fixed != null) remember { mutableFloatStateOf(1500f) }
    else rememberInfiniteTransition(label = "cine").animateFloat(0f, TILE_LOOP_MS, infiniteRepeatable(tween(TILE_LOOP_MS.toInt(), easing = LinearEasing)), label = "t")
}

/** Tile that plays the real text renderer (same drawing as preview and export). */
@Composable
private fun RenderTile(label: String, style: TextStyle, selected: Boolean, clock: State<Float>, renderer: TextRenderer, word: String = "Title", onClick: () -> Unit) {
    val installed by FontLibrary.installed.collectAsState()
    LaunchedEffect(style.fontId) { FontLibrary.ensure(listOf(style.fontId)) }
    val item = remember(style, installed.contains(style.fontId)) { TextItem(text = word, startMs = 0, durationMs = TILE_LOOP_MS.toLong(), style = style.copy(sizeSp = 58f)) }
    Column(
        Modifier.padding(3.dp).clip(RoundedCornerShape(10.dp))
            .border(2.dp, if (selected) DkColors.Yellow else Color.Transparent, RoundedCornerShape(10.dp))
            .background(Color(0xFF0B0B0D)).clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Canvas(
            Modifier.fillMaxWidth().height(66.dp)
                .background(Brush.verticalGradient(listOf(Color(0xFF1B1D24), Color(0xFF07080A)))),
        ) {
            val t = clock.value.toLong()
            drawIntoCanvas { renderer.draw(it.nativeCanvas, item, t, size.width.toInt(), size.height.toInt()) }
        }
        Text(label, color = if (selected) DkColors.Yellow else DkColors.TextDim, fontSize = 10.sp, maxLines = 1,
            overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp))
    }
}

/** "Cinematic" tab: 160 light + motion titles in categories, plus the classic looks. */
@Composable
internal fun CinematicTab(st: TextStyle, onPick: (CinematicPreset) -> Unit, onClassic: (TextPreset) -> Unit) {
    val ctx = LocalContext.current
    val renderer = remember { TextRenderer(ctx.applicationContext) }
    LaunchedEffect(Unit) { FontLibrary.init(ctx) }
    var cat by remember { mutableStateOf(CINEMATIC_CATEGORIES.first()) }
    val clock = tileClock()
    Column(Modifier.fillMaxSize()) {
        HindiInfo("एक टैप में फ़िल्मी टाइटल: हर स्टाइल में अलग रोशनी (लाइट स्वीप, लेंस फ्लेयर, स्पॉटलाइट, नियॉन, किरणें) और अलग एनिमेशन है। ऊपर ↕ बटन से पूरी स्क्रीन पर खोलें। रोशनी का रंग 'Animation › रोशनी' में बदलें।")
        ChipRow { CINEMATIC_CATEGORIES.forEach { c -> Chip(c, cat == c) { cat = c } } }
        val list = remember(cat) { if (cat == "सभी") CINEMATIC_PRESETS else CINEMATIC_PRESETS.filter { it.category == cat } }
        LazyVerticalGrid(GridCells.Adaptive(108.dp), Modifier.fillMaxWidth().weight(1f)) {
            if (cat != "क्लासिक") items(list, key = { it.id }) { p ->
                val look = remember(p.id) { p.style(TextStyle()) }
                val sel = st.fontId == look.fontId && st.light == look.light && st.inMotion == look.inMotion && st.bg == look.bg
                RenderTile(p.name, look, sel, clock, renderer) { onPick(p) }
            }
            if (cat == "क्लासिक" || cat == "सभी") items(TEXT_PRESETS, key = { "classic_" + it.name }) { p ->
                val look = remember(p.name) { p.apply(TextStyle()) }
                val sel = st.light == TextLight.NONE && st.fontId == look.fontId && st.bg == look.bg && st.inMotion == look.inMotion
                RenderTile(p.name, look, sel, clock, renderer) { onClassic(p) }
            }
        }
    }
}

private val LIGHT_COLORS = listOf(
    0xFFFFFFFF, 0xFFFFF3D6, 0xFFFFE08A, 0xFFFFB347, 0xFFFF6B3D, 0xFFFF3FA4, 0xFFB388FF,
    0xFF7C4DFF, 0xFF4FC3FF, 0xFF00E5FF, 0xFF7FF6FF, 0xFF39FF14, 0xFFB6FF3B, 0xFFFF1A1A,
).map { it.toInt() }

/** Animation › Light: pick a light animation, its colour and speed. */
@Composable
internal fun LightTab(st: TextStyle, set: (TextStyle) -> Unit, live: ((TextStyle) -> TextStyle) -> Unit, end: () -> Unit) {
    val ctx = LocalContext.current
    val renderer = remember { TextRenderer(ctx.applicationContext) }
    val clock = tileClock()
    Column(Modifier.fillMaxSize()) {
        HindiInfo("रोशनी वाला एनिमेशन टेक्स्ट पर या उसके पीछे चलता है: स्वीप, चमक, फ्लेयर, स्पॉटलाइट, नियॉन, आग, बिजली वगैरह। नीचे रंग और रफ़्तार बदलें।")
        if (st.light != TextLight.NONE) {
            ChipRow { LIGHT_COLORS.forEach { c -> ColorDot(Color(c), st.lightColor == c, 26) { set(st.copy(lightColor = c)) } } }
            DkSlider("रफ़्तार / Speed", st.lightSpeed * 100f, 20f..300f, format = { "${it.toInt()}%" }, onChange = { v -> live { it.copy(lightSpeed = v / 100f) } }, onEnd = end)
        }
        LazyVerticalGrid(GridCells.Adaptive(100.dp), Modifier.fillMaxWidth().weight(1f)) {
            items(TextLight.entries.toList(), key = { it.name }) { l ->
                val look = remember(l, st.fontId, st.color, st.bg, st.lightColor) { st.copy(light = l, animIn = com.dk.videoeditor.model.TextMotion.NONE, animOut = com.dk.videoeditor.model.TextMotion.NONE, anim = com.dk.videoeditor.model.TextAnim.NONE) }
                RenderTile(l.hi, look, st.light == l, clock, renderer) { set(st.copy(light = l)) }
            }
        }
    }
}
