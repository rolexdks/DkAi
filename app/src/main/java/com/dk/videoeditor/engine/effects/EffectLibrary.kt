package com.dk.videoeditor.engine.effects

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

@Serializable
data class EffectInfo(
    val id: String,
    val name: String,
    /** video | body | photo */
    val category: String,
    val group: String,
    /** needs a person mask (body tracking) */
    val mask: Boolean = false,
    /** default length on the timeline */
    val ms: Long = 3000,
    val sha: String = "",
    /** minimum app prelude version */
    val min: Int = 1,
    /** extra sections the effect is also shown in (e.g. "Trending") */
    val also: List<String> = emptyList(),
) {
    fun inGroup(g: String) = group == g || g in also
}

@Serializable
data class EffectCatalog(val version: Int = 1, val prelude: Int = 1, val effects: List<EffectInfo> = emptyList())

/**
 * Downloadable effects (Video / Body / Photo). Nothing is bundled in the APK: the catalog, the
 * GLSL code and the animated previews come from the public GitHub repo (effects/ folder) and are
 * kept in filesDir/effects. New effects appear without an app update.
 */
object EffectLibrary {
    private val BASES = listOf(
        "https://raw.githubusercontent.com/rolexdks/DkAi/main/effects/",
        "https://cdn.jsdelivr.net/gh/rolexdks/DkAi@main/effects/",
    )
    /** Preview sprite: [PREVIEW_FRAMES] square frames side by side. */
    const val PREVIEW_FRAMES = 4
    /** Bump when the preview images are re-rendered, so phones fetch the new ones instead of the cached copies. */
    const val PREVIEW_VERSION = 3
    private const val PREVIEW_DIR = "preview_v$PREVIEW_VERSION"

    private val json = Json { ignoreUnknownKeys = true }
    private var dir: File? = null
    private val codes = ConcurrentHashMap<String, String>()
    private val previews = LruCache<String, Bitmap>(120)
    private var lastFetch = 0L

    private val _catalog = MutableStateFlow<List<EffectInfo>>(emptyList())
    val catalog: StateFlow<List<EffectInfo>> = _catalog
    private val _installed = MutableStateFlow<Set<String>>(emptySet())
    val installed: StateFlow<Set<String>> = _installed
    private val _downloading = MutableStateFlow<Set<String>>(emptySet())
    val downloading: StateFlow<Set<String>> = _downloading
    private val _status = MutableStateFlow<String?>(null)
    /** null = ok, else an error / progress message for the panel */
    val status: StateFlow<String?> = _status
    private val _loading = MutableStateFlow(false)
    val loading: StateFlow<Boolean> = _loading
    /** Effects whose shader failed to compile on this phone. */
    val broken: MutableSet<String> = ConcurrentHashMap.newKeySet()

    @Synchronized
    fun init(context: Context) {
        if (dir != null) return
        val d = File(context.filesDir, "effects").apply { mkdirs() }
        File(d, "glsl").mkdirs(); File(d, PREVIEW_DIR).mkdirs()
        File(d, "preview").takeIf { it.isDirectory }?.deleteRecursively()   // old previews (busy photo) are replaced
        for (v in 1 until PREVIEW_VERSION) File(d, "preview_v$v").takeIf { it.isDirectory }?.deleteRecursively()
        dir = d
        runCatching {
            val f = File(d, "catalog.json")
            if (f.exists()) _catalog.value = usable(json.decodeFromString(EffectCatalog.serializer(), f.readText()))
        }
        _installed.value = File(d, "glsl").listFiles()?.filter { it.name.endsWith(".glsl") }?.map { it.name.removeSuffix(".glsl") }?.toSet() ?: emptySet()
    }

    private fun usable(c: EffectCatalog) = c.effects.filter { it.min <= EffectPrelude.VERSION }

    fun byId(id: String): EffectInfo? = _catalog.value.firstOrNull { it.id == id }

