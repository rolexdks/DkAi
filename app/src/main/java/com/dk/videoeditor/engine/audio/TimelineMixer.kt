package com.dk.videoeditor.engine.audio

import android.content.Context
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.SonicAudioProcessor
import com.dk.videoeditor.model.AudioFx
import com.dk.videoeditor.model.GainKey
import com.dk.videoeditor.model.Project
import com.dk.videoeditor.model.gainAt
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import kotlin.math.abs
import kotlin.math.tanh

/** One piece of audio placed on the timeline. */
data class AudioSegment(
    val sourceUri: String,
    val timelineStartMs: Long,
    val durationMs: Long,
    val sourceStartMs: Long,
    val sourceEndMs: Long,
    val speed: Float,
    val reversed: Boolean,
    val volume: Float,
    val fadeInMs: Long,
    val fadeOutMs: Long,
    val gainKeys: List<GainKey>,
    val voiceEnhance: Boolean,
    val fx: AudioFx,
    val kind: Kind,
) {
    enum class Kind { VIDEO, MUSIC, VOICEOVER, SFX }
}

fun interface FrameSink { fun add(frame: Long, l: Float, r: Float) }

object TimelineMixer {

    fun segments(p: Project, includeGainKeys: Boolean = true): List<AudioSegment> {
        val list = ArrayList<AudioSegment>()
        var acc = 0L
        for (c in p.clips) {
            if (c.hasAudio && !c.audioExtracted && !c.isPhoto && c.volume > 0f) {
                list += AudioSegment(
                    c.uri, acc, c.durationMs, c.trimStartMs, c.trimEndMs, c.speed, c.reversed, c.volume,
                    c.fadeInMs, c.fadeOutMs, emptyList(), c.voiceEnhance, c.audioFx, AudioSegment.Kind.VIDEO,
                )
            }
            acc += c.durationMs
        }
        for (a in p.audio) {
            if (a.volume <= 0f) continue
            list += AudioSegment(
                a.uri, a.startMs, a.durationMs, a.trimStartMs, a.trimEndMs, a.speed, false, a.volume,
                a.fadeInMs, a.fadeOutMs, if (includeGainKeys && a.duckOn) a.gainKeys else emptyList(), a.voiceEnhance, a.audioFx,
                when { a.isVoiceover -> AudioSegment.Kind.VOICEOVER; a.isSfx -> AudioSegment.Kind.SFX; else -> AudioSegment.Kind.MUSIC },
            )
        }
        return list
    }

    /** Renders one segment into [sink] (frames are timeline-absolute, 44.1k stereo). */
    fun renderSegment(context: Context, s: AudioSegment, sink: FrameSink, applyDsp: Boolean = true, cancel: () -> Boolean = { false }) {
        val pcm = PcmDecoder.decode(context, s.sourceUri) ?: return
        val sr = AudioSpec.SR
        val src0 = AudioSpec.msToFrames(s.sourceStartMs).coerceIn(0, pcm.frames)
        val src1 = AudioSpec.msToFrames(s.sourceEndMs).coerceIn(src0, pcm.frames)
        val outTotal = AudioSpec.msToFrames(s.durationMs)
        val outStart = AudioSpec.msToFrames(s.timelineStartMs)
        val pitch = AudioFxProcessor.pitchFor(s.fx)
        val sonic: SonicAudioProcessor? = if (abs(s.speed - 1f) > 0.001f || abs(pitch - 1f) > 0.001f) {
            SonicAudioProcessor().apply {
                setSpeed(s.speed); setPitch(pitch)
                configure(AudioProcessor.AudioFormat(sr, 2, C.ENCODING_PCM_16BIT))
                flush()
            }
        } else null
        val enhancer = if (applyDsp && s.voiceEnhance) VoiceEnhancer(sr) else null
        val fx = if (applyDsp && s.fx != AudioFx.NONE) AudioFxProcessor(s.fx, sr) else null
        val io = FloatArray(2)
        var k = 0L
        val fadeIn = AudioSpec.msToFrames(s.fadeInMs)
        val fadeOut = AudioSpec.msToFrames(s.fadeOutMs)

        fun emit(sb: ShortArray, frames: Int) {
            for (f in 0 until frames) {
                if (k >= outTotal) return
                io[0] = sb[f * 2] / 32768f; io[1] = sb[f * 2 + 1] / 32768f
                enhancer?.process(io)
                fx?.process(io)
                var g = s.volume
                if (fadeIn > 0 && k < fadeIn) g *= k.toFloat() / fadeIn
                if (fadeOut > 0 && k > outTotal - fadeOut) g *= ((outTotal - k).toFloat() / fadeOut).coerceIn(0f, 1f)
                if (s.gainKeys.isNotEmpty()) g *= gainAt(s.gainKeys, AudioSpec.framesToMs(k))
                sink.add(outStart + k, io[0] * g, io[1] * g)
                k++
            }
        }

        val block = 4096
        val buf = ShortArray(block * 2)
        val inBytes = ByteBuffer.allocateDirect(block * 4).order(ByteOrder.nativeOrder())
        RandomAccessFile(pcm.file, "r").use { raf ->
            var pos = if (s.reversed) src1 else src0
            while (k < outTotal && !cancel()) {
                val n: Int
                if (!s.reversed) {
                    if (pos >= src1) break
                    n = pcm.read(raf, pos, buf, minOf(block.toLong(), src1 - pos).toInt())
                    pos += n
                } else {
                    if (pos <= src0) break
                    val start = maxOf(src0, pos - block)
                    n = pcm.read(raf, start, buf, (pos - start).toInt())
                    pos = start
                    // reverse frames in block
                    var i = 0; var j = n - 1
                    while (i < j) {
                        val l = buf[i * 2]; val r = buf[i * 2 + 1]
                        buf[i * 2] = buf[j * 2]; buf[i * 2 + 1] = buf[j * 2 + 1]
                        buf[j * 2] = l; buf[j * 2 + 1] = r
                        i++; j--
                    }
                }
                if (n <= 0) break
                if (sonic == null) {
                    emit(buf, n)
                } else {
                    inBytes.clear()
                    for (i in 0 until n * 2) inBytes.putShort(buf[i])
                    inBytes.flip()
                    sonic.queueInput(inBytes)
                    drainSonic(sonic, ::emit)
                }
            }
            if (sonic != null) {
                sonic.queueEndOfStream()
                drainSonic(sonic, ::emit)
                sonic.reset()
            }
        }
    }

