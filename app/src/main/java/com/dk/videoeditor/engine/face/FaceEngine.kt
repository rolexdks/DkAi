package com.dk.videoeditor.engine.face

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.util.LruCache
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.dk.videoeditor.engine.render.MediaFrameCache
import com.dk.videoeditor.model.VideoClip
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.nio.FloatBuffer
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Face landmarks (478 points incl. both irises) with Google's MediaPipe Face Landmarker model
 * (Apache-2.0, ONNX conversion, ~5 MB). NOT inside the APK: downloaded once on first use.
 * The first face box comes from ML Kit face detection (Google Play services, no APK size);
 * after that the face is tracked from the previous frame's points, like MediaPipe does.
 */
object FaceLandmarker {
    private const val URL_MODEL = "https://huggingface.co/senty-au/face_landmarks_detector-ONNX/resolve/337d58218b5b1cc597ca3c67360880b920f6ce7b/onnx/model.onnx"
    private const val SHA256 = "7d6e82dee82a1dca5fbddb282b3cc74571833a530de317fc22ae325c3358beeb"
    const val SIZE_BYTES = 4_920_995L
    private const val FILE = "face_landmarks_478.onnx"
    private const val S = 256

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

    fun init(ctx: Context) {
        if (state is State.Downloading) return
        state = if (file(ctx).let { it.exists() && it.length() == SIZE_BYTES }) State.Ready else State.NotDownloaded
    }

    val isReady: Boolean get() = state == State.Ready

    /** Downloads the model once (5 MB); [onReady] runs on the main thread when done. */
    fun download(ctx: Context, onReady: (() -> Unit)? = null) {
        init(ctx)
        if (state == State.Ready) { onReady?.invoke(); return }
        if (state is State.Downloading) return
        val app = ctx.applicationContext
        state = State.Downloading(0f)
        job = scope.launch {
            val r = runCatching {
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
                                val buf = ByteArray(64 * 1024)
                                while (true) {
                                    val n = inp.read(buf); if (n < 0) break
                                    out.write(buf, 0, n); md.update(buf, 0, n); done += n
                                    val p = (done * 100 / SIZE_BYTES).toInt()
                                    if (p != lastP) { lastP = p; scope.launch { if (state is State.Downloading) state = State.Downloading(p / 100f) } }
                                }
                            }
                        }
                    } finally { c.disconnect() }
                    val hex = md.digest().joinToString("") { "%02x".format(it) }
                    if (hex != SHA256) { tmp.delete(); error("फ़ाइल ठीक नहीं आई, फिर से कोशिश करें") }
                    if (!tmp.renameTo(dst)) { tmp.copyTo(dst, true); tmp.delete() }
                }
            }
            state = r.fold({ State.Ready }, { State.Error("डाउनलोड नहीं हुआ: ${it.message}") })
            if (state == State.Ready) onReady?.invoke()
        }
    }

    fun cancel(ctx: Context) { job?.cancel(); init(ctx) }

    private fun session(ctx: Context): OrtSession = session ?: run {
        val env = OrtEnvironment.getEnvironment()
        val opts = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(Runtime.getRuntime().availableProcessors().coerceIn(2, 4))
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
        }
        env.createSession(file(ctx).absolutePath, opts).also { session = it }
    }

    /** One pass on a square crop ([cx],[cy] centre, [size] side, [roll] radians). Returns 478*2 image coords + presence. */
    fun run(ctx: Context, src: Bitmap, cx: Float, cy: Float, size: Float, roll: Float): Pair<FloatArray, Float> = synchronized(runLock) {
        val m = Matrix().apply {
            postTranslate(-cx, -cy)
            postRotate(Math.toDegrees(-roll.toDouble()).toFloat())
            postScale(S / size, S / size)
            postTranslate(S / 2f, S / 2f)
        }
        val crop = Bitmap.createBitmap(S, S, Bitmap.Config.ARGB_8888)
        Canvas(crop).apply { drawColor(android.graphics.Color.BLACK); drawBitmap(src, m, Paint(Paint.FILTER_BITMAP_FLAG)) }
        val px = IntArray(S * S); crop.getPixels(px, 0, S, 0, 0, S, S); crop.recycle()
        val fb = FloatBuffer.allocate(S * S * 3)
        val a = fb.array()
        for (i in 0 until S * S) {
            val c = px[i]
            a[i * 3] = ((c shr 16) and 0xFF) / 255f
            a[i * 3 + 1] = ((c shr 8) and 0xFF) / 255f
            a[i * 3 + 2] = (c and 0xFF) / 255f
        }
        val env = OrtEnvironment.getEnvironment()
        val s = session(ctx)
        OnnxTensor.createTensor(env, fb, longArrayOf(1, S.toLong(), S.toLong(), 3)).use { input ->
            s.run(mapOf(s.inputNames.first() to input)).use { res ->
                val lm = FloatArray(478 * 3); (res[0] as OnnxTensor).floatBuffer.get(lm)
                val logit = FloatArray(1); (res[1] as OnnxTensor).floatBuffer.get(logit)
                val inv = Matrix(); m.invert(inv)
                val pts = FloatArray(478 * 2)
                for (i in 0 until 478) { pts[i * 2] = lm[i * 3]; pts[i * 2 + 1] = lm[i * 3 + 1] }
                inv.mapPoints(pts)
                pts to (1f / (1f + kotlin.math.exp(-logit[0])))
            }
        }
    }
}