    /** Downloads the newest catalog (at most every few minutes unless [force]). */
    suspend fun refresh(force: Boolean = false) {
        val d = dir ?: return
        if (!force && _catalog.value.isNotEmpty() && System.currentTimeMillis() - lastFetch < 10 * 60_000) return
        _loading.value = true
        try {
            val text = withContext(Dispatchers.IO) { getText("catalog.json") }
            if (text == null) {
                _status.value = if (_catalog.value.isEmpty()) "No internet: effects list could not be downloaded" else null
                return
            }
            val c = json.decodeFromString(EffectCatalog.serializer(), text)
            withContext(Dispatchers.IO) { File(d, "catalog.json").writeText(text) }
            // an effect changed on the server -> re-download it the next time it is used
            val old = _catalog.value.associateBy { it.id }
            usable(c).forEach { e -> val o = old[e.id]; if (o != null && o.sha != e.sha && e.id in _installed.value) remove(e.id) }
            _catalog.value = usable(c)
            lastFetch = System.currentTimeMillis()
            _status.value = null
        } catch (t: Throwable) {
            if (t is kotlinx.coroutines.CancellationException) throw t
            _status.value = "Effects list error: ${t.javaClass.simpleName}"
        } finally { _loading.value = false }
    }

    private fun remove(id: String) {
        codes.remove(id)
        dir?.let { File(it, "glsl/$id.glsl").delete(); File(it, "$PREVIEW_DIR/$id.jpg").delete() }
        previews.remove(id)
        _installed.value = _installed.value - id
    }

    /** GLSL body of an installed effect (null = not downloaded). Safe to call from the GL thread. */
    fun code(id: String): String? {
        BuiltinEffects.code(id)?.let { return it }
        codes[id]?.let { return it }
        val f = dir?.let { File(it, "glsl/$id.glsl") } ?: return null
        if (!f.exists()) return null
        return runCatching { f.readText() }.getOrNull()?.also { codes[id] = it }
    }

    /** Downloads one effect. Returns true when it is ready to use. */
    suspend fun download(id: String): Boolean {
        if (id in BuiltinEffects.ids) return true
        if (id in _installed.value && code(id) != null) return true
        val d = dir ?: return false
        _downloading.value = _downloading.value + id
        try {
            val text = withContext(Dispatchers.IO) { getText("glsl/$id.glsl") } ?: run {
                _status.value = "Download failed. Check internet and try again."
                return false
            }
            if (!text.contains("fx(")) return false
            withContext(Dispatchers.IO) { File(d, "glsl/$id.glsl").writeText(text) }
            codes[id] = text
            broken.remove(id)
            _installed.value = _installed.value + id
            _status.value = null
            return true
        } finally { _downloading.value = _downloading.value - id }
    }

    /** Downloads a whole group/tab (4 at a time). */
    suspend fun downloadAll(ids: List<String>, progress: (Int, Int) -> Unit = { _, _ -> }) = coroutineScope {
        val todo = ids.filter { it !in _installed.value }
        val sem = Semaphore(4)
        var done = 0
        todo.map { id -> async { sem.withPermit { download(id) }; synchronized(this@EffectLibrary) { done++; progress(done, todo.size) } } }.awaitAll()
    }

    /** Animated preview sprite (downloaded once, then from disk). */
    suspend fun preview(id: String): Bitmap? {
        previews.get(id)?.let { return it }
        val d = dir ?: return null
        return withContext(Dispatchers.IO) {
            val f = File(d, "$PREVIEW_DIR/$id.jpg")
            if (!f.exists()) {
                val bytes = getBytes("preview/$id.jpg?v=$PREVIEW_VERSION") ?: return@withContext null
                runCatching { f.writeBytes(bytes) }
            }
            val b = runCatching { BitmapFactory.decodeFile(f.absolutePath) }.getOrNull()
            if (b == null) f.delete() else previews.put(id, b)
            b
        }
    }

    private fun getText(path: String): String? = getBytes(path)?.toString(Charsets.UTF_8)

    private fun getBytes(path: String): ByteArray? {
        for (base in BASES) {
            try {
                val c = URL(base + path).openConnection() as HttpURLConnection
                c.connectTimeout = 10_000; c.readTimeout = 20_000
                c.setRequestProperty("User-Agent", "DkVideoEditor")
                c.setRequestProperty("Cache-Control", "no-cache")
                try {
                    if (c.responseCode == 200) return c.inputStream.use { it.readBytes() }
                } finally { c.disconnect() }
            } catch (_: Exception) { /* next mirror */ }
        }
        return null
    }
}
