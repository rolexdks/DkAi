package com.dk.videoeditor.voice

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File

/**
 * Plays a clip list straight from the source WAVs (nothing is rendered first, so it starts at once
 * even on long projects). 48 kHz float AudioTrack, one small buffer. The audio goes through the same
 * [MixStream] as the export (studio chain + music + ducking), [live] changes are heard at once.
 */
class VoicePlayer {
    /** Studio settings read by the audio thread; null in [play] = raw clip list (takes, single parts). */
    val live = VoiceLive()
    private val _playing = MutableStateFlow(false)
    val playing: StateFlow<Boolean> = _playing
    /** Position in frames of the clip list. */
    private val _pos = MutableStateFlow(0L)
    val pos: StateFlow<Long> = _pos
    @Volatile private var stopFlag = false
    private var worker: Thread? = null

    fun play(project: VoiceProject, srcDir: File, from: Long = 0, studio: Boolean = false) {
        stop()
        if (project.durationFrames <= 0) return
        stopFlag = false
        _playing.value = true
        worker = Thread({ run(project, srcDir, from, studio) }, "dk-voice-play").apply { start() }
    }

    /** One stream interface for raw parts and the full studio mix. */
    private interface Source : AutoCloseable { fun read(dst: FloatArray, n: Int): Int; val inPos: Long }

    private fun open(project: VoiceProject, srcDir: File, from: Long, studio: Boolean): Source =
        if (studio) {
            val m = MixStream(project, srcDir, live).also { it.seek(from) }
            object : Source { override fun read(dst: FloatArray, n: Int) = m.read(dst, n); override val inPos get() = m.inputPosition; override fun close() = m.close() }
        } else {
            val c = ClipStream(project, srcDir).also { it.seek(from) }
            object : Source { override fun read(dst: FloatArray, n: Int) = c.read(dst, n); override val inPos get() = c.position; override fun close() = c.close() }
        }

    private fun run(project: VoiceProject, srcDir: File, from: Long, studio: Boolean) {
        val min = AudioTrack.getMinBufferSize(VoiceFormat.SR, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_FLOAT)
        val track = runCatching {
            AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                .setAudioFormat(AudioFormat.Builder().setSampleRate(VoiceFormat.SR).setEncoding(AudioFormat.ENCODING_PCM_FLOAT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setBufferSizeInBytes(maxOf(min, 8192) * 2)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
        }.getOrNull()
        if (track == null) { _playing.value = false; return }
        try {
            open(project, srcDir, from, studio).use { s ->
                // output frame -> timeline frame (with "स्पीड" the two differ), so the playhead stays exact
                val marks = ArrayDeque<LongArray>()
                marks.addLast(longArrayOf(0, from))
                var written = 0L
                fun shown(head: Long): Long {
                    while (marks.size > 1 && marks.elementAt(1)[0] <= head) marks.removeFirst()
                    val a = marks.first()
                    val b = marks.elementAtOrNull(1) ?: return a[1]
                    val f = (head - a[0]).toDouble() / (b[0] - a[0]).coerceAtLeast(1)
                    return a[1] + ((b[1] - a[1]) * f).toLong()
                }
                val buf = FloatArray(2048)
                track.play()
                while (!stopFlag) {
                    val n = s.read(buf, buf.size)
                    if (n <= 0) break
                    var off = 0
                    while (off < n && !stopFlag) {
                        val w = track.write(buf, off, n - off, AudioTrack.WRITE_BLOCKING)
                        if (w <= 0) break
                        off += w
                    }
                    written += n
                    marks.addLast(longArrayOf(written, s.inPos))
                    _pos.value = shown(track.playbackHeadPosition.toLong())
                }
                // let the last buffer play out
                if (!stopFlag) {
                    var guard = 0
                    while (!stopFlag && track.playbackHeadPosition < written && guard++ < 200) {
                        _pos.value = shown(track.playbackHeadPosition.toLong()); Thread.sleep(10)
                    }
                    _pos.value = s.inPos
                }
            }
        } catch (_: Throwable) {
        } finally {
            runCatching { track.stop() }
            track.release()
            _playing.value = false
        }
    }

    fun seekShown(frame: Long) { if (!_playing.value) _pos.value = frame }

    fun stop() {
        stopFlag = true
        worker?.join(1500)
        worker = null
        _playing.value = false
    }
}
