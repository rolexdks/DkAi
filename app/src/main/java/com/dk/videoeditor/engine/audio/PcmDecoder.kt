package com.dk.videoeditor.engine.audio

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest

/** Internal audio format of the DK audio engine: 44.1 kHz, stereo, 16-bit little endian raw PCM. */
object AudioSpec {
    const val SR = 44100
    const val CH = 2
    const val BYTES_PER_FRAME = 4
    fun msToFrames(ms: Long): Long = ms * SR / 1000
    fun framesToMs(f: Long): Long = f * 1000 / SR
}

/** A decoded (cached) source in [AudioSpec] format. */
class PcmFile(val file: File) {
    val frames: Long get() = file.length() / AudioSpec.BYTES_PER_FRAME
    val durationMs: Long get() = AudioSpec.framesToMs(frames)

    /** Reads interleaved stereo shorts starting at [startFrame]; returns frames read. */
    fun read(raf: RandomAccessFile, startFrame: Long, dst: ShortArray, frames: Int): Int {
        if (startFrame >= this.frames || startFrame < 0) return 0
        val n = minOf(frames.toLong(), this.frames - startFrame).toInt()
        val bytes = ByteArray(n * AudioSpec.BYTES_PER_FRAME)
        raf.seek(startFrame * AudioSpec.BYTES_PER_FRAME)
        raf.readFully(bytes)
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(dst, 0, n * 2)
        return n
    }
}

/** Streaming linear resampler (stereo float). */
class LinearResampler(inRate: Int, outRate: Int) {
    private val step = inRate.toDouble() / outRate
    private var pos = 0.0
    private var base = 0L
    private var prevL = 0f
    private var prevR = 0f

    fun process(l: FloatArray, r: FloatArray, n: Int, out: (Float, Float) -> Unit) {
        if (n == 0) return
        while (true) {
            val idx = pos - base
            val i0 = Math.floor(idx).toInt()
            if (i0 + 1 >= n) break
            val f = (idx - i0).toFloat()
            val al = if (i0 < 0) prevL else l[i0]
            val ar = if (i0 < 0) prevR else r[i0]
            out(al + (l[i0 + 1] - al) * f, ar + (r[i0 + 1] - ar) * f)
            pos += step
        }
        prevL = l[n - 1]; prevR = r[n - 1]
        base += n
    }
}

object PcmDecoder {

    private fun key(uri: String): String {
        val md = MessageDigest.getInstance("MD5").digest(uri.toByteArray())
        return md.joinToString("") { "%02x".format(it) }
    }

    fun cacheFile(context: Context, uri: String): File =
        File(File(context.cacheDir, "pcm").apply { mkdirs() }, key(uri) + ".pcm")

    private fun extractor(context: Context, uri: String) = MediaExtractor().apply {
        if (uri.startsWith("/")) setDataSource(uri) else setDataSource(context, Uri.parse(uri), null)
    }

    fun hasAudio(context: Context, uri: String): Boolean = try {
        val ex = extractor(context, uri)
        val r = (0 until ex.trackCount).any { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true }
        ex.release(); r
    } catch (_: Exception) { false }

    private val locks = java.util.concurrent.ConcurrentHashMap<String, Any>()

    /** True when [uri] is already decoded (instant analysis / ducking). */
    fun isCached(context: Context, uri: String): Boolean {
        val out = cacheFile(context, uri)
        return out.exists() && File(out.path + ".ok").exists()
    }

    /**
     * Decodes (once) and returns the cached PCM, or null when the media has no audio track.
     * One lock per file: decoding the music for its waveform never blocks decoding the video's voice.
     * The codec is driven without fixed waits (feed every free input, then drain), and PCM is written
     * in large blocks - a 5 minute track decodes in a few seconds instead of ~minutes.
     */
    fun decode(context: Context, uri: String, progress: ((Float) -> Unit)? = null): PcmFile? {
        val lock = locks.getOrPut(key(uri)) { Any() }
        synchronized(lock) { return decodeLocked(context, uri, progress) }
    }

    private class BlockWriter(file: File) {
        private val os = FileOutputStream(file)
        private val buf = ByteArray(1 shl 18)
        private var pos = 0
        fun put(l: Float, r: Float) {
            if (pos + 4 > buf.size) flush()
            val a = (l.coerceIn(-1f, 1f) * 32767f).toInt()
            val b = (r.coerceIn(-1f, 1f) * 32767f).toInt()
            buf[pos] = a.toByte(); buf[pos + 1] = (a shr 8).toByte()
            buf[pos + 2] = b.toByte(); buf[pos + 3] = (b shr 8).toByte()
            pos += 4
        }
        fun flush() { if (pos > 0) { os.write(buf, 0, pos); pos = 0 } }
        fun close() { flush(); os.close() }
    }

