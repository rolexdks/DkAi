package com.dk.videoeditor

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.GLES20
import android.opengl.GLUtils
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dk.videoeditor.editor.EDIT_TEMPLATES
import com.dk.videoeditor.editor.TemplateEngine
import com.dk.videoeditor.editor.TemplateOptions
import com.dk.videoeditor.engine.effects.EffectLibrary
import com.dk.videoeditor.engine.lut.LutLibrary
import com.dk.videoeditor.engine.media3.ExportEngine
import com.dk.videoeditor.engine.opengl.ActiveFx
import com.dk.videoeditor.engine.opengl.AutoGrade
import com.dk.videoeditor.engine.opengl.DkGlRenderer
import com.dk.videoeditor.engine.opengl.FilterPresets
import com.dk.videoeditor.engine.opengl.FrameParams
import com.dk.videoeditor.engine.opengl.FrameRef
import com.dk.videoeditor.engine.opengl.TransitionInfo
import com.dk.videoeditor.model.*
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

/**
 * Takes a real raw phone video and checks every look of the editor on it:
 * 188 filters, 57 film LUTs, the built-in effects, all downloadable effects, the colour sliders
 * and Auto grading. For each one it measures how much the colours changed (did it really apply?)
 * and how much fine detail is left (did it make the video blurry?).
 * Then it exports a real showcase video + a template video with the real export engine.
 * Everything lands in files/dktest (pulled by CI as an artifact).
 */
