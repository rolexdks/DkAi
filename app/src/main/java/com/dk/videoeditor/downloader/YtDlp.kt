package com.dk.videoeditor.downloader

import android.content.Context
import android.os.Build
import android.system.Os
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.zip.ZipFile

/**
 * The download engine: yt-dlp (supports YouTube, Instagram, Facebook, X, and 1000+ other sites).
 *
 * Only a tiny launcher (libpython.so, 4 KB) and the QuickJS runtime (libqjs.so, needed by YouTube)
 * are inside the APK. Python itself (~13 MB for this phone's CPU) is downloaded on first use from the
 * DK repo (SHA-256 checked), and yt-dlp (~3 MB) is fetched from its official GitHub releases and kept
 * up to date automatically, because sites like YouTube change often.
 */
object YtDlp {
    const val PY_VERSION = "3.12"

    data class Py(val size: Long, val sha: String)

    /** python.zip per CPU (from youtubedl-android 0.18.1, Termux build of Python 3.12). */
    val PYTHON: Map<String, Py> = mapOf(
        "arm64-v8a" to Py(14_305_904, "7edecb6c9bd3a94456168d44911d8aea9f917bedef90c320a29500d92ac3eb62"),
        "armeabi-v7a" to Py(12_822_487, "4d860f1434442c69f128279705806916def2b323d1b43b7fa6ada7dfab0a0571"),
        "x86_64" to Py(14_302_766, "27caa316e09681ada860fdb6b35c1914e541e266e674141361758ac127fe2f15"),
    )

    val pyBases = mutableListOf(
        "https://raw.githubusercontent.com/rolexdks/DkAi/main/models/ytdlp-python-$PY_VERSION/",
        "https://cdn.jsdelivr.net/gh/rolexdks/DkAi@main/models/ytdlp-python-$PY_VERSION/",
    )
    private const val YTDLP_LATEST = "https://github.com/yt-dlp/yt-dlp/releases/latest/download/yt-dlp"
    private const val YTDLP_RELEASE = "https://github.com/yt-dlp/yt-dlp/releases/latest"
    /** Fallback copy in the DK repo if GitHub releases can't be reached. */
    private val ytdlpMirrors = listOf(
        "https://raw.githubusercontent.com/rolexdks/DkAi/main/models/ytdlp-python-$PY_VERSION/yt-dlp",
        "https://cdn.jsdelivr.net/gh/rolexdks/DkAi@main/models/ytdlp-python-$PY_VERSION/yt-dlp",
    )
    private const val UPDATE_EVERY_MS = 2L * 24 * 60 * 60 * 1000

    val abi: String? get() = Build.SUPPORTED_ABIS?.firstOrNull { it in PYTHON }

    /** Approximate first-time download (python + yt-dlp), for the info text. */
    val DOWNLOAD_MB: Int get() = if (abi == "armeabi-v7a") 16 else 17

    @Volatile var lastError: String? = null
    private val mutex = Mutex()

    private fun base(c: Context) = File(c.applicationContext.noBackupFilesDir, "dk-ytdlp")
    private fun pyDir(c: Context) = File(base(c), "python-$PY_VERSION")
    private fun ytdlpFile(c: Context) = File(base(c), "yt-dlp")
    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences("dk_ytdlp", Context.MODE_PRIVATE)
    private fun nativeDir(c: Context) = File(c.applicationContext.applicationInfo.nativeLibraryDir)

    fun isInstalled(c: Context): Boolean =
        abi != null && File(pyDir(c), ".ok").exists() && ytdlpFile(c).length() > 100_000 &&
            File(nativeDir(c), "libpython.so").exists()

    fun version(c: Context): String? = prefs(c).getString("ver", null)