    private fun drainSonic(sonic: SonicAudioProcessor, emit: (ShortArray, Int) -> Unit) {
        val out = sonic.output
        if (!out.hasRemaining()) return
        val sb = out.order(ByteOrder.nativeOrder()).asShortBuffer()
        val arr = ShortArray(sb.remaining())
        sb.get(arr)
        out.position(out.limit())
        emit(arr, arr.size / 2)
    }

    /**
     * Renders the full timeline mix to a 16-bit stereo WAV. Uses a memory-mapped float accumulator,
     * so memory stays low even for long projects.
     */
    fun renderMixWav(context: Context, p: Project, out: File, progress: (Float) -> Unit = {}, cancel: () -> Boolean = { false }): Boolean {
        val total = AudioSpec.msToFrames(p.durationMs).coerceAtLeast(1)
        val accFile = File(context.cacheDir, "mix_acc_${System.nanoTime()}.f32")
        val segs = segments(p)
        try {
            RandomAccessFile(accFile, "rw").use { raf ->
                raf.setLength(total * 8)
                val map = raf.channel.map(FileChannel.MapMode.READ_WRITE, 0, total * 8).order(ByteOrder.nativeOrder())
                val fb = map.asFloatBuffer()
                segs.forEachIndexed { i, s ->
                    renderSegment(context, s, { f, l, r ->
                        if (f in 0 until total) {
                            val idx = (f * 2).toInt()
                            fb.put(idx, fb.get(idx) + l)
                            fb.put(idx + 1, fb.get(idx + 1) + r)
                        }
                    }, cancel = cancel)
                    progress((i + 1f) / (segs.size + 1))
                    if (cancel()) return false
                }
                val wav = WavWriter(out, AudioSpec.SR, 2)
                val chunk = 8192
                val bytes = ByteArray(chunk * 4)
                val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
                var f = 0L
                while (f < total) {
                    val n = minOf(chunk.toLong(), total - f).toInt()
                    bb.clear()
                    for (i in 0 until n * 2) {
                        bb.putShort((limit(fb.get((f * 2).toInt() + i)) * 32767f).toInt().toShort())
                    }
                    wav.write(bytes, n * 4)
                    f += n
                }
                wav.close()
            }
            progress(1f)
            return true
        } finally {
            accFile.delete()
        }
    }

    /** Soft limiter: transparent below 0.9, smooth saturation above. */
    private fun limit(x: Float): Float {
        val a = abs(x)
        if (a <= 0.9f) return x
        val y = 0.9f + 0.1f * tanh((a - 0.9f) / 0.1f)
        return if (x < 0) -y else y
    }

    const val ANALYSIS_SR = 11025

    /** Mono analysis signal (11.025 kHz) of the selected segments over the timeline. */
    fun renderMonoAnalysis(context: Context, p: Project, filter: (AudioSegment) -> Boolean, applyDsp: Boolean = false, cancel: () -> Boolean = { false }): FloatArray {
        val totalOut = (p.durationMs * ANALYSIS_SR / 1000).toInt() + 1
        val arr = FloatArray(totalOut)
        var n = 0
        var stop = false
        segments(p, includeGainKeys = false).filter(filter).forEach { s ->
            if (stop || cancel()) { stop = true; return@forEach }
            renderSegment(context, s, { f, l, r ->
                if (++n and 0x3FFF == 0 && cancel()) { stop = true; throw kotlin.coroutines.cancellation.CancellationException("cancelled") }
                val i = (f / 4).toInt()
                if (i in arr.indices) arr[i] += (l + r) * 0.125f
            }, applyDsp = applyDsp)
        }
        return arr
    }
}
