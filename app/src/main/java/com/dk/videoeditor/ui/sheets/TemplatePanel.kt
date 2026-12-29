package com.dk.videoeditor.ui.sheets

import com.dk.videoeditor.ui.isCompactWidth
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle as ComposeTextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dk.videoeditor.editor.EDIT_TEMPLATES
import com.dk.videoeditor.editor.EditTemplate
import com.dk.videoeditor.editor.EditorViewModel
import com.dk.videoeditor.editor.TEMPLATE_CATEGORIES
import com.dk.videoeditor.editor.TemplateEngine
import com.dk.videoeditor.engine.opengl.FilterPresets
import com.dk.videoeditor.engine.render.FontLibrary
import com.dk.videoeditor.engine.render.TextRenderer
import com.dk.videoeditor.model.TextItem
import com.dk.videoeditor.ui.Chip
import com.dk.videoeditor.ui.ChipRow
import com.dk.videoeditor.ui.ToggleRow
import com.dk.videoeditor.ui.ToolPanel
import com.dk.videoeditor.ui.MiniSwitch
import com.dk.videoeditor.ui.MiniChip
import com.dk.videoeditor.ui.MiniChipRow
import com.dk.videoeditor.ui.MiniActionRow
import androidx.compose.foundation.lazy.grid.GridItemSpan
import com.dk.videoeditor.ui.filterPreviewColorFilter
import com.dk.videoeditor.ui.theme.DkColors

/** Category the panel opens on (screenshot tests). */
val LocalTemplateCategory = androidx.compose.runtime.staticCompositionLocalOf<String?> { null }

