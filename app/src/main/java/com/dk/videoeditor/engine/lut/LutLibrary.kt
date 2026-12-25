package com.dk.videoeditor.engine.lut

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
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

/**
 * A 3D colour LUT (n x n x n). [data] is RGB bytes in "strip" order, exactly the GL texture:
 * width n*n, height n, pixel (x = b*n + r, y = g).
 */
class Lut(val n: Int, val data: ByteArray) {
    init { require(n >= 2 && data.size == n * n * n * 3) }

    /** Value at grid point (r, g, b) as 0..1 floats into [out] at [o]. */
    private fun at(r: Int, g: Int, b: Int, ch: Int): Float = (data[((g * n * n) + b * n + r) * 3 + ch].toInt() and 0xFF) / 255f

    /** Trilinear lookup of one colour (0..1 floats). */
    fun lookup(r: Float, g: Float, b: Float, out: FloatArray) {
        val m = n - 1
        val fr = r.coerceIn(0f, 1f) * m; val fg = g.coerceIn(0f, 1f) * m; val fb = b.coerceIn(0f, 1f) * m
        val r0 = fr.toInt().coerceAtMost(m - 1); val g0 = fg.toInt().coerceAtMost(m - 1); val b0 = fb.toInt().coerceAtMost(m - 1)
        val dr = fr - r0; val dg = fg - g0; val db = fb - b0
        for (ch in 0..2) {
            val c00 = at(r0, g0, b0, ch) * (1 - dr) + at(r0 + 1, g0, b0, ch) * dr
            val c10 = at(r0, g0 + 1, b0, ch) * (1 - dr) + at(r0 + 1, g0 + 1, b0, ch) * dr
            val c01 = at(r0, g0, b0 + 1, ch) * (1 - dr) + at(r0 + 1, g0, b0 + 1, ch) * dr
            val c11 = at(r0, g0 + 1, b0 + 1, ch) * (1 - dr) + at(r0 + 1, g0 + 1, b0 + 1, ch) * dr
            val c0 = c00 * (1 - dg) + c10 * dg
            val c1 = c01 * (1 - dg) + c11 * dg
            out[ch] = c0 * (1 - db) + c1 * db
        }
    }

    /** Applies the LUT to ARGB pixels in place, mixed by [k] (0..1). Used for the small preview cards. */
    fun apply(px: IntArray, k: Float = 1f) {
        val o = FloatArray(3)
        for (i in px.indices) {
            val p = px[i]
            val r = (p shr 16 and 0xFF) / 255f; val g = (p shr 8 and 0xFF) / 255f; val b = (p and 0xFF) / 255f
            lookup(r, g, b, o)
            val rr = r + (o[0] - r) * k; val gg = g + (o[1] - g) * k; val bb = b + (o[2] - b) * k
            px[i] = (p and 0xFF000000.toInt()) or ((rr * 255f + 0.5f).toInt().coerceIn(0, 255) shl 16) or
                ((gg * 255f + 0.5f).toInt().coerceIn(0, 255) shl 8) or (bb * 255f + 0.5f).toInt().coerceIn(0, 255)
        }
    }

    fun applyTo(src0: Bitmap, k: Float = 1f): Bitmap {
        val src = if (src0.config == Bitmap.Config.HARDWARE) src0.copy(Bitmap.Config.ARGB_8888, false) else src0
        val w = src.width; val h = src.height
        val px = IntArray(w * h)
        src.getPixels(px, 0, w, 0, 0, w, h)
        apply(px, k)
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
    }

    /** Same look at another grid size (user .cube files of 17 / 64 / 65 are stored as 33). */
    fun resample(size: Int): Lut {
        if (size == n) return this
        val out = ByteArray(size * size * size * 3)
        val o = FloatArray(3)
        val m = (size - 1).toFloat()
        for (g in 0 until size) for (b in 0 until size) for (r in 0 until size) {
            lookup(r / m, g / m, b / m, o)
            val i = ((g * size * size) + b * size + r) * 3
            for (ch in 0..2) out[i + ch] = (o[ch] * 255f + 0.5f).toInt().coerceIn(0, 255).toByte()
        }
        return Lut(size, out)
    }

