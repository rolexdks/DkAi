package com.dk.videoeditor.engine.audio

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

/** One copyright-free sound: a sound effect or a background music track. */
@Serializable
data class SoundInfo(
    val id: String,
    val name: String,
    val cat: String,
    val durMs: Long = 0,
    val size: Long = 0,
    /** direct link on the original site (Wikimedia Commons / archive.org). Empty = DK original (repo only). */
    val url: String = "",
    val license: String = "",
    /** page of the original (licence proof) */
    val src: String = "",
    val artist: String = "",
    /** extra sections, e.g. "Trending" */
    val also: List<String> = emptyList(),
) {
    fun inCategory(c: String) = cat == c || c in also
}

@Serializable
data class SoundCatalog(
    val version: Int = 1,
    val sfxCategories: List<String> = emptyList(),
    val musicCategories: List<String> = emptyList(),
    val sfx: List<SoundInfo> = emptyList(),
    val music: List<SoundInfo> = emptyList(),
)

/**
 * Online library of copyright-free sound effects and background music.
 *  - DK original SFX (made by DK, CC0) + Wikimedia Commons CC0 / public-domain SFX
 *  - FreePD public-domain music (archive.org)
 * The list is bundled in the APK (always visible), the sounds themselves download once when used:
 * straight from the original site first, then from the DK repo copy (fast CDN) as fallback.
 */
object SoundLibrary {
    /** DK repo copies (fast CDN). Tests point the first one at the commit being tested. */
    @Volatile var MIRRORS = listOf(
        "https://raw.githubusercontent.com/rolexdks/DkAi/main/sounds/",
        "https://cdn.jsdelivr.net/gh/rolexdks/DkAi@main/sounds/",
    )
        internal set
    fun useTestMirror(base: String) { MIRRORS = listOf(base.trimEnd('/') + "/sounds/") + MIRRORS }

    /** Hindi helper labels for the section chips. */
    val hindi = mapOf(
        "Trending" to "ट्रेंडिंग", "Cartoon" to "कार्टून", "Whoosh & Transition" to "व्हूश / ट्रांज़िशन", "Cinematic" to "सिनेमैटिक",
        "Impact & Hit" to "हिट / मार", "Pop & Bubble" to "पॉप / बबल", "Funny Voices" to "मज़ेदार आवाज़ें", "Human & Voice" to "इंसानी आवाज़",
        "Animals" to "जानवर", "Nature" to "प्रकृति / मौसम", "Celebration & Wedding" to "शादी / जश्न", "Horror" to "डरावना",
        "Magic" to "जादू", "Game & Retro" to "गेम", "UI & Click" to "क्लिक / UI", "Notification & Alert" to "नोटिफिकेशन",
        "Music Stings" to "म्यूज़िक स्टिंग", "Everyday" to "रोज़मर्रा",
        "Vlog & Happy" to "व्लॉग / खुशी", "Cartoon & Funny" to "कार्टून / फनी", "Fact & Documentary" to "फैक्ट / डॉक्यूमेंट्री",
        "Cinematic & Epic" to "सिनेमैटिक / एपिक", "Romantic & Wedding" to "रोमांटिक / शादी", "Sad & Emotional" to "दुखी / इमोशनल",
        "Horror & Suspense" to "हॉरर / सस्पेंस", "Lo-fi & Electronic" to "लो-फाई / इलेक्ट्रॉनिक", "World & Desi" to "देसी / वर्ल्ड",
        "Calm & Background" to "शांत / बैकग्राउंड", "Festival" to "त्योहार",
    )
    fun label(cat: String) = hindi[cat] ?: cat

    private val json = Json { ignoreUnknownKeys = true }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var dir: File? = null

    private val _catalog = MutableStateFlow(SoundCatalog())
    val catalog: StateFlow<SoundCatalog> = _catalog

    /** id -> download progress 0..1 (present while downloading). */
    private val _progress = MutableStateFlow<Map<String, Float>>(emptyMap())
    val progress: StateFlow<Map<String, Float>> = _progress
    private val locks = ConcurrentHashMap<String, Mutex>()

    @Synchronized
    fun init(context: Context) {
        if (dir != null) return
        val d = File(context.filesDir, "sounds").apply { mkdirs() }
        File(d, "sfx").mkdirs(); File(d, "music").mkdirs()
        dir = d
        runCatching {
            val bundled = json.decodeFromString(SoundCatalog.serializer(), context.assets.open("sounds_catalog.json").bufferedReader().use { it.readText() })
            val f = File(d, "catalog.json")
            val cached = if (f.exists()) runCatching { json.decodeFromString(SoundCatalog.serializer(), f.readText()) }.getOrNull() else null
            _catalog.value = if (cached != null && cached.version >= bundled.version && cached.sfx.size + cached.music.size >= bundled.sfx.size + bundled.music.size / 2) cached else bundled
        }
        scope.launch {
            val text = getText("catalog.json") ?: return@launch
            runCatching {
                val c = json.decodeFromString(SoundCatalog.serializer(), text)
                if (c.sfx.isNotEmpty() && c.version >= _catalog.value.version) { _catalog.value = c; File(d, "catalog.json").writeText(text) }
            }
        }
    }

