package com.dk.videoeditor.engine.cutout

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.dk.videoeditor.engine.ml.OrtNative
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.nio.FloatBuffer
import java.security.MessageDigest

/**
 * HD background removal with the RMBG-1.4 model (BRIA AI, fp16, ~88 MB).
 * The old int8 (quantised) file left noisy patches in the background, the fp16 file is as clean
 * as the full model at half its size (tested against BiRefNet, BEN2, ISNet and MODNet).
 * The model is NOT inside the APK: it is downloaded once from Hugging Face into the app's
 * private storage and then runs fully offline on the phone (ONNX Runtime, CPU). The ONNX engine
 * itself is downloaded too (first use, see [OrtNative]), it is not inside the APK.
 */
object HdSegmenter {
    const val MODEL_NAME = "RMBG-1.4 HD"
    private const val URL_MODEL = "https://huggingface.co/briaai/RMBG-1.4/resolve/main/onnx/model_fp16.onnx"
    private const val SHA256 = "9fdfdb41866d872e0acf4a010c35c1a8547bf0eebe0d1544406bbf1c824cb59d"
    const val SIZE_BYTES = 88_217_533L
    private const val FILE = "rmbg14_fp16.onnx"
    private val OLD_FILES = listOf("rmbg14_q.onnx", "rmbg14_q.onnx.part")

    /** Last HD error (shown to the user instead of silently using the basic cut). */
    @Volatile var lastError: String? = null
    private const val S = 1024 // model input size

    sealed interface State {
        data object NotDownloaded : State
        data class Downloading(val progress: Float) : State
        data object Ready : State
        data class Error(val message: String) : State
    }

    var state by mutableStateOf<State>(State.NotDownloaded)
        private set

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var job: Job? = null
    private var session: OrtSession? = null
    private val runLock = Any()

    private fun file(ctx: Context) = File(File(ctx.applicationContext.filesDir, "models"), FILE)

    /** Call once on app start: marks the model ready if it was downloaded before. */
    fun init(ctx: Context) {
        if (state is State.Downloading) return
        // remove the old low-quality model (the new one has to be downloaded once)
        OLD_FILES.forEach { File(File(ctx.applicationContext.filesDir, "models"), it).delete() }
        state = if (modelOk(ctx) && OrtNative.isInstalled(ctx)) State.Ready else State.NotDownloaded
    }

    private fun modelOk(ctx: Context) = file(ctx).let { it.exists() && it.length() == SIZE_BYTES }

    /** Total one-time download in MB (model + ONNX engine when it is not installed yet). */
    fun downloadMb(ctx: Context): Long = (if (modelOk(ctx)) 0 else SIZE_BYTES / 1_048_576) + (if (OrtNative.isInstalled(ctx)) 0 else OrtNative.DOWNLOAD_MB.toLong())

    val isReady: Boolean get() = state == State.Ready

    fun download(ctx: Context) {
        if (state is State.Downloading || state == State.Ready) return
        val app = ctx.applicationContext
        state = State.Downloading(0f)
        job = scope.launch {
            val r = runCatching {
                // 1) ONNX engine (~7 MB, shared with body tracking)
                if (!OrtNative.ensure(app) { p -> scope.launch { if (state is State.Downloading) state = State.Downloading(p * 0.07f) } })
                    error(OrtNative.lastError ?: "इंजन नहीं मिला")
                if (modelOk(app)) return@runCatching
                withContext(Dispatchers.IO) {
                    val dst = file(app); dst.parentFile?.mkdirs()
                    val tmp = File(dst.parentFile, "$FILE.part")
                    val md = MessageDigest.getInstance("SHA-256")
                    val c = URL(URL_MODEL).openConnection() as HttpURLConnection
                    c.connectTimeout = 15_000; c.readTimeout = 30_000; c.instanceFollowRedirects = true
                    c.setRequestProperty("User-Agent", "DK-Video-Editor")
                    try {
                        if (c.responseCode !in 200..299) error("HTTP ${c.responseCode}")
                        var done = 0L; var lastP = -1
                        c.inputStream.use { inp ->
                            tmp.outputStream().use { out ->
                                val buf = ByteArray(128 * 1024)
                                while (true) {
                                    val n = inp.read(buf); if (n < 0) break
                                    out.write(buf, 0, n); md.update(buf, 0, n); done += n
                                    val p = (done * 100 / SIZE_BYTES).toInt()
                                    if (p != lastP) { lastP = p; scope.launch { if (state is State.Downloading) state = State.Downloading(0.07f + 0.93f * p / 100f) } }
                                }
                            }
                        }
                    } finally { c.disconnect() }
                    val hex = md.digest().joinToString("") { "%02x".format(it) }
                    if (hex != SHA256) { tmp.delete(); error("फ़ाइल जाँच फ़ेल, फिर कोशिश करें") }
                    if (!tmp.renameTo(dst)) { tmp.copyTo(dst, true); tmp.delete() }
                }
            }
            state = r.fold({ State.Ready }, { State.Error("डाउनलोड नहीं हुआ: ${it.message}") })
        }
    }