    companion object {
        const val SIZE = 33

        fun identity(n: Int = SIZE): Lut {
            val d = ByteArray(n * n * n * 3)
            val m = (n - 1).toFloat()
            for (g in 0 until n) for (b in 0 until n) for (r in 0 until n) {
                val i = ((g * n * n) + b * n + r) * 3
                d[i] = (r / m * 255f + 0.5f).toInt().toByte(); d[i + 1] = (g / m * 255f + 0.5f).toInt().toByte(); d[i + 2] = (b / m * 255f + 0.5f).toInt().toByte()
            }
            return Lut(n, d)
        }

        /** Reads a strip PNG (width n*n, height n). */
        fun fromStrip(b: Bitmap): Lut? {
            val n = b.height
            if (n < 2 || b.width != n * n) return null
            val px = IntArray(b.width * n)
            b.getPixels(px, 0, b.width, 0, 0, b.width, n)
            val d = ByteArray(px.size * 3)
            for (i in px.indices) {
                val p = px[i]
                d[i * 3] = (p shr 16).toByte(); d[i * 3 + 1] = (p shr 8).toByte(); d[i * 3 + 2] = p.toByte()
            }
            return Lut(n, d)
        }

        /** Parses an Adobe / Resolve .cube 3D LUT (any size 2..65, DOMAIN_MIN/MAX supported). */
        fun parseCube(text: String): Lut? {
            var n = 0
            var dMin = floatArrayOf(0f, 0f, 0f); var dMax = floatArrayOf(1f, 1f, 1f)
            val vals = ArrayList<Float>()
            for (raw in text.lineSequence()) {
                val line = raw.substringBefore('#').trim()
                if (line.isEmpty()) continue
                val up = line.uppercase()
                when {
                    up.startsWith("TITLE") -> {}
                    up.startsWith("LUT_1D_SIZE") -> return null
                    up.startsWith("LUT_3D_SIZE") -> n = line.split(Regex("\\s+")).getOrNull(1)?.toIntOrNull() ?: return null
                    up.startsWith("DOMAIN_MIN") -> dMin = line.split(Regex("\\s+")).drop(1).mapNotNull { it.toFloatOrNull() }.takeIf { it.size == 3 }?.toFloatArray() ?: dMin
                    up.startsWith("DOMAIN_MAX") -> dMax = line.split(Regex("\\s+")).drop(1).mapNotNull { it.toFloatOrNull() }.takeIf { it.size == 3 }?.toFloatArray() ?: dMax
                    up[0].isLetter() -> {}
                    else -> {
                        val p = line.split(Regex("\\s+"))
                        if (p.size < 3) continue
                        for (j in 0..2) vals += p[j].toFloatOrNull() ?: return null
                    }
                }
            }
            if (n < 2 || n > 129 || vals.size != n * n * n * 3) return null
            val d = ByteArray(vals.size)
            // .cube order: r fastest, then g, then b
            var k = 0
            for (b in 0 until n) for (g in 0 until n) for (r in 0 until n) {
                val i = ((g * n * n) + b * n + r) * 3
                for (ch in 0..2) {
                    val v = (vals[k++] - dMin[ch]) / (dMax[ch] - dMin[ch]).coerceAtLeast(1e-6f)
                    d[i + ch] = (v * 255f + 0.5f).toInt().coerceIn(0, 255).toByte()
                }
            }
            return Lut(n, d)
        }

        fun toStripBitmap(l: Lut): Bitmap {
            val n = l.n
            val px = IntArray(n * n * n)
            for (i in px.indices) {
                px[i] = 0xFF000000.toInt() or ((l.data[i * 3].toInt() and 0xFF) shl 16) or ((l.data[i * 3 + 1].toInt() and 0xFF) shl 8) or (l.data[i * 3 + 2].toInt() and 0xFF)
            }
            return Bitmap.createBitmap(px, n * n, n, Bitmap.Config.ARGB_8888)
        }
    }
}