/**
 * Per-frame face data, normalised to the frame (x / width, y / height, lengths / width).
 * Layout of one frame ([N] floats): presence, faceCx, faceCy, faceSize, roll,
 * then 2 eyes x [EYE]: cx, cy, cos, sin, halfWidth, halfHeight, irisR, irisX, irisY, targetX, targetY, weight.
 */
class FaceTrack(val aspect: Float, val times: LongArray, val data: Array<FloatArray>) {
    companion object {
        const val EYE = 12
        const val N = 5 + 2 * EYE

        fun save(f: File, t: FaceTrack) {
            DataOutputStream(f.outputStream().buffered()).use { o ->
                o.writeInt(0x444B4654); o.writeInt(1); o.writeFloat(t.aspect); o.writeInt(t.times.size)
                for (i in t.times.indices) { o.writeLong(t.times[i]); t.data[i].forEach { o.writeFloat(it) } }
            }
        }

        fun load(f: File): FaceTrack? = runCatching {
            DataInputStream(f.inputStream().buffered()).use { inp ->
                if (inp.readInt() != 0x444B4654) return null
                inp.readInt()
                val aspect = inp.readFloat(); val n = inp.readInt()
                val times = LongArray(n); val data = Array(n) { FloatArray(N) }
                for (i in 0 until n) { times[i] = inp.readLong(); for (k in 0 until N) data[i][k] = inp.readFloat() }
                FaceTrack(aspect, times, data)
            }
        }.getOrNull()
    }

    /** Linear interpolation at source time [ms] (null = no face). */
    fun at(ms: Long): FloatArray? {
        if (times.isEmpty()) return null
        var hi = times.binarySearch(ms)
        if (hi >= 0) return data[hi].takeIf { it[0] > 0.5f }
        hi = -hi - 1
        if (hi <= 0) return data[0].takeIf { it[0] > 0.5f }
        if (hi >= times.size) return data.last().takeIf { it[0] > 0.5f }
        val a = data[hi - 1]; val b = data[hi]
        if (a[0] < 0.5f && b[0] < 0.5f) return null
        if (a[0] < 0.5f) return b
        if (b[0] < 0.5f) return a
        val k = (ms - times[hi - 1]).toFloat() / (times[hi] - times[hi - 1]).coerceAtLeast(1)
        return FloatArray(N) { a[it] + (b[it] - a[it]) * k }
    }
}

/** Loaded tracks (shared by the preview, export and the GL thread). */
object FaceTracks {
    private val cache = LruCache<String, FaceTrack>(8)
    fun get(path: String?): FaceTrack? {
        if (path == null) return null
        cache.get(path)?.let { return it }
        val t = FaceTrack.load(File(path)) ?: return null
        cache.put(path, t); return t
    }
    fun put(path: String, t: FaceTrack) { cache.put(path, t) }

