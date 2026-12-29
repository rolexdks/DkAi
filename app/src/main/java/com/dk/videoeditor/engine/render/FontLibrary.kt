package com.dk.videoeditor.engine.render

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Typeface
import android.util.LruCache
import androidx.core.content.res.ResourcesCompat
import com.dk.videoeditor.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

/** [resId] != 0 = bundled in the APK, else downloaded on demand. */
data class DkFont(val id: String, val name: String, val categories: Set<String>, val resId: Int = 0, val size: Long = 0) {
    val bundled get() = resId != 0
}

@Serializable
private data class FontEntry(val id: String, val name: String, val cats: List<String> = emptyList(), val size: Long = 0, val sha: String = "")

@Serializable
private data class FontCatalog(val version: Int = 1, val fonts: List<FontEntry> = emptyList())

/**
 * Fonts (all OFL / Apache 2.0). Only 4 small fonts are inside the APK, the other 150+ are
 * downloaded from the public repo (fonts/ folder) the first time they are used, so the app
 * stays small. A project that uses a font which is not on this phone yet downloads it by itself.
 */
object FontLibrary {
    private val BASES = listOf(
        "https://raw.githubusercontent.com/rolexdks/DkAi/main/fonts/",
        "https://cdn.jsdelivr.net/gh/rolexdks/DkAi@main/fonts/",
    )
    val categories = listOf("All", "Downloaded", "Hindi", "Cinematic", "Simple", "Bold", "Tech", "Elegant", "Retro", "Playful", "Handwritten", "Seasonal")

    /** Hindi names for the category chips. */
    val categoryHindi = mapOf(
        "All" to "सभी", "Downloaded" to "डाउनलोड हुए", "Hindi" to "हिंदी", "Cinematic" to "सिनेमैटिक", "Simple" to "सिंपल",
        "Bold" to "बोल्ड", "Tech" to "टेक", "Elegant" to "सुंदर", "Retro" to "रेट्रो", "Playful" to "मज़ेदार",
        "Handwritten" to "हाथ की लिखावट", "Seasonal" to "त्योहार/हॉरर",
    )

    private val builtIn = listOf(
        DkFont("poppins", "Poppins", setOf("Simple"), R.font.poppins),
        DkFont("hind", "Hind (हिंदी)", setOf("Simple", "Hindi"), R.font.hind),
        DkFont("anton", "Anton", setOf("Bold", "Cinematic"), R.font.anton),
        DkFont("righteous", "Righteous", setOf("Simple", "Retro"), R.font.righteous),
    )

    private val json = Json { ignoreUnknownKeys = true }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var dir: File? = null
    private var appCtx: Context? = null
    private val cache = ConcurrentHashMap<String, Typeface>()
    private val previews = LruCache<String, Bitmap>(200)
    private val autoRequested = ConcurrentHashMap.newKeySet<String>()

    private val _all = MutableStateFlow(builtIn)
    val all: StateFlow<List<DkFont>> = _all
    val fonts: List<DkFont> get() = _all.value

    private val _installed = MutableStateFlow<Set<String>>(builtIn.map { it.id }.toSet())
    val installed: StateFlow<Set<String>> = _installed
    private val _downloading = MutableStateFlow<Set<String>>(emptySet())
    val downloading: StateFlow<Set<String>> = _downloading
    private val _status = MutableStateFlow<String?>(null)
    val status: StateFlow<String?> = _status
    /** Goes up every time a font is installed: renderers redraw (fallback font -> real font). */
    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version

    @Synchronized
    fun init(context: Context) {
        if (dir != null) return
        appCtx = context.applicationContext
        val d = File(context.filesDir, "fonts").apply { mkdirs() }
        File(d, "preview").mkdirs()
        dir = d
        val list = runCatching {
            val f = File(d, "catalog.json")
            val text = if (f.exists()) f.readText() else context.assets.open("fonts_catalog.json").bufferedReader().use { it.readText() }
            json.decodeFromString(FontCatalog.serializer(), text)
        }.getOrNull()
        list?.let { setCatalog(it) }
        _installed.value = _installed.value + (d.listFiles()?.filter { it.name.endsWith(".ttf") && it.length() > 1000 }?.map { it.name.removeSuffix(".ttf") } ?: emptyList())
        scope.launch { refresh() }
    }

    private fun setCatalog(c: FontCatalog) {
        val ids = builtIn.map { it.id }.toSet()
        _all.value = builtIn + c.fonts.filter { it.id !in ids }.map { DkFont(it.id, it.name, it.cats.toSet(), 0, it.size) }
    }

    /** Newest font list from the repo (new fonts appear without an app update). */
    suspend fun refresh() {
        val d = dir ?: return
        val text = withContext(Dispatchers.IO) { getBytes("catalog.json")?.toString(Charsets.UTF_8) } ?: return
        runCatching {
            val c = json.decodeFromString(FontCatalog.serializer(), text)
            if (c.fonts.isNotEmpty()) { setCatalog(c); File(d, "catalog.json").writeText(text) }
        }
    }

    fun isInstalled(id: String) = id in _installed.value

    fun byId(id: String) = _all.value.firstOrNull { it.id == id }

