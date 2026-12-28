package com.dk.videoeditor.voice

import java.io.Closeable
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * DK Voice Studio keeps every source as 48 kHz, 32-bit float WAV (better than 24-bit: no clipping
 * inside the chain, 24-bit is made only when the user exports a WAV).
 */
object VoiceFormat {
    const val SR = 48_000
    fun framesToMs(f: Long): Long = f * 1000 / SR
    fun msToFrames(ms: Long): Long = ms * SR / 1000
}

/**
 * Streaming 32-bit float WAV writer. The header is rewritten every [HEADER_EVERY] bytes, so a
 * recording stays playable even when the phone dies in the middle of it.
 */
class FloatWavWriter(val file: File, private val sampleRate: Int = VoiceFormat.SR, private val channels: Int = 1) : Closeable {
    private val raf = RandomAccessFile(file, "rw")
    private var dataBytes = 0L
    private var sinceHeader = 0L
    private var bb = ByteBuffer.allocate(16384).order(ByteOrder.LITTLE_ENDIAN)

    /** Frames written so far. */
    val frames: Long get() = dataBytes / (4 * channels)

    init {
        raf.setLength(0)
        writeHeader()
        raf.seek(HEADER)
    }

    fun write(x: FloatArray, off: Int = 0, n: Int = x.size) {
        if (n <= 0) return
        if (bb.capacity() < n * 4) bb = ByteBuffer.allocate(n * 4).order(ByteOrder.LITTLE_ENDIAN)
        bb.clear()
        for (i in off until off + n) bb.putFloat(x[i])
        raf.write(bb.array(), 0, n * 4)
        dataBytes += n * 4L
        sinceHeader += n * 4L
        if (sinceHeader >= HEADER_EVERY) { sinceHeader = 0; writeHeader(); raf.seek(HEADER + dataBytes) }
    }

    private fun writeHeader() {
        val h = header(sampleRate, channels, dataBytes)
        raf.seek(0); raf.write(h)
    }

    override fun close() {
        writeHeader()
        raf.close()
    }

    companion object {
        const val HEADER = 58L
        private const val HEADER_EVERY = 1L shl 20

        /** WAVE_FORMAT_IEEE_FLOAT header with the 'fact' chunk (58 bytes). */
        fun header(sampleRate: Int, channels: Int, dataBytes: Long): ByteArray {
            val h = ByteBuffer.allocate(HEADER.toInt()).order(ByteOrder.LITTLE_ENDIAN)
            val frames = dataBytes / (4 * channels)
            h.put("RIFF".toByteArray()); h.putInt((50 + dataBytes).coerceAtMost(0xFFFFFFFFL).toInt()); h.put("WAVE".toByteArray())
            h.put("fmt ".toByteArray()); h.putInt(18); h.putShort(3); h.putShort(channels.toShort())
            h.putInt(sampleRate); h.putInt(sampleRate * channels * 4); h.putShort((channels * 4).toShort()); h.putShort(32); h.putShort(0)
            h.put("fact".toByteArray()); h.putInt(4); h.putInt(frames.coerceAtMost(0xFFFFFFFFL).toInt())
            h.put("data".toByteArray()); h.putInt(dataBytes.coerceAtMost(0xFFFFFFFFL).toInt())
            return h.array()
        }
    }
}

/**
 * Random-access reader for WAV files (float 32 / PCM 16 / 24 / 32), any channel count, mixed down to
 * mono floats. Reads only what is asked for, so hour-long files never sit in memory.
 */
class WavReader(val file: File) : Closeable {
    private val raf = RandomAccessFile(file, "r")
    val sampleRate: Int
    val channels: Int
    val bits: Int
    val isFloat: Boolean
    private val dataStart: Long
    /** Frames in the file (computed from the real file length, so a cut-off recording still opens). */
    val frames: Long
    private var buf = ByteArray(0)

    init {
        var sr = 0; var ch = 0; var bt = 0; var fmt = 0; var start = -1L; var size = 0L
        raf.seek(12)
        val hdr = ByteArray(8)
        while (raf.filePointer + 8 <= raf.length()) {
            raf.readFully(hdr)
            val id = String(hdr, 0, 4, Charsets.US_ASCII)
            val len = ByteBuffer.wrap(hdr, 4, 4).order(ByteOrder.LITTLE_ENDIAN).int.toLong() and 0xFFFFFFFFL
            if (id == "fmt ") {
                val f = ByteArray(len.toInt().coerceAtMost(64)); raf.readFully(f)
                val b = ByteBuffer.wrap(f).order(ByteOrder.LITTLE_ENDIAN)
                fmt = b.getShort(0).toInt() and 0xFFFF; ch = b.getShort(2).toInt(); sr = b.getInt(4); bt = b.getShort(14).toInt()
                if (fmt == 0xFFFE && f.size >= 26) fmt = b.getShort(24).toInt() and 0xFFFF   // WAVE_FORMAT_EXTENSIBLE sub format
                raf.seek(raf.filePointer + (len - f.size) + (len and 1))
            } else if (id == "data") {
                start = raf.filePointer; size = len
                break
            } else raf.seek(raf.filePointer + len + (len and 1))
        }
        require(start > 0 && ch > 0 && sr > 0) { "not a WAV file" }
        require(fmt == 3 && bt == 32 || fmt == 1 && bt in setOf(16, 24, 32)) { "WAV format $fmt/$bt" }
        sampleRate = sr; channels = ch; bits = bt; isFloat = fmt == 3; dataStart = start
        val bpf = ch * bt / 8
        val real = (raf.length() - start).coerceAtLeast(0)
        // header size 0 / 0xFFFFFFFF (still recording or > 4 GB): trust the file length
        val bytes = if (size == 0L || size == 0xFFFFFFFFL || size > real) real else size
        frames = bytes / bpf
    }

    /** Reads up to [n] mono frames from [frame] into [dst]; returns frames read. */
    fun read(frame: Long, dst: FloatArray, n: Int, off: Int = 0): Int {
        if (frame >= frames || frame < 0 || n <= 0) return 0
        val cnt = minOf(n.toLong(), frames - frame).toInt()
        val bps = bits / 8
        val bpf = bps * channels
        val need = cnt * bpf
        if (buf.size < need) buf = ByteArray(need)
        raf.seek(dataStart + frame * bpf)
        raf.readFully(buf, 0, need)
        val b = ByteBuffer.wrap(buf, 0, need).order(ByteOrder.LITTLE_ENDIAN)
        val inv = 1f / channels
        for (i in 0 until cnt) {
            var s = 0f
            for (c in 0 until channels) {
                val p = i * bpf + c * bps
                s += when {
                    isFloat -> b.getFloat(p)
                    bits == 16 -> b.getShort(p) / 32768f
                    bits == 24 -> ((buf[p].toInt() and 0xFF) or ((buf[p + 1].toInt() and 0xFF) shl 8) or (buf[p + 2].toInt() shl 16)) / 8388608f
                    else -> b.getInt(p) / 2147483648f
                }
            }
            dst[off + i] = s * inv
        }
        return cnt
    }

    override fun close() = raf.close()
}