    /**
     * Eye-contact warp for the shader: 2 eyes x 12 floats in source pixels of a [w] x [h] frame (y down):
     * cx, cy, cos, sin, hw, hh, irisR, targetX, targetY, dx, dy, on. Empty when nothing to do.
     */
    fun eyeWarp(t: FaceTrack?, srcMs: Long, strength: Float): List<Float> {
        if (t == null || strength <= 0.001f) return emptyList()
        val f = t.at(srcMs) ?: return emptyList()
        val out = ArrayList<Float>(24)
        for (e in 0..1) {
            val o = 5 + e * FaceTrack.EYE
            val hw = f[o + 4]
            val wgt = f[o + 11] * strength
            var dx = (f[o + 9] - f[o + 7]) * wgt
            var dy = (f[o + 10] - f[o + 8]) * wgt * t.aspect // y is stored / height -> width units (aspect = h / w)
            val lim = hw * 0.5f
            val n = hypot(dx, dy)
            if (n > lim) { dx *= lim / n; dy *= lim / n }
            // everything in width-normalised units (x / w, y / w); the renderer multiplies by the frame width
            out += listOf(f[o], f[o + 1] * t.aspect, f[o + 2], f[o + 3], hw, f[o + 5], f[o + 6],
                f[o + 7] + dx, f[o + 8] * t.aspect + dy, dx, dy, if (wgt > 0.01f) 1f else 0f)
        }
        return out
    }
}

/**
 * Tracks the face in every sampled frame of a clip and stores eye/iris geometry, so the
 * eye-contact warp (and face tracking) follow the person.
 */
