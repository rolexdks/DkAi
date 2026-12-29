package com.dk.videoeditor.engine.opengl

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.opengl.GLUtils
import com.dk.videoeditor.model.TransitionType
import android.opengl.GLES20
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.util.Size
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Media3 GlEffect running the DK compositor/grading shader.
 * Output frame size is always the project canvas size so all clips line up
 * and aspect-ratio changes (9:16, 3:4, 1:1, 16:9) are handled by the shader.
 */
class DkCompositorEffect(
    private val outWidth: Int,
    private val outHeight: Int,
    private val provider: FrameParamsProvider,
    /** Supplies the frozen neighbour frame of a cut transition (null = transitions skipped). */
    private val frames: ((FrameRef) -> Bitmap?)? = null,
) : GlEffect {
    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram =
        DkCompositorProgram(outWidth, outHeight, provider, frames)
}

/** The DK compositor/grading shader. Used by Media3 (playback/export) and by the paused still preview. */
/** Last time (elapsedRealtime) the GPU pipeline drew a video frame: lets the preview detect a frozen picture. */
object PreviewFrameClock {
    /** Any DK GL view drew (player pipeline, paused still, bridge view). */
    @Volatile var lastFrameAt = 0L
    /** The live video player produced a new frame (only the player: the overlay views never touch this). */
    @Volatile var lastVideoFrameAt = 0L
    /** How many frames the player released to the screen (VideoFrameMetadataListener) since its start. */
    @Volatile var videoFramesShown = 0L
    @Volatile var lastShownAt = 0L
}

/**
 * Every shader the current project can need (its transitions, its effects, the bokeh engine).
 * The preview controller fills it on every project change; each GL renderer compiles the whole
 * list when its pipeline starts ([DkGlRenderer.warmUp]) and picks up new entries right after an
 * edit, so a program is never compiled on the frame where a cut / effect starts.
 */
object ShaderWarmup {
    data class Wanted(val transitions: Set<Int> = emptySet(), val effects: Set<String> = emptySet(), val bokeh: Boolean = false)
    @Volatile var wanted: Wanted = Wanted()
        private set
    @Volatile var version = 0
        private set

    fun set(w: Wanted) {
        if (w == wanted) return
        wanted = w; version++
    }

    fun from(p: com.dk.videoeditor.model.Project): Wanted = Wanted(
        transitions = p.clips.dropLast(1).map { it.transition }.filter { it != TransitionType.NONE }.map { it.id }.toSet(),
        effects = p.adjustments.mapNotNull { it.effectId }.filter { it != com.dk.videoeditor.engine.effects.BuiltinEffects.BOKEH }.toSet(),
        bokeh = p.adjustments.any { it.effectId == com.dk.videoeditor.engine.effects.BuiltinEffects.BOKEH },
    )
}

class DkGlRenderer {

    /** Neighbour-frame lookup for cut transitions. */
    var frames: ((FrameRef) -> Bitmap?)? = null

    // ---- transition pass state
    private var trProgram = 0
    private val trLocs = HashMap<String, Int>()
    // one small program per transition type: the all-in-one shader ran out of compiler memory on weaker GPUs
    private val trPrograms = HashMap<Int, Int>()
    private var trType = -1
    private val fbo = IntArray(2)
    private val fboTex = IntArray(2)
    private var fboW = 0
    private var fboH = 0
    private var otherTex = 0
    private var otherKey: String? = null
    private var otherBmp: Bitmap? = null

    private var program = 0
    private var lutTex = 0
    private var lutKey: Any? = null
    /** Cinematic 3D LUT textures by file path (a transition can show two looks in one frame). */
    private val lut3Tex = LinkedHashMap<String, IntArray>()
    private val locs = HashMap<String, Int>()
    private val quad: FloatBuffer = ByteBuffer.allocateDirect(4 * 4 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
        put(floatArrayOf(-1f, -1f, 0f, 1f, 1f, -1f, 0f, 1f, -1f, 1f, 0f, 1f, 1f, 1f, 0f, 1f)); position(0)
    }

    fun ensureProgram() { if (program == 0) program = buildProgram() }

    private var warmedVersion = -1

    /**
     * Compiles every program in [ShaderWarmup] that is not compiled yet: the base grade shader, each
     * transition of the project, each effect (e.g. Focus In) and the bokeh passes. With [all] = false only
     * one program is compiled per call (spreads the cost over frames after an edit) and nothing is done
     * while a transition is on screen. Returns true when everything is ready.
     */
    fun warmUp(all: Boolean = true, inTransition: Boolean = false): Boolean {
        val v = ShaderWarmup.version
        if (v == warmedVersion) return true
        if (!all && inTransition) return false
        ensureProgram()
        val w = ShaderWarmup.wanted
        var budget = if (all) Int.MAX_VALUE else 1
        for (id in w.transitions) {
            if (id in trPrograms) continue
            if (budget-- <= 0) return false
            transitionProgram(id)
        }
        for (id in w.effects) {
            if (id in fxPrograms) continue
            if (com.dk.videoeditor.engine.effects.EffectLibrary.code(id) == null) continue // not downloaded yet
            if (budget-- <= 0) return false
            fxProgram(id)
        }
        if (w.bokeh && !bokehFailed && (bokehPreProg == 0 || bokehBlurProg == 0 || bokehCompProg == 0)) {
            if (budget-- <= 0) return false
            bokehReady()
        }
        GLES20.glUseProgram(0)
        warmedVersion = v
        return true
    }