    /**
     * Makes sure Python + yt-dlp are installed. [progress] 0..1 while downloading (first time only).
     * Also updates yt-dlp every two days (quietly, the old one is kept if the update fails).
     */
    suspend fun ensure(c: Context, progress: (Float, String) -> Unit = { _, _ -> }): Boolean = mutex.withLock {
        val a = abi ?: run { lastError = "यह फ़ोन डाउनलोडर सपोर्ट नहीं करता (${Build.SUPPORTED_ABIS?.firstOrNull()})"; return false }
        if (!File(nativeDir(c), "libpython.so").exists()) { lastError = "डाउनलोडर फ़ाइलें ऐप में नहीं मिलीं, ऐप दोबारा इंस्टॉल करें"; return false }
        val r = runCatching {
            withContext(Dispatchers.IO) {
                base(c).mkdirs()
                val py = PYTHON.getValue(a)
                if (!File(pyDir(c), ".ok").exists()) {
                    val zip = File(base(c), "python.zip")
                    if (zip.length() != py.size || !sha(zip, py.sha)) {
                        downloadFrom(pyBases.map { "$it$a/python.zip" }, zip, py.size, py.sha) { progress(it * 0.8f, "डाउनलोड इंजन डाउनलोड हो रहा है…") }
                    }
                    progress(0.8f, "इंजन इंस्टॉल हो रहा है…")
                    val d = pyDir(c)
                    d.deleteRecursively(); d.mkdirs()
                    unzipWithLinks(zip, d)
                    File(d, ".ok").writeText(PY_VERSION)
                    zip.delete()
                }
                val y = ytdlpFile(c)
                if (y.length() < 100_000) {
                    progress(0.85f, "yt-dlp डाउनलोड हो रहा है…")
                    installYtDlp(c, force = true)
                } else if (System.currentTimeMillis() - prefs(c).getLong("checked", 0) > UPDATE_EVERY_MS) {
                    runCatching { installYtDlp(c, force = false) }
                }
                progress(1f, "तैयार")
            }
        }
        r.exceptionOrNull()?.let { lastError = "डाउनलोड इंजन तैयार नहीं हुआ: ${it.message ?: it.javaClass.simpleName}" }
        r.isSuccess
    }

    /** Downloads the newest yt-dlp release if it is newer than the installed one. */
    fun installYtDlp(c: Context, force: Boolean): Boolean {
        val latest = runCatching { latestTag() }.getOrNull()
        prefs(c).edit().putLong("checked", System.currentTimeMillis()).apply()
        if (!force && latest != null && latest == version(c)) return false
        val y = ytdlpFile(c)
        val tmp = File(y.parentFile, "yt-dlp.new")
        val urls = (latest?.let { listOf("https://github.com/yt-dlp/yt-dlp/releases/download/$it/yt-dlp") } ?: listOf(YTDLP_LATEST)) +
            (if (force) ytdlpMirrors else emptyList())
        downloadFrom(urls, tmp, -1, null) {}
        check(tmp.length() > 100_000) { "yt-dlp फ़ाइल अधूरी है" }
        if (!tmp.renameTo(y)) { tmp.copyTo(y, true); tmp.delete() }
        prefs(c).edit().putString("ver", latest ?: "bundled").apply()
        return true
    }

    /** "2026.12.12" from the redirect of /releases/latest (no API rate limit). */
    private fun latestTag(): String? {
        val conn = URL(YTDLP_RELEASE).openConnection() as HttpURLConnection
        conn.instanceFollowRedirects = false
        conn.connectTimeout = 15_000; conn.readTimeout = 15_000
        conn.setRequestProperty("User-Agent", "DK-Video-Editor")
        return try {
            conn.getHeaderField("Location")?.substringAfterLast("/tag/", "")?.takeIf { it.isNotBlank() }
        } finally { conn.disconnect() }
    }

    // ------------------------------------------------------------------ running yt-dlp

    class Result(val exit: Int, val out: String, val err: String)

