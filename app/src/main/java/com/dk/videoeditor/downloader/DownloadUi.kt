package com.dk.videoeditor.downloader

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dk.videoeditor.ui.theme.DkColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/** Video info lookups are kept for a few minutes, so reopening the same link is instant. */
object InfoCache {
    private val map = LinkedHashMap<String, Pair<Long, MediaInfo>>()
    fun get(url: String): MediaInfo? = synchronized(map) { map[url]?.takeIf { System.currentTimeMillis() - it.first < 10 * 60_000 }?.second }
    fun put(url: String, i: MediaInfo) = synchronized(map) { map[url] = System.currentTimeMillis() to i; if (map.size > 20) map.remove(map.keys.first()) }
}

suspend fun fetchInfo(c: Context, url: String, onEngine: (Float, String) -> Unit): Result<MediaInfo> = withContext(Dispatchers.IO) {
    InfoCache.get(url)?.let { return@withContext Result.success(it) }
    if (!YtDlp.ensure(c, onEngine)) return@withContext Result.failure(IllegalStateException(YtDlp.lastError ?: "डाउनलोड इंजन तैयार नहीं हुआ"))
    fun once(): Result<MediaInfo> {
        val r = YtDlp.run(c, listOf("-J", "--no-playlist", "--no-warnings", url))
        if (r.exit != 0 || r.out.isBlank()) return Result.failure(IllegalStateException(YtDlp.friendlyError(r.err)))
        return runCatching { MediaParser.parse(r.out, url) }
    }
    var res = once()
    if (res.isFailure) {
        // the site may have changed: update yt-dlp and try once more
        if (runCatching { YtDlp.installYtDlp(c, force = false) }.getOrDefault(false)) res = once()
    }
    res.onSuccess { InfoCache.put(url, it) }
}

suspend fun loadThumb(url: String?): Bitmap? = if (url == null) null else withContext(Dispatchers.IO) {
    runCatching {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 10_000; conn.readTimeout = 15_000
        conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) DK-Video-Editor")
        try {
            val bytes = conn.inputStream.use { it.readBytes() }
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
            var s = 1
            while (o.outWidth / (s * 2) >= 640) s *= 2
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = s })
        } finally { conn.disconnect() }
    }.getOrNull()
}

/**
 * The format picker: thumbnail + title, then every real quality (8K/4K/…/360p) and audio options.
 * Tap one and the download starts in the background right away.
 */
