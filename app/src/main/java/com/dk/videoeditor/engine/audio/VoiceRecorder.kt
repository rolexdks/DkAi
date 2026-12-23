package com.dk.videoeditor.engine.audio

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import java.io.File
import kotlin.concurrent.thread
import kotlin.math.abs

/** Real-time microphone voice-over recorder (44.1 kHz mono WAV) with live level callback. */
class VoiceRecorder(private val out: File, private val onLevel: (Float) -> Unit) {
    @Volatile private var running = false
    private var worker: Thread? = null
    var durationMs = 0L
        private set

    @SuppressLint("MissingPermission")
    fun start() {
        val sr = AudioSpec.SR
        val min = AudioRecord.getMinBufferSize(sr, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val rec = AudioRecord(MediaRecorder.AudioSource.MIC, sr, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, 8192) * 2)
        running = true
        rec.startRecording()
        worker = thread(name = "dk-voice") {
            val wav = WavWriter(out, sr, 1)
            val buf = ShortArray(2048)
            var total = 0L
            try {
                while (running) {
                    val n = rec.read(buf, 0, buf.size)
                    if (n > 0) {
                        wav.writeShorts(buf, n)
                        total += n
                        var pk = 0
                        for (i in 0 until n) pk = maxOf(pk, abs(buf[i].toInt()))
                        onLevel(pk / 32768f)
                        durationMs = total * 1000 / sr
                    }
                }
            } finally {
                runCatching { rec.stop() }
                rec.release()
                wav.close()
            }
        }
    }

    fun stop() {
        running = false
        worker?.join(2000)
    }
}