    /** Forget GL handles after the EGL context was lost (GLSurfaceView recreation). */
    fun resetContext() {
        program = 0; lutTex = 0; lutKey = null; locs.clear(); lut3Tex.clear(); warmedVersion = -1
        trProgram = 0; trLocs.clear(); trPrograms.clear(); trType = -1; fbo.fill(0); fboTex.fill(0); fboW = 0; fboH = 0
        otherTex = 0; otherKey = null; otherBmp = null
        fxFbo.fill(0); fxTex.fill(0); fxW = 0; fxH = 0; fxPrograms.clear(); fxLocs.clear(); maskTex = 0; maskKey = null
        if (bokehFbo[0] != 0) { GLES20.glDeleteFramebuffers(1, bokehFbo, 0); GLES20.glDeleteTextures(1, bokehTex, 0) }
        if (hiFbo[0] != 0) { GLES20.glDeleteFramebuffers(1, hiFbo, 0); GLES20.glDeleteTextures(1, hiTex, 0) }
        hiFbo.fill(0); hiTex.fill(0); hiW = 0; hiH = 0
        if (bokehPreProg != 0) GLES20.glDeleteProgram(bokehPreProg)
        bokehPreProg = 0
        if (bokehBlurProg != 0) GLES20.glDeleteProgram(bokehBlurProg)
        if (bokehCompProg != 0) GLES20.glDeleteProgram(bokehCompProg)
        bokehFbo.fill(0); bokehTex.fill(0); bokehW = 0; bokehH = 0; bokehBlurProg = 0; bokehCompProg = 0; bokehFailed = false
    }

    private fun buildProgram(): Int = link(Shaders.FRAGMENT)

