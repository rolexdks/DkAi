package com.dk.videoeditor.downloader

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull

/** One stream offered by the site (as listed by yt-dlp -J). */
@Serializable
data class Fmt(
    val id: String,
    val ext: String,
    val vcodec: String? = null,
    val acodec: String? = null,
    val width: Int = 0,
    val height: Int = 0,
    val fps: Double = 0.0,
    val tbr: Double = 0.0,
    val abr: Double = 0.0,
    val size: Long = 0,
    val protocol: String = "https",
    val note: String = "",
    val dynamicRange: String? = null,
    /** direct stream link + the headers the site wants (used by the fast multi-connection download / player) */
    val url: String? = null,
    val headers: Map<String, String> = emptyMap(),
) {
    val hasVideo get() = vcodec != null && vcodec != "none"
    val hasAudio get() = acodec != null && acodec != "none"
    val shortEdge get() = if (width > 0 && height > 0) minOf(width, height) else height
    private val vc get() = vcodec.orEmpty().lowercase()
    private val ac get() = acodec.orEmpty().lowercase()
    val isAvc get() = vc.startsWith("avc") || vc.startsWith("h264")
    val isHevc get() = vc.startsWith("hev") || vc.startsWith("hvc") || vc.startsWith("h265")
    val isAv1 get() = vc.startsWith("av01") || vc == "av1"
    val isVp9 get() = vc.startsWith("vp9") || vc.startsWith("vp09") || vc.startsWith("vp8")
    val isAac get() = ac.startsWith("mp4a") || ac == "aac"
    val isOpus get() = ac.startsWith("opus") || ac.startsWith("vorbis")
    val isHls get() = protocol.contains("m3u8")
    /** a plain file on a web server: can be fetched with many connections at once */
    val isPlainHttp get() = url != null && (protocol == "https" || protocol == "http")
    val isStoryboard get() = ext == "mhtml" || note.contains("storyboard", true)
}

@Serializable
data class MediaInfo(
    val url: String,
    val title: String,
    val uploader: String? = null,
    val site: String? = null,
    val thumbnail: String? = null,
    val durationSec: Double = 0.0,
    val formats: List<Fmt> = emptyList(),
)

/** What the user can pick in the popup. */
@Serializable
data class DlChoice(
    val key: String,
    val label: String,
    val detail: String,
    val audioOnly: Boolean,
    /** format ids to download: 1 = single file, 2 = video + audio merged on the phone */
    val parts: List<String>,
    /** output container: mp4, webm, m4a, opus/webm audio */
    val ext: String,
    val sizeBytes: Long,
    val height: Int = 0,
    /** extract only the audio track from a muxed file (sites that have no audio-only stream) */
    val extractAudio: Boolean = false,
    /** remux a single HLS (.ts) download into a clean MP4 */
    val remux: Boolean = false,
    /**
     * the site has this quality only as VP9 / AV1 (YouTube 2K/4K/8K): it is converted to an H.264 MP4
     * after download, so it plays in every gallery and can be uploaded to Instagram (takes longer)
     */
    val convert: Boolean = false,
)

object MediaParser {
    private val json = Json { ignoreUnknownKeys = true }

    fun parse(text: String, fallbackUrl: String): MediaInfo {
        // yt-dlp -J prints one JSON object; a playlist URL gives {"_type":"playlist","entries":[...]}
        val start = text.indexOf('{')
        require(start >= 0) { "No video information" }
        var root = json.parseToJsonElement(text.substring(start)) as JsonObject
        if (root.str("_type") == "playlist") {
            val first = (root["entries"] as? JsonArray)?.firstOrNull { it is JsonObject } as? JsonObject
            if (first != null) root = first
        }
        val fmts = ArrayList<Fmt>()
        (root["formats"] as? JsonArray)?.forEach { el ->
            val o = el as? JsonObject ?: return@forEach
            fmts += fmtOf(o) ?: return@forEach
        }
        if (fmts.isEmpty() && root.str("url") != null) fmtOf(root)?.let { fmts += it }
        return MediaInfo(
            url = root.str("webpage_url") ?: root.str("original_url") ?: fallbackUrl,
            title = (root.str("title") ?: root.str("fulltitle") ?: "video").take(150),
            uploader = root.str("uploader") ?: root.str("channel"),
            site = root.str("extractor_key") ?: root.str("extractor"),
            thumbnail = root.str("thumbnail") ?: ((root["thumbnails"] as? JsonArray)?.lastOrNull() as? JsonObject)?.str("url"),
            durationSec = root.num("duration") ?: 0.0,
            formats = fmts,
        )
    }

