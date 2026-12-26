package com.dk.videoeditor.downloader

import android.content.Context
import android.webkit.WebResourceResponse
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.ByteArrayInputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Ad blocker of the DK browser. About 10 000 ad / tracker / pop-up servers (built into the app,
 * refreshed from the internet once a week) are never contacted; ad boxes left on the page are hidden.
 */
object AdBlock {
    @Volatile private var hosts: Set<String> = emptySet()
    @Volatile private var loaded = false

    private val LISTS = listOf(
        "https://pgl.yoyo.org/adservers/serverlist.php?hostformat=nohtml&showintro=0&mimetype=plaintext",
        "https://adaway.org/hosts.txt",
    )

    /** Ad paths on any server (Google ads, prebid, VAST video ads, pop-unders). */
    private val PATH = Regex(
        """/(pagead|adsbygoogle|adserver|adservice|ads?/(banner|popup|vast|show|serve)|prebid|popunder|pop-under|vast\.xml|vpaid|adframe|ad_iframe|adsense)""",
        RegexOption.IGNORE_CASE,
    )

    /** Hides the ad boxes that stay empty after their server was blocked. */
    const val HIDE_CSS = "ins.adsbygoogle,.adsbygoogle,[id^=google_ads],[id^=div-gpt-ad],[id^=gpt_ad],amp-ad,amp-embed,[data-ad-slot],[data-ad-unit]," +
        "iframe[src*=doubleclick],iframe[src*=googlesyndication],iframe[id^=google_ads],iframe[src*=adserver],iframe[src*=popads]," +
        ".ad-banner,.ad-container,.ad-wrapper,.ad-slot,.adsbox,.adBanner,.advertisement,.sponsored-ad,#taboola-below-article-thumbnails," +
        "[id^=taboola-],.trc_related_container,.OUTBRAIN,[data-widget-id^=outbrain],.mgid,.mgbox,[id^=adsterra],[class^=adsterra]" +
        "{display:none!important;visibility:hidden!important;height:0!important;min-height:0!important}"

    /** Script run on every page: hides ad boxes, stops "open a new tab" ads. */
    val PAGE_JS = """
        (function(){
          if (window.__dkab) return; window.__dkab = 1;
          var css = ${org.json.JSONObject.quote(HIDE_CSS)};
          function add(){ try{ var s=document.createElement('style'); s.textContent=css; (document.head||document.documentElement).appendChild(s);}catch(e){} }
          add(); document.addEventListener('DOMContentLoaded', add);
          // pop-under ads: window.open to another site
          try { var o = window.open; window.open = function(u){ try{ var h=new URL(u, location.href).host; if (h && h.split('.').slice(-2).join('.') != location.host.split('.').slice(-2).join('.')) return null; }catch(e){} return o.apply(window, arguments); }; } catch(e){}
        })();
    """.trimIndent()

    fun init(c: Context) {
        if (loaded) return
        loaded = true
        val app = c.applicationContext
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            val cache = File(app.filesDir, "adblock_hosts.txt")
            val set = HashSet<String>(16_000)
            runCatching { app.assets.open("adblock_hosts.txt").bufferedReader().useLines { it.forEach { l -> parse(l)?.let(set::add) } } }
            runCatching { if (cache.exists()) cache.useLines { it.forEach { l -> parse(l)?.let(set::add) } } }
            hosts = set
            // refresh from the internet once a week
            if (!cache.exists() || System.currentTimeMillis() - cache.lastModified() > 7L * 24 * 3600 * 1000) {
                val fresh = HashSet<String>(16_000)
                for (u in LISTS) runCatching {
                    val conn = URL(u).openConnection() as HttpURLConnection
                    conn.connectTimeout = 15_000; conn.readTimeout = 30_000
                    conn.inputStream.bufferedReader().useLines { it.forEach { l -> parse(l)?.let(fresh::add) } }
                }
                if (fresh.size > 2000) {
                    runCatching { File(cache.path + ".new").apply { writeText(fresh.joinToString("\n")) }.renameTo(cache) }
                    hosts = HashSet(set).apply { addAll(fresh) }
                }
            }
        }
    }

    /** "1-1ads.com" or "127.0.0.1 ads.example.com" -> host */
    fun parse(line: String): String? {
        val l = line.substringBefore('#').trim()
        if (l.isEmpty()) return null
        val parts = l.split(Regex("\\s+"))
        val h = (if (parts.size >= 2 && (parts[0] == "127.0.0.1" || parts[0] == "0.0.0.0" || parts[0] == "::1")) parts[1] else parts[0]).lowercase()
        return h.takeIf { it.contains('.') && it != "localhost" && !it.startsWith("127.") }
    }

    /** True for ad servers (the host or any parent domain is listed). */
    fun isAdHost(host: String?, list: Set<String> = hosts): Boolean {
        var h = host?.lowercase()?.trimEnd('.') ?: return false
        while (true) {
            if (h in list) return true
            val i = h.indexOf('.')
            if (i < 0 || h.indexOf('.', i + 1) < 0) return false
            h = h.substring(i + 1)
        }
    }

    fun isAd(url: String, list: Set<String> = hosts): Boolean {
        val host = runCatching { java.net.URI(url).host }.getOrNull()
        if (isAdHost(host, list)) return true
        val path = url.substringAfter("://").substringAfter('/', "")
        return PATH.containsMatchIn("/" + path.substringBefore('?'))
    }

    /** "example.com" of "www.m.example.com" (close enough to tell one site from another). */
    fun site(host: String?): String = host?.lowercase()?.split('.')?.takeLast(2)?.joinToString(".").orEmpty()

    fun empty() = WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
}