class FaceTracker(private val context: Context) {
    private val detector by lazy {
        FaceDetection.getClient(FaceDetectorOptions.Builder().setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE).setMinFaceSize(0.08f).build())
    }

    private class Pose(var cx: Float, var cy: Float, var size: Float, var roll: Float)

    suspend fun track(clip: VideoClip, progress: (Float) -> Unit): String = withContext(Dispatchers.Default) {
        val dur = (clip.trimEndMs - clip.trimStartMs).coerceAtLeast(1)
        val fps = when { clip.isPhoto -> 1f; dur > 180_000 -> 6f; dur > 60_000 -> 10f; else -> 15f }
        val count = if (clip.isPhoto) 1 else ((dur / 1000f) * fps).toInt() + 2
        val dir = File(context.filesDir, "facetrack").apply { mkdirs() }
        val out = File(dir, "${clip.id}_${System.currentTimeMillis()}.dkf")
        val r = if (clip.isPhoto) null else MediaMetadataRetriever().apply { setDataSource(context, Uri.parse(clip.uri)) }
        val times = LongArray(count)
        val data = Array(count) { FloatArray(FaceTrack.N) }
        var pose: Pose? = null
        var aspect = 1f
        try {
            for (i in 0 until count) {
                coroutineContext.ensureActive()
                val ms = (clip.trimStartMs + (i * 1000f / fps).toLong()).coerceAtMost(clip.trimEndMs)
                times[i] = ms
                val frame = if (r == null) loadPhoto(clip.uri) else frameAt(r, ms)
                if (frame != null) {
                    aspect = frame.height.toFloat() / frame.width
                    val res = analyse(frame, pose)
                    pose = res?.first
                    res?.second?.copyInto(data[i])
                    frame.recycle()
                }
                progress((i + 1f) / count)
            }
        } finally { runCatching { r?.release() } }
        smooth(data)
        val t = FaceTrack(aspect, times, data)
        FaceTrack.save(out, t)
        FaceTracks.put(out.absolutePath, t)
        out.absolutePath
    }

    private fun loadPhoto(uri: String): Bitmap? = runCatching {
        context.contentResolver.openInputStream(Uri.parse(uri))?.use { BitmapFactory.decodeStream(it) }?.let { MediaFrameCache.scaleDown(it, 1600) }
    }.getOrNull()

    private fun frameAt(r: MediaMetadataRetriever, ms: Long): Bitmap? = runCatching {
        if (Build.VERSION.SDK_INT >= 27) r.getScaledFrameAtTime(ms * 1000, MediaMetadataRetriever.OPTION_CLOSEST, 1280, 1280)
        else r.getFrameAtTime(ms * 1000, MediaMetadataRetriever.OPTION_CLOSEST)?.let { MediaFrameCache.scaleDown(it, 1280) }
    }.getOrNull()

    private suspend fun detect(frame: Bitmap): Pose? {
        val bmp = if (frame.config == Bitmap.Config.ARGB_8888) frame else frame.copy(Bitmap.Config.ARGB_8888, false)
        val faces = runCatching { detector.process(InputImage.fromBitmap(bmp, 0)).await() }.getOrNull() ?: return null
        val f = faces.maxByOrNull { it.boundingBox.width() * it.boundingBox.height() } ?: return null
        val b = f.boundingBox
        return Pose(b.exactCenterX(), b.exactCenterY(), max(b.width(), b.height()) * 1.6f, Math.toRadians(-f.headEulerAngleZ.toDouble()).toFloat())
    }

    /** Landmarks for one frame: (pose for the next frame, packed frame data). */
    private suspend fun analyse(frame: Bitmap, prev: Pose?): Pair<Pose, FloatArray>? {
        var p = prev ?: detect(frame) ?: return null
        var pts: FloatArray? = null
        var presence = 0f
        for (pass in 0 until (if (prev == null) 3 else 2)) {
            val (lm, pr) = FaceLandmarker.run(context, frame, p.cx, p.cy, p.size, p.roll)
            presence = pr
            if (pr < 0.5f) {
                if (prev != null && pass == 0) { p = detect(frame) ?: return null; continue }
                return null
            }
            pts = lm
            p = poseFrom(lm)
        }
        val lm = pts ?: return null
        if (presence < 0.5f) return null
        return p to pack(lm, frame.width.toFloat(), frame.height.toFloat(), p)
    }

    private fun poseFrom(lm: FloatArray): Pose {
        var x0 = Float.MAX_VALUE; var y0 = Float.MAX_VALUE; var x1 = -Float.MAX_VALUE; var y1 = -Float.MAX_VALUE
        for (i in 0 until 468) { val x = lm[i * 2]; val y = lm[i * 2 + 1]; x0 = min(x0, x); x1 = max(x1, x); y0 = min(y0, y); y1 = max(y1, y) }
        val roll = atan2(lm[263 * 2 + 1] - lm[33 * 2 + 1], lm[263 * 2] - lm[33 * 2])
        return Pose((x0 + x1) / 2, (y0 + y1) / 2, max(x1 - x0, y1 - y0) * 1.5f, roll)
    }

    private fun pack(lm: FloatArray, w: Float, h: Float, p: Pose): FloatArray {
        val o = FloatArray(FaceTrack.N)
        o[0] = 1f; o[1] = p.cx / w; o[2] = p.cy / h; o[3] = p.size / w; o[4] = p.roll
        fun x(i: Int): Float = lm[i * 2]
        fun y(i: Int): Float = lm[i * 2 + 1]
        // head yaw from the nose tip against the eye corners: looking far sideways -> less correction
        val midX = (x(33) + x(263)) / 2; val eyeDist = hypot(x(263) - x(33), y(263) - y(33)).coerceAtLeast(1f)
        val yaw = abs(x(1) - midX) / eyeDist
        val yawW = 1f - smooth(0.22f, 0.45f, yaw)
        val eyes = arrayOf(intArrayOf(33, 133, 159, 145, 468), intArrayOf(362, 263, 386, 374, 473))
        for (e in 0..1) {
            val (c0, c1, up, lo, ir) = eyes[e].let { listOf(it[0], it[1], it[2], it[3], it[4]) }
            val ax = x(c0); val ay = y(c0); val bx = x(c1); val by = y(c1)
            val ew = hypot(bx - ax, by - ay).coerceAtLeast(1f)
            val ang = atan2(by - ay, bx - ax)
            val cs = cos(ang); val sn = sin(ang)
            val mx = (ax + bx) / 2; val my = (ay + by) / 2
            val open = hypot(x(lo) - x(up), y(lo) - y(up))
            // target = horizontal middle between the corners, vertical middle of the lids
            val lmx = (x(up) + x(lo)) / 2 - mx; val lmy = (y(up) + y(lo)) / 2 - my
            val along = -sn * lmx + cs * lmy
            val tx = mx - sn * along; val ty = my + cs * along
            var irisR = 0f
            for (k in 1..4) irisR += hypot(x(ir + k) - x(ir), y(ir + k) - y(ir))
            irisR /= 4f
            val ratio = open / ew
            val blinkW = smooth(0.10f, 0.20f, ratio)
            val b = 5 + e * FaceTrack.EYE
            o[b] = mx / w; o[b + 1] = my / h; o[b + 2] = cs; o[b + 3] = sn
            o[b + 4] = ew / 2 / w; o[b + 5] = max(open / 2, ew * 0.12f) / w; o[b + 6] = irisR / w
            o[b + 7] = x(ir) / w; o[b + 8] = y(ir) / h; o[b + 9] = tx / w; o[b + 10] = ty / h
            o[b + 11] = blinkW * yawW
        }
        return o
    }

    private fun smooth(a: Float, b: Float, x: Float): Float { val t = ((x - a) / (b - a)).coerceIn(0f, 1f); return t * t * (3 - 2 * t) }

    /** Removes landmark jitter (centred 5-tap average; frames without a face are left alone). */
    private fun smooth(d: Array<FloatArray>) {
        if (d.size < 3) return
        val src = d.map { it.copyOf() }
        val wts = floatArrayOf(1f, 2f, 3f, 2f, 1f)
        for (i in d.indices) {
            if (src[i][0] < 0.5f) continue
            for (k in 1 until FaceTrack.N) {
                var s = 0f; var ws = 0f
                for (j in -2..2) {
                    val q = src.getOrNull(i + j) ?: continue
                    if (q[0] < 0.5f) continue
                    s += q[k] * wts[j + 2]; ws += wts[j + 2]
                }
                d[i][k] = s / ws
            }
        }
    }
}

