package com.dk.videoeditor.engine.media3

import android.content.Context
import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.view.Surface
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Decodes many frames of one video in a single pass: one seek to the keyframe before the first
 * wanted time, then the frames are decoded one after the other (like the player does) and only the
 * wanted ones are read back, scaled down on the GPU.
 *
 * The old way (MediaMetadataRetriever, one exact seek per frame) decodes from the previous keyframe
 * for every single frame. With long phone / YouTube videos that took seconds per transition, so the
 * frames were often not ready at the cut: the picture stopped, then jumped ahead and the transition
 * was never seen. This pass takes a fraction of a second.
 *
 * Bitmaps are GL y-up (row 0 = bottom of the picture), like the frames the compositor receives.
 * Blocking; call it from a background thread (it makes its own EGL context current for the call).
 */
class SequentialFrameDecoder(private val context: Context) {

    private val cbThread = HandlerThread("dk-seq-frames").apply { start() }
    private val cbHandler = Handler(cbThread.looper)

    /**
     * Decodes the frames at [targetsMs] (sorted, source-file ms) of [uri], each scaled so its long edge
     * is at most [edge]. [onFrame] gets the index of the target and its frame (the same bitmap can be
     * given to several targets when the video has fewer frames than targets).
     * @return the number of targets that got a frame (0 = this file could not be decoded this way).
     */
    fun decode(uri: String, targetsMs: LongArray, edge: Int, cancelled: () -> Boolean = { false }, onFrame: (Int, Bitmap) -> Unit): Int {
        if (targetsMs.isEmpty()) return 0
        val ex = MediaExtractor()
        var codec: MediaCodec? = null
        var egl: Egl? = null
        var st: SurfaceTexture? = null
        var surface: Surface? = null
        var done = 0
        try {
            if (uri.startsWith("/")) ex.setDataSource(File(uri).absolutePath) else ex.setDataSource(context, Uri.parse(uri), null)
            val track = (0 until ex.trackCount).firstOrNull { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true } ?: return 0
            ex.selectTrack(track)
            val fmt = ex.getTrackFormat(track)
            val mime = fmt.getString(MediaFormat.KEY_MIME) ?: return 0
            val vw = fmt.getInteger(MediaFormat.KEY_WIDTH); val vh = fmt.getInteger(MediaFormat.KEY_HEIGHT)
            val rot = if (fmt.containsKey("rotation-degrees")) fmt.getInteger("rotation-degrees") else 0
            val dw = if (rot % 180 == 0) vw else vh
            val dh = if (rot % 180 == 0) vh else vw
            val s = minOf(1f, edge.toFloat() / maxOf(dw, dh))
            val ow = ((dw * s).toInt() / 2 * 2).coerceAtLeast(2)
            val oh = ((dh * s).toInt() / 2 * 2).coerceAtLeast(2)

            egl = Egl(ow, oh)
            val prog = OesProgram()
            st = SurfaceTexture(prog.tex)
            val lock = Object()
            var avail = false
            st.setOnFrameAvailableListener({ synchronized(lock) { avail = true; lock.notifyAll() } }, cbHandler)
            surface = Surface(st)
            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(fmt, surface, null, 0)
            codec.start()

            ex.seekTo(targetsMs[0] * 1000, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            val info = MediaCodec.BufferInfo()
            val pixels = ByteBuffer.allocateDirect(ow * oh * 4).order(ByteOrder.nativeOrder())
            val stMatrix = FloatArray(16)
            var inputDone = false
            var k = 0
            var last: Bitmap? = null
            val deadline = SystemClock.elapsedRealtime() + 8_000 + 60L * targetsMs.size
            // a frame counts for a target when it is the first one at or after it (minus half a frame)
            val slackUs = 17_000L
            while (k < targetsMs.size && !cancelled() && SystemClock.elapsedRealtime() < deadline) {
                if (!inputDone) {
                    val ii = codec.dequeueInputBuffer(5_000)
                    if (ii >= 0) {
                        val buf = codec.getInputBuffer(ii)!!
                        val n = ex.readSampleData(buf, 0)
                        if (n < 0) { codec.queueInputBuffer(ii, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inputDone = true }
                        else { codec.queueInputBuffer(ii, 0, n, ex.sampleTime, 0); ex.advance() }
                    }
                }
                val oi = codec.dequeueOutputBuffer(info, 5_000)
                if (oi < 0) continue
                val eos = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                val pts = info.presentationTimeUs
                val wanted = info.size > 0 && pts + slackUs >= targetsMs[k] * 1000
                if (!wanted) {
                    codec.releaseOutputBuffer(oi, false)
                } else {
                    synchronized(lock) { avail = false }
                    codec.releaseOutputBuffer(oi, true)
                    val ok = synchronized(lock) {
                        val until = SystemClock.elapsedRealtime() + 600
                        while (!avail) { val w = until - SystemClock.elapsedRealtime(); if (w <= 0) break; lock.wait(w) }
                        avail
                    }
                    if (ok) {
                        st.updateTexImage()
                        st.getTransformMatrix(stMatrix)
                        GLES20.glViewport(0, 0, ow, oh)
                        prog.draw(stMatrix)
                        pixels.rewind()
                        GLES20.glReadPixels(0, 0, ow, oh, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, pixels)
                        val bmp = Bitmap.createBitmap(ow, oh, Bitmap.Config.ARGB_8888)
                        pixels.rewind(); bmp.copyPixelsFromBuffer(pixels)
                        last = bmp
                        // this frame stands for every target up to its own time
                        while (k < targetsMs.size && pts + slackUs >= targetsMs[k] * 1000) { onFrame(k, bmp); k++; done++ }
                    }
                }
                if (eos) break
            }
            // past the end of the file: the last frame stands for the rest
            val tail = last
            if (tail != null && !cancelled()) while (k < targetsMs.size) { onFrame(k, tail); k++; done++ }
            prog.release()
        } catch (_: Throwable) {
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { surface?.release() }
            runCatching { st?.release() }
            runCatching { egl?.release() }
            runCatching { ex.release() }
        }
        return done
    }

    fun release() { cbThread.quitSafely() }

    /** Off-screen EGL context with a [w] x [h] pbuffer (the read-back target). */
    private class Egl(w: Int, h: Int) {
        val display: EGLDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        val context: EGLContext
        val surface: EGLSurface
        init {
            val v = IntArray(2)
            check(EGL14.eglInitialize(display, v, 0, v, 1))
            val attribs = intArrayOf(
                EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT, EGL14.EGL_NONE,
            )
            val cfgs = arrayOfNulls<EGLConfig>(1); val num = IntArray(1)
            check(EGL14.eglChooseConfig(display, attribs, 0, cfgs, 0, 1, num, 0) && num[0] > 0)
            context = EGL14.eglCreateContext(display, cfgs[0], EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
            check(context != EGL14.EGL_NO_CONTEXT)
            surface = EGL14.eglCreatePbufferSurface(display, cfgs[0], intArrayOf(EGL14.EGL_WIDTH, w, EGL14.EGL_HEIGHT, h, EGL14.EGL_NONE), 0)
            check(surface != EGL14.EGL_NO_SURFACE)
            check(EGL14.eglMakeCurrent(display, surface, surface, context))
        }
        fun release() {
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            EGL14.eglDestroySurface(display, surface)
            EGL14.eglDestroyContext(display, context)
            // never eglTerminate: the default display is shared with the preview / Media3 GL threads
            EGL14.eglReleaseThread()
        }
    }

    /** Draws the decoder's external texture full-screen with the SurfaceTexture transform. */
    private class OesProgram {
        val tex: Int
        private val prog: Int
        private val aPos: Int; private val aTex: Int; private val uSt: Int
        private val quad = ByteBuffer.allocateDirect(16 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
            .put(floatArrayOf(-1f, -1f, 0f, 0f, 1f, -1f, 1f, 0f, -1f, 1f, 0f, 1f, 1f, 1f, 1f, 1f)).also { it.position(0) }
        init {
            val t = IntArray(1); GLES20.glGenTextures(1, t, 0); tex = t[0]
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, tex)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            prog = link(
                "attribute vec2 aPos; attribute vec2 aTex; uniform mat4 uSt; varying vec2 v;" +
                    "void main(){ gl_Position = vec4(aPos, 0.0, 1.0); v = (uSt * vec4(aTex, 0.0, 1.0)).xy; }",
                "#extension GL_OES_EGL_image_external : require\nprecision mediump float; uniform samplerExternalOES s; varying vec2 v;" +
                    "void main(){ gl_FragColor = vec4(texture2D(s, v).rgb, 1.0); }",
            )
            aPos = GLES20.glGetAttribLocation(prog, "aPos"); aTex = GLES20.glGetAttribLocation(prog, "aTex"); uSt = GLES20.glGetUniformLocation(prog, "uSt")
        }
        fun draw(st: FloatArray) {
            GLES20.glUseProgram(prog)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, tex)
            GLES20.glUniformMatrix4fv(uSt, 1, false, st, 0)
            quad.position(0); GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT, false, 16, quad); GLES20.glEnableVertexAttribArray(aPos)
            quad.position(2); GLES20.glVertexAttribPointer(aTex, 2, GLES20.GL_FLOAT, false, 16, quad); GLES20.glEnableVertexAttribArray(aTex)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            GLES20.glFinish()
        }
        fun release() { GLES20.glDeleteProgram(prog); GLES20.glDeleteTextures(1, intArrayOf(tex), 0) }
        private fun link(vs: String, fs: String): Int {
            fun sh(type: Int, src: String) = GLES20.glCreateShader(type).also { GLES20.glShaderSource(it, src); GLES20.glCompileShader(it) }
            val p = GLES20.glCreateProgram()
            GLES20.glAttachShader(p, sh(GLES20.GL_VERTEX_SHADER, vs)); GLES20.glAttachShader(p, sh(GLES20.GL_FRAGMENT_SHADER, fs))
            GLES20.glLinkProgram(p)
            return p
        }
    }
}