    fun cancel(ctx: Context) { job?.cancel(); init(ctx) }

    fun delete(ctx: Context) {
        synchronized(runLock) { session?.close(); session = null }
        file(ctx).delete()
        state = State.NotDownloaded
    }

    private fun session(ctx: Context): OrtSession = session ?: run {
        if (!OrtNative.loadIfInstalled(ctx)) error(OrtNative.lastError ?: "ONNX इंजन नहीं मिला")
        val env = OrtEnvironment.getEnvironment()
        val opts = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(Runtime.getRuntime().availableProcessors().coerceIn(2, 6))
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
        }
        env.createSession(file(ctx).absolutePath, opts).also { session = it }
    }

    /** Foreground probability 0..1 for each model pixel (S x S). */
    private fun predict(ctx: Context, src: Bitmap): FloatArray = synchronized(runLock) {
        val scaled = Bitmap.createScaledBitmap(src, S, S, true)
        val px = IntArray(S * S).also { scaled.getPixels(it, 0, S, 0, 0, S, S) }
        if (scaled !== src) scaled.recycle()
        val n = S * S
        val fb = FloatBuffer.allocate(3 * n)
        val arr = fb.array()
        for (i in 0 until n) {
            val c = px[i]
            arr[i] = ((c shr 16) and 0xFF) / 255f - 0.5f
            arr[n + i] = ((c shr 8) and 0xFF) / 255f - 0.5f
            arr[2 * n + i] = (c and 0xFF) / 255f - 0.5f
        }
        val env = OrtEnvironment.getEnvironment()
        val s = session(ctx)
        OnnxTensor.createTensor(env, fb, longArrayOf(1, 3, S.toLong(), S.toLong())).use { input ->
            s.run(mapOf(s.inputNames.first() to input)).use { res ->
                val out = (res[0] as OnnxTensor).floatBuffer
                val m = FloatArray(n); out.get(m)
                var lo = Float.MAX_VALUE; var hi = -Float.MAX_VALUE
                for (v in m) { if (v < lo) lo = v; if (v > hi) hi = v }
                val r = if (hi - lo > 1e-6f) 1f / (hi - lo) else 1f
                for (i in m.indices) m[i] = (m[i] - lo) * r
                m
            }
        }
    }

    /** Keep-mask (alpha = foreground) at the size of [src]. */
    fun mask(ctx: Context, src: Bitmap): Bitmap {
        val m = predict(ctx, src)
        val mask = Bitmap.createBitmap(S, S, Bitmap.Config.ARGB_8888)
        val mp = IntArray(S * S)
        for (i in mp.indices) {
            // curve: removes faint haze (< 6 %), keeps soft hair edges, solid inside
            val a = ((m[i] - 0.06f) / 0.88f).coerceIn(0f, 1f)
            mp[i] = ((a * 255f + 0.5f).toInt()) shl 24
        }
        mask.setPixels(mp, 0, S, 0, 0, S, S)
        val big = Bitmap.createScaledBitmap(mask, src.width, src.height, true)
        if (big !== mask) mask.recycle()
        return big
    }

    /** Photo with the background removed (same size as [src]). */
    fun cut(ctx: Context, src: Bitmap): Bitmap {
        val big = mask(ctx, src)
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawBitmap(src, 0f, 0f, null)
        c.drawBitmap(big, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) })
        big.recycle()
        return out
    }
}
