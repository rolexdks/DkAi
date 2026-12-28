package com.dk.videoeditor.ui.canvas

import android.content.Context
import android.graphics.Bitmap
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.GLUtils
import com.dk.videoeditor.engine.opengl.DkGlRenderer
import com.dk.videoeditor.engine.opengl.FrameParams
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

/**
 * Paused preview: runs the exact same DK GLSL compositor on a still frame, so colour grading,
 * curves, HSL, filters, transforms, masks and chroma key update instantly on every slider
 * move without re-seeking/decoding the video.
 */
class StillPreviewView(
    context: Context,
    /** Bridge mode (transition cuts while playing): transparent until a frame is set, shaders compiled at once. */
    private val translucent: Boolean = false,
) : GLSurfaceView(context) {
    @Volatile private var clearRequested = false
    @Volatile private var pendingBitmap: Bitmap? = null
    @Volatile private var params: FrameParams = FrameParams()
    private val r = object : Renderer {
        val gl = DkGlRenderer()
        private var tex = 0
        private var texW = 1
        private var texH = 1
        private var viewW = 1
        private var viewH = 1
        private var hasFrame = false

        override fun onSurfaceCreated(g: GL10?, config: EGLConfig?) {
            tex = 0; hasFrame = false
            gl.resetContext()
            // bridge view: compile the project's transition / effect shaders now, before any cut needs them
            if (translucent) runCatching { gl.warmUp(all = true) }
            // a new context needs the frame uploaded again
            lastUploaded?.let { if (!it.isRecycled) pendingBitmap = it }
        }

        override fun onSurfaceChanged(g: GL10?, width: Int, height: Int) { viewW = width; viewH = height }

        override fun onDrawFrame(g: GL10?) {
            if (clearRequested) { clearRequested = false; hasFrame = false; pendingBitmap = null; lastUploaded = null }
            pendingBitmap?.let { b ->
                pendingBitmap = null
                if (!b.isRecycled) {
                    if (tex == 0) { val t = IntArray(1); GLES20.glGenTextures(1, t, 0); tex = t[0] }
                    GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex)
                    GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
                    GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
                    GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, b, 0)
                    texW = b.width; texH = b.height; hasFrame = true
                    lastUploaded = b
                }
            }
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
            GLES20.glViewport(0, 0, viewW, viewH)
            GLES20.glClearColor(0f, 0f, 0f, if (translucent && !hasFrame) 0f else 1f)
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
            // never let a GL error on this thread close the app (it would crash the whole process)
            if (hasFrame) try { gl.draw(tex, texW, texH, viewW, viewH, params) } catch (e: Throwable) {
                android.util.Log.w("DkStill", "still draw failed", e)
                runCatching { gl.draw(tex, texW, texH, viewW, viewH, params.copy(transition = null)) }
            }
        }
    }
    @Volatile private var lastUploaded: Bitmap? = null

    /** Neighbour frames for cut transitions while paused. */
    fun setFrames(f: (com.dk.videoeditor.engine.opengl.FrameRef) -> Bitmap?) { r.gl.frames = f }

    init {
        setEGLContextClientVersion(2)
        if (translucent) {
            setEGLConfigChooser(8, 8, 8, 8, 0, 0)
            holder.setFormat(android.graphics.PixelFormat.TRANSLUCENT)
        }
        setZOrderMediaOverlay(true) // above the ExoPlayer surface, below the Compose overlays
        preserveEGLContextOnPause = true
        setRenderer(r)
        renderMode = RENDERMODE_WHEN_DIRTY
    }

    fun setFrame(b: Bitmap?) {
        if (b == null) return
        if (clearRequested) { clearRequested = false; lastUploaded = null }
        if (b === lastUploaded) return
        pendingBitmap = b
        requestRender()
    }

    /** Back to transparent (bridge finished, the live video shows again). */
    fun clearFrame() {
        pendingBitmap = null
        clearRequested = true
        requestRender()
    }

    fun setParams(p: FrameParams) {
        params = p
        requestRender()
    }
}