/** One-tap edit templates: the whole video edited in one tap (Hindi). */
@Composable
fun TemplatePanel(vm: EditorViewModel, onDone: () -> Unit) {
    val ctx = LocalContext.current
    val renderer = remember { TextRenderer(ctx.applicationContext) }
    LaunchedEffect(Unit) { FontLibrary.init(ctx) }
    LaunchedEffect(Unit) { com.dk.videoeditor.editor.CloudTemplates.init(ctx.applicationContext) }
    val cloud by com.dk.videoeditor.editor.CloudTemplates.templates.collectAsState()
    val cloudCats by com.dk.videoeditor.editor.CloudTemplates.categories.collectAsState()
    DisposableEffect(Unit) { onDispose { vm.endTemplateSession() } }
    val startCat = LocalTemplateCategory.current
    var cat by remember { mutableStateOf(startCat ?: TEMPLATE_CATEGORIES.first()) }
    val first = vm.project.clips.getOrNull(vm.project.clipAt(vm.playhead)?.first ?: 0)
    val frame by produceState<ImageBitmap?>(null, first?.id) {
        value = first?.let { c -> runCatching { vm.thumbs.get(c.uri, c.trimStartMs + minOf(800L, c.durationMs / 3), 220)?.asImageBitmap() }.getOrNull() }
    }
    val clock = tileClock()
    val opts = vm.templateOptions
    val current = vm.templateId?.let { TemplateEngine.byId(it) }
    val hasMusic = TemplateEngine.music(vm.project) != null

    val compact = isCompactWidth()
    fun setAutoCut(v: Boolean) { vm.templateOptions = opts.copy(autoCut = v); if (current != null) vm.retuneTemplate(vm.templateOptions) }
    fun setSound(v: Boolean) { vm.templateOptions = opts.copy(sound = v); if (current != null) vm.retuneTemplate(vm.templateOptions) }
    val list = remember(cat, cloud) {
        val all = EDIT_TEMPLATES + cloud
        if (cat == "सभी") all else all.filter { it.category == cat }
    }

    ToolPanel(
        "एक टैप टेम्पलेट", onDone, scroll = false,
        // phone: row 1 = the two switches (no heading)
        phoneBar = {
            MiniSwitch("ऑटो कट", opts.autoCut, ::setAutoCut)
            MiniSwitch("साउंड इफ़ेक्ट", opts.sound, ::setSound)
        },
    ) {
        if (compact) {
            // row 2: categories, then the templates right below (title editing scrolls with the grid)
            MiniChipRow {
                TEMPLATE_CATEGORIES.forEach { c -> MiniChip(c, cat == c) { cat = c } }
                cloudCats.forEach { c -> MiniChip(c, cat == c) { cat = c } }
            }
            LazyVerticalGrid(GridCells.Adaptive(150.dp), Modifier.fillMaxWidth().weight(1f)) {
                if (current != null) item(key = "title", span = { GridItemSpan(maxLineSpan) }) {
                    TitleRow(current, opts.titleText ?: current.titleText) { vm.retuneTemplate(opts.copy(titleText = it)) }
                }
                items(list, key = { it.id }) { t ->
                    TemplateCard(t, frame, t.id == vm.templateId, clock, renderer) { vm.applyTemplate(t) }
                }
            }
            if (current != null) MiniActionRow("टेम्पलेट हटाएँ", onSecondary = { vm.removeTemplate() }, primary = "ठीक है, रखें", onPrimary = onDone)
            return@ToolPanel
        }
        if (current != null) TitleRow(current, opts.titleText ?: current.titleText) { vm.retuneTemplate(opts.copy(titleText = it)) }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { ToggleRow("ऑटो कट (बीट पर)", opts.autoCut, ::setAutoCut) }
            Spacer(Modifier.width(10.dp))
            Box(Modifier.weight(1f)) { ToggleRow("साउंड इफ़ेक्ट", opts.sound, ::setSound) }
        }
        ChipRow {
            TEMPLATE_CATEGORIES.forEach { c -> Chip(c, cat == c, false) { cat = c } }
            // Pro Template Factory (downloaded from the DK repo, 500 templates in 10 sections)
            cloudCats.forEach { c -> Chip(c, cat == c, false) { cat = c } }
        }
        Text("${list.size} टेम्पलेट" + if (current != null) "  ·  लगा है: ${current.name}" else "", color = DkColors.TextDim, fontSize = 11.sp, modifier = Modifier.padding(bottom = 4.dp))
        LazyVerticalGrid(GridCells.Adaptive(150.dp), Modifier.fillMaxWidth().weight(1f)) {
            items(list, key = { it.id }) { t ->
                TemplateCard(t, frame, t.id == vm.templateId, clock, renderer) { vm.applyTemplate(t) }
            }
        }
        if (current != null) {
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    Modifier.weight(1f).height(42.dp).clip(RoundedCornerShape(12.dp)).background(DkColors.Panel2).clickable { vm.removeTemplate() },
                    contentAlignment = Alignment.Center,
                ) { Text("टेम्पलेट हटाएँ", color = DkColors.Text, fontSize = 14.sp) }
                Box(
                    Modifier.weight(1f).height(42.dp).clip(RoundedCornerShape(12.dp)).background(DkColors.Yellow).clickable(onClick = onDone),
                    contentAlignment = Alignment.Center,
                ) { Text("ठीक है, रखें", color = Color.Black, fontSize = 14.sp, fontWeight = FontWeight.Bold) }
            }
        }
    }
}

@Composable
private fun TitleRow(t: EditTemplate, text: String, onSet: (String) -> Unit) {
    var v by remember(t.id) { mutableStateOf(text) }
    val fm = LocalFocusManager.current
    Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("टाइटल:", color = DkColors.Text, fontSize = 13.sp, modifier = Modifier.padding(end = 8.dp))
        BasicTextField(
            v, { v = it.take(40) }, singleLine = true,
            textStyle = ComposeTextStyle(color = DkColors.Text, fontSize = 14.sp),
            cursorBrush = SolidColor(DkColors.Yellow),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { onSet(v); fm.clearFocus() }),
            modifier = Modifier.weight(1f).background(DkColors.Panel2, RoundedCornerShape(8.dp)).padding(horizontal = 10.dp, vertical = 8.dp),
        )
        Box(
            Modifier.padding(start = 8.dp).clip(RoundedCornerShape(8.dp)).background(DkColors.Panel3).clickable { onSet(v); fm.clearFocus() }.padding(horizontal = 12.dp, vertical = 8.dp),
        ) { Text("बदलें", color = DkColors.Yellow, fontSize = 13.sp) }
    }
}

