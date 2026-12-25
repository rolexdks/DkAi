package com.dk.videoeditor.engine.ml

import android.content.Context
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.zip.GZIPInputStream

/**
 * ONNX Runtime engine (native .so files) downloaded on first use instead of shipping inside the APK.
 * This keeps the APK ~30 MB smaller. The Java API classes stay in the APK; only the two native
 * libraries for this phone's CPU (~6.5 MB download) are fetched from the DK repo, checked by
 * SHA-256 and loaded from the app's private storage.
 */
object OrtNative {
    const val VERSION = "1.22.0"

    data class Lib(val name: String, val size: Long, val sha: String)

    /** Native files per CPU type (sizes/hashes of the unpacked .so, from onnxruntime-android 1.22.0). */
    val LIBS: Map<String, List<Lib>> = mapOf(
        "arm64-v8a" to listOf(
            Lib("libonnxruntime.so", 18_214_224, "999ecfdb5b5a13e4097487773b6d71ce8a075408a237daab072e8f5e817bd78e"),
            Lib("libonnxruntime4j_jni.so", 100_600, "5614bd018cca9031c4dbcfc2a3bece42fae52861a92ff09c4bd2491bd93ac758"),
        ),
        "armeabi-v7a" to listOf(
            Lib("libonnxruntime.so", 13_242_336, "2ca20b18eecc56d066018b4c741dbeaeb2627187e1277b63682377ade6608b39"),
            Lib("libonnxruntime4j_jni.so", 73_676, "36be6827cac176340ff9d3bbd170699f6726ef4f7fb495c05598ef78da8951d1"),
        ),
        "x86_64" to listOf(
            Lib("libonnxruntime.so", 21_880_016, "e3e67500ac56271802355bad3a46dcfcb90ce6392d9c4793b5a2c48da0d2a4e9"),
            Lib("libonnxruntime4j_jni.so", 90_728, "bc96f7f9245dbf66110dccab9394c9283188ce28c4ad6d8ba3dc1ded842b9324"),
        ),
    )

    /** Approximate download size (gzip) for the phone's CPU, for the Hindi info text. */
    val DOWNLOAD_MB: Int get() = if (abi == "armeabi-v7a") 6 else 7

    /** Mirrors (tests can put the branch/commit URL first). */
    val bases = mutableListOf(
        "https://raw.githubusercontent.com/rolexdks/DkAi/main/models/ort-$VERSION/",
        "https://cdn.jsdelivr.net/gh/rolexdks/DkAi@main/models/ort-$VERSION/",
    )

    val abi: String? get() = pickAbi(Build.SUPPORTED_ABIS?.toList().orEmpty())

    /** First ABI of the phone that we have files for (phones list the best one first). */
    fun pickAbi(supported: List<String>): String? = supported.firstOrNull { it in LIBS }

    private val mutex = Mutex()
    @Volatile private var loaded = false
    @Volatile var lastError: String? = null

    private fun dir(ctx: Context): File = File(ctx.applicationContext.filesDir, "ort-$VERSION")

    fun isInstalled(ctx: Context): Boolean {
        val libs = LIBS[abi ?: return false] ?: return false
        val d = dir(ctx)
        return libs.all { File(d, it.name).length() == it.size }
    }

    val isLoaded: Boolean get() = loaded

    /**
     * Makes sure the engine is downloaded and loaded. [progress] gets 0..1 while downloading.
     * Returns false (with [lastError] in Hindi) when there is no internet or the phone is not supported.
     */
    suspend fun ensure(ctx: Context, progress: (Float) -> Unit = {}): Boolean = mutex.withLock {
        if (loaded) return true
        val a = abi ?: run { lastError = "यह फ़ोन ONNX इंजन सपोर्ट नहीं करता"; return false }
        val libs = LIBS.getValue(a)
        val d = dir(ctx).apply { mkdirs() }
        val r = runCatching {
            withContext(Dispatchers.IO) {
                val total = libs.sumOf { it.size }.toFloat()
                var before = 0L
                for (lib in libs) {
                    val f = File(d, lib.name)
                    if (f.length() != lib.size || !checkSha(f, lib.sha)) {
                        download(a, lib, f) { done -> progress(((before + done) / total).coerceIn(0f, 1f)) }
                    }
                    before += lib.size
                }
                progress(1f)
                load(d)
            }
        }
        r.exceptionOrNull()?.let { lastError = "इंजन डाउनलोड/लोड नहीं हुआ: ${it.message ?: it.javaClass.simpleName}" }
        loaded = r.isSuccess
        loaded
    }