@Composable
fun DownloadPicker(url: String, onClose: () -> Unit, onStarted: (DlJob) -> Unit, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    var info by remember(url) { mutableStateOf<MediaInfo?>(InfoCache.get(url)) }
    var error by remember(url) { mutableStateOf<String?>(null) }
    var engine by remember(url) { mutableStateOf<Pair<Float, String>?>(null) }
    var thumb by remember(url) { mutableStateOf<Bitmap?>(null) }
    var attempt by remember(url) { mutableIntStateOf(0) }
    LaunchedEffect(url, attempt) {
        if (info != null) return@LaunchedEffect
        error = null
        val r = fetchInfo(ctx, url) { p, s -> engine = p to s }
        engine = null
        r.onSuccess { info = it }.onFailure { error = it.message ?: "जानकारी नहीं मिली" }
    }
    LaunchedEffect(info?.thumbnail) { thumb = loadThumb(info?.thumbnail) }
    val choices = remember(info) { info?.let { MediaParser.choices(it, android.os.Build.VERSION.SDK_INT) }.orEmpty() }

    Column(modifier.clip(RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)).background(DkColors.Panel).padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Download, null, tint = DkColors.Yellow, modifier = Modifier.size(24.dp))
            Spacer(Modifier.width(8.dp))
            Text("DK वीडियो डाउनलोडर", color = DkColors.Text, fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.weight(1f))
            IconButton(onClick = onClose) { Icon(Icons.Default.Close, "बंद करें", tint = DkColors.TextDim) }
        }
        Text(url, color = DkColors.TextDim, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(10.dp))
        val i = info
        when {
            error != null -> {
                Text(error!!, color = DkColors.Danger, fontSize = 14.sp)
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(onClick = { attempt++ }, colors = ButtonDefaults.buttonColors(containerColor = DkColors.Yellow, contentColor = Color.Black)) { Text("फिर कोशिश करें") }
                    OutlinedButton(onClick = onClose) { Text("बंद करें", color = DkColors.Text) }
                }
            }
            i == null -> {
                val e = engine
                Column(Modifier.fillMaxWidth().padding(vertical = 18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    if (e != null && e.first < 1f) {
                        LinearProgressIndicator(progress = { e.first }, modifier = Modifier.fillMaxWidth(), color = DkColors.Yellow, trackColor = DkColors.Panel3)
                        Spacer(Modifier.height(8.dp))
                        Text(e.second + " ${(e.first * 100).toInt()}%", color = DkColors.Text, fontSize = 13.sp)
                        Text("सिर्फ़ पहली बार (~${YtDlp.DOWNLOAD_MB} MB), फिर हमेशा तुरंत खुलेगा", color = DkColors.TextDim, fontSize = 12.sp)
                    } else {
                        CircularProgressIndicator(color = DkColors.Yellow)
                        Spacer(Modifier.height(10.dp))
                        Text("वीडियो की जानकारी ली जा रही है…", color = DkColors.Text, fontSize = 13.sp)
                    }
                }
            }
            else -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(width = 120.dp, height = 68.dp).clip(RoundedCornerShape(10.dp)).background(DkColors.Panel3), contentAlignment = Alignment.Center) {
                        val t = thumb
                        if (t != null) Image(t.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                        else Icon(Icons.Default.Movie, null, tint = DkColors.TextDim)
                    }
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(i.title, color = DkColors.Text, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        val sub = listOfNotNull(i.site, i.uploader, if (i.durationSec > 0) com.dk.videoeditor.ui.formatTime((i.durationSec * 1000).toLong()) else null).joinToString(" · ")
                        Text(sub, color = DkColors.TextDim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                Spacer(Modifier.height(12.dp))
                if (choices.isEmpty()) Text("इस लिंक में डाउनलोड करने लायक वीडियो नहीं मिला।", color = DkColors.TextDim)
                LazyColumn(Modifier.heightIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val video = choices.filter { !it.audioOnly }
                    val audio = choices.filter { it.audioOnly }
                    if (video.isNotEmpty()) item { Section("वीडियो (ऑडियो के साथ)") }
                    items(video, key = { it.key }) { ch -> ChoiceRow(ch, best = ch == video.first()) { onStarted(Downloads.enqueue(ctx, i, ch)) } }
                    if (audio.isNotEmpty()) item { Section("सिर्फ़ ऑडियो") }
                    items(audio, key = { it.key }) { ch -> ChoiceRow(ch, best = false) { onStarted(Downloads.enqueue(ctx, i, ch)) } }
                }
                Spacer(Modifier.height(6.dp))
                Text("डाउनलोड बैकग्राउंड में चलेगा: ऐप बंद करें या फ़ोन लॉक करें, रुकेगा नहीं।", color = DkColors.TextDim, fontSize = 11.sp)
            }
        }
    }
}

@Composable
private fun Section(t: String) = Text(t, color = DkColors.TextDim, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 4.dp))

