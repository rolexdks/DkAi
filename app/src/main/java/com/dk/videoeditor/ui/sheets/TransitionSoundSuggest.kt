package com.dk.videoeditor.ui.sheets

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import com.dk.videoeditor.editor.EditorViewModel
import com.dk.videoeditor.engine.audio.SoundInfo
import com.dk.videoeditor.engine.audio.SoundLibrary
import com.dk.videoeditor.engine.audio.TransitionSounds
import com.dk.videoeditor.engine.media3.AudioOnlyPlayer
import com.dk.videoeditor.model.TransitionType
import com.dk.videoeditor.ui.theme.DkColors
import kotlinx.coroutines.launch

/**
 * Small "sound suggestion" button for the transition at cut [i]. Closed it is one pill; tapped it opens a
 * compact card (never full screen) with matching sound effects and background music: ▶ listens, + adds.
 * Nothing is added unless the user taps +.
 */
@Composable
fun TransitionSoundSuggest(vm: EditorViewModel, i: Int, type: TransitionType) {
    if (type == TransitionType.NONE) return
    val ctx = LocalContext.current
    LaunchedEffect(Unit) { SoundLibrary.init(ctx) }
    val catalog by SoundLibrary.catalog.collectAsState()
    val progress by SoundLibrary.progress.collectAsState()
    var open by remember { mutableStateOf(false) }
    val sfx = remember(catalog, type) { TransitionSounds.sfxFor(catalog, type) }
    val music = remember(catalog, type, vm.project.id) {
        TransitionSounds.musicFor(catalog, type, vm.project.durationMs, vm.project.id.hashCode())
    }
    var playing by remember { mutableStateOf<String?>(null) }
    var buffering by remember { mutableStateOf(false) }
    val added = remember { mutableStateMapOf<String, Boolean>() }
    val player = remember { AudioOnlyPlayer.create(ctx) }
    DisposableEffect(player) {
        val l = object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                buffering = state == Player.STATE_BUFFERING
                if (state == Player.STATE_ENDED) playing = null
            }
            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                playing = null; buffering = false
                Toast.makeText(ctx, "सुनने के लिए इंटरनेट चाहिए", Toast.LENGTH_SHORT).show()
            }
        }
        player.addListener(l)
        onDispose { player.removeListener(l); player.release() }
    }
    LaunchedEffect(open, type) { if (!open) { player.stop(); playing = null } }
    val scope = rememberCoroutineScope()
    fun toggle(s: SoundInfo) {
        if (playing == s.id) { player.stop(); playing = null; return }
        vm.preview.pause()
        player.setMediaItem(MediaItem.fromUri(SoundLibrary.previewUri(s))); player.prepare(); player.play(); playing = s.id
    }
    fun add(s: SoundInfo, isSfx: Boolean) {
        if (progress.containsKey(s.id)) return
        player.stop(); playing = null
        scope.launch {
            val f = SoundLibrary.download(ctx, s)
            if (f == null) { Toast.makeText(ctx, "डाउनलोड नहीं हुआ: इंटरनेट चाहिए", Toast.LENGTH_LONG).show(); return@launch }
            if (isSfx) vm.addLibrarySound(f.absolutePath, s.name, isSfx = true, atMs = vm.project.clipStartMs(i + 1), centerOnAt = true, select = false)
            else vm.addLibrarySound(f.absolutePath, s.name, isSfx = false, atMs = 0, select = false)
            added[s.id] = true
        }
    }

    Column(Modifier.fillMaxWidth().padding(top = 6.dp)) {
        Row(
            Modifier.clip(RoundedCornerShape(16.dp)).background(if (open) DkColors.Panel3 else DkColors.Panel2)
                .border(1.dp, DkColors.Yellow.copy(alpha = 0.6f), RoundedCornerShape(16.dp))
                .clickable { open = !open }.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(if (open) Icons.Default.ExpandLess else Icons.Default.MusicNote, null, tint = DkColors.Yellow, modifier = Modifier.size(16.dp))
            Text(" साउंड सुझाव", color = DkColors.Text, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            if (!open && sfx.isNotEmpty()) Text("  · ${sfx.first().name}", color = DkColors.TextDim, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (!open) return@Column
        Column(Modifier.fillMaxWidth().padding(top = 6.dp).clip(RoundedCornerShape(12.dp)).background(DkColors.Panel2).padding(8.dp)) {
            Text("इस ट्रांज़िशन के साथ साउंड इफेक्ट (कट पर लगेगा)", color = DkColors.TextDim, fontSize = 11.sp)
            SoundRow(sfx, playing, buffering, progress, added, ::toggle) { add(it, true) }
            if (music.isNotEmpty()) {
                Text("बैकग्राउंड म्यूज़िक (वीडियो की शुरुआत से)", color = DkColors.TextDim, fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp))
                SoundRow(music, playing, buffering, progress, added, ::toggle) { add(it, false) }
            }
            Text("▶ सुनें · + जोड़ें — न जोड़ें तो सिर्फ़ ट्रांज़िशन लगेगा", color = DkColors.TextDim, fontSize = 10.sp, modifier = Modifier.padding(top = 4.dp))
        }
    }
}

@Composable
private fun SoundRow(
    list: List<SoundInfo>, playing: String?, buffering: Boolean, progress: Map<String, Float>, added: Map<String, Boolean>,
    onPlay: (SoundInfo) -> Unit, onAdd: (SoundInfo) -> Unit,
) {
    LazyRow(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items(list, key = { it.id }) { s ->
            val isPlaying = playing == s.id
            Row(
                Modifier.widthIn(max = 210.dp).clip(RoundedCornerShape(18.dp)).background(if (isPlaying) DkColors.Panel3 else DkColors.Panel)
                    .padding(start = 4.dp, end = 4.dp, top = 3.dp, bottom = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(28.dp).clip(CircleShape).background(DkColors.Panel2).clickable { onPlay(s) }, contentAlignment = Alignment.Center) {
                    if (isPlaying && buffering) CircularProgressIndicator(Modifier.size(14.dp), color = DkColors.Yellow, strokeWidth = 2.dp)
                    else Icon(if (isPlaying) Icons.Default.Stop else Icons.Default.PlayArrow, if (isPlaying) "Stop" else "Listen", tint = DkColors.Yellow, modifier = Modifier.size(16.dp))
                }
                Text(s.name, color = DkColors.Text, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 6.dp).weight(1f, fill = false))
                val p = progress[s.id]
                Box(Modifier.size(28.dp).clip(CircleShape).background(if (added[s.id] == true) DkColors.Panel3 else DkColors.Yellow).clickable { onAdd(s) }, contentAlignment = Alignment.Center) {
                    when {
                        p != null -> CircularProgressIndicator(Modifier.size(14.dp), color = DkColors.Text, strokeWidth = 2.dp)
                        added[s.id] == true -> Icon(Icons.Default.Check, "Added", tint = DkColors.Yellow, modifier = Modifier.size(16.dp))
                        else -> Icon(Icons.Default.Add, "Add", tint = androidx.compose.ui.graphics.Color.Black, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}