    /**
     * Runs yt-dlp with [args]. Each stdout line goes to [onLine]. [onStart] receives the process so it
     * can be cancelled (Process.destroy()).
     */
    fun run(c: Context, args: List<String>, onStart: (Process) -> Unit = {}, onLine: ((String) -> Unit)? = null): Result {
        val py = pyDir(c)
        val native = nativeDir(c)
        val cmd = ArrayList<String>()
        cmd += File(native, "libpython.so").absolutePath
        cmd += ytdlpFile(c).absolutePath
        cmd += listOf("--cache-dir", File(base(c), "cache").absolutePath)
        cmd += listOf("--js-runtimes", "quickjs:" + File(native, "libqjs.so").absolutePath)
        cmd += listOf("--no-color", "--ignore-config")
        cmd += args
        val pb = ProcessBuilder(cmd)
        pb.environment().apply {
            put("LD_LIBRARY_PATH", File(py, "usr/lib").absolutePath)
            put("SSL_CERT_FILE", File(py, "usr/etc/tls/cert.pem").absolutePath)
            put("PYTHONHOME", File(py, "usr").absolutePath)
            put("HOME", File(py, "usr").absolutePath)
            put("TMPDIR", c.cacheDir.absolutePath)
            put("PYTHONIOENCODING", "utf-8")
            put("PYTHONUNBUFFERED", "1")
            put("PATH", (System.getenv("PATH") ?: "/system/bin") + ":" + native.absolutePath)
        }
        val p = pb.start()
        onStart(p)
        val err = StringBuilder()
        val errThread = Thread {
            runCatching { p.errorStream.bufferedReader().forEachLine { synchronized(err) { if (err.length < 64_000) err.append(it).append('\n') } } }
        }.apply { isDaemon = true; start() }
        val out = StringBuilder()
        p.inputStream.bufferedReader().use { r ->
            while (true) {
                val line = r.readLine() ?: break
                if (onLine != null) onLine(line) else out.append(line).append('\n')
            }
        }
        val exit = p.waitFor()
        errThread.join(2000)
        return Result(exit, out.toString(), synchronized(err) { err.toString() })
    }

    /** Short, readable error from yt-dlp's stderr. */
    fun friendlyError(err: String): String {
        val line = err.lines().lastOrNull { it.startsWith("ERROR:") } ?: err.lines().lastOrNull { it.isNotBlank() } ?: "अज्ञात त्रुटि"
        val e = line.removePrefix("ERROR:").trim()
        return when {
            e.contains("Unsupported URL", true) -> "यह लिंक सपोर्टेड नहीं है"
            e.contains("login", true) || e.contains("cookies", true) || e.contains("rate-limit", true) ->
                "यह वीडियो प्राइवेट है या साइट ने लॉगिन माँगा है (सिर्फ़ पब्लिक वीडियो डाउनलोड होते हैं)"
            e.contains("Private video", true) -> "यह वीडियो प्राइवेट है"
            e.contains("unavailable", true) -> "वीडियो उपलब्ध नहीं है"
            e.contains("Unable to download", true) || e.contains("timed out", true) || e.contains("resolve", true) -> "इंटरनेट कनेक्शन जाँचें और फिर कोशिश करें"
            else -> e.take(220)
        }
    }

    // ------------------------------------------------------------------ helpers

    private fun sha(f: File, want: String): Boolean {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { i -> val b = ByteArray(256 * 1024); while (true) { val n = i.read(b); if (n < 0) break; md.update(b, 0, n) } }
        return md.digest().joinToString("") { "%02x".format(it) } == want
    }