    fun inCategory(cat: String): List<DkFont> = when (cat) {
        "All" -> _all.value
        "Downloaded" -> _all.value.filter { it.id in _installed.value }
        else -> _all.value.filter { cat in it.categories }
    }

    /** Typeface for rendering. A missing font is downloaded in the background and a fallback is used meanwhile. */
    fun typeface(context: Context, id: String): Typeface {
        cache[id]?.let { return it }
        if (dir == null) init(context)
        val f = byId(id)
        val tf: Typeface? = when {
            f?.bundled == true -> runCatching { ResourcesCompat.getFont(context, f.resId) }.getOrNull()
            else -> dir?.let { File(it, "$id.ttf") }?.takeIf { it.exists() && it.length() > 1000 }
                ?.let { file -> runCatching { Typeface.createFromFile(file) }.getOrNull() }
        }
        if (tf != null) { cache[id] = tf; return tf }
        if (f != null && !f.bundled && autoRequested.add(id)) scope.launch { download(id) }
        return fallback(context, id)
    }

    private fun fallback(context: Context, id: String): Typeface {
        val hindi = byId(id)?.categories?.contains("Hindi") == true
        val fb = if (hindi) builtIn[1] else builtIn[0]
        return cache[fb.id] ?: (runCatching { ResourcesCompat.getFont(context, fb.resId) }.getOrNull() ?: Typeface.DEFAULT).also { cache[fb.id] = it }
    }

    /** Downloads one font. Returns true when it can be used. */
    suspend fun download(id: String): Boolean {
        if (isInstalled(id)) return true
        val d = dir ?: return false
        if (byId(id) == null) return false
        _downloading.value = _downloading.value + id
        try {
            val bytes = withContext(Dispatchers.IO) { getBytes("files/$id.ttf") }
            if (bytes == null || bytes.size < 1000) { _status.value = "फ़ॉन्ट डाउनलोड नहीं हुआ। इंटरनेट चेक करें।"; autoRequested.remove(id); return false }
            withContext(Dispatchers.IO) {
                val tmp = File(d, "$id.ttf.part"); tmp.writeBytes(bytes); tmp.renameTo(File(d, "$id.ttf"))
            }
            cache.remove(id)
            _installed.value = _installed.value + id
            _status.value = null
            _version.value = _version.value + 1
            return true
        } finally { _downloading.value = _downloading.value - id }
    }

    private val _bulk = MutableStateFlow<Pair<Int, Int>?>(null)
    /** "Download all" in the background: (done, total), null when not running. */
    val bulk: StateFlow<Pair<Int, Int>?> = _bulk
    private var bulkJob: kotlinx.coroutines.Job? = null

    /** Downloads every font that is not on the phone yet, in the background (keeps going when the panel closes). */
    fun startDownloadAll() {
        if (bulkJob?.isActive == true) return
        val ids = _all.value.filter { !it.bundled && !isInstalled(it.id) }.map { it.id }
        if (ids.isEmpty()) return
        val done = java.util.concurrent.atomic.AtomicInteger(0)
        _bulk.value = 0 to ids.size
        bulkJob = scope.launch {
            val sem = Semaphore(4)
            ids.map { id -> async { sem.withPermit { runCatching { download(id) } }; _bulk.value = done.incrementAndGet() to ids.size } }.awaitAll()
        }.also { it.invokeOnCompletion { _bulk.value = null } }
    }

    fun cancelDownloadAll() { bulkJob?.cancel() }

    /** Downloads every font in a list (4 at a time). */
    suspend fun downloadAll(ids: List<String>) = coroutineScope {
        val sem = Semaphore(4)
        ids.filter { !isInstalled(it) }.map { id -> async { sem.withPermit { download(id) } } }.awaitAll()
    }

    /** Starts the downloads of the fonts a project uses (so old projects look right). */
    fun ensure(ids: Collection<String>) {
        ids.filter { !isInstalled(it) && byId(it)?.bundled == false && autoRequested.add(it) }.forEach { scope.launch { download(it) } }
    }

    /** Tiny picture of the font name (for fonts that are not downloaded yet). */
    suspend fun preview(id: String): Bitmap? {
        previews.get(id)?.let { return it }
        val d = dir ?: return null
        return withContext(Dispatchers.IO) {
            val f = File(d, "preview/$id.png")
            if (!f.exists()) { val b = getBytes("preview/$id.png") ?: return@withContext null; runCatching { f.writeBytes(b) } }
            val bmp = runCatching { BitmapFactory.decodeFile(f.absolutePath) }.getOrNull()
            if (bmp == null) f.delete() else previews.put(id, bmp)
            bmp
        }
    }

    private fun getBytes(path: String): ByteArray? {
        for (base in BASES) {
            try {
                val c = URL(base + path).openConnection() as HttpURLConnection
                c.connectTimeout = 10_000; c.readTimeout = 30_000
                c.setRequestProperty("User-Agent", "DkVideoEditor")
                try { if (c.responseCode == 200) return c.inputStream.use { it.readBytes() } } finally { c.disconnect() }
            } catch (_: Exception) { /* next mirror */ }
        }
        return null
    }
}
