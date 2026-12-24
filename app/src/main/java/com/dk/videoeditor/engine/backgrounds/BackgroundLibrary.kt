package com.dk.videoeditor.engine.backgrounds

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.net.Uri
import android.util.LruCache
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

@Serializable
data class BgInfo(val id: String, val name: String, val cat: String, val w: Int = 1080, val h: Int = 1920, val size: Long = 0, val sha: String = "")

@Serializable
private data class BgCatalog(val version: Int = 1, val categories: List<String> = emptyList(), val backgrounds: List<BgInfo> = emptyList())

/** A ready background picture on the phone. */
data class BgFile(val uri: Uri, val width: Int, val height: Int)

/**
 * Background library for cut-outs (video editor) and thumbnails. Small previews + full pictures
 * come from the public repo (backgrounds/ folder) only when used, so the APK does not grow.
 * Solid colours / gradients are made on the phone.
 */
object BackgroundLibrary {
    private val BASES = listOf(
        "https://raw.githubusercontent.com/rolexdks/DkAi/main/backgrounds/",
        "https://cdn.jsdelivr.net/gh/rolexdks/DkAi@main/backgrounds/",
    )
    val categoryHindi = mapOf(
        "Colours" to "रंग", "Gradient" to "ग्रेडिएंट", "Studio" to "स्टूडियो", "Bokeh" to "बोकेह लाइट", "Neon" to "नियॉन",
        "Light" to "रोशनी", "Abstract" to "एब्स्ट्रैक्ट", "Space" to "स्पेस", "Festival" to "त्योहार", "Nature" to "प्रकृति",
        "City" to "शहर", "Pastel" to "पेस्टल",
    )
    /** Colour backgrounds made on the phone: (name, top, bottom). */
    val colours = listOf(
        Triple("White", 0xFFFFFFFF.toInt(), 0xFFFFFFFF.toInt()), Triple("Black", 0xFF000000.toInt(), 0xFF000000.toInt()),
        Triple("Green screen", 0xFF00B140.toInt(), 0xFF00B140.toInt()), Triple("Blue screen", 0xFF0047BB.toInt(), 0xFF0047BB.toInt()),
        Triple("Red", 0xFFE53935.toInt(), 0xFFE53935.toInt()), Triple("Yellow", 0xFFFFD60A.toInt(), 0xFFFFD60A.toInt()),
        Triple("Pink", 0xFFFF4F9A.toInt(), 0xFFFF4F9A.toInt()), Triple("Grey", 0xFF8E8E93.toInt(), 0xFF8E8E93.toInt()),
        Triple("Saffron", 0xFFFF9933.toInt(), 0xFFFF6F00.toInt()), Triple("Sky", 0xFF87CEFA.toInt(), 0xFF1E88E5.toInt()),
        Triple("Purple", 0xFF9C27B0.toInt(), 0xFF4A148C.toInt()), Triple("Sunset", 0xFFFF7E5F.toInt(), 0xFF6A3093.toInt()),
        Triple("Mint", 0xFFB2F5DA.toInt(), 0xFF11998E.toInt()), Triple("Navy", 0xFF243B55.toInt(), 0xFF141E30.toInt()),
        Triple("Gold", 0xFFFFE29A.toInt(), 0xFFB8860B.toInt()), Triple("Cream", 0xFFFFF8E7.toInt(), 0xFFF3E5C0.toInt()),
    )

    private val json = Json { ignoreUnknownKeys = true }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var dir: File? = null
    private val previews = LruCache<String, Bitmap>(140)

    private val _list = MutableStateFlow<List<BgInfo>>(emptyList())
    val list: StateFlow<List<BgInfo>> = _list
    private val _categories = MutableStateFlow(listOf("Gradient"))
    val categories: StateFlow<List<String>> = _categories
    private val _downloading = MutableStateFlow<String?>(null)
    val downloading: StateFlow<String?> = _downloading

    @Synchronized
    fun init(context: Context) {
        if (dir != null) return
        val d = File(context.filesDir, "backgrounds").apply { mkdirs() }
        File(d, "preview").mkdirs(); File(d, "files").mkdirs()
        dir = d
        runCatching {
            val f = File(d, "catalog.json")
            val text = if (f.exists()) f.readText() else context.assets.open("backgrounds_catalog.json").bufferedReader().use { it.readText() }
            set(json.decodeFromString(BgCatalog.serializer(), text))
        }
        scope.launch {
            val text = getBytes("catalog.json")?.toString(Charsets.UTF_8) ?: return@launch
            runCatching { val c = json.decodeFromString(BgCatalog.serializer(), text); if (c.backgrounds.isNotEmpty()) { set(c); File(d, "catalog.json").writeText(text) } }
        }
    }

    private fun set(c: BgCatalog) {
        _list.value = c.backgrounds
        _categories.value = (c.categories.ifEmpty { c.backgrounds.map { it.cat }.distinct() })
    }

    suspend fun preview(id: String): Bitmap? {
        previews.get(id)?.let { return it }
        val d = dir ?: return null
        return withContext(Dispatchers.IO) {
            val f = File(d, "preview/$id.jpg")
            if (!f.exists()) { val b = getBytes("preview/$id.jpg") ?: return@withContext null; runCatching { f.writeBytes(b) } }
            val bmp = runCatching { BitmapFactory.decodeFile(f.absolutePath) }.getOrNull()
            if (bmp == null) f.delete() else previews.put(id, bmp)
            bmp
        }
    }

    /** Full picture (downloaded once). null = no internet. */
    suspend fun file(id: String): BgFile? {
        val d = dir ?: return null
        val info = _list.value.firstOrNull { it.id == id } ?: return null
        val f = File(d, "files/$id.jpg")
        if (!f.exists() || f.length() < 1000) {
            _downloading.value = id
            try {
                val b = withContext(Dispatchers.IO) { getBytes("files/$id.jpg") } ?: return null
                withContext(Dispatchers.IO) { val tmp = File(d, "files/$id.part"); tmp.writeBytes(b); tmp.renameTo(f) }
            } finally { _downloading.value = null }
        }
        return BgFile(Uri.fromFile(f), info.w, info.h)
    }

    /** Solid colour / gradient picture made on the phone (no internet needed). */
    suspend fun colour(context: Context, top: Int, bottom: Int): BgFile = withContext(Dispatchers.IO) {
        init(context)
        val d = File(dir, "files").apply { mkdirs() }
        val f = File(d, "col_${Integer.toHexString(top)}_${Integer.toHexString(bottom)}.png")
        val w = 540; val h = 960
        if (!f.exists()) {
            val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            Canvas(b).drawRect(0f, 0f, w.toFloat(), h.toFloat(), Paint().apply { shader = LinearGradient(0f, 0f, 0f, h.toFloat(), top, bottom, Shader.TileMode.CLAMP) })
            FileOutputStream(f).use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
            b.recycle()
        }
        BgFile(Uri.fromFile(f), w, h)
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