@Composable
private fun ChoiceRow(ch: DlChoice, best: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(DkColors.Panel2)
            .then(if (best) Modifier.border(1.5.dp, DkColors.Yellow, RoundedCornerShape(12.dp)) else Modifier)
            .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(if (ch.audioOnly) Icons.Default.MusicNote else Icons.Default.Movie, null, tint = if (best) DkColors.Yellow else DkColors.Text, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(ch.label, color = DkColors.Text, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                if (best) {
                    Spacer(Modifier.width(6.dp))
                    Text("बेस्ट", color = Color.Black, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(DkColors.Yellow).padding(horizontal = 5.dp, vertical = 1.dp))
                }
            }
            Text(ch.detail, color = DkColors.TextDim, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        val size = MediaParser.humanSize(ch.sizeBytes)
        if (size.isNotEmpty()) Text("~$size", color = DkColors.TextDim, fontSize = 12.sp)
        Spacer(Modifier.width(8.dp))
        Icon(Icons.Default.Download, "डाउनलोड", tint = DkColors.Yellow, modifier = Modifier.size(22.dp))
    }
}

/** List of downloads with progress, cancel, retry, open and "edit in DK". */
@Composable
fun DownloadList(onEdit: (android.net.Uri) -> Unit, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    LaunchedEffect(Unit) { Downloads.load(ctx) }
    val jobs by Downloads.jobs.collectAsState()
    if (jobs.isEmpty()) {
        Text("अभी कोई डाउनलोड नहीं। Instagram, YouTube, Facebook या किसी भी ऐप में वीडियो पर Share दबाएँ और DK Video Editor चुनें, या लिंक कॉपी करके यहाँ पेस्ट करें।",
            color = DkColors.TextDim, fontSize = 13.sp, modifier = modifier.padding(top = 20.dp))
        return
    }
    LazyColumn(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        items(jobs, key = { it.id }) { j -> JobRow(j, onEdit) }
        if (jobs.any { !it.active }) item {
            TextButton(onClick = { Downloads.clearFinished(ctx) }) { Text("पूरे हुए हटाएँ", color = DkColors.TextDim) }
        }
    }
}

@Composable
private fun JobRow(j: DlJob, onEdit: (android.net.Uri) -> Unit) {
    val ctx = LocalContext.current
    var thumb by remember(j.thumbnail) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(j.thumbnail) { thumb = loadThumb(j.thumbnail) }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(DkColors.Panel).padding(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(width = 84.dp, height = 48.dp).clip(RoundedCornerShape(8.dp)).background(DkColors.Panel3), contentAlignment = Alignment.Center) {
                val t = thumb
                if (t != null) Image(t.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                else Icon(if (j.choice.audioOnly) Icons.Default.MusicNote else Icons.Default.Movie, null, tint = DkColors.TextDim)
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(j.title, color = DkColors.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(j.choice.label.substringBefore(" ·") + " · " + (j.site ?: ""), color = DkColors.TextDim, fontSize = 11.sp, maxLines = 1)
            }
        }
        Spacer(Modifier.height(6.dp))
        when (j.state) {
            DlJob.State.QUEUED, DlJob.State.RUNNING -> {
                if (j.progress > 0f) LinearProgressIndicator(progress = { j.progress }, modifier = Modifier.fillMaxWidth(), color = DkColors.Yellow, trackColor = DkColors.Panel3)
                else LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = DkColors.Yellow, trackColor = DkColors.Panel3)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${(j.progress * 100).toInt()}% · ${j.status}", color = DkColors.TextDim, fontSize = 11.sp, modifier = Modifier.weight(1f), maxLines = 2)
                    TextButton(onClick = { Downloads.cancel(ctx, j.id) }) { Text("रोकें", color = DkColors.Danger) }
                }
            }
            DlJob.State.DONE -> Row(verticalAlignment = Alignment.CenterVertically) {
                Text("✓ सेव हो गया · ${if (j.choice.audioOnly) "Music" else "Movies"}/DK Downloads", color = DkColors.TextDim, fontSize = 11.sp, modifier = Modifier.weight(1f))
                val uri = j.outUri?.let { android.net.Uri.parse(it) }
                if (uri != null) {
                    TextButton(onClick = {
                        runCatching {
                            ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW).setDataAndType(uri, if (j.choice.audioOnly) "audio/*" else "video/*")
                                .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION))
                        }
                    }) { Text("देखें", color = DkColors.Text) }
                    if (!j.choice.audioOnly) TextButton(onClick = { onEdit(uri) }) { Text("एडिट", color = DkColors.Yellow) }
                }
            }
            DlJob.State.FAILED, DlJob.State.CANCELLED -> Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (j.state == DlJob.State.FAILED) (j.error ?: "डाउनलोड नहीं हुआ") else "रोक दिया गया", color = if (j.state == DlJob.State.FAILED) DkColors.Danger else DkColors.TextDim, fontSize = 11.sp, modifier = Modifier.weight(1f), maxLines = 3)
                TextButton(onClick = { Downloads.retry(ctx, j.id) }) { Text("फिर से", color = DkColors.Yellow) }
                TextButton(onClick = { Downloads.remove(ctx, j.id) }) { Text("हटाएँ", color = DkColors.TextDim) }
            }
        }
    }
}