    fun isMusic(s: SoundInfo) = s.id.startsWith("fpd_")

    private fun target(s: SoundInfo): File {
        val d = dir ?: error("SoundLibrary.init first")
        return if (isMusic(s)) File(d, "music/${s.id}.mp3") else File(d, "sfx/${s.id}.${ext(s)}")
    }
    private fun ext(s: SoundInfo): String = if (s.url.isEmpty()) "m4a" else s.url.substringBefore('?').substringAfterLast('.', "m4a").lowercase().take(4)

    /** Already on the phone (no internet needed). */
    fun localFile(s: SoundInfo): File? {
        if (dir == null) return null
        target(s).takeIf { it.exists() && it.length() > 500 }?.let { return it }
        // the repo copy (m4a) may have been used instead of the original
        val m = File(dir, "sfx/${s.id}.m4a")
        return m.takeIf { !isMusic(s) && it.exists() && it.length() > 500 }
    }

    /** A URL that can be played right away (preview) - local file if downloaded, else the online file. */
    fun previewUri(s: SoundInfo): String = localFile(s)?.absolutePath
        ?: if (isMusic(s)) s.url else MIRRORS[0] + "sfx/${s.id}.m4a" // small repo copy starts instantly

    /**
     * Downloads the sound once (original site first, then DK mirrors) and returns the local file,
     * or null with no internet. Every file is checked to really contain audio before it is used.
     */
    suspend fun download(context: Context, s: SoundInfo): File? = withContext(Dispatchers.IO) {
        init(context)
        localFile(s)?.let { return@withContext it }
        val lock = locks.getOrPut(s.id) { Mutex() }
        lock.withLock {
            localFile(s)?.let { return@withLock it }
            val sources = buildList {
                if (s.url.isNotEmpty()) add(s.url to target(s))
                if (!isMusic(s)) MIRRORS.forEach { add(it + "sfx/${s.id}.m4a" to File(dir, "sfx/${s.id}.m4a")) }
            }
            _progress.update { it + (s.id to 0f) }
            try {
                for ((url, dest) in sources) {
                    val tmp = File(dest.path + ".part")
                    if (fetch(url, tmp, s.size) { p -> _progress.update { m -> m + (s.id to p) } } && hasAudio(tmp) && tmp.renameTo(dest)) return@withLock dest
                    tmp.delete()
                }
                null
            } finally { _progress.update { it - s.id } }
        }
    }

    private fun hasAudio(f: File): Boolean = try {
        val ex = MediaExtractor(); ex.setDataSource(f.absolutePath)
        val ok = (0 until ex.trackCount).any { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true }
        ex.release(); ok
    } catch (_: Exception) { false }

    private fun open(url: String): HttpURLConnection {
        var u = URL(url)
        repeat(5) {
            val c = u.openConnection() as HttpURLConnection
            c.connectTimeout = 12_000; c.readTimeout = 30_000; c.instanceFollowRedirects = true
            c.setRequestProperty("User-Agent", "DkVideoEditor/1.0 (Android; https://github.com/rolexdks/DkAi)")
            val code = c.responseCode
            if (code in 300..399) { // also follows https -> other host redirects (archive.org)
                val loc = c.getHeaderField("Location") ?: return c
                c.disconnect(); u = URL(u, loc); return@repeat
            }
            return c
        }
        return u.openConnection() as HttpURLConnection
    }

    private fun fetch(url: String, tmp: File, expected: Long, onProgress: (Float) -> Unit): Boolean = try {
        val c = open(url)
        try {
            if (c.responseCode != 200) false else {
                val total = c.contentLengthLong.takeIf { it > 0 } ?: expected
                var done = 0L; var last = 0L
                c.inputStream.use { inp ->
                    FileOutputStream(tmp).use { out ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val n = inp.read(buf); if (n < 0) break
                            out.write(buf, 0, n); done += n
                            if (total > 0 && done - last > 64 * 1024) { last = done; onProgress((done.toFloat() / total).coerceIn(0f, 1f)) }
                        }
                    }
                }
                tmp.length() > 500
            }
        } finally { c.disconnect() }
    } catch (_: Exception) { false }

    private fun getText(path: String): String? {
        for (base in MIRRORS) {
            try {
                val c = open(base + path)
                try { if (c.responseCode == 200) return c.inputStream.use { it.readBytes().toString(Charsets.UTF_8) } } finally { c.disconnect() }
            } catch (_: Exception) { /* next mirror */ }
        }
        return null
    }
}
