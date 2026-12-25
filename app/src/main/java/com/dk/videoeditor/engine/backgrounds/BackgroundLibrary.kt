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
data class BgInfo(
    val id: String, val name: String, val cat: String, val w: Int = 1080, val h: Int = 1920, val size: Long = 0, val sha: String = "",
    /** "photo" (jpg) or "video" (mp4, loops). */
    val type: String = "photo",
    val durMs: Long = 0,
    val license: String = "",
    val src: String = "",
) {
    val isVideo get() = type == "video"
    val ext get() = if (isVideo) "mp4" else "jpg"
}

@Serializable
private data class BgCatalog(val version: Int = 1, val categories: List<String> = emptyList(), val backgrounds: List<BgInfo> = emptyList())

/** A ready background picture on the phone. */
data class BgFile(val uri: Uri, val width: Int, val height: Int, val durationMs: Long = 0) {
    val isVideo get() = durationMs > 0
}

/**
 * Background library for cut-outs (video editor) and thumbnails. Small previews + full pictures
 * come from the public repo (backgrounds/ folder) only when used, so the APK does not grow.
 * Real HD photos (CC0 / public domain, Wikimedia Commons) by category, cinematic animated intro videos,
 * the user's own uploads, and custom colours / gradients made on the phone.
 */
object BackgroundLibrary {
    private val BASES = listOf(
        "https://raw.githubusercontent.com/rolexdks/DkAi/main/backgrounds/",
        "https://cdn.jsdelivr.net/gh/rolexdks/DkAi@main/backgrounds/",
    )
    val categoryHindi = mapOf(
        "nature" to "प्रकृति", "beach" to "समुद्र / बीच", "sky" to "आसमान / रात", "city" to "शहर", "animals" to "जानवर",
        "house" to "घर / हाउसिंग", "interior" to "घर के अंदर", "flowers" to "फूल", "road" to "रास्ते / रेगिस्तान",
        "india" to "भारत", "space" to "स्पेस", "intro" to "एनिमेटेड इंट्रो",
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
        File(d, "preview").mkdirs(); File(d, "files").mkdirs(); File(d, "mine").mkdirs()
        loadMine()
        dir = d
        runCatching {
            val f = File(d, "catalog.json")
            val bundled = json.decodeFromString(BgCatalog.serializer(), context.assets.open("backgrounds_catalog.json").bufferedReader().use { it.readText() })
            val cached = if (f.exists()) runCatching { json.decodeFromString(BgCatalog.serializer(), f.readText()) }.getOrNull() else null
            set(if (cached != null && cached.version >= bundled.version) cached else bundled) // old cached list (v1 colour pictures) is ignored
        }
        scope.launch {
            val text = getBytes("catalog.json")?.toString(Charsets.UTF_8) ?: return@launch
            runCatching { val c = json.decodeFromString(BgCatalog.serializer(), text); if (c.backgrounds.isNotEmpty() && c.version >= catalogVersion) { set(c); File(d, "catalog.json").writeText(text) } }
        }
    }

    private var catalogVersion = 0

    private fun set(c: BgCatalog) {
        catalogVersion = c.version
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
        val folder = if (info.isVideo) "videos" else "files"
        val f = File(d, "files/$id.${info.ext}")
        if (!f.exists() || f.length() < 1000) {
            _downloading.value = id
            try {
                val ok = withContext(Dispatchers.IO) { download("$folder/$id.${info.ext}", File(d, "files/$id.part"), f) }
                if (!ok) return null
            } finally { _downloading.value = null }
        }
        return BgFile(Uri.fromFile(f), info.w, info.h, if (info.isVideo) info.durMs.coerceAtLeast(1000) else 0)
    }

    fun isDownloaded(id: String): Boolean {
        val d = dir ?: return false
        val info = _list.value.firstOrNull { it.id == id } ?: return false
        return File(d, "files/$id.${info.ext}").let { it.exists() && it.length() > 1000 }
    }

    // ------------------------------------------------------------------ own uploads (gallery)
    private val _mine = MutableStateFlow<List<File>>(emptyList())
    /** Pictures the user uploaded from the gallery (newest first), kept inside the app. */
    val mine: StateFlow<List<File>> = _mine

    private fun loadMine() {
        val d = dir ?: return
        _mine.value = File(d, "mine").listFiles { f -> f.extension == "jpg" }?.sortedByDescending { it.lastModified() } ?: emptyList()
    }