/** Card: the user's own frame with the template colour + the live animated title. */
@Composable
private fun TemplateCard(t: EditTemplate, frame: ImageBitmap?, selected: Boolean, clock: State<Float>, renderer: TextRenderer, onClick: () -> Unit) {
    val style = remember(t.id) { TemplateEngine.titleStyle(t.title)?.let { st -> t.fontId?.let { st.copy(fontId = it) } ?: st } }
    val installed by FontLibrary.installed.collectAsState()
    LaunchedEffect(style?.fontId) { style?.fontId?.let { FontLibrary.ensure(listOf(it)) } }
    val item = remember(t.id, installed.contains(style?.fontId)) {
        style?.let { TextItem(text = t.titleText.ifBlank { t.name }, startMs = 0, durationMs = 3600, style = it.copy(sizeSp = 40f)) }
    }
    val cf = remember(t.filter) { filterPreviewColorFilter(FilterPresets.byId(t.filter).grade) }
    val accent = Color(t.accent)
    Column(
        Modifier.padding(4.dp).clip(RoundedCornerShape(12.dp))
            .border(2.dp, if (selected) DkColors.Yellow else Color.Transparent, RoundedCornerShape(12.dp))
            .background(DkColors.Panel2).clickable(onClick = onClick),
    ) {
        Box(Modifier.fillMaxWidth().height(96.dp)) {
            // the card shows the real colour the video gets: the film LUT if this template has one, else the boosted filter
            val byFilter = com.dk.videoeditor.ui.rememberGraded(frame, FilterPresets.byId(t.filter).grade)
            val byLut by produceState<ImageBitmap?>(null, t.lut, frame) {
                value = t.lut?.let { id -> frame?.let { f -> com.dk.videoeditor.engine.lut.LutLibrary.preview(id)?.let { lut ->
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                        runCatching { lut.applyTo(f.asAndroidBitmap()).asImageBitmap() }.getOrNull()
                    } } } }
            }
            // cartoon / art looks: the real effect preview (a frame of the effect's preview sprite)
            val byFx by produceState<ImageBitmap?>(null, t.id) {
                value = if (!t.cardFx || t.wholeFx == null) null else runCatching {
                    com.dk.videoeditor.engine.effects.EffectLibrary.preview(t.wholeFx)?.let { b ->
                        val fw = b.width / 4
                        if (fw <= 0 || b.height <= 0) null
                        else android.graphics.Bitmap.createBitmap(b, fw, 0, fw, minOf(fw, b.height)).asImageBitmap()
                    }
                }.getOrNull()
            }
            val shown = byFx ?: byLut ?: byFilter
            if (shown != null) Image(shown, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            else if (frame != null) Image(frame, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, colorFilter = cf)
            else Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(accent.copy(alpha = 0.45f), Color(0xFF0B0B0D)))))
            // cinematic bars for the letterbox templates
            if (t.wholeFx == "cinematic_bars" || t.wholeFx == "cinemascope") {
                Box(Modifier.fillMaxWidth().height(10.dp).background(Color.Black).align(Alignment.TopCenter))
                Box(Modifier.fillMaxWidth().height(10.dp).background(Color.Black).align(Alignment.BottomCenter))
            }
            if (item != null) Canvas(Modifier.fillMaxSize()) {
                drawIntoCanvas { renderer.draw(it.nativeCanvas, item, clock.value.toLong(), size.width.toInt(), size.height.toInt()) }
            }
            if (selected) Box(
                Modifier.align(Alignment.TopEnd).padding(5.dp).clip(RoundedCornerShape(6.dp)).background(DkColors.Yellow).padding(horizontal = 6.dp, vertical = 2.dp),
            ) { Text("लगा है", color = Color.Black, fontSize = 10.sp, fontWeight = FontWeight.Bold) }
        }
        Column(Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
            Text(t.name, color = if (selected) DkColors.Yellow else DkColors.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(t.desc, color = DkColors.TextDim, fontSize = 10.sp, lineHeight = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Row(Modifier.padding(top = 4.dp)) {
                t.tags.take(3).forEach { tag ->
                    Text(tag, color = accent, fontSize = 9.sp, modifier = Modifier.padding(end = 4.dp).border(1.dp, accent.copy(alpha = 0.6f), RoundedCornerShape(5.dp)).padding(horizontal = 4.dp, vertical = 1.dp))
                }
            }
        }
    }
}
