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
import androidx.compose.material.icons.filled.PlayArrow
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

fun isYouTube(url: String): Boolean {
    val h = runCatching { java.net.URI(url).host?.lowercase() }.getOrNull() ?: return false
    return h.endsWith("youtube.com") || h == "youtu.be" || h.endsWith("youtube-nocookie.com")
}

fun youTubeId(url: String): String? =
    Regex("""(?:v=|youtu\.be/|/shorts/|/embed/|/live/|/v/)([A-Za-z0-9_-]{11})""").find(url)?.groupValues?.get(1)

/** Title + picture shown at once (in ~0.3 s), while the full quality list is still loading. */
data class QuickPreview(val title: String?, val thumbnail: String?)

suspend fun quickPreview(url: String): QuickPreview? = withContext(Dispatchers.IO) {
    runCatching {
        if (isYouTube(url)) {
            val id = youTubeId(url)
            val thumb = id?.let { "https://i.ytimg.com/vi/$it/hqdefault.jpg" }
            val title = runCatching {
                val body = httpText("https://www.youtube.com/oembed?format=json&url=" + java.net.URLEncoder.encode(url, "UTF-8"), 60_000)
                Regex(""""title"\s*:\s*"((?:[^"\\]|\\.)*)"""").find(body)?.groupValues?.get(1)?.let { unescapeJson(it) }
            }.getOrNull()
            QuickPreview(title, thumb)
        } else {
            // og:title / og:image of the page (most sites have them)
            val html = httpText(url, 300_000)
            fun meta(p: String) = Regex("""<meta[^>]+(?:property|name)=["']$p["'][^>]*content=["']([^"']+)["']""", RegexOption.IGNORE_CASE).find(html)?.groupValues?.get(1)
                ?: Regex("""<meta[^>]+content=["']([^"']+)["'][^>]*(?:property|name)=["']$p["']""", RegexOption.IGNORE_CASE).find(html)?.groupValues?.get(1)
            val t = meta("og:title") ?: Regex("""<title[^>]*>([^<]+)</title>""", RegexOption.IGNORE_CASE).find(html)?.groupValues?.get(1)
            QuickPreview(t?.let { android.text.Html.fromHtml(it, 0).toString().trim() }, meta("og:image")?.let { android.text.Html.fromHtml(it, 0).toString() })
        }
    }.getOrNull()
}

private fun unescapeJson(s: String) = runCatching { kotlinx.serialization.json.Json.decodeFromString<String>("\"$s\"") }.getOrDefault(s)

private fun httpText(url: String, max: Int): String {
    val conn = URL(url).openConnection() as HttpURLConnection
    conn.connectTimeout = 6_000; conn.readTimeout = 8_000
    conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Mobile Safari/537.36")
    conn.setRequestProperty("Accept-Language", "hi-IN,hi;q=0.9,en;q=0.8")
    return try {
        conn.inputStream.use { i ->
            val out = java.io.ByteArrayOutputStream(); val b = ByteArray(16 * 1024)
            while (out.size() < max) { val n = i.read(b); if (n < 0) break; out.write(b, 0, n) }
            out.toString("UTF-8")
        }
    } finally { conn.disconnect() }
}

/** yt-dlp with a time limit (a stuck site must not keep the popup waiting). */
private fun runLimited(c: Context, args: List<String>, timeoutMs: Long): YtDlp.Result {
    var proc: Process? = null
    val timer = java.util.Timer(true)
    timer.schedule(object : java.util.TimerTask() { override fun run() { proc?.destroy() } }, timeoutMs)
    return try { YtDlp.run(c, args, onStart = { proc = it }) } finally { timer.cancel() }
}

private val COMMON = listOf("-J", "--no-playlist", "--no-warnings", "--socket-timeout", "15")

/**
 * Full info (every quality). YouTube first uses a fast client that needs no JavaScript
 * (about 2-4x quicker); only if that gives nothing the normal (slower) way is used.
 */
suspend fun fetchInfo(c: Context, url: String, onEngine: (Float, String) -> Unit): Result<MediaInfo> = withContext(Dispatchers.IO) {
    InfoCache.get(url)?.let { return@withContext Result.success(it) }
    if (!YtDlp.ensure(c, onEngine)) return@withContext Result.failure(IllegalStateException(YtDlp.lastError ?: "डाउनलोड इंजन तैयार नहीं हुआ"))
    fun once(fast: Boolean, cookies: Boolean): Result<MediaInfo> {
        val t0 = System.currentTimeMillis()
        val ck = if (cookies) SiteLogin.cookiesFile(c, url) else null
        try {
            val args = COMMON +
                (if (fast) listOf("--extractor-args", "youtube:player_client=visionos;player_skip=webpage,configs") else emptyList()) +
                (if (ck != null) listOf("--cookies", ck.absolutePath) else emptyList()) + url
            val r = runLimited(c, args, if (fast) 25_000 else 90_000)
            android.util.Log.i("DK-ytdlp", "info fast=$fast cookies=${ck != null} exit=${r.exit} ${System.currentTimeMillis() - t0} ms")
            if (r.exit != 0 || r.out.isBlank()) return Result.failure(IllegalStateException(YtDlp.friendlyError(r.err)))
            return runCatching { MediaParser.parse(r.out, url) }
        } finally { ck?.delete() }
    }
    val yt = isYouTube(url)
    val loggedIn = SiteLogin.siteFor(url)?.let { SiteLogin.isLoggedIn(it) } == true
    // YouTube: fast client first (no cookies: a logged-in YouTube is slower). Other sites: use the login if there is one.
    var res = if (yt) once(fast = true, cookies = false).takeIf { r -> (r.getOrNull()?.formats?.count { it.hasVideo } ?: 0) >= 2 } ?: once(false, cookies = false)
        else once(false, cookies = loggedIn)
    if (res.isFailure && yt && loggedIn && res.exceptionOrNull()?.message?.startsWith(SiteLogin.NEEDS_LOGIN) == true) res = once(false, cookies = true)
    if (res.isFailure) {
        val msg = res.exceptionOrNull()?.message.orEmpty()
        // the site may have changed: update yt-dlp and try once more (not for login / unsupported / no internet)
        val worth = !msg.contains("सपोर्टेड नहीं") && !msg.startsWith(SiteLogin.NEEDS_LOGIN) && !msg.contains("इंटरनेट")
        if (worth && runCatching { YtDlp.installYtDlp(c, force = false) }.getOrDefault(false)) res = once(false, cookies = loggedIn)
    }
    res.onSuccess { InfoCache.put(url, it) }
}

/** One YouTube search result. */
data class SearchHit(val url: String, val title: String, val channel: String?, val durationSec: Double, val thumbnail: String?)

/** Typed words (not a link): search YouTube. */
suspend fun searchVideos(c: Context, query: String, onEngine: (Float, String) -> Unit): Result<List<SearchHit>> = withContext(Dispatchers.IO) {
    if (!YtDlp.ensure(c, onEngine)) return@withContext Result.failure(IllegalStateException(YtDlp.lastError ?: "डाउनलोड इंजन तैयार नहीं हुआ"))
    val r = runLimited(c, listOf("-J", "--flat-playlist", "--no-warnings", "--socket-timeout", "15", "ytsearch20:$query"), 40_000)
    if (r.exit != 0 || r.out.isBlank()) return@withContext Result.failure(IllegalStateException(YtDlp.friendlyError(r.err)))
    runCatching {
        val start = r.out.indexOf('{')
        val root = kotlinx.serialization.json.Json.parseToJsonElement(r.out.substring(start)) as kotlinx.serialization.json.JsonObject
        val entries = root["entries"] as? kotlinx.serialization.json.JsonArray ?: return@runCatching emptyList()
        entries.mapNotNull { e ->
            val o = e as? kotlinx.serialization.json.JsonObject ?: return@mapNotNull null
            fun str(k: String) = (o[k] as? kotlinx.serialization.json.JsonPrimitive)?.let { if (it.isString) it.content else null }
            val id = str("id") ?: return@mapNotNull null
            SearchHit(
                url = str("url")?.takeIf { it.startsWith("http") } ?: "https://www.youtube.com/watch?v=$id",
                title = str("title") ?: id,
                channel = str("channel") ?: str("uploader"),
                durationSec = (o["duration"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toDoubleOrNull() ?: 0.0,
                thumbnail = "https://i.ytimg.com/vi/$id/mqdefault.jpg",
            )
        }
    }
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
 * The format picker: picture + title at once, then every real quality (8K/4K/…/360p) and audio with
 * its size. Pick one, see the MB, then "डाउनलोड शुरू करें" (or "देखें" to watch without downloading).
 */
@Composable
fun DownloadPicker(url: String, onClose: () -> Unit, onStarted: (DlJob) -> Unit, modifier: Modifier = Modifier) {
    // video plays only inside its own app (DiskWala…): say so and open that app
    val appOnly = remember(url) { AppOnly.of(url) }
    if (appOnly != null) { AppOnlyCard(appOnly, url, onClose, modifier); return }
    val ctx = LocalContext.current
    var info by remember(url) { mutableStateOf<MediaInfo?>(InfoCache.get(url)) }
    var preview by remember(url) { mutableStateOf<QuickPreview?>(null) }
    var error by remember(url) { mutableStateOf<String?>(null) }
    var engine by remember(url) { mutableStateOf<Pair<Float, String>?>(null) }
    var thumb by remember(url) { mutableStateOf<Bitmap?>(null) }
    var attempt by remember(url) { mutableIntStateOf(0) }
    var selected by remember(url) { mutableStateOf<String?>(null) }
    var seconds by remember(url) { mutableIntStateOf(0) }
    LaunchedEffect(url) { if (info == null) preview = quickPreview(url) }
    LaunchedEffect(url, attempt) {
        if (info != null) return@LaunchedEffect
        error = null
        val r = fetchInfo(ctx, url) { p, s -> engine = p to s }
        engine = null
        r.onSuccess { info = it }.onFailure { error = it.message ?: "जानकारी नहीं मिली" }
    }
    // back from the login / browser: try again by itself
    val owner = androidx.compose.ui.platform.LocalLifecycleOwner.current
    DisposableEffect(owner, url) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e ->
            if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME && error?.startsWith(SiteLogin.NEEDS_LOGIN) == true &&
                SiteLogin.siteFor(url)?.let { SiteLogin.isLoggedIn(it) } == true) attempt++
        }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }
    // a link yt-dlp does not know: open it in the in-app browser straight away (it catches the video)
    LaunchedEffect(error) { if (error?.contains("सपोर्टेड नहीं") == true || error?.contains("सीधे वीडियो नहीं") == true) BrowserActivity.open(ctx, url) }
    LaunchedEffect(url, attempt, info, error) { seconds = 0; while (info == null && error == null) { kotlinx.coroutines.delay(1000); seconds++ } }
    val thumbUrl = info?.thumbnail ?: preview?.thumbnail
    LaunchedEffect(thumbUrl) { if (thumbUrl != null && thumb == null) thumb = loadThumb(thumbUrl) }
    val choices = remember(info) { info?.let { MediaParser.choices(it, android.os.Build.VERSION.SDK_INT) }.orEmpty() }
    // default: the best quality that needs no conversion (fast, plays in the gallery, Instagram-ready)
    LaunchedEffect(choices) { if (selected == null) selected = (choices.firstOrNull { !it.audioOnly && !it.convert } ?: choices.firstOrNull { !it.audioOnly })?.key ?: choices.firstOrNull()?.key }

    Column(modifier.clip(RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)).background(DkColors.Panel).padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            DkDownloaderIcon(Modifier.size(26.dp))
            Spacer(Modifier.width(8.dp))
            Text("DK वीडियो डाउनलोडर", color = DkColors.Text, fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.weight(1f))
            IconButton(onClick = onClose) { Icon(Icons.Default.Close, "बंद करें", tint = DkColors.TextDim) }
        }
        // picture + title: shown straight away
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(width = 120.dp, height = 68.dp).clip(RoundedCornerShape(10.dp)).background(DkColors.Panel3), contentAlignment = Alignment.Center) {
                val t = thumb
                if (t != null) Image(t.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                else Icon(Icons.Default.Movie, null, tint = DkColors.TextDim)
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                val i = info
                Text(i?.title ?: preview?.title ?: url, color = DkColors.Text, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val sub = if (i != null) listOfNotNull(i.site, i.uploader, if (i.durationSec > 0) com.dk.videoeditor.ui.formatTime((i.durationSec * 1000).toLong()) else null).joinToString(" · ")
                    else runCatching { java.net.URI(url).host }.getOrNull().orEmpty()
                Text(sub, color = DkColors.TextDim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Spacer(Modifier.height(12.dp))
        val i = info
        when {
            error != null -> {
                val needsLogin = error!!.startsWith(SiteLogin.NEEDS_LOGIN)
                val site = SiteLogin.siteFor(url)
                Text(error!!.removePrefix(SiteLogin.NEEDS_LOGIN), color = if (needsLogin) DkColors.Text else DkColors.Danger, fontSize = 14.sp)
                Spacer(Modifier.height(6.dp))
                if (!needsLogin) Text("कोई भी लिंक (जैसे TeraBox) ऐप के ब्राउज़र में खोलकर भी डाउनलोड हो सकता है: वीडियो चलाएँ, DK उसे पकड़ लेगा।", color = DkColors.TextDim, fontSize = 12.sp)
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (needsLogin && site != null) {
                        Button(onClick = { BrowserActivity.login(ctx, site, url) }, colors = ButtonDefaults.buttonColors(containerColor = DkColors.Yellow, contentColor = Color.Black)) {
                            Text("${site.name} में लॉगिन करें", fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(onClick = { BrowserActivity.open(ctx, url) }) { Text("ब्राउज़र में खोलें", color = DkColors.Text) }
                    } else {
                        Button(onClick = { BrowserActivity.open(ctx, url) }, colors = ButtonDefaults.buttonColors(containerColor = DkColors.Yellow, contentColor = Color.Black)) { Text("ब्राउज़र में खोलें") }
                        OutlinedButton(onClick = { attempt++ }) { Text("फिर कोशिश", color = DkColors.Text) }
                    }
                }
                if (needsLogin) Text("लॉगिन सिर्फ़ आपके फ़ोन में रहता है। लॉगिन के बाद यह वीडियो अपने आप फिर से खुलेगा।", color = DkColors.TextDim, fontSize = 11.sp, modifier = Modifier.padding(top = 8.dp))
            }
            i == null -> {
                val e = engine
                Column(Modifier.fillMaxWidth().padding(vertical = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    if (e != null && e.first < 1f) {
                        LinearProgressIndicator(progress = { e.first }, modifier = Modifier.fillMaxWidth(), color = DkColors.Yellow, trackColor = DkColors.Panel3)
                        Spacer(Modifier.height(8.dp))
                        Text(e.second + " ${(e.first * 100).toInt()}%", color = DkColors.Text, fontSize = 13.sp)
                        Text("सिर्फ़ पहली बार (~${YtDlp.DOWNLOAD_MB} MB), फिर हमेशा जल्दी खुलेगा", color = DkColors.TextDim, fontSize = 12.sp)
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = DkColors.Yellow, trackColor = DkColors.Panel3)
                        Spacer(Modifier.height(8.dp))
                        Text("सारी क्वालिटी लाई जा रही हैं… ${seconds}s", color = DkColors.Text, fontSize = 13.sp)
                        if (seconds >= 12) TextButton(onClick = { BrowserActivity.open(ctx, url) }) { Text("ज़्यादा समय लग रहा है? ब्राउज़र में खोलें", color = DkColors.Yellow, fontSize = 12.sp) }
                    }
                }
            }
            else -> {
                if (choices.isEmpty()) {
                    Text("इस लिंक में डाउनलोड करने लायक वीडियो नहीं मिला।", color = DkColors.TextDim)
                    TextButton(onClick = { BrowserActivity.open(ctx, url) }) { Text("ब्राउज़र में खोलकर खोजें", color = DkColors.Yellow) }
                }
                LazyColumn(Modifier.heightIn(max = 380.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val video = choices.filter { !it.audioOnly }
                    val audio = choices.filter { it.audioOnly }
                    if (video.isNotEmpty()) item { Section("वीडियो (ऑडियो के साथ)") }
                    items(video, key = { it.key }) { ch -> ChoiceRow(ch, best = ch == (video.firstOrNull { !it.convert } ?: video.first()), selected = selected == ch.key) { selected = ch.key } }
                    if (audio.isNotEmpty()) item { Section("सिर्फ़ ऑडियो") }
                    items(audio, key = { it.key }) { ch -> ChoiceRow(ch, best = false, selected = selected == ch.key) { selected = ch.key } }
                }
                val ch = choices.firstOrNull { it.key == selected }
                if (ch != null) {
                    Spacer(Modifier.height(10.dp))
                    val size = MediaParser.humanSize(ch.sizeBytes)
                    Text(
                        "चुना: ${ch.label.substringBefore(" ·")}" + (if (size.isNotEmpty()) " · लगभग $size" else ""),
                        color = DkColors.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { StreamPlayer.play(ctx, i, ch) }, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Default.PlayArrow, null, tint = DkColors.Text, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(4.dp))
                            Text("देखें", color = DkColors.Text)
                        }
                        Button(
                            onClick = { onStarted(Downloads.enqueue(ctx, i, ch)) }, modifier = Modifier.weight(2f),
                            colors = ButtonDefaults.buttonColors(containerColor = DkColors.Yellow, contentColor = Color.Black),
                        ) {
                            Icon(Icons.Default.Download, null, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(4.dp))
                            Text("डाउनलोड शुरू करें", fontWeight = FontWeight.Bold)
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text("डाउनलोड बैकग्राउंड में, कई कनेक्शन से तेज़ चलेगा: ऐप बंद करें या फ़ोन लॉक करें, रुकेगा नहीं।", color = DkColors.TextDim, fontSize = 11.sp)
            }
        }
    }
}

@Composable
private fun Section(t: String) = Text(t, color = DkColors.TextDim, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 4.dp))

@Composable
private fun ChoiceRow(ch: DlChoice, best: Boolean, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(if (selected) DkColors.Panel3 else DkColors.Panel2)
            .then(if (selected) Modifier.border(1.5.dp, DkColors.Yellow, RoundedCornerShape(12.dp)) else Modifier)
            .clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = onClick, colors = RadioButtonDefaults.colors(selectedColor = DkColors.Yellow, unselectedColor = DkColors.TextDim), modifier = Modifier.size(28.dp))
        Spacer(Modifier.width(6.dp))
        Icon(if (ch.audioOnly) Icons.Default.MusicNote else Icons.Default.Movie, null, tint = if (selected) DkColors.Yellow else DkColors.Text, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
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
        Text(if (size.isNotEmpty()) size else "—", color = if (selected) DkColors.Yellow else DkColors.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** The DK downloader mark: a yellow triangle (play) with a download arrow. */
@Composable
fun DkDownloaderIcon(modifier: Modifier = Modifier, color: Color = DkColors.Yellow, arrow: Color = Color.Black) {
    androidx.compose.foundation.Canvas(modifier) {
        val w = size.width; val h = size.height
        val tri = androidx.compose.ui.graphics.Path().apply {
            moveTo(w * 0.14f, h * 0.06f); lineTo(w * 0.96f, h * 0.5f); lineTo(w * 0.14f, h * 0.94f); close()
        }
        drawPath(tri, color)
        drawPath(tri, color, style = androidx.compose.ui.graphics.drawscope.Stroke(width = w * 0.08f, join = androidx.compose.ui.graphics.StrokeJoin.Round))
        val sw = w * 0.085f
        val cx = w * 0.42f
        drawLine(arrow, androidx.compose.ui.geometry.Offset(cx, h * 0.3f), androidx.compose.ui.geometry.Offset(cx, h * 0.64f), sw, androidx.compose.ui.graphics.StrokeCap.Round)
        drawLine(arrow, androidx.compose.ui.geometry.Offset(cx - w * 0.13f, h * 0.52f), androidx.compose.ui.geometry.Offset(cx, h * 0.66f), sw, androidx.compose.ui.graphics.StrokeCap.Round)
        drawLine(arrow, androidx.compose.ui.geometry.Offset(cx + w * 0.13f, h * 0.52f), androidx.compose.ui.geometry.Offset(cx, h * 0.66f), sw, androidx.compose.ui.graphics.StrokeCap.Round)
    }
}

/** List of downloads with progress, cancel, retry, open and "edit in DK". */
@Composable
fun DownloadList(onEdit: (android.net.Uri) -> Unit, modifier: Modifier = Modifier, finished: Boolean? = null) {
    val ctx = LocalContext.current
    LaunchedEffect(Unit) { Downloads.load(ctx) }
    val all by Downloads.jobs.collectAsState()
    val jobs = when (finished) { null -> all; true -> all.filter { it.state == DlJob.State.DONE }; false -> all.filter { it.state != DlJob.State.DONE } }
    if (jobs.isEmpty()) {
        Text(
            when (finished) {
                true -> "अभी कोई वीडियो डाउनलोड नहीं हुआ।"
                false -> "अभी कुछ डाउनलोड नहीं हो रहा। ऊपर लिंक पेस्ट करें, या Instagram / YouTube / Facebook में Share > DK वीडियो डाउनलोडर दबाएँ।"
                null -> "अभी कोई डाउनलोड नहीं। Instagram, YouTube, Facebook या किसी भी ऐप में वीडियो पर Share दबाएँ और DK वीडियो डाउनलोडर चुनें, या लिंक कॉपी करके यहाँ पेस्ट करें।"
            },
            color = DkColors.TextDim, fontSize = 13.sp, modifier = modifier.padding(top = 20.dp),
        )
        return
    }
    LazyColumn(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        items(jobs, key = { it.id }) { j -> JobRow(j, onEdit) }
        if (finished != true && jobs.any { !it.active }) item {
            TextButton(onClick = { Downloads.clearFailed(ctx) }) { Text("रुके / फ़ेल हुए हटाएँ", color = DkColors.TextDim) }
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
                Text(listOfNotNull(j.choice.label.substringBefore(" ·"), MediaParser.humanSize(j.sizeBytes).takeIf { it.isNotEmpty() }, j.site).joinToString(" · "), color = DkColors.TextDim, fontSize = 11.sp, maxLines = 1)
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
            DlJob.State.DONE -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                var ask by remember { mutableStateOf(false) }
                TextButton(onClick = { ask = true }) { Text("हटाएँ", color = DkColors.TextDim) }
                Spacer(Modifier.weight(1f))
                if (ask) AlertDialog(
                    onDismissRequest = { ask = false }, containerColor = DkColors.Panel,
                    title = { Text("वीडियो हटाएँ?", color = DkColors.Text) },
                    text = { Text(j.title, color = DkColors.TextDim, maxLines = 3) },
                    confirmButton = { TextButton(onClick = { ask = false; Downloads.deleteFile(ctx, j.id) }) { Text("फ़ोन से भी हटाएँ", color = DkColors.Danger) } },
                    dismissButton = { TextButton(onClick = { ask = false; Downloads.remove(ctx, j.id) }) { Text("सिर्फ़ लिस्ट से", color = DkColors.Text) } },
                )
                val uri = j.outUri?.let { android.net.Uri.parse(it) }
                if (uri != null) {
                    TextButton(onClick = { StreamPlayer.playLocal(ctx, uri, j.title) }) { Text("देखें", color = DkColors.Text) }
                    TextButton(onClick = {
                        runCatching {
                            ctx.startActivity(android.content.Intent.createChooser(android.content.Intent(android.content.Intent.ACTION_SEND)
                                .setType(if (j.choice.audioOnly) "audio/*" else "video/*").putExtra(android.content.Intent.EXTRA_STREAM, uri)
                                .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION), "शेयर करें").addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                        }
                    }) { Text("शेयर", color = DkColors.Text) }
                    if (!j.choice.audioOnly) TextButton(onClick = { onEdit(uri) }) { Text("एडिट", color = DkColors.Yellow) }
                }
            }
            DlJob.State.FAILED, DlJob.State.CANCELLED -> Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (j.state == DlJob.State.FAILED) (j.error?.removePrefix(SiteLogin.NEEDS_LOGIN) ?: "डाउनलोड नहीं हुआ") else "रोक दिया गया", color = if (j.state == DlJob.State.FAILED) DkColors.Danger else DkColors.TextDim, fontSize = 11.sp, modifier = Modifier.weight(1f), maxLines = 3)
                TextButton(onClick = { Downloads.retry(ctx, j.id) }) { Text("फिर से", color = DkColors.Yellow) }
                TextButton(onClick = { Downloads.remove(ctx, j.id) }) { Text("हटाएँ", color = DkColors.TextDim) }
            }
        }
    }
}