    /** Copies a gallery picture into the app (max 2560 px) so it stays in "मेरे बैकग्राउंड". */
    suspend fun importUpload(context: Context, uri: Uri): BgFile? = withContext(Dispatchers.IO) {
        init(context)
        runCatching {
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o) }
            if (o.outWidth <= 0) return@runCatching null
            var s = 1
            while (maxOf(o.outWidth, o.outHeight) / (s * 2) >= 2560) s *= 2
            var b = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = s }) } ?: return@runCatching null
            b = rotateByExif(context, uri, b)
            val m = maxOf(b.width, b.height)
            if (m > 2560) b = Bitmap.createScaledBitmap(b, b.width * 2560 / m, b.height * 2560 / m, true)
            val f = File(dir, "mine/up_${System.currentTimeMillis()}.jpg")
            FileOutputStream(f).use { b.compress(Bitmap.CompressFormat.JPEG, 92, it) }
            val r = BgFile(Uri.fromFile(f), b.width, b.height)
            b.recycle()
            val all = (listOf(f) + _mine.value.filter { it != f })
            all.drop(30).forEach { it.delete() } // keep the last 30
            _mine.value = all.take(30)
            r
        }.getOrNull()
    }

    fun mineFile(f: File): BgFile {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.absolutePath, o)
        f.setLastModified(System.currentTimeMillis())
        _mine.value = listOf(f) + _mine.value.filter { it != f }
        return BgFile(Uri.fromFile(f), o.outWidth, o.outHeight)
    }

    fun deleteMine(f: File) { f.delete(); _mine.value = _mine.value.filter { it != f } }

    private fun rotateByExif(context: Context, uri: Uri, b: Bitmap): Bitmap = runCatching {
        val deg = context.contentResolver.openInputStream(uri)?.use {
            when (android.media.ExifInterface(it).getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1)) {
                android.media.ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                android.media.ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                android.media.ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        } ?: 0f
        if (deg == 0f) b else Bitmap.createBitmap(b, 0, 0, b.width, b.height, android.graphics.Matrix().apply { postRotate(deg) }, true).also { if (it != b) b.recycle() }
    }.getOrDefault(b)

    /**
     * Solid colour or the user's own gradient (2-3 colours, any angle, or radial) made on the phone.
     * [w] x [h] should match the video so the gradient direction looks right.
     */
    suspend fun gradient(context: Context, colors: List<Int>, angle: Float = 90f, radial: Boolean = false, w: Int = 1080, h: Int = 1920): BgFile = withContext(Dispatchers.IO) {
        init(context)
        val d = File(dir, "files").apply { mkdirs() }
        val cs = colors.ifEmpty { listOf(0xFF000000.toInt()) }
        val sw = (w / 2).coerceIn(270, 1080); val sh = (h.toLong() * sw / w.coerceAtLeast(1)).toInt().coerceIn(270, 1920)
        val key = cs.joinToString("_") { Integer.toHexString(it) } + "_${angle.toInt()}_${if (radial) "r" else "l"}_${sw}x$sh"
        val f = File(d, "grad_$key.png")
        if (!f.exists()) {
            val b = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888)
            val c = Canvas(b)
            if (cs.size == 1) c.drawColor(cs[0]) else {
                val arr = cs.toIntArray()
                val shader = if (radial) android.graphics.RadialGradient(sw / 2f, sh / 2f, maxOf(sw, sh) * 0.75f, arr, null, Shader.TileMode.CLAMP)
                else {
                    val rad = Math.toRadians(angle.toDouble())
                    val dx = (Math.cos(rad) * sw / 2).toFloat(); val dy = (Math.sin(rad) * sh / 2).toFloat()
                    LinearGradient(sw / 2f - dx, sh / 2f - dy, sw / 2f + dx, sh / 2f + dy, arr, null, Shader.TileMode.CLAMP)
                }
                c.drawRect(0f, 0f, sw.toFloat(), sh.toFloat(), Paint(Paint.DITHER_FLAG).apply { this.shader = shader; isDither = true })
            }
            FileOutputStream(f).use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
            b.recycle()
        }
        BgFile(Uri.fromFile(f), sw, sh)
    }

    private fun download(path: String, tmp: File, dest: File): Boolean {
        for (base in BASES) {
            try {
                val c = URL(base + path).openConnection() as HttpURLConnection
                c.connectTimeout = 10_000; c.readTimeout = 30_000
                c.setRequestProperty("User-Agent", "DkVideoEditor")
                try {
                    if (c.responseCode == 200) {
                        c.inputStream.use { inp -> FileOutputStream(tmp).use { inp.copyTo(it, 64 * 1024) } }
                        if (tmp.length() > 1000 && tmp.renameTo(dest)) return true
                    }
                } finally { c.disconnect() }
            } catch (_: Exception) { /* next mirror */ }
            tmp.delete()
        }
        return false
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