    private fun decodeLocked(context: Context, uri: String, progress: ((Float) -> Unit)?): PcmFile? {
        val out = cacheFile(context, uri)
        val done = File(out.path + ".ok")
        if (out.exists() && done.exists()) { progress?.invoke(1f); return PcmFile(out) }
        val ex = extractor(context, uri)
        var track = -1
        for (i in 0 until ex.trackCount) {
            if (ex.getTrackFormat(i).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) { track = i; break }
        }
        if (track < 0) { ex.release(); return null }
        ex.selectTrack(track)
        val fmt = ex.getTrackFormat(track)
        val mime = fmt.getString(MediaFormat.KEY_MIME)!!
        val durUs = if (fmt.containsKey(MediaFormat.KEY_DURATION)) fmt.getLong(MediaFormat.KEY_DURATION) else 0L
        val codec = MediaCodec.createDecoderByType(mime)
        codec.configure(fmt, null, null, 0)
        codec.start()
        val info = MediaCodec.BufferInfo()
        var inDone = false
        var outDone = false
        var sr = if (fmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE) else AudioSpec.SR
        var ch = if (fmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT) else 2
        var enc = AudioFormat.ENCODING_PCM_16BIT
        var resampler: LinearResampler? = null
        val w = BlockWriter(File(out.path + ".tmp"))
        var lBuf = FloatArray(8192)
        var rBuf = FloatArray(8192)
        var sBuf = ShortArray(16384)
        var fBuf = FloatArray(16384)
        var lastProg = -1f
        val put: (Float, Float) -> Unit = { a, b -> w.put(a, b) }
        var ok = false
        try {
            while (!outDone) {
                // feed every free input buffer (no waiting)
                while (!inDone) {
                    val ii = codec.dequeueInputBuffer(0)
                    if (ii < 0) break
                    val buf = codec.getInputBuffer(ii)!!
                    val size = ex.readSampleData(buf, 0)
                    if (size < 0) {
                        codec.queueInputBuffer(ii, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        inDone = true
                    } else {
                        codec.queueInputBuffer(ii, 0, size, ex.sampleTime, 0)
                        if (durUs > 0 && progress != null) {
                            val pr = (ex.sampleTime.toFloat() / durUs).coerceIn(0f, 1f)
                            if (pr - lastProg >= 0.01f) { lastProg = pr; progress(pr * 0.99f) }
                        }
                        ex.advance()
                    }
                }
                val oi = codec.dequeueOutputBuffer(info, if (inDone) 2_000 else 500)
                if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val of = codec.outputFormat
                    sr = of.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    ch = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    if (of.containsKey(MediaFormat.KEY_PCM_ENCODING)) enc = of.getInteger(MediaFormat.KEY_PCM_ENCODING)
                    resampler = null
                } else if (oi >= 0) {
                    val ob = codec.getOutputBuffer(oi)!!
                    ob.position(info.offset); ob.limit(info.offset + info.size)
                    ob.order(ByteOrder.nativeOrder())
                    val isFloat = enc == AudioFormat.ENCODING_PCM_FLOAT
                    val bytesPerSample = if (isFloat) 4 else 2
                    val frames = info.size / (bytesPerSample * ch)
                    val samples = frames * ch
                    if (lBuf.size < frames) { lBuf = FloatArray(frames); rBuf = FloatArray(frames) }
                    if (isFloat) {
                        if (fBuf.size < samples) fBuf = FloatArray(samples)
                        ob.asFloatBuffer().get(fBuf, 0, samples)
                        for (f in 0 until frames) { val o = f * ch; lBuf[f] = fBuf[o]; rBuf[f] = if (ch > 1) fBuf[o + 1] else fBuf[o] }
                    } else {
                        if (sBuf.size < samples) sBuf = ShortArray(samples)
                        ob.asShortBuffer().get(sBuf, 0, samples)
                        for (f in 0 until frames) { val o = f * ch; lBuf[f] = sBuf[o] / 32768f; rBuf[f] = (if (ch > 1) sBuf[o + 1] else sBuf[o]) / 32768f }
                    }
                    if (sr == AudioSpec.SR) {
                        for (f in 0 until frames) w.put(lBuf[f], rBuf[f])
                    } else {
                        val rs = resampler ?: LinearResampler(sr, AudioSpec.SR).also { resampler = it }
                        rs.process(lBuf, rBuf, frames, put)
                    }
                    codec.releaseOutputBuffer(oi, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outDone = true
                }
            }
            ok = true
        } finally {
            runCatching { w.close() }
            runCatching { codec.stop() }; codec.release(); ex.release()
        }
        if (!ok) return null
        File(out.path + ".tmp").renameTo(out)
        done.writeText("ok")
        progress?.invoke(1f)
        return PcmFile(out)
    }

    /** Media duration in ms via extractor (video or audio). */
    fun durationMs(context: Context, uri: String): Long = try {
        val ex = extractor(context, uri)
        var d = 0L
        for (i in 0 until ex.trackCount) {
            val f = ex.getTrackFormat(i)
            if (f.containsKey(MediaFormat.KEY_DURATION)) d = maxOf(d, f.getLong(MediaFormat.KEY_DURATION) / 1000)
        }
        ex.release(); d
    } catch (_: Exception) { 0L }
}

/** Minimal streaming WAV writer (16-bit PCM). */
class WavWriter(private val file: File, private val sampleRate: Int, private val channels: Int) {
    private val raf = RandomAccessFile(file, "rw")
    private var dataBytes = 0L

    init {
        raf.setLength(0)
        raf.write(ByteArray(44))
    }

    fun write(bytes: ByteArray, len: Int = bytes.size) { raf.write(bytes, 0, len); dataBytes += len }

    fun writeShorts(s: ShortArray, n: Int) {
        val bb = ByteBuffer.allocate(n * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until n) bb.putShort(s[i])
        write(bb.array())
    }

    fun close() {
        val h = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        h.put("RIFF".toByteArray()); h.putInt((36 + dataBytes).toInt()); h.put("WAVE".toByteArray())
        h.put("fmt ".toByteArray()); h.putInt(16); h.putShort(1); h.putShort(channels.toShort())
        h.putInt(sampleRate); h.putInt(sampleRate * channels * 2); h.putShort((channels * 2).toShort()); h.putShort(16)
        h.put("data".toByteArray()); h.putInt(dataBytes.toInt())
        raf.seek(0); raf.write(h.array()); raf.close()
    }
}
