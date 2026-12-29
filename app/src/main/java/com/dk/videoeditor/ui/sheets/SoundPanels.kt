package com.dk.videoeditor.ui.sheets

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import com.dk.videoeditor.editor.EditorViewModel
import com.dk.videoeditor.engine.audio.SoundInfo
import com.dk.videoeditor.engine.audio.SoundLibrary
import com.dk.videoeditor.engine.media3.AudioOnlyPlayer
import com.dk.videoeditor.ui.*
import com.dk.videoeditor.ui.theme.DkColors
import kotlinx.coroutines.launch

/** "Audio" / Music button: the 4 ways to add sound. */
@Composable
fun AudioAddPanel(pickers: Pickers, open: (Panel) -> Unit, onDone: () -> Unit) {
    ToolPanel("Add audio · ऑडियो जोड़ें", onDone) {
        BigOption(Icons.Default.GraphicEq, "Sound effects · साउंड इफेक्ट", "300 copyright-free SFX: cartoon, whoosh, shaadi, horror…") { open(Panel.SFX) }
        BigOption(Icons.Default.LibraryMusic, "Background music · बैकग्राउंड म्यूज़िक", "220+ copyright-free songs: vlog, fact, cartoon, wedding…") { open(Panel.MUSIC) }
        BigOption(Icons.Default.UploadFile, "Upload file · फ़ाइल अपलोड", "MP3, M4A, WAV, OGG from your phone") { onDone(); pickers.audio() }
        BigOption(Icons.Default.Movie, "Extract from video · वीडियो से ऑडियो", "Take only the sound of any video") { onDone(); pickers.videoForAudio() }
        BigOption(Icons.Default.Mic, "Record voice · आवाज़ रिकॉर्ड", "Voice-over at the playhead") { open(Panel.VOICE) }
    }
}

@Composable
fun SfxPanel(vm: EditorViewModel, pickers: Pickers, open: (Panel) -> Unit, onDone: () -> Unit) =
    SoundBrowser(vm, music = false, onImport = { onDone(); pickers.sfx() }, onBack = { open(Panel.AUDIO_ADD) }, onDone = onDone)

@Composable
fun MusicPanel(vm: EditorViewModel, pickers: Pickers, open: (Panel) -> Unit, onDone: () -> Unit) =
    SoundBrowser(vm, music = true, onImport = { onDone(); pickers.audio() }, onBack = { open(Panel.AUDIO_ADD) }, onDone = onDone)

private const val ALL = "All"

