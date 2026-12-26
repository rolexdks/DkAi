package com.dk.videoeditor.downloader

import android.content.Context
import android.webkit.CookieManager
import java.io.File

/**
 * Site accounts: the user logs in once inside DK (in-app browser) to Instagram / Facebook / X / …
 * Then videos that need a login (18+ / "not available to everyone" / private accounts you follow)
 * download like any other. The login stays only on this phone (WebView cookies) and is given to
 * yt-dlp as a cookies file for that site only.
 */
object SiteLogin {
    data class Site(val name: String, val domain: String, val loginUrl: String, val sessionCookie: String)

    val sites = listOf(
        Site("Instagram", "instagram.com", "https://www.instagram.com/accounts/login/", "sessionid"),
        Site("Facebook", "facebook.com", "https://m.facebook.com/login/", "c_user"),
        Site("X (Twitter)", "x.com", "https://x.com/i/flow/login", "auth_token"),
        Site("YouTube", "youtube.com", "https://accounts.google.com/ServiceLogin?service=youtube&continue=https://m.youtube.com/", "SAPISID"),
        Site("TikTok", "tiktok.com", "https://www.tiktok.com/login", "sessionid"),
        Site("TeraBox", "terabox.com", "https://www.terabox.com/wap/login", "ndus"),
    )

    /** Marker in error messages: this video needs the user to be logged in to the site. */
    const val NEEDS_LOGIN = "[login]"

    fun siteFor(url: String): Site? {
        val h = host(url) ?: return null
        return sites.firstOrNull { h == it.domain || h.endsWith("." + it.domain) }
            ?: if (h == "fb.watch" || h == "fb.com") sites[1]
            else if (h == "twitter.com") sites[2]
            else if (h == "youtu.be") sites[3]
            else if (h.contains("terabox") || h.contains("1024tera") || h.contains("teraboxapp") || h.contains("terasharelink")) sites[5]
            else null
    }

    private fun host(url: String) = runCatching { java.net.URI(url).host?.lowercase()?.removePrefix("www.")?.removePrefix("m.") }.getOrNull()

    private fun cookieString(domain: String): String? = runCatching {
        val cm = CookieManager.getInstance()
        listOf("https://www.$domain/", "https://$domain/", "https://m.$domain/").mapNotNull { cm.getCookie(it) }.joinToString("; ").ifBlank { null }
    }.getOrNull()

    fun isLoggedIn(site: Site): Boolean = cookieString(site.domain)?.split(';')?.any { it.trim().startsWith(site.sessionCookie + "=") } == true

    fun logout(site: Site) {
        val cm = CookieManager.getInstance()
        cookieString(site.domain)?.split(';')?.map { it.trim().substringBefore('=') }?.filter { it.isNotBlank() }?.distinct()?.forEach { name ->
            for (u in listOf("https://www.${site.domain}", "https://${site.domain}", "https://m.${site.domain}")) {
                cm.setCookie(u, "$name=; Max-Age=0; Path=/")
                cm.setCookie(u, "$name=; Max-Age=0; Path=/; Domain=.${site.domain}")
            }
        }
        cm.flush()
    }

    /**
     * Netscape cookies file for yt-dlp with the logged-in cookies of this link's site, or null if the user
     * is not logged in there. A new file each time (yt-dlp rewrites it).
     */
    fun cookiesFile(c: Context, url: String): File? {
        val site = siteFor(url) ?: return null
        val raw = cookieString(site.domain) ?: return null
        if (!raw.contains(site.sessionCookie + "=")) return null
        val sb = StringBuilder("# Netscape HTTP Cookie File\n")
        val seen = HashSet<String>()
        raw.split(';').map { it.trim() }.filter { it.contains('=') }.forEach { kv ->
            val name = kv.substringBefore('='); val value = kv.substringAfter('=')
            if (!seen.add(name)) return@forEach
            sb.append('.').append(site.domain).append("\tTRUE\t/\tTRUE\t2147483647\t").append(name).append('\t').append(value).append('\n')
        }
        val f = File(c.cacheDir, "ck_${site.domain}_${System.nanoTime()}.txt")
        f.writeText(sb.toString())
        return f
    }

    /** yt-dlp says the video needs a login / age check. */
    fun isLoginError(err: String): Boolean {
        val e = err.lowercase()
        return listOf(
            "isn't available to everyone", "certain audiences", "login required", "log in", "login", "sign in",
            "cookies", "age-restricted", "age restricted", "confirm your age", "inappropriate", "private",
            "requested content is not available", "rate-limit", "restricted", "authentication",
        ).any { e.contains(it) }
    }
}
