package com.dk.videoeditor.downloader

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.nio.ByteBuffer

/**
 * Joins the separately downloaded video and audio streams into one file, without ffmpeg and without
 * re-encoding (bit-exact, so 4K stays 4K): Android's MediaExtractor reads the samples and MediaMuxer
 * writes them into MP4 (H.264/H.265/AV1 + AAC) or WebM (VP9 + Opus).
 * Also used to clean up HLS downloads (.ts inside .mp4) and to pull the audio out of a video.
 */
object StreamMerger {

    /**
     * [inputs]: files whose tracks are copied. [keep] filters which tracks (by mime) are taken from each.
     * [cancelled] is polled so a cancel stops quickly. [progress] 0..1.
     */
    fun merge(
        inputs: List<File>, out: File, webm: Boolean,
        keep: (String) -> Boolean = { true },
        cancelled: () -> Boolean = { false },
        progress: (Float) -> Unit = {},
    ) {
        out.delete()
        val muxer = MediaMuxer(out.absolutePath, if (webm) MediaMuxer.OutputFormat.MUXER_OUTPUT_WEBM else MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        val extractors = ArrayList<MediaExtractor>()
        try {
            class Src(val ex: MediaExtractor, val track: Int, val outTrack: Int, val durUs: Long)
            val srcs = ArrayList<Src>()
            var seenVideo = false
            var seenAudio = false
            for (f in inputs) {
                val ex = MediaExtractor().apply { setDataSource(f.absolutePath) }
                extractors += ex
                for (t in 0 until ex.trackCount) {
                    val fmt = ex.getTrackFormat(t)
                    val mime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
                    val isV = mime.startsWith("video/"); val isA = mime.startsWith("audio/")
                    if (!(isV || isA) || !keep(mime)) continue
                    if (isV && seenVideo || isA && seenAudio) continue // one video + one audio track
                    if (isV) {
                        seenVideo = true
                        if (fmt.containsKey(MediaFormat.KEY_ROTATION)) runCatching { muxer.setOrientationHint(fmt.getInteger(MediaFormat.KEY_ROTATION)) }
                    } else seenAudio = true
                    val dur = if (fmt.containsKey(MediaFormat.KEY_DURATION)) fmt.getLong(MediaFormat.KEY_DURATION) else 0L
                    srcs += Src(ex, t, muxer.addTrack(fmt), dur)
                }
            }
            require(srcs.isNotEmpty()) { "फ़ाइल में वीडियो/ऑडियो ट्रैक नहीं मिला" }
            muxer.start()
            val total = srcs.maxOf { it.durUs }.coerceAtLeast(1)
            val buf = ByteBuffer.allocateDirect(8 * 1024 * 1024)
            val info = MediaCodec.BufferInfo()
            // interleave by time: always write the source that is furthest behind
            srcs.forEach { it.ex.selectTrack(it.track) }
            // each extractor has exactly one selected track per Src (separate extractors per file;
            // if one file gives 2 tracks they share an extractor, handled by sample track index)
            val byEx = srcs.groupBy { it.ex }
            var lastReport = 0L
            while (true) {
                if (cancelled()) throw InterruptedException("cancelled")
                // pick extractor with the smallest next sample time
                var best: MediaExtractor? = null; var bestT = Long.MAX_VALUE
                for ((ex, _) in byEx) {
                    // AAC audio usually starts slightly before 0 s (encoder priming, e.g. -21 ms). The old
                    // check "t >= 0" never picked such an audio file, so the video was saved WITHOUT sound.
                    if (ex.sampleTrackIndex < 0) continue // this file is finished
                    val t = ex.sampleTime
                    if (t < bestT) { bestT = t; best = ex }
                }
                val ex = best ?: break
                val trackIdx = ex.sampleTrackIndex
                val src = byEx.getValue(ex).firstOrNull { it.track == trackIdx }
                if (src == null) { ex.advance(); continue }
                buf.clear()
                val n = ex.readSampleData(buf, 0)
                if (n < 0) { ex.advance(); continue }
                val st = ex.sampleTime
                // encoder "priming" audio before 0 s: players skip it, and writing it at 0 broke the
                // audio track on some phones (no sound in the gallery)
                if (st < 0) { ex.advance(); continue }
                var flags = 0
                if (ex.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) flags = flags or MediaCodec.BUFFER_FLAG_KEY_FRAME
                info.set(0, n, ex.sampleTime.coerceAtLeast(0), flags)
                muxer.writeSampleData(src.outTrack, buf, info)
                ex.advance()
                if (bestT > 0 && bestT - lastReport > 500_000) { lastReport = bestT; progress((bestT.toFloat() / total).coerceIn(0f, 1f)) }
            }
            muxer.stop()
            progress(1f)
        } catch (e: Throwable) {
            runCatching { muxer.release() }
            out.delete()
            throw e
        } finally {
            runCatching { muxer.release() }
            extractors.forEach { runCatching { it.release() } }
        }
    }
}
