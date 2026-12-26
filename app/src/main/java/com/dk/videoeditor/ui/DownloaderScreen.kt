package com.dk.videoeditor.ui

import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Search
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.launch
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dk.videoeditor.downloader.DownloadList
import com.dk.videoeditor.downloader.DownloadPicker
import com.dk.videoeditor.downloader.MediaParser
import com.dk.videoeditor.ui.theme.DkColors

/** App-wide navigation for the downloader (opened from a notification / shared link / Home). */
object DownloaderNav {
    var open by mutableStateOf(false)
    /** Link waiting for the format picker. */
    var link by mutableStateOf<String?>(null)
}

fun clipboardLink(c: Context): String? = runCatching {
    val cm = c.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    val clip = cm.primaryClip ?: return null
    (0 until clip.itemCount).firstNotNullOfOrNull { MediaParser.findUrl(clip.getItemAt(it).coerceToText(c)?.toString()) }
}.getOrNull()

/**
 * DK Video Downloader hub: paste a link (or type words to search), then download or just watch.
 * Tabs: downloading now / downloaded. Accounts: log in once for 18+ / private videos.
 */
@Composable
fun DownloaderScreen(onBack: () -> Unit, onEdit: (android.net.Uri) -> Unit) {
    BackHandler(onBack = onBack)
    val ctx = LocalContext.current
    var text by rememberSaveable { mutableStateOf("") }
    var hint by remember { mutableStateOf<String?>(null) }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var results by remember { mutableStateOf<List<com.dk.videoeditor.downloader.SearchHit>?>(null) }
    var searching by remember { mutableStateOf(false) }
    var accounts by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { com.dk.videoeditor.downloader.Downloads.load(ctx) }
    val jobs by com.dk.videoeditor.downloader.Downloads.jobs.collectAsState()
    val active = jobs.count { it.state != com.dk.videoeditor.downloader.DlJob.State.DONE }
    val done = jobs.count { it.state == com.dk.videoeditor.downloader.DlJob.State.DONE }
    LaunchedEffect(Unit) { if (active > 0) tab = 0 else if (done > 0) tab = 1 }

    val go = go@{
        hint = null
        val q = text.trim()
        if (q.isEmpty()) { hint = "लिंक पेस्ट करें या वीडियो का नाम लिखें"; return@go }
        val u = MediaParser.findUrl(q) ?: if (!q.contains(' ') && Regex("""^[\w-]+(\.[\w-]+)+(/\S*)?$""").matches(q)) "https://$q" else null
        if (u != null) { results = null; DownloaderNav.link = u; return@go }
        // words: search YouTube
        searching = true; results = null; tab = 2
        scope.launch {
            com.dk.videoeditor.downloader.searchVideos(ctx, q) { _, _ -> }
                .onSuccess { results = it }.onFailure { hint = it.message }
            searching = false
        }
    }
    Column(Modifier.fillMaxSize().background(DkColors.Bg).systemBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = DkColors.Text) }
            com.dk.videoeditor.downloader.DkDownloaderIcon(Modifier.size(26.dp))
            Spacer(Modifier.width(8.dp))
            Text("DK वीडियो डाउनलोडर", color = DkColors.Text, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            IconButton(onClick = { accounts = true }) { Icon(Icons.Default.AccountCircle, "अकाउंट", tint = DkColors.Text) }
        }
        Column(Modifier.padding(horizontal = 16.dp)) {
            OutlinedTextField(
                value = text, onValueChange = { text = it; hint = null },
                modifier = Modifier.fillMaxWidth(), singleLine = true,
                placeholder = { Text("लिंक पेस्ट करें या वीडियो खोजें", color = DkColors.TextDim) },
                leadingIcon = { Icon(Icons.Default.Search, null, tint = DkColors.TextDim) },
                trailingIcon = {
                    IconButton(onClick = { clipboardLink(ctx)?.let { text = it; DownloaderNav.link = it } ?: run { hint = "क्लिपबोर्ड में कोई लिंक नहीं है" } }) {
                        Icon(Icons.Default.ContentPaste, "पेस्ट करें", tint = DkColors.Yellow)
                    }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { go() }),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = DkColors.Text, unfocusedTextColor = DkColors.Text,
                    focusedBorderColor = DkColors.Yellow, unfocusedBorderColor = DkColors.Panel3, cursorColor = DkColors.Yellow,
                ),
            )
            hint?.let { Text(it.removePrefix(com.dk.videoeditor.downloader.SiteLogin.NEEDS_LOGIN), color = DkColors.Danger, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp)) }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PrimaryButton("खोजें / खोलें", Modifier.weight(1f)) { go() }
                OutlinedButton(onClick = {
                    val u = MediaParser.findUrl(text) ?: "https://www.google.com"
                    com.dk.videoeditor.downloader.BrowserActivity.open(ctx, u)
                }) {
                    Icon(Icons.Default.Language, null, tint = DkColors.Text, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(4.dp))
                    Text("ब्राउज़र", color = DkColors.Text)
                }
            }
            Text("Instagram, YouTube, Facebook, X, TeraBox या कोई भी साइट। उस ऐप में Share > DK वीडियो डाउनलोडर भी दबा सकते हैं।", color = DkColors.TextDim, fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp))
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip("डाउनलोड हो रहे ($active)", tab == 0) { tab = 0 }
                Chip("डाउनलोड हो चुके ($done)", tab == 1) { tab = 1 }
                if (results != null || searching) Chip("खोज", tab == 2) { tab = 2 }
            }
            Spacer(Modifier.height(8.dp))
        }
        val m = Modifier.weight(1f).padding(horizontal = 16.dp)
        when (tab) {
            0 -> com.dk.videoeditor.downloader.DownloadList(onEdit = onEdit, modifier = m, finished = false)
            1 -> com.dk.videoeditor.downloader.DownloadList(onEdit = onEdit, modifier = m, finished = true)
            else -> SearchResults(results, searching, m)
        }
    }
    if (accounts) AccountsDialog { accounts = false }
}

