package com.dk.videoeditor.downloader

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.dk.videoeditor.ui.theme.DkColors
import com.dk.videoeditor.ui.theme.DkTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A video stream seen while the page was playing. */
data class FoundMedia(val url: String, val headers: Map<String, String>, val kind: Kind, val pageTitle: String) {
    enum class Kind { FILE, HLS, DASH }
}

/**
 * In-app browser for any link (TeraBox and every other site): open the page, play the video, and
 * DK catches the video stream the page loads, so it can be watched or downloaded.
 */
class BrowserActivity : ComponentActivity() {
    private val found = mutableStateListOf<FoundMedia>()
    private var web: WebView? = null
    private var blocked by mutableIntStateOf(0)
    private var fullView: android.view.View? = null
    private var fullCallback: WebChromeClient.CustomViewCallback? = null

    /** A site video goes full screen (its own full-screen button). */
    private fun enterFull(v: android.view.View, cb: WebChromeClient.CustomViewCallback) {
        if (fullView != null) { cb.onCustomViewHidden(); return }
        fullView = v; fullCallback = cb
        (window.decorView as android.widget.FrameLayout).addView(v, android.widget.FrameLayout.LayoutParams(-1, -1))
        v.setBackgroundColor(android.graphics.Color.BLACK)
        requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false)
        androidx.core.view.WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    private fun exitFull() {
        val v = fullView ?: return
        (window.decorView as android.widget.FrameLayout).removeView(v)
        fullView = null
        fullCallback?.onCustomViewHidden(); fullCallback = null
        requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, true)
        androidx.core.view.WindowInsetsControllerCompat(window, window.decorView).show(androidx.core.view.WindowInsetsCompat.Type.systemBars())
    }

    private fun countBlocked() = runOnUiThread { blocked++ }

    /** Links that are not web pages: intent://… with a web fallback is opened here, other app links are skipped. */
    private fun handleOtherScheme(view: WebView, url: String): Boolean {
        if (url.startsWith("intent:")) {
            runCatching { Intent.parseUri(url, Intent.URI_INTENT_SCHEME).getStringExtra("browser_fallback_url") }.getOrNull()
                ?.takeIf { it.startsWith("http") && !AdBlock.isAd(it) }?.let { view.loadUrl(it) }
        }
        return true
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val start = intent.getStringExtra("url") ?: "https://www.google.com"
        val loginSite = intent.getStringExtra("login")?.let { d -> SiteLogin.sites.firstOrNull { it.domain == d } }
        val wasLoggedIn = loginSite?.let { SiteLogin.isLoggedIn(it) } == true
        AdBlock.init(this)
        setContent {
            DkTheme {
                var address by remember { mutableStateOf(start) }
                var pageTitle by remember { mutableStateOf("") }
                var loading by remember { mutableFloatStateOf(0f) }
                var showList by remember { mutableStateOf(false) }
                BackHandler { if (fullView != null) exitFull() else if (showList) showList = false else if (web?.canGoBack() == true) web?.goBack() else finish() }
                Column(Modifier.fillMaxSize().background(DkColors.Bg).systemBarsPadding()) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { if (web?.canGoBack() == true) web?.goBack() else finish() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "पीछे", tint = DkColors.Text) }
                        OutlinedTextField(
                            value = address, onValueChange = { address = it }, singleLine = true, modifier = Modifier.weight(1f).height(52.dp),
                            textStyle = androidx.compose.ui.text.TextStyle(fontSize = 13.sp, color = DkColors.Text),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                            keyboardActions = KeyboardActions(onGo = {
                                val u = MediaParser.findUrl(address) ?: if (address.contains('.') && !address.contains(' ')) "https://$address" else "https://www.google.com/search?q=" + java.net.URLEncoder.encode(address, "UTF-8")
                                web?.loadUrl(u)
                            }),
                            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = DkColors.Yellow, unfocusedBorderColor = DkColors.Panel3, cursorColor = DkColors.Yellow),
                        )
                        IconButton(onClick = { web?.reload() }) { Icon(Icons.Default.Refresh, "फिर से लोड", tint = DkColors.Text) }
                        IconButton(onClick = { finish() }) { Icon(Icons.Default.Close, "बंद करें", tint = DkColors.TextDim) }
                    }
                    if (loginSite != null) Text(
                        "${loginSite.name} में लॉगिन करें। लॉगिन होते ही DK अपने आप वापस जाकर वीडियो खोलेगा।",
                        color = Color.Black, fontSize = 12.sp, modifier = Modifier.fillMaxWidth().background(DkColors.Yellow).padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                    if (loading in 0.01f..0.99f) LinearProgressIndicator(progress = { loading }, modifier = Modifier.fillMaxWidth().height(2.dp), color = DkColors.Yellow, trackColor = DkColors.Panel3)
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        AndroidView(modifier = Modifier.fillMaxSize(), factory = { ctx ->
                            WebView(ctx).apply {
                                web = this
                                settings.javaScriptEnabled = true
                                settings.domStorageEnabled = true
                                settings.mediaPlaybackRequiresUserGesture = false
                                settings.loadWithOverviewMode = true
                                settings.useWideViewPort = true
                                settings.setSupportMultipleWindows(true)
                                settings.javaScriptCanOpenWindowsAutomatically = false
                                settings.builtInZoomControls = true
                                settings.displayZoomControls = false
                                settings.databaseEnabled = true
                                settings.cacheMode = android.webkit.WebSettings.LOAD_DEFAULT
                                settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                                settings.setGeolocationEnabled(false)
                                settings.offscreenPreRaster = true
                                if (android.os.Build.VERSION.SDK_INT >= 26) setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, true)
                                setLayerType(android.view.View.LAYER_TYPE_HARDWARE, null)
                                isVerticalScrollBarEnabled = true
                                overScrollMode = android.view.View.OVER_SCROLL_IF_CONTENT_SCROLLS
                                setDownloadListener { dUrl, dUa, _, mime, length ->
                                    val ext = dUrl.substringBefore('?').substringAfterLast('.', "").lowercase()
                                    if ((mime?.startsWith("video/") == true || ext in setOf("mp4", "webm", "mkv", "mov", "m4v", "3gp")) && openPickerIfSite(url)) {
                                        // Instagram / Facebook / YouTube…: the full downloader (video + sound, every quality)
                                    } else if (mime?.startsWith("video/") == true || ext in setOf("mp4", "webm", "mkv", "mov", "m4v", "3gp")) {
                                        val h = hashMapOf("User-Agent" to (dUa ?: settings.userAgentString), "Referer" to (url ?: dUrl))
                                        CookieManager.getInstance().getCookie(dUrl)?.let { h["Cookie"] = it }
                                        Downloads.enqueueDirect(this@BrowserActivity, (title ?: "video").ifBlank { "video" }, url ?: dUrl,
                                            Src(dUrl, h, if (dUrl.startsWith("http:")) "http" else "https", ext.takeIf { it.length in 2..4 } ?: "mp4", length.coerceAtLeast(0)))
                                        Toast.makeText(this@BrowserActivity, "डाउनलोड शुरू · नोटिफ़िकेशन में प्रोग्रेस दिखेगी", Toast.LENGTH_SHORT).show()
                                    } else runCatching {
                                        startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(dUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                    }
                                }
                                CookieManager.getInstance().setAcceptCookie(true)
                                CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                                val ua = settings.userAgentString
                                webChromeClient = object : WebChromeClient() {
                                    override fun onProgressChanged(view: WebView, newProgress: Int) { loading = newProgress / 100f }
                                    override fun onReceivedTitle(view: WebView, title: String?) { pageTitle = title.orEmpty() }
                                    override fun onShowCustomView(view: android.view.View, callback: CustomViewCallback) { enterFull(view, callback) }
                                    override fun onHideCustomView() { exitFull() }
                                    // new tab: only when the user tapped, only the same site, never ads
                                    override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: android.os.Message): Boolean {
                                        if (!isUserGesture) { countBlocked(); return false }
                                        val main = view
                                        val tmp = WebView(view.context)
                                        tmp.webViewClient = object : WebViewClient() {
                                            private fun take(u: String) {
                                                val same = AdBlock.site(android.net.Uri.parse(u).host) == AdBlock.site(android.net.Uri.parse(main.url ?: "").host)
                                                if (u.startsWith("http") && !AdBlock.isAd(u) && same) main.loadUrl(u) else countBlocked()
                                                tmp.stopLoading(); tmp.destroy()
                                            }
                                            override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest): Boolean { take(r.url.toString()); return true }
                                            override fun onPageStarted(v: WebView, u: String, f: android.graphics.Bitmap?) { take(u) }
                                        }
                                        (resultMsg.obj as WebView.WebViewTransport).webView = tmp
                                        resultMsg.sendToTarget()
                                        return true
                                    }
                                }
                                webViewClient = object : WebViewClient() {
                                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                                        val s = request.url.scheme
                                        val u = request.url.toString()
                                        if (s != "http" && s != "https") return handleOtherScheme(view, u) // "open app" / ad intents
                                        // ad redirects (tap anywhere -> ad site)
                                        if (request.isForMainFrame && AdBlock.isAdHost(request.url.host)) { countBlocked(); return true }
                                        return false
                                    }
                                    override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) {
                                        address = url
                                        view.evaluateJavascript(AdBlock.PAGE_JS, null)
                                    }
                                    override fun onPageCommitVisible(view: WebView, url: String) { view.evaluateJavascript(AdBlock.PAGE_JS, null) }
                                    override fun onPageFinished(view: WebView, url: String) {
                                        view.evaluateJavascript(AdBlock.PAGE_JS, null)
                                        scanVideoTags(view)
                                        if (loginSite != null && !wasLoggedIn && SiteLogin.isLoggedIn(loginSite)) {
                                            CookieManager.getInstance().flush()
                                            Toast.makeText(this@BrowserActivity, "${loginSite.name} लॉगिन हो गया", Toast.LENGTH_SHORT).show()
                                            finish()
                                        }
                                    }
                                    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                                        val u = request.url.toString()
                                        if (!request.isForMainFrame && AdBlock.isAd(u)) { countBlocked(); return AdBlock.empty() }
                                        val kind = classify(u, request.requestHeaders)
                                        if (kind != null) {
                                            val h = HashMap<String, String>()
                                            request.requestHeaders?.forEach { (k, v) -> if (!k.equals("Range", true)) h[k] = v }
                                            if (h.keys.none { it.equals("User-Agent", true) }) h["User-Agent"] = ua
                                            CookieManager.getInstance().getCookie(u)?.let { h["Cookie"] = it }
                                            runOnUiThread { add(FoundMedia(u, h, kind, pageTitle.ifBlank { address })) }
                                        }
                                        return null
                                    }
                                }
                                loadUrl(start)
                            }
                        })
                        if (blocked > 0) Text(
                            "$blocked विज्ञापन रोके", color = Color.White, fontSize = 10.sp,
                            modifier = Modifier.align(Alignment.TopEnd).padding(6.dp).clip(RoundedCornerShape(8.dp)).background(Color.Black.copy(alpha = 0.55f)).padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                        // "videos found" button
                        if (found.isNotEmpty() && !showList) {
                            Button(
                                onClick = { showList = true }, modifier = Modifier.align(Alignment.BottomCenter).padding(18.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = DkColors.Yellow, contentColor = Color.Black),
                            ) {
                                DkDownloaderIcon(Modifier.size(20.dp), color = Color.Black, arrow = DkColors.Yellow)
                                Spacer(Modifier.width(8.dp))
                                Text("${found.size} वीडियो मिले · डाउनलोड / देखें", fontWeight = FontWeight.Bold)
                            }
                        } else if (found.isEmpty()) {
                            Text(
                                "पेज पर वीडियो चलाएँ, DK उसे अपने आप पकड़ लेगा। (ज़रूरत हो तो साइट में लॉगिन करें)",
                                color = Color.White, fontSize = 12.sp,
                                modifier = Modifier.align(Alignment.BottomCenter).padding(12.dp).clip(RoundedCornerShape(10.dp)).background(Color.Black.copy(alpha = 0.7f)).padding(10.dp),
                            )
                        }
                        if (showList) FoundSheet(Modifier.align(Alignment.BottomCenter), pageTitle) { showList = false }
                    }
                }
            }
        }
    }

    private fun add(m: FoundMedia) {
        val key = dedupeKey(m.url)
        if (found.any { dedupeKey(it.url) == key }) return
        // a master playlist is better than its parts: drop variant playlists we already cover
        found.add(0, m)
        if (found.size == 1) Toast.makeText(this, "वीडियो मिल गया", Toast.LENGTH_SHORT).show()
    }

    /** <video src="https://…"> on the page (sites that play a normal file). */
    private fun scanVideoTags(v: WebView) {
        v.evaluateJavascript(
            "(function(){var a=[];document.querySelectorAll('video,video source').forEach(function(e){var s=e.currentSrc||e.src;if(s&&s.indexOf('http')==0)a.push(s)});return a.join('\\n')})()",
        ) { r ->
            val list = r?.trim('"')?.replace("\\n", "\n")?.split('\n')?.filter { it.startsWith("http") }.orEmpty()
            val ua = v.settings.userAgentString
            list.forEach { u ->
                val h = hashMapOf("User-Agent" to ua, "Referer" to (v.url ?: u))
                CookieManager.getInstance().getCookie(u)?.let { h["Cookie"] = it }
                add(FoundMedia(u, h, classify(u, null) ?: FoundMedia.Kind.FILE, v.title ?: ""))
            }
        }
    }

    @Composable
    private fun FoundSheet(modifier: Modifier, pageTitle: String, onClose: () -> Unit) {
        Column(
            modifier.fillMaxWidth().fillMaxHeight(0.6f).clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)).background(DkColors.Panel).padding(14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                DkDownloaderIcon(Modifier.size(22.dp))
                Spacer(Modifier.width(8.dp))
                Text("मिले हुए वीडियो", color = DkColors.Text, fontWeight = FontWeight.Bold, fontSize = 16.sp, modifier = Modifier.weight(1f))
                IconButton(onClick = onClose) { Icon(Icons.Default.Close, "बंद करें", tint = DkColors.TextDim) }
            }
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(found, key = { it.url }) { m -> FoundRow(m, pageTitle) }
            }
        }
    }

    @Composable
    private fun FoundRow(m: FoundMedia, pageTitle: String) {
        var size by remember(m.url) { mutableLongStateOf(-1L) }
        LaunchedEffect(m.url) {
            if (m.kind == FoundMedia.Kind.FILE) size = withContext(Dispatchers.IO) { runCatching { FastHttp.probe(m.url, m.headers).first }.getOrDefault(0L) }
        }
        val ctx = this
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(DkColors.Panel2).padding(10.dp)) {
            val type = when (m.kind) { FoundMedia.Kind.HLS -> "स्ट्रीम (HLS)"; FoundMedia.Kind.DASH -> "स्ट्रीम (DASH)"; else -> m.url.substringBefore('?').substringAfterLast('.', "mp4").take(4).uppercase() }
            Text(listOfNotNull(type, MediaParser.humanSize(size).takeIf { it.isNotEmpty() }, runCatching { java.net.URI(m.url).host }.getOrNull()).joinToString(" · "),
                color = DkColors.Text, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            Text(m.url, color = DkColors.TextDim, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                OutlinedButton(onClick = {
                    StreamPlayer.open(ctx, PlayItem(pageTitle.ifBlank { m.pageTitle }, m.url, headers = m.headers, hls = m.kind == FoundMedia.Kind.HLS, dash = m.kind == FoundMedia.Kind.DASH))
                }, modifier = Modifier.weight(1f)) { Text("देखें", color = DkColors.Text) }
                if (m.kind != FoundMedia.Kind.DASH) Button(
                    onClick = {
                        // on Instagram / Facebook / YouTube the page only plays a silent video piece: use the full downloader
                        if (openPickerIfSite(web?.url)) return@Button
                        val protocol = if (m.kind == FoundMedia.Kind.HLS) "m3u8_native" else if (m.url.startsWith("http:")) "http" else "https"
                        val ext = if (m.kind == FoundMedia.Kind.HLS) "mp4" else m.url.substringBefore('?').substringAfterLast('.', "mp4").lowercase().takeIf { it.length in 2..4 } ?: "mp4"
                        Downloads.enqueueDirect(ctx, (pageTitle.ifBlank { m.pageTitle }).ifBlank { "video" }, web?.url ?: m.url, Src(m.url, m.headers, protocol, ext, size.coerceAtLeast(0)))
                        Toast.makeText(ctx, "डाउनलोड शुरू · नोटिफ़िकेशन में प्रोग्रेस दिखेगी", Toast.LENGTH_SHORT).show()
                    },
                    modifier = Modifier.weight(2f), colors = ButtonDefaults.buttonColors(containerColor = DkColors.Yellow, contentColor = Color.Black),
                ) { Text("डाउनलोड शुरू करें", fontWeight = FontWeight.Bold) }
            }
        }
    }

    /**
     * Instagram / Facebook / YouTube / X… play video and sound as separate pieces (DASH), so the link the
     * page requests has no sound and is often only a part of the file. For these sites the page link
     * goes to the normal DK downloader popup, which gets the full video with sound.
     */
    private fun openPickerIfSite(page: String?): Boolean {
        if (page == null || !MediaParser.isVideoSite(page)) return false
        startActivity(Intent(this, DownloadActivity::class.java).putExtra(Intent.EXTRA_TEXT, page).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return true
    }

    override fun onPause() { super.onPause(); web?.onPause() }
    override fun onResume() { super.onResume(); web?.onResume() }

    override fun onDestroy() {
        web?.destroy(); web = null
        super.onDestroy()
    }

    companion object {
        /** Log in to [site] once; then the picker for [then] tries again by itself. */
        fun login(c: Context, site: SiteLogin.Site, then: String?) {
            c.startActivity(Intent(c, BrowserActivity::class.java).putExtra("url", site.loginUrl).putExtra("login", site.domain).putExtra("then", then).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }

        fun open(c: Context, url: String) {
            c.startActivity(Intent(c, BrowserActivity::class.java).putExtra("url", url).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }

        private val FILE_EXT = Regex("""\.(mp4|m4v|webm|mov|mkv|3gp|flv)$""", RegexOption.IGNORE_CASE)
        private val SKIP = Regex("""\.(ts|m4s|aac|vtt|srt|jpg|jpeg|png|gif|webp|css|js|woff2?)$""", RegexOption.IGNORE_CASE)

        /** Is this request a video (file / HLS / DASH)? Segments, pictures and scripts are skipped. */
        fun classify(url: String, headers: Map<String, String>?): FoundMedia.Kind? {
            if (!url.startsWith("http")) return null
            val path = url.substringBefore('?').substringBefore('#')
            val q = url.substringAfter('?', "").lowercase()
            if (SKIP.containsMatchIn(path)) return null
            if (path.endsWith(".m3u8", true) || q.contains("m3u8") || q.contains("type=m3u8")) return FoundMedia.Kind.HLS
            if (path.endsWith(".mpd", true)) return FoundMedia.Kind.DASH
            if (FILE_EXT.containsMatchIn(path)) return FoundMedia.Kind.FILE
            if (q.contains("mime=video") || q.contains("mime_type=video") || q.contains("video%2fmp4") || q.contains("video/mp4")) return FoundMedia.Kind.FILE
            if (headers?.entries?.any { it.key.equals("Accept", true) && it.value.startsWith("video/") } == true) return FoundMedia.Kind.FILE
            return null
        }

        /** Same video requested in pieces (range=…, bytes=…) counts once. */
        fun dedupeKey(url: String): String =
            url.replace(Regex("""[?&](range|rn|rbuf|bytestart|byteend|_nc_rid)=[^&]*"""), "").substringBefore('#')
    }
}