    private fun link(fragment: String): Int {
        fun compile(type: Int, src: String): Int {
            val s = GLES20.glCreateShader(type)
            GLES20.glShaderSource(s, src)
            GLES20.glCompileShader(s)
            val ok = IntArray(1)
            GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, ok, 0)
            if (ok[0] == 0) {
                val log = GLES20.glGetShaderInfoLog(s)
                GLES20.glDeleteShader(s)
                throw VideoFrameProcessingException("DK shader compile error: $log")
            }
            return s
        }
        val vs = compile(GLES20.GL_VERTEX_SHADER, Shaders.VERTEX)
        val fs = compile(GLES20.GL_FRAGMENT_SHADER, fragment)
        val p = GLES20.glCreateProgram()
        GLES20.glAttachShader(p, vs)
        GLES20.glAttachShader(p, fs)
        GLES20.glLinkProgram(p)
        val ok = IntArray(1)
        GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, ok, 0)
        if (ok[0] == 0) throw VideoFrameProcessingException("DK shader link error: " + GLES20.glGetProgramInfoLog(p))
        GLES20.glDeleteShader(vs)
        GLES20.glDeleteShader(fs)
        return p
    }

    private fun loc(name: String): Int = locs.getOrPut(name) { GLES20.glGetUniformLocation(program, name) }

    private fun ensureLut(fp: FrameParams) {
        val key = fp.curves
        if (lutTex != 0 && key == lutKey) return
        if (lutTex == 0) {
            val t = IntArray(1)
            GLES20.glGenTextures(1, t, 0)
            lutTex = t[0]
        }
        val bytes = CurveLut.build(fp.curves)
        val buf = ByteBuffer.allocateDirect(bytes.size).order(ByteOrder.nativeOrder())
        buf.put(bytes).position(0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, lutTex)
        GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 1)
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGB, 256, 1, 0, GLES20.GL_RGB, GLES20.GL_UNSIGNED_BYTE, buf)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        lutKey = key
    }

    /** GL texture + size of a 3D LUT strip, uploaded once per file. 0 = could not load. */
    private fun ensureLut3(path: String): IntArray? {
        lut3Tex[path]?.let { return it }
        val l = com.dk.videoeditor.engine.lut.LutLibrary.load(path) ?: return null
        while (lut3Tex.size >= 3) {
            val k = lut3Tex.keys.first()
            lut3Tex.remove(k)?.let { GLES20.glDeleteTextures(1, intArrayOf(it[0]), 0) }
        }
        val t = IntArray(1)
        GLES20.glGenTextures(1, t, 0)
        val buf = ByteBuffer.allocateDirect(l.data.size).order(ByteOrder.nativeOrder())
        buf.put(l.data).position(0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, t[0])
        GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 1)
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGB, l.n * l.n, l.n, 0, GLES20.GL_RGB, GLES20.GL_UNSIGNED_BYTE, buf)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        val e = intArrayOf(t[0], l.n)
        lut3Tex[path] = e
        return e
    }

    /** Draws [inputTexId] (GL y-up texture of size inW x inH) into the bound framebuffer of size outW x outH. */
    fun draw(inputTexId: Int, inW: Int, inH: Int, outW: Int, outH: Int, fp: FrameParams) {
        PreviewFrameClock.lastFrameAt = android.os.SystemClock.elapsedRealtime()
        // a project edit added a transition / effect: compile it now (one per frame), long before its cut
        if (ShaderWarmup.version != warmedVersion) runCatching { warmUp(all = false, inTransition = fp.transition != null) }
        val fx = if (fp.visible) fp.effects else emptyList()
        if (fx.isEmpty()) { drawBase(inputTexId, inW, inH, outW, outH, fp); return }
        // the bokeh engine has its own two passes (program id -1); falls back to the simple lens blur
        val passes = fx.mapNotNull { a -> if (a.bokeh != null && bokehReady()) a to -1 else fxProgram(a.id)?.let { a to it } }
        if (passes.isEmpty()) { drawBase(inputTexId, inW, inH, outW, outH, fp); return }
        val prevFb = IntArray(1)
        GLES20.glGetIntegerv(GLES20.GL_FRAMEBUFFER_BINDING, prevFb, 0)
        val vp = IntArray(4)
        GLES20.glGetIntegerv(GLES20.GL_VIEWPORT, vp, 0)
        ensureFxFbos(outW, outH)
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fxFbo[0])
        GLES20.glViewport(0, 0, outW, outH)
        drawBase(inputTexId, inW, inH, outW, outH, fp)
        var cur = 0
        passes.forEachIndexed { i, (a, prog) ->
            val last = i == passes.lastIndex
            val target = if (last) prevFb[0] else fxFbo[1 - cur]
            val tvp = if (last) vp else intArrayOf(0, 0, outW, outH)
            if (prog == -1) {
                drawBokeh(fxTex[cur], a, inW, inH, outW, outH, fp, target, tvp)
            } else {
                GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, target)
                GLES20.glViewport(tvp[0], tvp[1], tvp[2], tvp[3])
                drawFx(prog, fxTex[cur], a, inW, inH, outW, outH, fp)
            }
            cur = 1 - cur
        }
    }

    // ---- DSLR bokeh engine: half-res shaped lens blur with highlight bloom + full-res feathered composite
    private var bokehPreProg = 0
    private var bokehBlurProg = 0
    private var bokehCompProg = 0
    private val hiFbo = IntArray(1)
    private val hiTex = IntArray(1)
    private var hiW = 0
    private var hiH = 0
    private var bokehFailed = false
    private val bokehFbo = IntArray(1)
    private val bokehTex = IntArray(1)
    private var bokehW = 0
    private var bokehH = 0

    private fun bokehReady(): Boolean {
        if (bokehFailed) return false
        if (bokehPreProg != 0 && bokehBlurProg != 0 && bokehCompProg != 0) return true
        try {
            if (bokehPreProg == 0) bokehPreProg = link(com.dk.videoeditor.engine.bokeh.BokehEffectShader.prefilterProgram)
            if (bokehBlurProg == 0) bokehBlurProg = link(com.dk.videoeditor.engine.bokeh.BokehEffectShader.blurProgram)
            if (bokehCompProg == 0) bokehCompProg = link(com.dk.videoeditor.engine.bokeh.BokehEffectShader.compositeProgram)
        } catch (t: Throwable) {
            android.util.Log.w("DkBokeh", "bokeh shader failed, using the simple lens blur", t)
            bokehFailed = true
        }
        return !bokehFailed
    }

    private fun ensureHiFbo(w: Int, h: Int) {
        if (hiFbo[0] != 0 && hiW == w && hiH == h) return
        if (hiFbo[0] != 0) { GLES20.glDeleteFramebuffers(1, hiFbo, 0); GLES20.glDeleteTextures(1, hiTex, 0) }
        GLES20.glGenFramebuffers(1, hiFbo, 0)
        GLES20.glGenTextures(1, hiTex, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, hiTex[0])
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, w, h, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null)
        texParams()
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, hiFbo[0])
        GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, hiTex[0], 0)
        hiW = w; hiH = h
    }

    private fun ensureBokehFbo(w: Int, h: Int) {
        if (bokehFbo[0] != 0 && bokehW == w && bokehH == h) return
        if (bokehFbo[0] != 0) { GLES20.glDeleteFramebuffers(1, bokehFbo, 0); GLES20.glDeleteTextures(1, bokehTex, 0) }
        GLES20.glGenFramebuffers(1, bokehFbo, 0)
        GLES20.glGenTextures(1, bokehTex, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, bokehTex[0])
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, w, h, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null)
        texParams()
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, bokehFbo[0])
        GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, bokehTex[0], 0)
        bokehW = w; bokehH = h
    }

    private fun drawBokeh(srcTex: Int, a: ActiveFx, inW: Int, inH: Int, outW: Int, outH: Int, fp: FrameParams, target: Int, tvp: IntArray) {
        val b = a.bokeh ?: return
        val S = com.dk.videoeditor.engine.bokeh.BokehEffectShader
        val overlay = b.mode == com.dk.videoeditor.engine.bokeh.BokehSegmentationHelper.MODE_OVERLAY
        val portrait = b.mode == com.dk.videoeditor.engine.bokeh.BokehSegmentationHelper.MODE_PORTRAIT
        if (!overlay) {
            // pass 0: 1/8 resolution highlight prefilter (brightest background pixel per 8x8 block)
            val qw = ((outW + 7) / 8).coerceAtLeast(1)
            val qh = ((outH + 7) / 8).coerceAtLeast(1)
            ensureHiFbo(qw, qh)
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, hiFbo[0])
            GLES20.glViewport(0, 0, qw, qh)
            drawFx(bokehPreProg, srcTex, a, inW, inH, outW, outH, fp) { l ->
                GLES20.glUniform2f(l("uSrcPx"), 1f / outW.coerceAtLeast(1), 1f / outH.coerceAtLeast(1))
                GLES20.glUniform1f(l("uThr"), b.threshold.coerceIn(0.4f, 0.97f))
                GLES20.glUniform1f(l("uPortrait"), if (portrait) 1f else 0f)
            }
            // pass 1: half resolution (4x fewer pixels) shaped gather blur
            val hw = ((outW + 1) / 2).coerceAtLeast(1)
            val hh = ((outH + 1) / 2).coerceAtLeast(1)
            ensureBokehFbo(hw, hh)
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, bokehFbo[0])
            GLES20.glViewport(0, 0, hw, hh)
            drawFx(bokehBlurProg, srcTex, a, inW, inH, outW, outH, fp) { l ->
                GLES20.glUniform1f(l("uRadius"), S.radiusFor(b.aperture))
                GLES20.glUniform1f(l("uGlow"), b.glow.coerceIn(0f, 1f))
                GLES20.glUniform1f(l("uThr"), b.threshold.coerceIn(0.4f, 0.97f))
                GLES20.glUniform1f(l("uChroma"), b.chromatic.coerceIn(0f, 0.3f))
                GLES20.glUniform1f(l("uPortrait"), if (portrait) 1f else 0f)
                GLES20.glUniform1f(l("uShape"), b.shape.coerceIn(0, 3).toFloat())
                GLES20.glActiveTexture(GLES20.GL_TEXTURE2)
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, hiTex[0])
                GLES20.glUniform1i(l("uHi"), 2)
                GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            }
        }
        // pass 2: full resolution composite into the real target
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, target)
        GLES20.glViewport(tvp[0], tvp[1], tvp[2], tvp[3])
        val (fx, fy) = S.featherUv(outW, outH)
        drawFx(bokehCompProg, srcTex, a, inW, inH, outW, outH, fp) { l ->
            GLES20.glActiveTexture(GLES20.GL_TEXTURE2)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, if (overlay) srcTex else bokehTex[0])
            GLES20.glUniform1i(l("uBokeh"), 2)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glUniform1f(l("uPortrait"), if (portrait) 1f else 0f)
            GLES20.glUniform1f(l("uOverlay"), if (overlay) 1f else 0f)
            GLES20.glUniform2f(l("uFeather"), fx, fy)
            GLES20.glUniform2f(l("uBokehPx"), 1f / bokehW.coerceAtLeast(1), 1f / bokehH.coerceAtLeast(1))
            GLES20.glUniform1f(l("uShape"), b.shape.coerceIn(0, 3).toFloat())
            GLES20.glUniform1f(l("uTint"), b.tint.coerceIn(0, 2).toFloat())
            GLES20.glUniform1f(l("uOrbOpacity"), b.overlayOpacity.coerceIn(0f, 1f))
            GLES20.glUniform1f(l("uDensity"), b.density.coerceIn(0f, 1f))
            GLES20.glUniform1f(l("uBlendMode"), b.blend.coerceIn(0, 1).toFloat())
            GLES20.glUniform1f(l("uOrbChroma"), b.chromatic.coerceIn(0f, 0.3f))
        }
    }

    // ---- downloadable effects (Effects library)
    private val fxFbo = IntArray(2)
    private val fxTex = IntArray(2)
    private var fxW = 0
    private var fxH = 0
    private val fxPrograms = HashMap<String, Int>()   // 0 = failed to compile
    private val fxLocs = HashMap<Int, HashMap<String, Int>>()
    private var maskTex = 0
    private var maskKey: String? = null

    private fun fxProgram(id: String): Int? {
        fxPrograms[id]?.let { return if (it == 0) null else it }
        val code = com.dk.videoeditor.engine.effects.EffectLibrary.code(id) ?: return null
        val p = try {
            link(com.dk.videoeditor.engine.effects.EffectPrelude.CODE + "\n" + code + FX_MAIN)
        } catch (t: Throwable) {
            com.dk.videoeditor.engine.effects.EffectLibrary.broken += id
            0
        }
        fxPrograms[id] = p
        return if (p == 0) null else p
    }

    private fun ensureFxFbos(w: Int, h: Int) {
        if (fxFbo[0] != 0 && fxW == w && fxH == h) return
        if (fxFbo[0] != 0) {
            GLES20.glDeleteFramebuffers(2, fxFbo, 0)
            GLES20.glDeleteTextures(2, fxTex, 0)
        }
        GLES20.glGenFramebuffers(2, fxFbo, 0)
        GLES20.glGenTextures(2, fxTex, 0)
        for (i in 0..1) {
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, fxTex[i])
            GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, w, h, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null)
            texParams()
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fxFbo[i])
            GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, fxTex[i], 0)
        }
        fxW = w; fxH = h
    }

    private fun drawFx(prog: Int, srcTex: Int, a: ActiveFx, inW: Int, inH: Int, outW: Int, outH: Int, fp: FrameParams, extra: ((String) -> Int) -> Unit = {}) {
        val ls = fxLocs.getOrPut(prog) { HashMap() }
        fun l(n: String) = ls.getOrPut(n) { GLES20.glGetUniformLocation(prog, n) }
        GLES20.glUseProgram(prog)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, srcTex)
        GLES20.glUniform1i(l("uTex"), 0)
        // body mask
        var hasMask = false
        val dir = a.maskDir
        if (dir != null) {
            val key = "$dir/${a.maskIndex}"
            if (key == maskKey && maskTex != 0) hasMask = true
            else {
                val bmp = runCatching { com.dk.videoeditor.engine.effects.BodyMasks.get(dir, a.maskIndex) }.getOrNull()
                if (bmp != null && !bmp.isRecycled) {
                    if (maskTex == 0) { val t = IntArray(1); GLES20.glGenTextures(1, t, 0); maskTex = t[0] }
                    GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, maskTex)
                    GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0)
                    texParams()
                    maskKey = key; hasMask = true
                }
            }
        }
        GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, if (hasMask) maskTex else srcTex)
        GLES20.glUniform1i(l("uMask"), 1)
        GLES20.glUniform1f(l("uHasMask"), if (hasMask) 1f else 0f)
        // Effects are authored in "design pixels": the short side is always FX_DESIGN_SHORT_SIDE,
        // so a 20px glow looks the same in the 200px library preview, a 720p preview and a 4K export.
        val fxScale = FX_DESIGN_SHORT_SIDE / minOf(outW, outH).coerceAtLeast(1).toFloat()
        GLES20.glUniform2f(l("uRes"), outW * fxScale, outH * fxScale)
        GLES20.glUniform1f(l("uTime"), a.timeSec)
        GLES20.glUniform1f(l("uK"), a.k)
        GLES20.glUniform1f(l("uProg"), a.progress)
        GLES20.glUniform1f(l("uArea"), a.area.toFloat())
        GLES20.glUniform1f(l("uMix"), a.mix)
        // clip geometry (same as drawCore) so body() maps output pixels to the source mask
        val c = fp.crop
        val cw = (inW * (c.right - c.left)).coerceAtLeast(1f)
        val ch = (inH * (c.bottom - c.top)).coerceAtLeast(1f)
        val fit = min(outW / cw, outH / ch)
        val t = fp.transform
        val rad = Math.toRadians(t.rotation.toDouble())
        GLES20.glUniform2f(l("uOut"), outW.toFloat(), outH.toFloat())
        GLES20.glUniform2f(l("uT"), t.x * outW, (1f - t.y) * outH)
        GLES20.glUniform2f(l("uRot"), cos(rad).toFloat(), sin(rad).toFloat())
        GLES20.glUniform1f(l("uScale"), (fit * t.scale).coerceAtLeast(1e-4f))
        GLES20.glUniform1f(l("uMirror"), if (fp.mirror) 1f else 0f)
        GLES20.glUniform2f(l("uCropSize"), cw, ch)
        GLES20.glUniform4f(l("uCropTex"), c.left, 1f - c.bottom, c.right - c.left, c.bottom - c.top)
        extra { n -> l(n) }
        val aPos = GLES20.glGetAttribLocation(prog, "aFramePosition")
        quad.position(0)
        GLES20.glEnableVertexAttribArray(aPos)
        GLES20.glVertexAttribPointer(aPos, 4, GLES20.GL_FLOAT, false, 0, quad)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(aPos)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
    }

    private fun drawBase(inputTexId: Int, inW: Int, inH: Int, outW: Int, outH: Int, fp: FrameParams) {
        val tr = fp.transition
        if (tr == null && fp.warmTransition > 0) warmTransition(fp.warmTransition)
        // the moving frame of the other clip; while it is not decoded yet, its frozen end frame (never waits)
        val bmp = if (tr != null && fp.visible && tr.type != TransitionType.NONE) runCatching {
            frames?.invoke(tr.other)?.takeIf { !it.isRecycled } ?: if (tr.fallback != tr.other) frames?.invoke(tr.fallback) else null
        }.getOrNull() else null
        if (tr == null || bmp == null || bmp.isRecycled) {
            drawCore(inputTexId, inW, inH, outW, outH, fp)
            return
        }
        val prevFb = IntArray(1)
        GLES20.glGetIntegerv(GLES20.GL_FRAMEBUFFER_BINDING, prevFb, 0)
        val vp = IntArray(4)
        GLES20.glGetIntegerv(GLES20.GL_VIEWPORT, vp, 0)
        ensureFbos(outW, outH)
        // 1) live frame, fully composited
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fbo[0])
        GLES20.glViewport(0, 0, outW, outH)
        drawCore(inputTexId, inW, inH, outW, outH, fp)
        // 2) frozen neighbour frame with its own clip's grade/transform
        val ot = uploadOther(tr.other.key, bmp)
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fbo[1])
        GLES20.glViewport(0, 0, outW, outH)
        drawCore(ot, bmp.width, bmp.height, outW, outH, tr.otherParams)
        // 3) blend into the real output
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, prevFb[0])
        GLES20.glViewport(vp[0], vp[1], vp[2], vp[3])
        val from = if (tr.liveIsFrom) fboTex[0] else fboTex[1]
        val to = if (tr.liveIsFrom) fboTex[1] else fboTex[0]
        if (!drawTransition(from, to, tr, outW, outH)) drawCore(inputTexId, inW, inH, outW, outH, fp)
    }

    private fun ensureFbos(w: Int, h: Int) {
        if (fbo[0] != 0 && fboW == w && fboH == h) return
        if (fbo[0] != 0) {
            GLES20.glDeleteFramebuffers(2, fbo, 0)
            GLES20.glDeleteTextures(2, fboTex, 0)
        }
        GLES20.glGenFramebuffers(2, fbo, 0)
        GLES20.glGenTextures(2, fboTex, 0)
        for (i in 0..1) {
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, fboTex[i])
            GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, w, h, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null)
            texParams()
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fbo[i])
            GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, fboTex[i], 0)
        }
        fboW = w; fboH = h
    }

    private fun texParams() {
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
    }

    private fun uploadOther(key: String, bmp: Bitmap): Int {
        if (otherTex == 0) {
            val t = IntArray(1); GLES20.glGenTextures(1, t, 0); otherTex = t[0]; otherKey = null
        }
        if (otherKey != key || otherBmp !== bmp) {
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, otherTex)
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0)
            texParams()
            otherKey = key; otherBmp = bmp
        }
        return otherTex
    }

    /** Compiles (once) the program of transition [id]; a GPU that can't compile it gets a plain dissolve. */
    private fun transitionProgram(id: Int): Int = trPrograms.getOrPut(id) {
        runCatching { link(TransitionShader.forType(id)) }.getOrElse { e ->
            android.util.Log.w("DkTransition", "transition $id failed, using dissolve", e)
            runCatching { link(TransitionShader.forType(1)) }.getOrDefault(0)
        }
    }

    /** Called on frames before a cut: the shader compile (can take 50-300 ms on phones) happens early. */
    private fun warmTransition(id: Int) {
        if (id in trPrograms) return
        transitionProgram(id)
        // keep the caller's program bound state sane
        GLES20.glUseProgram(0)
    }

    private fun drawTransition(from: Int, to: Int, tr: TransitionInfo, outW: Int, outH: Int): Boolean {
        val id = tr.type.id
        if (trType != id || trProgram == 0) {
            trProgram = transitionProgram(id)
            trType = id; trLocs.clear()
        }
        if (trProgram == 0) return false
        fun l(n: String) = trLocs.getOrPut(n) { GLES20.glGetUniformLocation(trProgram, n) }
        GLES20.glUseProgram(trProgram)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, from)
        GLES20.glUniform1i(l("uFrom"), 0)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, to)
        GLES20.glUniform1i(l("uTo"), 1)
        GLES20.glUniform1f(l("uP"), tr.progress)
        GLES20.glUniform1f(l("uType"), tr.type.id.toFloat())
        GLES20.glUniform1f(l("uRatio"), outW.toFloat() / outH.coerceAtLeast(1))
        val aPos = GLES20.glGetAttribLocation(trProgram, "aFramePosition")
        quad.position(0)
        GLES20.glEnableVertexAttribArray(aPos)
        GLES20.glVertexAttribPointer(aPos, 4, GLES20.GL_FLOAT, false, 0, quad)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(aPos)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        return true
    }

    private fun drawCore(inputTexId: Int, inW: Int, inH: Int, outW: Int, outH: Int, fp: FrameParams) {
        ensureProgram()
        GLES20.glUseProgram(program)

        if (!fp.visible) {
            GLES20.glClearColor(0f, 0f, 0f, 1f)
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
            return
        }

        val hasLut = fp.curves.isNotEmpty()
        if (hasLut) ensureLut(fp)
        val l3 = fp.lutPath?.let { ensureLut3(it) }   // upload before the units are bound below

        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, inputTexId)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glUniform1i(loc("uTex"), 0)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, if (hasLut) lutTex else inputTexId)
        GLES20.glUniform1i(loc("uLut"), 1)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE2)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, l3?.get(0) ?: inputTexId)
        GLES20.glUniform1i(loc("uLut3"), 2)
        GLES20.glUniform4f(loc("uL3"), (l3?.get(1) ?: 2).toFloat(), fp.lutK.coerceIn(0f, 1f), if (l3 != null) 1f else 0f, 0f)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)

        // Geometry
        val c = fp.crop
        val cw = (inW * (c.right - c.left)).coerceAtLeast(1f)
        val ch = (inH * (c.bottom - c.top)).coerceAtLeast(1f)
        val fit = min(outW / cw, outH / ch)
        val t = fp.transform
        val rad = Math.toRadians(t.rotation.toDouble())
        GLES20.glUniform2f(loc("uOut"), outW.toFloat(), outH.toFloat())
        GLES20.glUniform2f(loc("uIn"), inW.toFloat(), inH.toFloat())
        GLES20.glUniform2f(loc("uT"), t.x * outW, (1f - t.y) * outH)
        GLES20.glUniform2f(loc("uRot"), cos(rad).toFloat(), sin(rad).toFloat())
        GLES20.glUniform1f(loc("uScale"), (fit * t.scale).coerceAtLeast(1e-4f))
        GLES20.glUniform1f(loc("uMirror"), if (fp.mirror) 1f else 0f)
        GLES20.glUniform2f(loc("uCropSize"), cw, ch)
        GLES20.glUniform4f(loc("uCropTex"), c.left, 1f - c.bottom, c.right - c.left, c.bottom - c.top)
        GLES20.glUniform1f(loc("uOpacity"), fp.opacity.coerceIn(0f, 1f))

        // Grade
        val g = fp.grade
        fun n(v: Float) = (v / 100f).coerceIn(-1f, 1f)
        GLES20.glUniform4f(loc("uAdj1"), n(g.exposure), n(g.brightness), n(g.contrast), n(g.saturation))
        GLES20.glUniform4f(loc("uAdj2"), n(g.highlights), n(g.shadows), n(g.whites), n(g.blacks))
        GLES20.glUniform4f(loc("uAdj3"), n(g.clarity), n(g.sharpen).coerceAtLeast(0f), n(g.noiseReduction).coerceAtLeast(0f), n(g.fade).coerceAtLeast(0f))
        GLES20.glUniform4f(loc("uAdj4"), n(g.vignette), n(g.temperature), n(g.tint), if (hasLut) 1f else 0f)
        fun wheel(name: String, w: com.dk.videoeditor.model.Wheel) {
            val v = w.toRgb(); GLES20.glUniform3f(loc(name), v[0], v[1], v[2])
        }
        wheel("uWG", g.wheelGlobal); wheel("uWM", g.wheelMidtones); wheel("uWS", g.wheelShadows); wheel("uWH", g.wheelHighlights)
        var hslOn = false
        g.hsl.forEachIndexed { i, b ->
            if (!b.isZero) hslOn = true
            GLES20.glUniform3f(loc("uH$i"), n(b.hue), n(b.saturation), n(b.luminance))
        }
        GLES20.glUniform1f(loc("uHslOn"), if (hslOn) 1f else 0f)

        // Eye contact (source pixels, y down)
        val ey = fp.eyes
        for (e in 0..1) {
            val o = e * 12
            if (ey.size >= o + 12 && ey[o + 11] > 0.5f) {
                val W = inW.toFloat()
                GLES20.glUniform4f(loc("uEa$e"), ey[o] * W, ey[o + 1] * W, ey[o + 2], ey[o + 3])
                GLES20.glUniform4f(loc("uEb$e"), ey[o + 4] * W, ey[o + 5] * W, ey[o + 6] * W, 1f)
                GLES20.glUniform4f(loc("uEc$e"), ey[o + 7] * W, ey[o + 8] * W, ey[o + 9] * W, ey[o + 10] * W)
            } else GLES20.glUniform4f(loc("uEb$e"), 1f, 1f, 1f, 0f)
        }

        // Effects
        GLES20.glUniform4f(loc("uFx"), fp.fx.id.toFloat(), fp.fxIntensity, fp.timeSec, 0f)

        // Mask (converted to GL y-up space of the cropped source)
        val m = fp.mask
        GLES20.glUniform4f(loc("uMask"), m.shape.ordinal.toFloat(), m.centerX, 1f - m.centerY, m.size)
        GLES20.glUniform4f(loc("uMask2"), m.feather, Math.toRadians(m.rotation.toDouble()).toFloat(), if (m.invert) 1f else 0f, cw / ch)

        // Chroma key
        val k = fp.chroma
        GLES20.glUniform4f(loc("uKey"), Color.red(k.color) / 255f, Color.green(k.color) / 255f, Color.blue(k.color) / 255f, if (k.enabled) 1f else 0f)
        GLES20.glUniform2f(loc("uKey2"), k.strength, k.smoothness)

        val aPos = GLES20.glGetAttribLocation(program, "aFramePosition")
        quad.position(0)
        GLES20.glEnableVertexAttribArray(aPos)
        GLES20.glVertexAttribPointer(aPos, 4, GLES20.GL_FLOAT, false, 0, quad)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(aPos)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
    }

    fun release() {
        trPrograms.values.forEach { GLES20.glDeleteProgram(it) }; trPrograms.clear(); trType = -1
        if (fbo[0] != 0) { GLES20.glDeleteFramebuffers(2, fbo, 0); GLES20.glDeleteTextures(2, fboTex, 0) }
        if (otherTex != 0) GLES20.glDeleteTextures(1, intArrayOf(otherTex), 0)
        trProgram = 0; trLocs.clear(); trPrograms.clear(); trType = -1; fbo.fill(0); fboTex.fill(0); fboW = 0; fboH = 0
        otherTex = 0; otherKey = null; otherBmp = null
        if (fxFbo[0] != 0) { GLES20.glDeleteFramebuffers(2, fxFbo, 0); GLES20.glDeleteTextures(2, fxTex, 0) }
        fxPrograms.values.filter { it != 0 }.forEach { GLES20.glDeleteProgram(it) }
        if (maskTex != 0) GLES20.glDeleteTextures(1, intArrayOf(maskTex), 0)
        fxFbo.fill(0); fxTex.fill(0); fxW = 0; fxH = 0; fxPrograms.clear(); fxLocs.clear(); maskTex = 0; maskKey = null
        if (bokehFbo[0] != 0) { GLES20.glDeleteFramebuffers(1, bokehFbo, 0); GLES20.glDeleteTextures(1, bokehTex, 0) }
        if (hiFbo[0] != 0) { GLES20.glDeleteFramebuffers(1, hiFbo, 0); GLES20.glDeleteTextures(1, hiTex, 0) }
        hiFbo.fill(0); hiTex.fill(0); hiW = 0; hiH = 0
        if (bokehPreProg != 0) GLES20.glDeleteProgram(bokehPreProg)
        bokehPreProg = 0
        if (bokehBlurProg != 0) GLES20.glDeleteProgram(bokehBlurProg)
        if (bokehCompProg != 0) GLES20.glDeleteProgram(bokehCompProg)
        bokehFbo.fill(0); bokehTex.fill(0); bokehW = 0; bokehH = 0; bokehBlurProg = 0; bokehCompProg = 0; bokehFailed = false
        if (lutTex != 0) GLES20.glDeleteTextures(1, intArrayOf(lutTex), 0)
        lut3Tex.values.forEach { GLES20.glDeleteTextures(1, intArrayOf(it[0]), 0) }
        lut3Tex.clear()
        if (program != 0) GLES20.glDeleteProgram(program)
        lutTex = 0
        program = 0
        lutKey = null
        locs.clear()
    }
}