    /** Loads an already-installed engine without network (call from a background thread). */
    fun loadIfInstalled(ctx: Context): Boolean {
        if (loaded) return true
        if (!isInstalled(ctx)) return false
        return synchronized(this) {
            if (!loaded) loaded = runCatching { load(dir(ctx)) }.onFailure { lastError = "इंजन लोड नहीं हुआ: ${it.message}" }.isSuccess
            loaded
        }
    }

    fun delete(ctx: Context) {
        if (!loaded) dir(ctx).deleteRecursively() // a loaded .so can't be unloaded, delete on next start
    }

    private fun checkSha(f: File, sha: String): Boolean {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { inp -> val b = ByteArray(256 * 1024); while (true) { val n = inp.read(b); if (n < 0) break; md.update(b, 0, n) } }
        return md.digest().joinToString("") { "%02x".format(it) } == sha
    }

    private fun download(abi: String, lib: Lib, dst: File, progress: (Long) -> Unit) {
        var err: Exception? = null
        for (base in bases) {
            val tmp = File(dst.parentFile, dst.name + ".part")
            try {
                val c = URL("$base$abi/${lib.name}.gz").openConnection() as HttpURLConnection
                c.connectTimeout = 15_000; c.readTimeout = 30_000; c.instanceFollowRedirects = true
                c.setRequestProperty("User-Agent", "DK-Video-Editor")
                c.setRequestProperty("Accept-Encoding", "identity") // we unpack the .gz ourselves
                try {
                    if (c.responseCode !in 200..299) error("HTTP ${c.responseCode}")
                    val md = MessageDigest.getInstance("SHA-256")
                    var done = 0L
                    GZIPInputStream(c.inputStream.buffered()).use { inp ->
                        tmp.outputStream().use { out ->
                            val buf = ByteArray(128 * 1024)
                            while (true) {
                                val n = inp.read(buf); if (n < 0) break
                                out.write(buf, 0, n); md.update(buf, 0, n); done += n
                                progress(done)
                            }
                        }
                    }
                    val hex = md.digest().joinToString("") { "%02x".format(it) }
                    if (hex != lib.sha || done != lib.size) error("फ़ाइल जाँच फ़ेल")
                } finally { c.disconnect() }
                dst.delete()
                if (!tmp.renameTo(dst)) { tmp.copyTo(dst, true); tmp.delete() }
                return
            } catch (e: Exception) { tmp.delete(); err = e }
        }
        throw err ?: IllegalStateException("download failed")
    }

    /**
     * ONNX Runtime's Java code on Android only calls System.loadLibrary (the .so must be inside the
     * APK). We load both files ourselves from private storage (same class loader, so the JNI methods
     * bind), then do the rest of OnnxRuntime.init() through reflection and mark it as loaded.
     */
    private fun load(d: File) {
        synchronized(OrtJava) {
            System.load(File(d, "libonnxruntime.so").absolutePath)
            System.load(File(d, "libonnxruntime4j_jni.so").absolutePath)
            OrtJava.init()
        }
    }
}

/** Reflection bridge: the steps of the package-private ai.onnxruntime.OnnxRuntime.init() after loadLibrary. */
internal object OrtJava {
    private const val API_VERSION = 14 // OnnxRuntime.ORT_API_VERSION_14 (ORT 1.22 Java API)

    fun init() {
        val cls = Class.forName("ai.onnxruntime.OnnxRuntime")
        fun field(n: String) = cls.getDeclaredField(n).apply { isAccessible = true }
        fun method(n: String, vararg t: Class<*>) = cls.getDeclaredMethod(n, *t).apply { isAccessible = true }
        if (field("loaded").getBoolean(null)) return
        try {
            val api = method("initialiseAPIBase", Int::class.javaPrimitiveType!!).invoke(null, API_VERSION) as Long
            check(api != 0L) { "ONNX engine version mismatch" }
            val training = method("initialiseTrainingAPIBase", Long::class.javaPrimitiveType!!, Int::class.javaPrimitiveType!!).invoke(null, api, API_VERSION) as Long
            val providers = method("initialiseProviders", Long::class.javaPrimitiveType!!).invoke(null, api)
            val version = method("initialiseVersion").invoke(null)
            field("ortApiHandle").setLong(null, api)
            field("ortTrainingApiHandle").setLong(null, training)
            field("trainingEnabled").setBoolean(null, training != 0L)
            field("providers").set(null, providers)
            field("version").set(null, version)
            field("loaded").setBoolean(null, true)
        } catch (e: java.lang.reflect.InvocationTargetException) { throw e.targetException ?: e }
    }
}