@Composable
private fun SearchResults(list: List<com.dk.videoeditor.downloader.SearchHit>?, searching: Boolean, modifier: Modifier) {
    if (searching) { Box(modifier.fillMaxWidth().padding(top = 30.dp), contentAlignment = Alignment.TopCenter) { CircularProgressIndicator(color = DkColors.Yellow) }; return }
    if (list.isNullOrEmpty()) { Text("कुछ नहीं मिला", color = DkColors.TextDim, modifier = modifier.padding(top = 20.dp)); return }
    androidx.compose.foundation.lazy.LazyColumn(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        items(list.size) { idx ->
            val h = list[idx]
            var thumb by remember(h.thumbnail) { mutableStateOf<android.graphics.Bitmap?>(null) }
            LaunchedEffect(h.thumbnail) { thumb = com.dk.videoeditor.downloader.loadThumb(h.thumbnail) }
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(DkColors.Panel).clickable { DownloaderNav.link = h.url }.padding(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(width = 112.dp, height = 63.dp).clip(RoundedCornerShape(8.dp)).background(DkColors.Panel3)) {
                    thumb?.let { androidx.compose.foundation.Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop) }
                    if (h.durationSec > 0) Text(formatTime((h.durationSec * 1000).toLong()), color = Color.White, fontSize = 10.sp,
                        modifier = Modifier.align(Alignment.BottomEnd).padding(3.dp).clip(RoundedCornerShape(4.dp)).background(Color.Black.copy(alpha = 0.7f)).padding(horizontal = 4.dp))
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(h.title, color = DkColors.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    h.channel?.let { Text(it, color = DkColors.TextDim, fontSize = 11.sp, maxLines = 1) }
                    Text("टैप करें: देखें या डाउनलोड करें", color = DkColors.Yellow, fontSize = 11.sp)
                }
            }
        }
    }
}

/** Log in once to a site (18+ / "not available to everyone" / private videos). */
@Composable
private fun AccountsDialog(onClose: () -> Unit) {
    val ctx = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    val owner = androidx.compose.ui.platform.LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e -> if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) tick++ }
        owner.lifecycle.addObserver(obs); onDispose { owner.lifecycle.removeObserver(obs) }
    }
    AlertDialog(
        onDismissRequest = onClose, containerColor = DkColors.Panel, tonalElevation = 0.dp,
        title = { Text("साइट अकाउंट", color = DkColors.Text, fontWeight = FontWeight.SemiBold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("कुछ वीडियो (18+, \"सबके लिए नहीं\", प्राइवेट अकाउंट) सिर्फ़ लॉगिन करके मिलते हैं। एक बार लॉगिन करें, लॉगिन सिर्फ़ इस फ़ोन में रहता है।", color = DkColors.TextDim, fontSize = 12.sp)
                key(tick) {
                    com.dk.videoeditor.downloader.SiteLogin.sites.forEach { site ->
                        val on = com.dk.videoeditor.downloader.SiteLogin.isLoggedIn(site)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(site.name, color = DkColors.Text, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                Text(if (on) "लॉगिन है" else "लॉगिन नहीं", color = if (on) DkColors.Yellow else DkColors.TextDim, fontSize = 11.sp)
                            }
                            if (on) TextButton(onClick = { com.dk.videoeditor.downloader.SiteLogin.logout(site); tick++ }) { Text("लॉगआउट", color = DkColors.TextDim) }
                            else TextButton(onClick = { com.dk.videoeditor.downloader.BrowserActivity.login(ctx, site, null) }) { Text("लॉगिन", color = DkColors.Yellow) }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("ठीक है", color = DkColors.Yellow) } },
    )
}

/** The format picker as a bottom popup inside the app. */
@Composable
fun DownloadPickerOverlay() {
    val u = DownloaderNav.link ?: return
    val close = { DownloaderNav.link = null }
    BackHandler(onBack = close)
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { close() },
        contentAlignment = Alignment.BottomCenter,
    ) {
        DownloadPicker(
            url = u, onClose = close,
            onStarted = { close(); DownloaderNav.open = true },
            modifier = Modifier.fillMaxWidth().navigationBarsPadding()
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
        )
    }
}

/** Home card that opens the downloader. */
@Composable
fun DownloaderCard(modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(DkColors.Panel)
            .clickable { DownloaderNav.open = true }.padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        com.dk.videoeditor.downloader.DkDownloaderIcon(Modifier.size(30.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text("DK वीडियो डाउनलोडर", color = DkColors.Text, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            Text("Instagram · YouTube · Facebook · कोई भी लिंक · 4K तक", color = DkColors.TextDim, fontSize = 12.sp)
        }
    }
}