    private fun fmtOf(o: JsonObject): Fmt? {
        val id = o.str("format_id") ?: return null
        return Fmt(
            id = id,
            ext = o.str("ext") ?: "mp4",
            vcodec = o.str("vcodec"),
            acodec = o.str("acodec"),
            width = o.num("width")?.toInt() ?: 0,
            height = o.num("height")?.toInt() ?: 0,
            fps = o.num("fps") ?: 0.0,
            tbr = o.num("tbr") ?: 0.0,
            abr = o.num("abr") ?: 0.0,
            size = (o.num("filesize") ?: o.num("filesize_approx") ?: 0.0).toLong(),
            protocol = o.str("protocol") ?: "https",
            note = o.str("format_note") ?: o.str("format") ?: "",
            dynamicRange = o.str("dynamic_range"),
            url = o.str("url"),
            headers = (o["http_headers"] as? JsonObject)?.mapNotNull { (k, v) -> (v as? JsonPrimitive)?.contentOrNull?.let { k to it } }?.toMap().orEmpty(),
        )
    }

    private fun JsonObject.str(k: String): String? = (this[k] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
    private fun JsonObject.num(k: String): Double? = (this[k] as? JsonPrimitive)?.let { it.doubleOrNull ?: it.longOrNull?.toDouble() }

    // ------------------------------------------------------------------ choices

    fun qualityName(shortEdge: Int): String = when {
        shortEdge >= 4000 -> "8K"
        shortEdge >= 2000 -> "4K"
        shortEdge >= 1400 -> "2K"
        shortEdge >= 1000 -> "1080p"
        shortEdge >= 700 -> "720p"
        shortEdge >= 460 -> "480p"
        shortEdge >= 340 -> "360p"
        shortEdge >= 220 -> "240p"
        shortEdge > 0 -> "${shortEdge}p"
        else -> "वीडियो"
    }

    private fun qualityTag(shortEdge: Int): String = when {
        shortEdge >= 4000 -> "Ultra HD"
        shortEdge >= 2000 -> "Ultra HD"
        shortEdge >= 1400 -> "Quad HD"
        shortEdge >= 1000 -> "Full HD"
        shortEdge >= 700 -> "HD"
        else -> "SD"
    }

    /** Estimated bytes of a stream. */
    fun sizeOf(f: Fmt, durationSec: Double): Long = when {
        f.size > 0 -> f.size
        f.tbr > 0 && durationSec > 0 -> (f.tbr * 1000 / 8 * durationSec).toLong()
        else -> 0L
    }

    /**
     * Builds the list shown in the popup: every real video quality the site has (8K/4K/2K/1080p/…)
     * and audio-only options. All files are made without ffmpeg: video + audio are merged on the phone
     * with Android's MediaMuxer, so only pairs it can write are offered (H.264/H.265/AV1 + AAC -> MP4,
     * VP9 + Opus -> WebM).
     */
    fun choices(info: MediaInfo, sdk: Int = 34): List<DlChoice> {
        val dur = info.durationSec
        val all = info.formats.filter { !it.isStoryboard && it.protocol != "mhtml" }
        val videoOnly = all.filter { it.hasVideo && !it.hasAudio }
        val muxed = all.filter { it.hasVideo && it.hasAudio }
        // formats with unknown codecs (some sites): treat as muxed single files
        val unknown = all.filter { it.vcodec == null && it.acodec == null && it.height > 0 }
        val audioOnly = all.filter { it.hasAudio && !it.hasVideo }
        val bestAac = audioOnly.filter { it.isAac && !it.isHls }.maxByOrNull { maxOf(it.abr, it.tbr) }
            ?: audioOnly.filter { it.isAac }.maxByOrNull { maxOf(it.abr, it.tbr) }
        val bestOpus = audioOnly.filter { it.isOpus && it.ext == "webm" }.maxByOrNull { maxOf(it.abr, it.tbr) }

        val out = ArrayList<DlChoice>()
        val edges = (videoOnly + muxed + unknown).map { it.shortEdge }.filter { it > 0 }.distinct().sortedDescending()
        val seenLabels = HashSet<String>()
        for (edge in edges) {
            val name = qualityName(edge)
            if (!seenLabels.add(name)) continue // e.g. 1080 and 1088: keep the best of that class only
            val sameClass = { f: Fmt -> qualityName(f.shortEdge) == name }
            val pick: DlChoice? = run {
                // 1) separate video + AAC -> MP4 (best for gallery + editing)
                val mp4v = videoOnly.filter { sameClass(it) && it.ext == "mp4" && (it.isAvc || it.isHevc) }
                    .sortedWith(compareByDescending<Fmt> { if (it.isAvc) 2 else if (it.isHevc) 1 else 0 }.thenByDescending { it.fps }.thenByDescending { it.tbr })
                    .firstOrNull()
                val muxedBest = muxed.filter { sameClass(it) }.sortedWith(compareByDescending<Fmt> { if (it.ext == "mp4") 1 else 0 }.thenByDescending { it.tbr }).firstOrNull()
                    ?: unknown.filter { sameClass(it) }.maxByOrNull { it.tbr }
                if (mp4v != null && bestAac != null) {
                    // a muxed file of the same quality is simpler (no merge) when the site has one
                    if (muxedBest != null && muxedBest.ext == "mp4" && !muxedBest.isHls && muxedBest.tbr >= mp4v.tbr * 0.8) single(muxedBest, name, edge, dur)
                    else DlChoice(
                        "v$edge", label(name, edge, mp4v), detail("MP4", mp4v, bestAac), false,
                        listOf(mp4v.id, bestAac.id), "mp4", sizeOf(mp4v, dur) + sizeOf(bestAac, dur), edge,
                    )
                } else if (muxedBest != null) {
                    single(muxedBest, name, edge, dur)
                } else {
                    // 2) only VP9 / AV1 (YouTube 2K/4K/8K): download it and convert to an H.264 MP4 with sound,
                    //    because WebM / AV1 files do not show in many galleries and Instagram refuses them
                    val hi = mp4v ?: videoOnly.filter { sameClass(it) && (it.isVp9 || it.isAv1) }
                        .sortedWith(compareByDescending<Fmt> { if (it.isVp9) 1 else 0 }.thenByDescending { it.fps }.thenByDescending { it.tbr }).firstOrNull()
                    val aud = bestAac ?: bestOpus
                    if (hi != null && aud != null) DlChoice(
                        "v$edge", label(name, edge, hi), "MP4 · " + (if (hi.width > 0 && hi.height > 0) "${hi.width}×${hi.height} · " else "") + (if (hi.isAvc || hi.isHevc) "आवाज़ AAC में बदलेगी" else "H.264 में बदलेगा · ऑडियो के साथ"), false,
                        listOf(hi.id, aud.id), "mp4", sizeOf(hi, dur) + sizeOf(aud, dur), edge, convert = true,
                    ) else null
                }
            }
            if (pick != null) out += pick
        }
        // audio
        if (bestAac != null) out += DlChoice("a_m4a", "ऑडियो M4A", "AAC ${kbps(bestAac)} · गाना / म्यूज़िक", true, listOf(bestAac.id), "m4a", sizeOf(bestAac, dur))
        if (bestOpus != null) out += DlChoice("a_opus", "ऑडियो Opus", "Opus ${kbps(bestOpus)} · छोटी फ़ाइल", true, listOf(bestOpus.id), "webm", sizeOf(bestOpus, dur))
        if (bestAac == null && bestOpus == null) {
            // no audio-only stream (Instagram / Facebook often): take the smallest muxed MP4 and keep its audio track
            val src = muxed.filter { it.ext == "mp4" }.minByOrNull { it.tbr.takeIf { t -> t > 0 } ?: Double.MAX_VALUE }
            if (src != null) out += DlChoice("a_m4a", "ऑडियो M4A", "वीडियो से आवाज़ निकाली जाएगी", true, listOf(src.id), "m4a", sizeOf(src, dur) / 6, extractAudio = true, remux = src.isHls)
        }
        if (out.none { !it.audioOnly } && all.isNotEmpty()) {
            // nothing we could classify: let yt-dlp choose the best single file
            out.add(0, DlChoice("best", "बेस्ट क्वालिटी", "साइट की सबसे अच्छी फ़ाइल", false, listOf("best"), all.last().ext, 0, remux = all.last().isHls))
        }
        return out
    }

    private fun single(f: Fmt, name: String, edge: Int, dur: Double) = DlChoice(
        "v$edge", label(name, edge, f), detail(f.ext.uppercase(), f, null), false, listOf(f.id),
        if (f.isHls) "mp4" else f.ext, sizeOf(f, dur), edge, remux = f.isHls,
    )

    private fun label(name: String, edge: Int, f: Fmt): String {
        val fps = if (f.fps >= 48) " ${f.fps.toInt()}fps" else ""
        val hdr = if (f.dynamicRange?.startsWith("HDR") == true) " HDR" else ""
        return "$name$fps$hdr · ${qualityTag(edge)}"
    }

    private fun detail(container: String, v: Fmt, a: Fmt?): String {
        val codec = when { v.isAvc -> "H.264"; v.isHevc -> "H.265"; v.isAv1 -> "AV1"; v.isVp9 -> "VP9"; else -> v.vcodec ?: "" }
        val res = if (v.width > 0 && v.height > 0) "${v.width}×${v.height}" else ""
        return listOf(container, res, codec, if (a != null) "ऑडियो के साथ" else if (v.hasAudio) "ऑडियो के साथ" else "").filter { it.isNotBlank() }.joinToString(" · ")
    }

    private fun kbps(f: Fmt): String = maxOf(f.abr, f.tbr).takeIf { it > 0 }?.let { "${it.toInt()} kbps" } ?: ""

    fun humanSize(b: Long): String = when {
        b <= 0 -> ""
        b >= 1L shl 30 -> "%.2f GB".format(b / (1024.0 * 1024 * 1024))
        b >= 1L shl 20 -> "%.1f MB".format(b / (1024.0 * 1024))
        else -> "${b / 1024} KB"
    }

    private val videoHosts = listOf(
        "youtube.com", "youtu.be", "instagram.com", "facebook.com", "fb.watch", "fb.com", "x.com", "twitter.com",
        "tiktok.com", "vimeo.com", "dailymotion.com", "threads.net", "reddit.com", "redd.it", "pinterest.", "pin.it",
        "snapchat.com", "linkedin.com", "twitch.tv", "sharechat.com", "mojapp.in", "moj.", "josh", "likee.", "rumble.com",
    )

    /** Known video site (used for the "copied link" prompt; any site can still be pasted by hand). */
    fun isVideoSite(url: String): Boolean {
        val host = runCatching { java.net.URI(url).host?.lowercase() }.getOrNull() ?: return false
        return videoHosts.any { host.contains(it) }
    }

    /** First http(s) link inside shared text ("Check this out https://youtu.be/xyz"). */
    fun findUrl(text: String?): String? {
        text ?: return null
        val m = Regex("""https?://[^\s<>"']+""").find(text) ?: return null
        return m.value.trimEnd('.', ',', ')', ']', '!', '?')
    }
}
