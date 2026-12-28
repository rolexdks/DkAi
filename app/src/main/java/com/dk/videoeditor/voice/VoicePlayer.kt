package com.dk.videoeditor.voice

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File

/**
 * Plays a clip list straight from the source WAVs (nothing is rendered first, so it starts at once
 * even on long projects). 48 kHz float AudioTrack, one small buffer.
 */
class VoicePlayer {
    private val _playing = MutableStateFlow(false)
    val playing: StateFlow<Boolean> = _playing
    /** Position in frames of the clip list. */
    private val _pos = MutableStateFlow(0L)
    val pos: StateFlow<Long> = _pos
    @Volatile private var stopFlag = false
    private var worker: Thread? = null

    fun play(project: VoiceProject, srcDir: File, from: Long = 0) {
        stop()
        if (project.durationFrames <= 0) return
        stopFlag = false
        _playing.value = true
        worker = Thread({ run(project, srcDir, from) }, "dk-voice-play").apply { start() }
    }

    private fun run(project: VoiceProject, srcDir: File, from: Long) {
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
            ClipStream(project, srcDir).use { s ->
                s.seek(from)
                val start = s.position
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
                    _pos.value = start + track.playbackHeadPosition.toLong()
                }
                // let the last buffer play out
                if (!stopFlag) {
                    val end = s.position
                    var guard = 0
                    while (!stopFlag && start + track.playbackHeadPosition < end && guard++ < 200) {
                        _pos.value = start + track.playbackHeadPosition.toLong(); Thread.sleep(10)
                    }
                    _pos.value = end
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