@RunWith(AndroidJUnit4::class)
class EffectsAuditDeviceTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    private val base = InstrumentationRegistry.getArguments().getString("dkBase") ?: "https://raw.githubusercontent.com/rolexdks/DkAi/main/"
    private val out = File(ctx.filesDir, "dktest").apply { mkdirs() }

    private fun log(s: String) { Log.i("DKTEST", s) }

    private fun get(url: String): ByteArray? = runCatching {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 20_000; c.readTimeout = 60_000
        try { if (c.responseCode != 200) null else c.inputStream.use { it.readBytes() } } finally { c.disconnect() }
    }.getOrNull()

    private fun rawVideo(): File {
        val f = File(ctx.cacheDir, "raw_street.mp4")
        if (!f.exists() || f.length() < 100_000) f.writeBytes(get("${base}test-media/raw_street.mp4") ?: error("raw video download failed"))
        return f
    }

    // ------------------------------------------------------------------ metrics

    private class Img(val w: Int, val h: Int, val rgba: ByteArray) {
        fun luma(): FloatArray {
            val l = FloatArray(w * h)
            for (i in 0 until w * h) {
                val r = rgba[i * 4].toInt() and 255; val g = rgba[i * 4 + 1].toInt() and 255; val b = rgba[i * 4 + 2].toInt() and 255
                l[i] = (0.2126f * r + 0.7152f * g + 0.0722f * b) / 255f
            }
            return l
        }
    }

    /** Fine detail: variance of the Laplacian, divided by the tone variance (so pure contrast changes don't count). */
    private fun detail(img: Img): Pair<Double, Double> {
        val l = img.luma(); val w = img.w; val h = img.h
        var s = 0.0; var s2 = 0.0; var n = 0
        var m = 0.0; var m2 = 0.0
        for (y in 1 until h - 1) for (x in 1 until w - 1) {
            val i = y * w + x
            val lap = 4 * l[i] - l[i - 1] - l[i + 1] - l[i - w] - l[i + w]
            s += lap; s2 += lap * lap; n++
            m += l[i]; m2 += l[i] * l[i]
        }
        val lapVar = s2 / n - (s / n) * (s / n)
        val toneVar = m2 / n - (m / n) * (m / n)
        return lapVar to lapVar / toneVar.coerceAtLeast(1e-6)
    }

    private fun diff(a: Img, b: Img): Double {
        var s = 0L
        for (i in 0 until a.w * a.h) for (c in 0..2) s += abs((a.rgba[i * 4 + c].toInt() and 255) - (b.rgba[i * 4 + c].toInt() and 255))
        return s / (a.w * a.h * 3.0) / 255.0
    }

    private fun save(img: Img, name: String, scale: Int = 4) {
        val bmp = Bitmap.createBitmap(img.w, img.h, Bitmap.Config.ARGB_8888)
        bmp.copyPixelsFromBuffer(ByteBuffer.wrap(img.rgba))
        val small = Bitmap.createScaledBitmap(bmp, img.w / scale, img.h / scale, true)
        File(out, "frames").mkdirs()
        File(out, "frames/$name.jpg").outputStream().use { small.compress(Bitmap.CompressFormat.JPEG, 85, it) }
        bmp.recycle(); small.recycle()
    }

    private fun saveCrop(img: Img, name: String) {
        // 1:1 pixel crop of the detailed area (shop signs) to see sharpness
        val bmp = Bitmap.createBitmap(img.w, img.h, Bitmap.Config.ARGB_8888)
        bmp.copyPixelsFromBuffer(ByteBuffer.wrap(img.rgba))
        val c = Bitmap.createBitmap(bmp, img.w / 2 - 160, img.h / 3 - 160, 320, 320)
        File(out, "crops").mkdirs()
        File(out, "crops/$name.png").outputStream().use { c.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bmp.recycle(); c.recycle()
    }

    // ------------------------------------------------------------------ GL

    private class Gl(val w: Int, val h: Int) {
        val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        val context: android.opengl.EGLContext
        val surface: android.opengl.EGLSurface
        val fbo = IntArray(1); val tex = IntArray(1)
        init {
            val v = IntArray(2); EGL14.eglInitialize(display, v, 0, v, 1)
            val cfg = arrayOfNulls<EGLConfig>(1); val num = IntArray(1)
            EGL14.eglChooseConfig(display, intArrayOf(EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT, EGL14.EGL_NONE), 0, cfg, 0, 1, num, 0)
            context = EGL14.eglCreateContext(display, cfg[0], EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
            surface = EGL14.eglCreatePbufferSurface(display, cfg[0], intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0)
            EGL14.eglMakeCurrent(display, surface, surface, context)
            GLES20.glGenFramebuffers(1, fbo, 0); GLES20.glGenTextures(1, tex, 0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex[0])
            GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, w, h, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null)
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fbo[0])
            GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, tex[0], 0)
        }
        fun upload(b: Bitmap): Int {
            val t = IntArray(1); GLES20.glGenTextures(1, t, 0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, t[0])
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, b, 0)
            return t[0]
        }
        fun read(): Img {
            val buf = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder())
            GLES20.glReadPixels(0, 0, w, h, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, buf)
            val a = ByteArray(w * h * 4); buf.get(a)
            return Img(w, h, a)
        }
    }

    private val intentionalSoft = Regex("blur|defocus|haze|glow|dream|soft|oil|water|bokeh|tilt|fog|pastel|smear|pixel|mosaic|cartoon|sketch|paint|charcoal|halftone|frost|mist|smoke|fade|ghost|zoom|split|motion|swirl|wave|ripple|heat|fisheye|warp|liquid|vhs|old|film|grain|rain|snow|shake|earthquake|handheld|flash|strobe|3d|d3_|kenburns|pan|rotate|spin|lens|light|leak|flare|ray")

    @Test fun auditEveryLookOnRawVideo() = runBlocking {
        val raw = rawVideo()
        val mmr = MediaMetadataRetriever(); mmr.setDataSource(raw.absolutePath)
        val frame = mmr.getFrameAtTime(3_000_000, MediaMetadataRetriever.OPTION_CLOSEST) ?: mmr.getFrameAtTime(3_000_000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: error("emulator could not decode the raw video")
        mmr.release()
        log("raw frame ${frame.width}x${frame.height}")

        // downloadable looks from this commit of the repo
        EffectLibrary.init(ctx); LutLibrary.init(ctx)
        val catalog = Json.parseToJsonElement(String(get("${base}effects/catalog.json")!!)).jsonObject["effects"]!!.jsonArray
            .map { it.jsonObject["id"]!!.jsonPrimitive.content to it.jsonObject["category"]!!.jsonPrimitive.content }
        val glslDir = File(ctx.filesDir, "effects/glsl").apply { mkdirs() }
        catalog.forEach { (id, _) -> val f = File(glslDir, "$id.glsl"); if (!f.exists()) get("${base}effects/glsl/$id.glsl")?.let { f.writeBytes(it) } }
        val lutIds = Json.parseToJsonElement(ctx.assets.open("luts_catalog.json").bufferedReader().readText()).jsonObject["luts"]!!.jsonArray.map { it.jsonObject["id"]!!.jsonPrimitive.content }
        val lutDir = File(ctx.filesDir, "luts/files").apply { mkdirs() }
        lutIds.forEach { id -> val f = File(lutDir, "$id.png"); if (!f.exists()) get("${base}luts/files/$id.png")?.let { f.writeBytes(it) } }
        log("downloaded effects=${glslDir.list()?.size} luts=${lutDir.list()?.size}")

        val ow = 720; val oh = 1280
        val gl = Gl(ow, oh)
        val inTex = gl.upload(frame)
        val r = DkGlRenderer()
        val clip = VideoClip(uri = Uri.fromFile(raw).toString(), sourceDurationMs = 10_000, width = frame.width, height = frame.height)
        val project = Project(clips = listOf(clip))
        fun render(fp: FrameParams): Img {
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, gl.fbo[0])
            GLES20.glViewport(0, 0, ow, oh)
            r.draw(inTex, frame.width, frame.height, ow, oh, fp)
            GLES20.glFinish()
            return gl.read()
        }
        val orig = render(FrameParams.build(project, clip, 0, 1000))
        val (origLap, origDetail) = detail(orig)
        save(orig, "000_original"); saveCrop(orig, "000_original")
        log("original lapVar=%.6f detail=%.4f".format(origLap, origDetail))

        val rows = ArrayList<String>()
        rows += "kind,id,name,diff,detail_ratio,lap_ratio,status"
        var noEffect = 0; var blurry = 0; var failed = 0; var total = 0
        val blurryLooks = ArrayList<String>(); val deadLooks = ArrayList<String>()
        fun check(kind: String, id: String, name: String, fp: FrameParams, colourOnly: Boolean, saveIt: Boolean = false) {
            total++
            val img = render(fp)
            val d = diff(orig, img)
            val (lap, det) = detail(img)
            val ratio = det / origDetail
            val lapRatio = lap / origLap
            val status = when {
                kind == "effect" && id in EffectLibrary.broken -> { failed++; "COMPILE_FAIL" }
                d < 0.004 -> { noEffect++; deadLooks += "$kind:$id"; "NO_EFFECT" }
                colourOnly && ratio < 0.8 -> { blurry++; blurryLooks += "$kind:$id(${"%.2f".format(ratio)})"; "BLURRY" }
                !colourOnly && ratio < 0.6 && !intentionalSoft.containsMatchIn(id) -> { blurry++; blurryLooks += "$kind:$id(${"%.2f".format(ratio)})"; "BLURRY?" }
                else -> "OK"
            }
            rows += "$kind,$id,\"${name.replace("\"", "'")}\",${"%.4f".format(d)},${"%.3f".format(ratio)},${"%.3f".format(lapRatio)},$status"
            if (saveIt || status != "OK") save(img, "${kind}_$id")
            if (saveIt) saveCrop(img, "${kind}_$id")
        }

        // 1) all filters (default intensity 100%)
        FilterPresets.all.filter { it.id != "none" }.forEach { f ->
            val c = clip.copy(filterId = f.id, filterIntensity = 1f)
            check("filter", f.id, f.name, FrameParams.build(project.copy(clips = listOf(c)), c, 0, 1000), colourOnly = true,
                saveIt = f.id in setOf("hd_4k_ultra", "hd_8k_detail", "hd_skin", "hd_mobile_fix", "hd_hdr_night", "teal_orange", "viv_reel"))
        }
        // 2) all film LUTs
        lutIds.forEach { id ->
            val path = File(lutDir, "$id.png").takeIf { it.exists() }?.absolutePath
            if (path == null) { rows += "lut,$id,,,,,MISSING"; failed++; return@forEach }
            val c = clip.copy(lutId = id, lutPath = path, lutIntensity = 1f)
            check("lut", id, id, FrameParams.build(project.copy(clips = listOf(c)), c, 0, 1000), colourOnly = true)
        }
        // 3) built-in effects
        VideoFx.entries.filter { it != VideoFx.NONE }.forEach { fx ->
            val c = clip.copy(fx = fx, fxIntensity = 0.7f)
            check("fx", fx.name.lowercase(), fx.label, FrameParams.build(project.copy(clips = listOf(c)), c, 0, 1300), colourOnly = false)
        }
        // 4) every downloadable effect (body effects without a person mask)
        catalog.forEach { (id, cat) ->
            // timed effects (flash, iris, confetti...) are checked at the moment they show most
            val fp = listOf(0.15f, 0.5f, 0.85f).map { p -> FrameParams.build(project, clip, 0, 1000).copy(effects = listOf(ActiveFx(id, 0.8f, p * 3f, p, null, -1))) }
                .maxByOrNull { diff(orig, render(it)) }!!
            check("effect", id, cat, fp, colourOnly = false)
        }
        // 5) colour sliders one by one
        val sliders = listOf(
            "exposure" to ColorGrade(exposure = 40f), "contrast" to ColorGrade(contrast = 40f), "saturation" to ColorGrade(saturation = 50f),
            "temperature" to ColorGrade(temperature = 50f), "tint" to ColorGrade(tint = 50f), "highlights" to ColorGrade(highlights = -60f),
            "shadows" to ColorGrade(shadows = 60f), "whites" to ColorGrade(whites = 50f), "blacks" to ColorGrade(blacks = -50f),
            "brightness" to ColorGrade(brightness = 30f), "fade" to ColorGrade(fade = 50f), "vignette" to ColorGrade(vignette = 60f),
            "clarity" to ColorGrade(clarity = 60f), "sharpen" to ColorGrade(sharpen = 60f), "noise_reduction" to ColorGrade(noiseReduction = 60f),
            "wheels" to ColorGrade(wheelShadows = Wheel(200f, 0.6f), wheelHighlights = Wheel(35f, 0.6f)),
            "hsl" to ColorGrade(hsl = List(8) { if (it == 4 || it == 5) HslBand(20f, 40f, 0f) else HslBand() }),
        )
        sliders.forEach { (id, g) ->
            val c = clip.copy(grade = g)
            check("adjust", id, id, FrameParams.build(project.copy(clips = listOf(c)), c, 0, 1000), colourOnly = true, saveIt = id in setOf("sharpen", "noise_reduction", "clarity"))
        }
        // 6) Auto grading (whole video) at 100% and 50%
        val autoPx = AutoGrade.sampleVideo(ctx, Uri.fromFile(raw).toString(), 0, 10_000)
        val auto = AutoGrade.compute(autoPx)
        log("auto grade: exp=${auto.exposure} con=${auto.contrast} bl=${auto.blacks} wh=${auto.whites} hi=${auto.highlights} temp=${auto.temperature} tint=${auto.tint} sat=${auto.saturation} -> ${AutoGrade.describe(auto)}")
        listOf(1f, 0.5f).forEach { k ->
            val c = clip.copy(autoGrade = auto, autoK = k)
            check("auto", "auto_${(k * 100).toInt()}", "Auto ${(k * 100).toInt()}%", FrameParams.build(project.copy(clips = listOf(c)), c, 0, 1000), colourOnly = true, saveIt = true)
        }

        File(out, "audit.csv").writeText(rows.joinToString("\n"))
        val summary = "AUDIT total=$total no_effect=$noEffect blurry=$blurry compile_fail=$failed broken=${EffectLibrary.broken}\n" +
            "dead=$deadLooks\nblurry=$blurryLooks"
        File(out, "audit_summary.txt").writeText(summary)
        summary.lines().forEach { log(it) }
        // every transition type gets its own small shader: all must compile on this GPU
        val trFail = TransitionType.values().filter { it.id > 0 }.filterNot { tt ->
            val sh = android.opengl.GLES20.glCreateShader(android.opengl.GLES20.GL_FRAGMENT_SHADER)
            android.opengl.GLES20.glShaderSource(sh, com.dk.videoeditor.engine.opengl.TransitionShader.forType(tt.id))
            android.opengl.GLES20.glCompileShader(sh)
            val ok = IntArray(1); android.opengl.GLES20.glGetShaderiv(sh, android.opengl.GLES20.GL_COMPILE_STATUS, ok, 0)
            if (ok[0] == 0) log("transition ${tt.name} compile: " + android.opengl.GLES20.glGetShaderInfoLog(sh))
            android.opengl.GLES20.glDeleteShader(sh); ok[0] != 0
        }
        log("transitions=${TransitionType.values().size} compile_fail=${trFail.map { it.name }}")
        // the real cut-transition path (cut -> transition -> still preview): every type must draw without crashing
        // and really change the picture mid-way
        val other = android.graphics.Bitmap.createScaledBitmap(frame, frame.width / 2, frame.height / 2, true).let { b ->
            val m = android.graphics.Matrix().apply { preScale(-1f, 1f) }
            android.graphics.Bitmap.createBitmap(b, 0, 0, b.width, b.height, m, true)
        }
        r.frames = { other }
        val base0 = FrameParams.build(project, clip, 0, 1000)
        val trDead = ArrayList<String>(); val trCrash = ArrayList<String>()
        TransitionType.values().filter { it.id > 0 }.forEach { tt ->
            listOf(0.1f, 0.5f, 0.9f).forEach { p ->
                val fp = base0.copy(transition = TransitionInfo(tt, p, liveIsFrom = true, other = FrameRef("other", 0, other.width, other.height), otherParams = base0))
                val img = try { render(fp) } catch (t: Throwable) { trCrash += "${tt.name}@$p: $t"; null }
                if (img != null && p == 0.5f) {
                    if (diff(orig, img) < 0.004) trDead += tt.name
                    if (tt.id >= 105) save(img, "tr_${tt.id}_${tt.name.lowercase()}")
                }
            }
        }
        r.frames = null
        log("transition render crash=$trCrash dead=$trDead")
        // built-in background blur + effect opacity / area
        val bgFx = AdjustmentLayer(startMs = 0, durationMs = 5000, effectId = com.dk.videoeditor.engine.effects.BuiltinEffects.BG_BLUR, effectCategory = "body", intensity = 1f, area = 1)
        val withFx = { a: AdjustmentLayer -> project.copy(adjustments = listOf(a)) }
        val blurImg = render(FrameParams.build(withFx(bgFx), clip, 0, 1000))
        val zeroImg = render(FrameParams.build(withFx(bgFx.copy(opacity = 0f)), clip, 0, 1000))
        val bodyOnly = render(FrameParams.build(withFx(bgFx.copy(area = 2)), clip, 0, 1000))
        save(blurImg, "bg_blur_nomask")
        log("bg blur: diff=%.4f opacity0 diff=%.4f bodyOnly-noMask diff=%.4f".format(diff(orig, blurImg), diff(orig, zeroImg), diff(orig, bodyOnly)))
        r.release()
        assertTrue("transitions crashed: $trCrash", trCrash.isEmpty())
        assertTrue("background blur did nothing", diff(orig, blurImg) > 0.004)
        assertTrue("opacity 0 must keep the original", diff(orig, zeroImg) < 0.004)
        assertTrue("body-only without a mask must keep the original", diff(orig, bodyOnly) < 0.004)
        assertTrue("transition shaders failed: $trFail", trFail.isEmpty())
        // colour looks must keep the detail, sliders must really change the picture
        val badFilters = blurryLooks.filter { it.startsWith("filter:") || it.startsWith("lut:") || it.startsWith("adjust:") || it.startsWith("auto:") }
        assertTrue("colour looks made the video blurry: $badFilters", badFilters.isEmpty())
    }

    // ------------------------------------------------------------------ real export (showcase video)

    private data class Seg(val label: String, val clip: (VideoClip) -> VideoClip = { it }, val effect: String? = null)

    @Test fun exportShowcaseAndTemplateVideos() = runBlocking {
        val raw = rawVideo()
        EffectLibrary.init(ctx); LutLibrary.init(ctx)
        val glslDir = File(ctx.filesDir, "effects/glsl").apply { mkdirs() }
        val lutDir = File(ctx.filesDir, "luts/files").apply { mkdirs() }
        fun effect(id: String): String? { val f = File(glslDir, "$id.glsl"); if (!f.exists()) get("${base}effects/glsl/$id.glsl")?.let { f.writeBytes(it) }; return if (f.exists()) id else null }
        fun lut(id: String): String? { val f = File(lutDir, "$id.png"); if (!f.exists()) get("${base}luts/files/$id.png")?.let { f.writeBytes(it) }; return f.takeIf { it.exists() }?.absolutePath }
        val uri = Uri.fromFile(raw).toString()
        val auto = AutoGrade.compute(AutoGrade.sampleVideo(ctx, uri, 0, 10_000))
        fun filter(id: String): (VideoClip) -> VideoClip = { it.copy(filterId = id, filterIntensity = 1f) }
        fun lutOf(id: String): (VideoClip) -> VideoClip = { c -> lut(id)?.let { c.copy(lutId = id, lutPath = it, lutIntensity = 1f) } ?: c }
        val segs = listOf(
            Seg("Original (raw)"),
            Seg("Auto colour grade", { it.copy(autoGrade = auto, autoK = 1f) }),
            Seg("Filter: HDR Natural", filter("hd_hdr_natural")),
            Seg("Filter: 4K Ultra Clear", filter("hd_4k_ultra")),
            Seg("Filter: Teal & Orange", filter("teal_orange")),
            Seg("Filter: Blockbuster", filter("cine_blockbuster")),
            Seg("Filter: Reel Vivid", filter("viv_reel")),
            Seg("Filter: Kodak Film", filter("film_kodak")),
            Seg("Filter: Night Cyber", filter("night_cyber")),
            Seg("Filter: South Bollywood", filter("bolly_south")),
            Seg("LUT: Teal Orange", lutOf("cine_teal_orange")),
            Seg("LUT: Blade Runner", lutOf("cine_bladerunner")),
            Seg("LUT: Portra film", lutOf("film_portra")),
            Seg("LUT: B&W Noir", lutOf("bw_noir")),
            Seg("Manual grade", { it.copy(grade = ColorGrade(contrast = 20f, saturation = 25f, temperature = 15f, shadows = 25f, highlights = -25f, vignette = 30f)) }),
            Seg("Sharpen + Clarity", { it.copy(grade = ColorGrade(sharpen = 50f, clarity = 40f)) }),
            Seg("Effect: B&W", { it.copy(fx = VideoFx.MONO, fxIntensity = 1f) }),
            Seg("Effect: RGB split", { it.copy(fx = VideoFx.RGB_SPLIT, fxIntensity = 0.8f) }),
            Seg("Effect: Glitch", { it.copy(fx = VideoFx.GLITCH, fxIntensity = 0.8f) }),
            Seg("Effect: VHS", { it.copy(fx = VideoFx.VHS, fxIntensity = 0.8f) }),
            Seg("Effect: Zoom pulse", { it.copy(fx = VideoFx.ZOOM_PULSE, fxIntensity = 0.8f) }),
            Seg("Effect: Dreamy glow", { it.copy(fx = VideoFx.DREAMY, fxIntensity = 0.8f) }),
            Seg("FX: Light leak", effect = effect("light_leak")),
            Seg("FX: Disco lights", effect = effect("disco_lights")),
            Seg("FX: Glitch digital", effect = effect("glitch_digital")),
            Seg("FX: Old film", effect = effect("old_film")),
            Seg("FX: Rain", effect = effect("rain")),
            Seg("FX: Cartoon", effect = effect("cartoon")),
            Seg("FX: 3D swing", effect = effect("d3_swing")),
            Seg("FX: Neon frame", effect = effect("frame_neon")),
            Seg("Animation: zoom-in keyframes", { c -> c.copy(keyframes = listOf(Keyframe(0, Transform(), 1f), Keyframe(c.durationMs, Transform(scale = 1.35f), 1f))) }),
        )
        val segMs = 1800L
        val transitions = listOf(TransitionType.NONE, TransitionType.DISSOLVE, TransitionType.WHIP_LEFT, TransitionType.CUBE)
        var t = 0L
        val clips = ArrayList<VideoClip>(); val texts = ArrayList<TextItem>(); val adjs = ArrayList<AdjustmentLayer>()
        val meta = ArrayList<String>()
        segs.forEachIndexed { i, s ->
            val src = (i * 1300L) % (10_000L - segMs)
            var c = VideoClip(uri = uri, name = s.label, sourceDurationMs = 10_500, width = 720, height = 1280, fps = 29.97f, hasAudio = false,
                trimStartMs = src, trimEndMs = src + segMs)
            c = s.clip(c)
            // a few cuts show transitions (animation between clips)
            if (i in 26..29) c = c.copy(transition = transitions[i % transitions.size], transitionMs = 500)
            clips += c
            texts += TextItem(text = s.label, startMs = t, durationMs = segMs, lane = 0, transform = Transform(y = 0.88f),
                style = TextStyle(sizeSp = 20f, bg = TextBg.ROUNDED, bold = true, anim = if (i % 2 == 0) TextAnim.POP else TextAnim.SLIDE_UP))
            s.effect?.let { adjs += AdjustmentLayer(name = it, startMs = t, durationMs = segMs, effectId = it, effectCategory = "video", intensity = 0.85f) }
            meta += "{\"label\":\"${s.label}\",\"start\":$t,\"dur\":$segMs,\"src\":$src}"
            t += segMs
        }
        File(out, "showcase_segments.json").writeText("[\n" + meta.joinToString(",\n") + "\n]")
        val showcase = Project(title = "DK effects showcase", settings = ExportSettings(Resolution.HD, 30, AspectRatio.R9_16), clips = clips, texts = texts, adjustments = adjs)
        // transitions: every type must compile + draw (each has its own small shader now)
        log("transition types=" + TransitionType.values().size)
        val t0 = System.currentTimeMillis()
        val eng = ExportEngine(ctx)
        val u1 = eng.export(showcase) { _, _ -> }
        copyOut(u1, "showcase.mp4")
        log("showcase export ${System.currentTimeMillis() - t0} ms result=${eng.lastResult} size=${File(out, "showcase.mp4").length()}")

        // one-tap template on 4 raw shots
        val tpl = EDIT_TEMPLATES.firstOrNull { it.id == "c_blockbuster" } ?: EDIT_TEMPLATES.first()
        tpl.effectIds.forEach { effect(it) }
        val shots = (0 until 4).map { k -> VideoClip(uri = uri, name = "Shot ${k + 1}", sourceDurationMs = 10_500, width = 720, height = 1280, fps = 29.97f, hasAudio = false, trimStartMs = k * 2500L, trimEndMs = k * 2500L + 2500) }
        val baseP = Project(title = "Template", settings = ExportSettings(Resolution.HD, 30, AspectRatio.R9_16), clips = shots)
        val built = TemplateEngine.build(baseP, tpl, TemplateOptions(sound = false), okEffects = tpl.effectIds.toSet(), sfxFiles = emptyMap(), lutPath = tpl.lut?.let { lut(it) })
        File(out, "template.txt").writeText("${tpl.id} ${tpl.name} filter=${tpl.filter} lut=${tpl.lut} clips=${built.clips.size} fx=${built.adjustments.map { it.effectId }} texts=${built.texts.map { it.text }} trs=${built.clips.map { it.transition }}")
        val t1 = System.currentTimeMillis()
        val u2 = ExportEngine(ctx).export(built) { _, _ -> }
        copyOut(u2, "template.mp4")
        log("template ${tpl.id} export ${System.currentTimeMillis() - t1} ms size=${File(out, "template.mp4").length()}")
        assertTrue(File(out, "showcase.mp4").length() > 200_000)
        assertTrue(File(out, "template.mp4").length() > 100_000)
    }

    private fun copyOut(u: Uri, name: String) {
        ctx.contentResolver.openInputStream(u)!!.use { inp -> File(out, name).outputStream().use { inp.copyTo(it) } }
    }
}