    private fun downloadFrom(urls: List<String>, dst: File, size: Long, sha: String?, progress: (Float) -> Unit) {
        var err: Exception? = null
        for (u in urls) {
            val tmp = File(dst.parentFile, dst.name + ".part")
            try {
                val conn = URL(u).openConnection() as HttpURLConnection
                conn.connectTimeout = 15_000; conn.readTimeout = 30_000; conn.instanceFollowRedirects = true
                conn.setRequestProperty("User-Agent", "DK-Video-Editor")
                conn.setRequestProperty("Accept-Encoding", "identity")
                try {
                    if (conn.responseCode !in 200..299) error("HTTP ${conn.responseCode}")
                    val total = if (size > 0) size else conn.contentLengthLong
                    val md = MessageDigest.getInstance("SHA-256")
                    var done = 0L
                    conn.inputStream.buffered().use { inp ->
                        tmp.outputStream().use { out ->
                            val buf = ByteArray(128 * 1024)
                            while (true) {
                                val n = inp.read(buf); if (n < 0) break
                                out.write(buf, 0, n); md.update(buf, 0, n); done += n
                                if (total > 0) progress((done.toFloat() / total).coerceIn(0f, 1f))
                            }
                        }
                    }
                    if (sha != null && md.digest().joinToString("") { "%02x".format(it) } != sha) error("फ़ाइल जाँच फ़ेल")
                    if (size > 0 && done != size) error("फ़ाइल अधूरी")
                } finally { conn.disconnect() }
                dst.delete()
                if (!tmp.renameTo(dst)) { tmp.copyTo(dst, true); tmp.delete() }
                return
            } catch (e: Exception) { tmp.delete(); err = e }
        }
        throw err ?: IllegalStateException("download failed")
    }

    /**
     * Unzips and re-creates the unix symlinks inside the archive (libz.so -> libz.so.1 etc.).
     * java.util.zip does not expose the unix mode, so it is read from the central directory.
     */
    internal fun unzipWithLinks(zip: File, dir: File) {
        val links = symlinkEntries(zip)
        val root = dir.canonicalPath + File.separator
        ZipFile(zip).use { zf ->
            val en = zf.entries()
            while (en.hasMoreElements()) {
                val e = en.nextElement()
                val dst = File(dir, e.name)
                require(dst.canonicalPath.startsWith(root) || dst.canonicalPath == dir.canonicalPath) { "bad zip entry ${e.name}" }
                if (e.isDirectory) { dst.mkdirs(); continue }
                dst.parentFile?.mkdirs()
                if (e.name in links) {
                    val target = zf.getInputStream(e).use { it.readBytes().toString(Charsets.UTF_8) }
                    dst.delete()
                    Os.symlink(target, dst.absolutePath)
                    continue
                }
                zf.getInputStream(e).use { i -> dst.outputStream().use { o -> i.copyTo(o, 128 * 1024) } }
            }
        }
    }

    /** Names of entries whose unix mode (high 16 bits of external attributes) is a symlink. */
    internal fun symlinkEntries(zip: File): Set<String> {
        val out = HashSet<String>()
        RandomAccessFile(zip, "r").use { f ->
            val len = f.length()
            val tailLen = minOf(len, 65_557L).toInt()
            val tail = ByteArray(tailLen)
            f.seek(len - tailLen); f.readFully(tail)
            var eocd = -1
            for (i in tailLen - 22 downTo 0) {
                if (tail[i] == 0x50.toByte() && tail[i + 1] == 0x4b.toByte() && tail[i + 2] == 5.toByte() && tail[i + 3] == 6.toByte()) { eocd = i; break }
            }
            if (eocd < 0) return out
            fun u16(b: ByteArray, o: Int) = (b[o].toInt() and 0xff) or ((b[o + 1].toInt() and 0xff) shl 8)
            fun u32(b: ByteArray, o: Int) = (u16(b, o).toLong()) or (u16(b, o + 2).toLong() shl 16)
            val cdSize = u32(tail, eocd + 12)
            val cdOff = u32(tail, eocd + 16)
            val cd = ByteArray(cdSize.toInt())
            f.seek(cdOff); f.readFully(cd)
            var p = 0
            while (p + 46 <= cd.size && u32(cd, p) == 0x02014b50L) {
                val nameLen = u16(cd, p + 28); val extraLen = u16(cd, p + 30); val commentLen = u16(cd, p + 32)
                val ext = u32(cd, p + 38)
                val name = String(cd, p + 46, nameLen, Charsets.UTF_8)
                val mode = (ext shr 16).toInt() and 0xF000
                if (mode == 0xA000) out += name
                p += 46 + nameLen + extraLen + commentLen
            }
        }
        return out
    }
}