@Serializable
data class LutInfo(val id: String, val name: String, val cat: String, val desc: String = "", val n: Int = 33, val size: Long = 0, val sha: String = "")

@Serializable
data class LutCategory(val id: String, val name: String)

@Serializable
private data class LutCatalog(val version: Int = 1, val categories: List<LutCategory> = emptyList(), val luts: List<LutInfo> = emptyList())

/**
 * Cinematic colour grades (3D LUTs). 57 looks made for DK (film stocks, Hollywood, Bollywood, wedding,
 * log -> normal) live in the public repo (luts/ folder) and come to the phone only when used:
 * ~6 KB small preview + ~18 KB full LUT each, so the APK does not grow. The user can also add their own
 * .cube files (from Resolve, Premiere, LUT packs...).
 */
object LutLibrary {
    private val BASES = listOf(
        "https://raw.githubusercontent.com/rolexdks/DkAi/main/luts/",
        "https://cdn.jsdelivr.net/gh/rolexdks/DkAi@main/luts/",
    )
    const val MINE = "mine"

    /** Tests: a local copy of the repo's luts/ folder (used instead of the internet). */
    @Volatile var localMirror: File? = null

    private val json = Json { ignoreUnknownKeys = true }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var dir: File? = null
    private val previews = LruCache<String, Lut>(80)
    private val full = LruCache<String, Lut>(6)

    private val _list = MutableStateFlow<List<LutInfo>>(emptyList())
    val list: StateFlow<List<LutInfo>> = _list
    private val _categories = MutableStateFlow<List<LutCategory>>(emptyList())
    val categories: StateFlow<List<LutCategory>> = _categories
    private val _mine = MutableStateFlow<List<LutInfo>>(emptyList())
    val mine: StateFlow<List<LutInfo>> = _mine
    private val _downloading = MutableStateFlow<String?>(null)
    val downloading: StateFlow<String?> = _downloading
    private var catalogVersion = 0

    @Synchronized
    fun init(context: Context) {
        if (dir != null) return
        val d = File(context.filesDir, "luts").apply { mkdirs() }
        File(d, "preview").mkdirs(); File(d, "files").mkdirs(); File(d, MINE).mkdirs()
        dir = d
        loadMine()
        runCatching {
            val bundled = json.decodeFromString(LutCatalog.serializer(), context.assets.open("luts_catalog.json").bufferedReader().use { it.readText() })
            val f = File(d, "catalog.json")
            val cached = if (f.exists()) runCatching { json.decodeFromString(LutCatalog.serializer(), f.readText()) }.getOrNull() else null
            set(if (cached != null && cached.version >= bundled.version) cached else bundled)
        }
        if (localMirror == null) scope.launch {
            val text = getBytes("catalog.json")?.toString(Charsets.UTF_8) ?: return@launch
            runCatching {
                val c = json.decodeFromString(LutCatalog.serializer(), text)
                if (c.luts.isNotEmpty() && c.version >= catalogVersion) { set(c); File(d, "catalog.json").writeText(text) }
            }
        }
    }

    private fun set(c: LutCatalog) {
        catalogVersion = c.version
        _list.value = c.luts
        _categories.value = c.categories
    }

    fun info(id: String): LutInfo? = _list.value.firstOrNull { it.id == id } ?: _mine.value.firstOrNull { it.id == id }

    fun isMine(id: String) = id.startsWith("my_")

    /** Path of a ready LUT file on the phone (null = not downloaded yet). */
    fun localPath(id: String): String? {
        val d = dir ?: return null
        val f = if (isMine(id)) File(d, "$MINE/$id.png") else File(d, "files/$id.png")
        return f.takeIf { it.exists() }?.absolutePath
    }