/** Where the tracked face is on the output canvas (x, y normalised, size = face width / canvas width). */
data class FaceOnCanvas(val x: Float, val y: Float, val size: Float)

object FaceFollow {
    /** Face of main-track clip at timeline [timeMs], mapped through the clip's crop / transform / keyframes. */
    fun at(p: com.dk.videoeditor.model.Project, timeMs: Long, override: com.dk.videoeditor.model.Transform? = null): FaceOnCanvas? {
        val (idx, rel) = p.clipAt(timeMs) ?: return null
        val clip = p.clips[idx]
        val t = FaceTracks.get(clip.faceTrackPath) ?: return null
        val f = t.at(clip.sourceTimeAt(rel)) ?: return null
        val (W, H) = p.settings.outputSize().let { it.first.toFloat() to it.second.toFloat() }
        val tr = override ?: com.dk.videoeditor.model.interpolate(clip.keyframes, clip.transform, clip.opacity, rel).first
        return map(f[1], f[2], f[3], t.aspect, clip.crop, clip.mirror, tr, W, H)
    }

    /** Source point (x / w, y / h, y down) -> canvas (0..1, y down), same maths as the compositor shader. */
    fun map(fx: Float, fy: Float, fs: Float, aspect: Float, c: com.dk.videoeditor.model.CropRect, mirror: Boolean, t: com.dk.videoeditor.model.Transform, W: Float, H: Float): FaceOnCanvas {
        val inW = 1000f; val inH = 1000f * aspect
        val cw = (inW * (c.right - c.left)).coerceAtLeast(1f); val ch = (inH * (c.bottom - c.top)).coerceAtLeast(1f)
        val u = (fx - c.left) / (c.right - c.left).coerceAtLeast(1e-4f)
        val v = 1f - (fy - c.top) / (c.bottom - c.top).coerceAtLeast(1e-4f)
        val scale = min(W / cw, H / ch) * t.scale
        var qx = (u - 0.5f) * cw; val qy = (v - 0.5f) * ch * scale
        if (mirror) qx = -qx
        qx *= scale
        val rad = Math.toRadians(t.rotation.toDouble())
        val cs = cos(rad).toFloat(); val sn = sin(rad).toFloat()
        val ox = qx * cs + qy * sn + t.x * W
        val oy = -qx * sn + qy * cs + (1f - t.y) * H
        return FaceOnCanvas(ox / W, 1f - oy / H, fs * inW * scale / W)
    }
}