@Composable
private fun SoundBrowser(vm: EditorViewModel, music: Boolean, onImport: () -> Unit, onBack: () -> Unit, onDone: () -> Unit) {
    val ctx = LocalContext.current
    LaunchedEffect(Unit) { SoundLibrary.init(ctx) }
    val catalog by SoundLibrary.catalog.collectAsState()
    val progress by SoundLibrary.progress.collectAsState()
    val scope = rememberCoroutineScope()
    val cats = remember(catalog, music) { listOf(ALL) + (if (music) catalog.musicCategories else catalog.sfxCategories) }
    var cat by rememberSaveable(music) { mutableStateOf(if ("Trending" in cats) "Trending" else ALL) }
    var query by rememberSaveable(music) { mutableStateOf("") }
    val list = remember(catalog, music, cat, query) {
        val src = if (music) catalog.music else catalog.sfx
        val q = query.trim().lowercase()
        src.filter { (cat == ALL || it.inCategory(cat)) && (q.isEmpty() || q in it.name.lowercase() || q in it.cat.lowercase() || q in it.artist.lowercase() || q in SoundLibrary.label(it.cat)) }
    }

    // one small sound-only player for listening before adding
    var playing by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    val player = remember { AudioOnlyPlayer.create(ctx) }
    DisposableEffect(player) {
        val l = object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                loading = state == Player.STATE_BUFFERING
                if (state == Player.STATE_ENDED) playing = null
            }
            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                playing = null; loading = false
                Toast.makeText(ctx, "सुनने के लिए इंटरनेट चाहिए", Toast.LENGTH_SHORT).show()
            }
        }
        player.addListener(l)
        onDispose { player.removeListener(l); player.release() }
    }
    fun toggle(s: SoundInfo) {
        if (playing == s.id) { player.stop(); playing = null; return }
        vm.preview.pause()
        player.setMediaItem(MediaItem.fromUri(SoundLibrary.previewUri(s)))
        player.prepare(); player.play(); playing = s.id
    }
    fun use(s: SoundInfo) {
        if (progress.containsKey(s.id)) return
        player.stop(); playing = null
        scope.launch {
            val f = SoundLibrary.download(ctx, s)
            if (f == null) Toast.makeText(ctx, "डाउनलोड नहीं हुआ: इंटरनेट चाहिए (Internet needed)", Toast.LENGTH_LONG).show()
            else { vm.addLibrarySound(f.absolutePath, s.name, isSfx = !music); onDone() }
        }
    }

    val compact = isCompactWidth()
    var searching by rememberSaveable(music) { mutableStateOf(false) }
    ToolPanel(if (music) "Music · म्यूज़िक" else "Sound FX · साउंड इफेक्ट", onDone, scroll = false,
        leading = {
            if (compact) MiniIconButton(Icons.Default.ArrowBack, "Back", onClick = onBack)
            else IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, "Back", tint = DkColors.Text) }
        },
        // phone: ONE row (back, search icon, + Import, categories, check) that slides sideways
        phoneBar = {
            if (searching) Row(
                Modifier.height(MINI_H).width(170.dp).clip(RoundedCornerShape(16.dp)).background(DkColors.Panel2).padding(start = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.weight(1f)) {
                    if (query.isEmpty()) Text(if (music) "Search music…" else "Search sounds…", color = DkColors.TextDim, fontSize = 11.5.sp, maxLines = 1, softWrap = false)
                    BasicTextField(query, { query = it }, singleLine = true, textStyle = TextStyle(color = DkColors.Text, fontSize = 12.sp), cursorBrush = SolidColor(DkColors.Yellow), modifier = Modifier.fillMaxWidth())
                }
                Box(Modifier.size(MINI_TOUCH).clickable { query = ""; searching = false }, contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.Close, "Close search", tint = DkColors.TextDim, modifier = Modifier.size(16.dp))
                }
            } else MiniIconButton(Icons.Default.Search, "Search") { searching = true }
            MiniChip("Import", false, icon = Icons.Default.Add, onClick = onImport)
            cats.forEach { c -> MiniChip(if (c == ALL) "All" else c, cat == c) { cat = c } }
        },
    ) {
        if (compact) {
            LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                // the count scrolls away with the list
                item(key = "count") {
                    Text("${list.size} ${if (music) "tracks" else "sounds"} · copyright-free", color = DkColors.TextDim, fontSize = 10.sp, maxLines = 1, softWrap = false, modifier = Modifier.padding(start = 4.dp, bottom = 2.dp))
                }
                items(list, key = { it.id }) { s ->
                    val p = progress[s.id]
                    val isPlaying = playing == s.id
                    Row(Modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(8.dp)).background(if (isPlaying) DkColors.Panel2 else DkColors.Panel).clickable { toggle(s) }.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(30.dp).clip(CircleShape).background(DkColors.Panel2), contentAlignment = Alignment.Center) {
                            if (isPlaying && loading) CircularProgressIndicator(Modifier.size(15.dp), color = DkColors.Yellow, strokeWidth = 2.dp)
                            else Icon(if (isPlaying) Icons.Default.Stop else Icons.Default.PlayArrow, if (isPlaying) "Stop" else "Listen", tint = DkColors.Yellow, modifier = Modifier.size(18.dp))
                        }
                        Spacer(Modifier.width(8.dp))
                        Column(Modifier.weight(1f)) {
                            Text(s.name, color = DkColors.Text, fontSize = 12.sp, lineHeight = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val sub = listOfNotNull(formatTime(s.durMs), s.artist.takeIf { it.isNotEmpty() }, SoundLibrary.label(s.cat), if (SoundLibrary.localFile(s) != null) "✓ saved" else null)
                            Text(sub.joinToString(" · "), color = DkColors.TextDim, fontSize = 10.sp, lineHeight = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (p != null) Box(Modifier.size(width = 52.dp, height = 40.dp), contentAlignment = Alignment.Center) {
                            if (p > 0f) CircularProgressIndicator(progress = { p }, modifier = Modifier.size(18.dp), color = DkColors.Yellow, strokeWidth = 2.dp)
                            else CircularProgressIndicator(Modifier.size(18.dp), color = DkColors.Yellow, strokeWidth = 2.dp)
                        } else Box(Modifier.height(40.dp).clickable { use(s) }.padding(horizontal = 2.dp), contentAlignment = Alignment.Center) {
                            Box(Modifier.height(26.dp).clip(RoundedCornerShape(13.dp)).background(DkColors.Yellow).padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
                                Text("Use", color = DkColors.Bg, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                            }
                        }
                    }
                }
                if (list.isEmpty()) item { Text("कुछ नहीं मिला · Nothing found", color = DkColors.TextDim, fontSize = 12.sp, modifier = Modifier.padding(16.dp)) }
            }
            return@ToolPanel
        }
        // search
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(DkColors.Panel2).padding(horizontal = 12.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Search, null, tint = DkColors.TextDim, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Box(Modifier.weight(1f)) {
                if (query.isEmpty()) Text(if (music) "Search music… (wedding, fact, lofi)" else "Search sounds… (whoosh, dhol, boing)", color = DkColors.TextDim, fontSize = 13.sp)
                BasicTextField(query, { query = it }, singleLine = true, textStyle = TextStyle(color = DkColors.Text, fontSize = 13.sp), cursorBrush = SolidColor(DkColors.Yellow), modifier = Modifier.fillMaxWidth())
            }
            if (query.isNotEmpty()) Icon(Icons.Default.Close, "Clear", tint = DkColors.TextDim, modifier = Modifier.size(18.dp).clickable { query = "" })
        }
        Spacer(Modifier.height(6.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            item { Chip("+ Import", false, onClick = onImport) }
            items(cats, key = { it }) { c -> Chip(if (c == ALL) "All · सभी" else "$c · ${SoundLibrary.label(c)}", cat == c) { cat = c } }
        }
        Spacer(Modifier.height(4.dp))
        Text("${list.size} ${if (music) "tracks" else "sounds"} · 100% copyright-free (CC0 / Public Domain)", color = DkColors.TextDim, fontSize = 11.sp)
        LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
            items(list, key = { it.id }) { s ->
                val p = progress[s.id]
                val isPlaying = playing == s.id
                Row(Modifier.fillMaxWidth().padding(vertical = 3.dp).clip(RoundedCornerShape(10.dp)).background(if (isPlaying) DkColors.Panel2 else DkColors.Panel).clickable { toggle(s) }.padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(36.dp).clip(CircleShape).background(DkColors.Panel2), contentAlignment = Alignment.Center) {
                        if (isPlaying && loading) CircularProgressIndicator(Modifier.size(18.dp), color = DkColors.Yellow, strokeWidth = 2.dp)
                        else Icon(if (isPlaying) Icons.Default.Stop else Icons.Default.PlayArrow, if (isPlaying) "Stop" else "Listen", tint = DkColors.Yellow)
                    }
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(s.name, color = DkColors.Text, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val sub = listOfNotNull(formatTime(s.durMs), s.artist.takeIf { it.isNotEmpty() }, SoundLibrary.label(s.cat), if (SoundLibrary.localFile(s) != null) "✓ saved" else null)
                        Text(sub.joinToString(" · "), color = DkColors.TextDim, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (p != null) Box(Modifier.size(width = 64.dp, height = 32.dp), contentAlignment = Alignment.Center) {
                        if (p > 0f) CircularProgressIndicator(progress = { p }, modifier = Modifier.size(22.dp), color = DkColors.Yellow, strokeWidth = 2.5.dp)
                        else CircularProgressIndicator(Modifier.size(22.dp), color = DkColors.Yellow, strokeWidth = 2.5.dp)
                    } else Box(Modifier.clip(RoundedCornerShape(16.dp)).background(DkColors.Yellow).clickable { use(s) }.padding(horizontal = 14.dp, vertical = 7.dp)) {
                        Text("Use", color = DkColors.Bg, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
            if (list.isEmpty()) item { Text("कुछ नहीं मिला · Nothing found", color = DkColors.TextDim, modifier = Modifier.padding(20.dp)) }
        }
    }
}