    /** Small 17^3 LUT for the cards (downloaded once, ~6 KB). */
    suspend fun preview(id: String): Lut? {
        previews.get(id)?.let { return it }
        if (isMine(id)) return load(localPath(id) ?: return null)?.also { previews.put(id, it) }
        val d = dir ?: return null
        return withContext(Dispatchers.IO) {
            val f = File(d, "preview/$id.png")
            if (!f.exists()) { val b = getBytes("preview/$id.png") ?: return@withContext null; runCatching { f.writeBytes(b) } }
            val l = runCatching { BitmapFactory.decodeFile(f.absolutePath)?.let { Lut.fromStrip(it) } }.getOrNull()
            if (l == null) f.delete() else previews.put(id, l)
            l
        }
    }

    /** Full LUT file (downloads once). Returns its path, null = no internet. */
    suspend fun file(id: String): String? {
        localPath(id)?.let { return it }
        if (isMine(id)) return null
        val d = dir ?: return null
        return withContext(Dispatchers.IO) {
            _downloading.value = id
            try {
                val dest = File(d, "files/$id.png")
                val tmp = File(d, "files/$id.tmp")
                val b = getBytes("files/$id.png") ?: return@withContext null
                tmp.writeBytes(b)
                val ok = runCatching { BitmapFactory.decodeFile(tmp.absolutePath)?.let { Lut.fromStrip(it) } }.getOrNull() != null
                if (ok && tmp.renameTo(dest)) dest.absolutePath else { tmp.delete(); null }
            } finally { _downloading.value = null }
        }
    }

    /** Loads a LUT file (strip PNG) - cached, safe to call from the GL thread. */
    fun load(path: String): Lut? {
        full.get(path)?.let { return it }
        val l = runCatching { BitmapFactory.decodeFile(path)?.let { Lut.fromStrip(it) } }.getOrNull() ?: return null
        full.put(path, l)
        return l
    }

    /** Adds the user's own .cube file. Returns the new LUT info, or null if the file is not a 3D LUT. */
    suspend fun importCube(context: Context, uri: Uri, displayName: String?): LutInfo? = withContext(Dispatchers.IO) {
        val d = dir ?: return@withContext null
        val text = runCatching { context.contentResolver.openInputStream(uri)?.use { it.bufferedReader().readText() } }.getOrNull() ?: return@withContext null
        val lut = Lut.parseCube(text)?.resample(Lut.SIZE) ?: return@withContext null
        val name = (displayName ?: "मेरा LUT").substringBeforeLast('.').take(28).ifBlank { "मेरा LUT" }
        val id = "my_" + System.currentTimeMillis().toString(36)
        val f = File(d, "$MINE/$id.png")
        FileOutputStream(f).use { Lut.toStripBitmap(lut).compress(Bitmap.CompressFormat.PNG, 100, it) }
        File(d, "$MINE/$id.name").writeText(name)
        loadMine()
        info(id)
    }

    fun deleteMine(id: String) {
        val d = dir ?: return
        if (!isMine(id)) return
        File(d, "$MINE/$id.png").delete(); File(d, "$MINE/$id.name").delete()
        previews.remove(id)
        loadMine()
    }

    private fun loadMine() {
        val d = dir ?: return
        _mine.value = (File(d, MINE).listFiles { f -> f.name.endsWith(".png") } ?: emptyArray())
            .sortedByDescending { it.lastModified() }
            .map { f ->
                val id = f.name.removeSuffix(".png")
                val name = File(d, "$MINE/$id.name").takeIf { it.exists() }?.readText() ?: "मेरा LUT"
                LutInfo(id, name, MINE, "आपका अपना LUT (.cube)")
            }
    }

    private fun getBytes(path: String): ByteArray? {
        localMirror?.let { m -> return File(m, path).takeIf { it.exists() }?.readBytes() }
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
