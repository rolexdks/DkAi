package com.dk.videoeditor.engine.ml

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.nio.FloatBuffer
import java.security.MessageDigest

/**
 * Person (selfie) segmentation for body effects and the basic cut-out.
 * Model: Google MediaPipe "selfie_segmenter" (Apache-2.0, 256x256), converted to ONNX
 * (models/selfie_segmenter.onnx, 0.45 MB). Runs on the downloaded ONNX engine ([OrtNative]),
 * so the old bundled ML Kit selfie library (~38 MB native code) is no longer in the APK.
 */
object SelfieSeg {
    const val S = 256
    const val FILE = "selfie_segmenter.onnx"
    const val SIZE = 449_680L
    const val SHA = "da75b20e5af7eb53f5946bd8d4d880ca0cd4f19173eb3d1321aa591a1b17e2dd"
    val bases = mutableListOf(
        "https://raw.githubusercontent.com/rolexdks/DkAi/main/models/",
        "https://cdn.jsdelivr.net/gh/rolexdks/DkAi@main/models/",
    )

    private val mutex = Mutex()
    private var session: OrtSession? = null
    private val runLock = Any()
    @Volatile var lastError: String? = null

    private fun file(ctx: Context) = File(File(ctx.applicationContext.filesDir, "models"), FILE)

    fun isInstalled(ctx: Context) = file(ctx).length() == SIZE && OrtNative.isInstalled(ctx)

    /** Downloads engine + model when needed (about 7 MB once). Hindi error in [lastError]. */
    suspend fun ensure(ctx: Context, progress: (Float) -> Unit = {}): Boolean = mutex.withLock {
        if (session != null) return true
        if (!OrtNative.ensure(ctx) { progress(it * 0.95f) }) { lastError = OrtNative.lastError; return false }
        val f = file(ctx)
        val ok = withContext(Dispatchers.IO) {
            if (f.length() == SIZE && sha(f.readBytes()) == SHA) return@withContext true
            for (base in bases) {
                try {
                    val c = URL(base + FILE).openConnection() as HttpURLConnection
                    c.connectTimeout = 15_000; c.readTimeout = 30_000; c.instanceFollowRedirects = true
                    c.setRequestProperty("User-Agent", "DK-Video-Editor")
                    val bytes = try { if (c.responseCode == 200) c.inputStream.use { it.readBytes() } else null } finally { c.disconnect() }
                    if (bytes != null && bytes.size.toLong() == SIZE && sha(bytes) == SHA) {
                        f.parentFile?.mkdirs(); f.writeBytes(bytes); return@withContext true
                    }
                } catch (_: Exception) { /* next mirror */ }
            }
            false
        }
        if (!ok) { lastError = "बॉडी मॉडल डाउनलोड नहीं हुआ, इंटरनेट चालू करके फिर कोशिश करें"; return false }
        runCatching { withContext(Dispatchers.Default) { open(ctx) } }
            .onFailure { lastError = "बॉडी मॉडल नहीं खुला: ${it.message}" }.isSuccess.also { if (it) progress(1f) }
    }

    private fun open(ctx: Context): OrtSession = synchronized(runLock) {
        session ?: run {
            val env = OrtEnvironment.getEnvironment()
            val opts = OrtSession.SessionOptions().apply {
                setIntraOpNumThreads(Runtime.getRuntime().availableProcessors().coerceIn(2, 4))
                setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            }
            env.createSession(file(ctx).absolutePath, opts).also { session = it }
        }
    }

    /** Person confidence 0..1 for each of the S x S pixels (call [ensure] first). */
    fun predict(src: Bitmap): FloatArray = synchronized(runLock) {
        val s = session ?: error("model not loaded")
        val scaled = Bitmap.createScaledBitmap(src, S, S, true)
        val px = IntArray(S * S).also { scaled.getPixels(it, 0, S, 0, 0, S, S) }
        if (scaled !== src) scaled.recycle()
        val fb = FloatBuffer.wrap(toInput(px))
        val env = OrtEnvironment.getEnvironment()
        OnnxTensor.createTensor(env, fb, longArrayOf(1, S.toLong(), S.toLong(), 3)).use { input ->
            s.run(mapOf(s.inputNames.first() to input)).use { res ->
                val out = (res[0] as OnnxTensor).floatBuffer
                FloatArray(S * S).also { out.get(it) }
            }
        }
    }

    /** NHWC RGB 0..1 input, as the MediaPipe model expects. */
    fun toInput(px: IntArray): FloatArray {
        val a = FloatArray(px.size * 3)
        for (i in px.indices) {
            val c = px[i]
            a[i * 3] = ((c shr 16) and 0xFF) / 255f
            a[i * 3 + 1] = ((c shr 8) and 0xFF) / 255f
            a[i * 3 + 2] = (c and 0xFF) / 255f
        }
        return a
    }

    /** Grey mask bitmap (white = person) at model size. */
    fun maskBitmap(src: Bitmap): Bitmap {
        val m = predict(src)
        val px = IntArray(S * S) { i -> val v = (m[i].coerceIn(0f, 1f) * 255f + 0.5f).toInt(); (0xFF shl 24) or (v shl 16) or (v shl 8) or v }
        return Bitmap.createBitmap(px, S, S, Bitmap.Config.ARGB_8888)
    }

    private fun sha(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }
}
