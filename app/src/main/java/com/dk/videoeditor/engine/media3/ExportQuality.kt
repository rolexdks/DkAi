package com.dk.videoeditor.engine.media3

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.os.Build
import androidx.media3.common.MimeTypes
import com.dk.videoeditor.model.Resolution
import java.util.concurrent.ConcurrentHashMap

/**
 * Makes the export keep exactly the quality the user picked:
 *  - bitrate scales with the real pixel count and frame rate (60 fps gets more bits than 30 fps),
 *  - the encoder is chosen up-front so it can really make the requested size.
 *
 * Many phones (MediaTek tablets like the Oppo Pad SE are a typical case) list only 2K in their
 * encoder capability table even though the hardware encoder really starts at 4K - VN and CapCut
 * simply open the encoder at 3840×2160. DK does the same, but honestly: the encoder is really
 * opened and started at that size on this phone ([probe]); only if that works is 4K offered, and
 * after export the real size is read back from the saved file.
 */
object ExportQuality {

    enum class Support { LISTED, PROBED, NO }

    /** Bits per second for [w]x[h] at [fps]; the [Resolution] bitrate is the 16:9 / 30 fps reference. */
    fun bitrateFor(r: Resolution, w: Int, h: Int, fps: Double): Int {
        val ref = r.shortEdge.toLong() * (r.shortEdge * 16L / 9L)
        val area = w.toLong() * h.toLong()
        val areaK = (area.toDouble() / ref).coerceIn(0.5, 2.5)
        val fpsK = (fps / 30.0).coerceIn(0.8, 2.0).let { if (it > 1.0) 1.0 + (it - 1.0) * 0.6 else it }
        return (r.bitrate * areaK * fpsK).toLong().coerceIn(150_000L, 120_000_000L).toInt()
    }

    /** True when this phone's video encoder can really write [w]x[h] (no fake / upscaled quality). */
    fun canEncode(w: Int, h: Int, fps: Double): Boolean = support(w, h, fps) != Support.NO

    fun support(w: Int, h: Int, fps: Double): Support = when {
        pickEncoder(w, h, fps) != null -> Support.LISTED
        probedEncoder(w, h, fps) != null -> Support.PROBED
        else -> Support.NO
    }

    /** Highest resolution this phone can export exactly for the given settings. */
    fun maxExact(s: com.dk.videoeditor.model.ExportSettings, fps: Double): Resolution? =
        Resolution.entries.reversed().firstOrNull { r -> val (w, h) = s.copy(resolution = r).outputSize(); canEncode(w, h, fps) }

    private fun encoders() = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filter { it.isEncoder }
    private fun isHw(i: MediaCodecInfo) = if (Build.VERSION.SDK_INT >= 29) i.isHardwareAccelerated else !i.name.lowercase().let { it.startsWith("omx.google.") || it.startsWith("c2.android.") }

    /** Encoder (mime + codec) whose capability table lists the exact output size and frame rate, or null. */
    fun pickEncoder(w: Int, h: Int, fps: Double): Pair<String, MediaCodecInfo>? = runCatching {
        // Media3 rotates portrait frames to landscape before encoding, so check the landscape size.
        val lw = maxOf(w, h); val lh = minOf(w, h)
        val encoders = encoders()
        for (mime in listOf(MimeTypes.VIDEO_H264, MimeTypes.VIDEO_H265)) {
            val ok = encoders.filter { info ->
                info.supportedTypes.any { it.equals(mime, ignoreCase = true) } && runCatching {
                    val vc = info.getCapabilitiesForType(mime).videoCapabilities
                    vc.areSizeAndRateSupported(lw, lh, fps) || vc.areSizeAndRateSupported(lw, lh, minOf(fps, 30.0)) ||
                        // the rate table is often far too strict; the size itself is what matters
                        vc.isSizeSupported(lw, lh)
                }.getOrDefault(false)
            }.sortedBy { if (isHw(it)) 0 else 1 }
            ok.firstOrNull()?.let { return@runCatching mime to it }
        }
        null
    }.getOrNull()

    private val probeCache = ConcurrentHashMap<String, List<Pair<String, String>>>()

    /**
     * Hardware encoders that really configure + start at [w]x[h] on this phone although their
     * table does not list it. Up to 4096×2304 only (no fake 8K). HEVC first (better at 4K).
     */
    fun probedEncoders(w: Int, h: Int, fps: Double): List<Pair<String, String>> {
        val lw = maxOf(w, h); val lh = minOf(w, h)
        if (lw > 4096 || lh > 2304) return emptyList()
        val f = minOf(fps, 60.0).toInt().coerceAtLeast(24)
        return probeCache.getOrPut("$lw x $lh @ $f") {
            val out = ArrayList<Pair<String, String>>()
            runCatching {
                val enc = encoders().filter { isHw(it) }
                for (mime in listOf(MimeTypes.VIDEO_H265, MimeTypes.VIDEO_H264)) {
                    enc.filter { i -> i.supportedTypes.any { it.equals(mime, true) } }.forEach { i ->
                        if (probe(i.name, mime, lw, lh, f)) out += mime to i.name
                    }
                }
            }
            out
        }
    }

    fun probedEncoder(w: Int, h: Int, fps: Double) = probedEncoders(w, h, fps).firstOrNull()

    /** Really opens the encoder at this size, starts it and releases it (about 50-200 ms). */
    private fun probe(name: String, mime: String, w: Int, h: Int, fps: Int): Boolean {
        var c: MediaCodec? = null
        var s: android.view.Surface? = null
        return try {
            c = MediaCodec.createByCodecName(name)
            c.configure(videoFormat(mime, w, h, fps, 40_000_000), null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            s = c.createInputSurface()
            c.start()
            true
        } catch (_: Throwable) {
            false
        } finally {
            runCatching { c?.stop() }
            runCatching { c?.release() }
            runCatching { s?.release() }
        }
    }

    fun videoFormat(mime: String, w: Int, h: Int, fps: Int, bitrate: Int): MediaFormat =
        MediaFormat.createVideoFormat(mime, w, h).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
            setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            setInteger(MediaFormat.KEY_BITRATE_MODE, MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR)
        }
}