class DkCompositorProgram(
    private val outW: Int,
    private val outH: Int,
    private val provider: FrameParamsProvider,
    frames: ((FrameRef) -> Bitmap?)? = null,
) : BaseGlShaderProgram(/* useHighPrecisionColorComponents= */ false, /* texturePoolCapacity= */ 1) {
    private val renderer = DkGlRenderer().also { it.frames = frames }
    private var inW = 1
    private var inH = 1
    private var firstPtsUs = Long.MIN_VALUE

    override fun configure(inputWidth: Int, inputHeight: Int): Size {
        inW = inputWidth
        inH = inputHeight
        renderer.ensureProgram()
        // pipeline start: compile every transition / effect shader of the project before the first frame
        runCatching { renderer.warmUp(all = true) }
        return Size(outW, outH)
    }

    override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
        PreviewFrameClock.lastVideoFrameAt = android.os.SystemClock.elapsedRealtime()
        if (firstPtsUs == Long.MIN_VALUE) firstPtsUs = presentationTimeUs
        val fp = provider.paramsAt((presentationTimeUs - firstPtsUs).coerceAtLeast(0))
        renderer.draw(inputTexId, inW, inH, outW, outH, fp)
    }

    override fun release() {
        super.release()
        renderer.release()
    }
}

/**
 * Effect pass wrapper: [uMix] = opacity, [uArea] 0 whole / 1 background only / 2 body only (soft-edged body mask).
 * Without a mask yet (still tracking) a background effect shows everywhere and a body effect not at all.
 */
/** Short side of the virtual resolution every cloud effect is designed for (see preview.py). */
const val FX_DESIGN_SHORT_SIDE = 320f

private const val FX_MAIN = """
uniform float uArea;
uniform float uMix;
float dkSoftBody(vec2 uv) {
    vec2 d = 1.0 / uRes;
    return (body(uv) * 2.0 + body(uv + vec2(d.x, 0.0)) + body(uv - vec2(d.x, 0.0)) + body(uv + vec2(0.0, d.y)) + body(uv - vec2(0.0, d.y))) / 6.0;
}
void main() {
    vec3 f = clamp(fx(vUv), 0.0, 1.0);
    float w = uMix;
    if (uArea > 0.5) {
        float m = uHasMask > 0.5 ? dkSoftBody(vUv) : 0.0;
        w *= uArea < 1.5 ? 1.0 - m : m;
    }
    gl_FragColor = vec4(mix(tex(vUv), f, clamp(w, 0.0, 1.0)), 1.0);
}
"""
