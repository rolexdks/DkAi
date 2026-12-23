package com.dk.videoeditor.engine.media3

import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.os.Build
import androidx.media3.common.MimeTypes
import com.dk.videoeditor.model.Resolution

/**
 * Makes the export keep exactly the quality the user picked:
 *  - bitrate scales with the real pixel count and frame rate (60 fps gets more bits than 30 fps),
 *  - the encoder is chosen up-front so it can really make the requested size (H.264 first,
 *    then HEVC, hardware first then software) instead of letting Media3 silently shrink it.
 */
object ExportQuality {

    /** Bits per second for [w]x[h] at [fps]; the [Resolution] bitrate is the 16:9 / 30 fps reference. */
    fun bitrateFor(r: Resolution, w: Int, h: Int, fps: Double): Int {
        val ref = r.shortEdge.toLong() * (r.shortEdge * 16L / 9L)
        val area = w.toLong() * h.toLong()
        val areaK = (area.toDouble() / ref).coerceIn(0.5, 2.5)
        val fpsK = (fps / 30.0).coerceIn(0.8, 2.0).let { if (it > 1.0) 1.0 + (it - 1.0) * 0.6 else it }
        return (r.bitrate * areaK * fpsK).toLong().coerceIn(150_000L, 120_000_000L).toInt()
    }

    /** True when this phone's video encoder can really write [w]x[h] (no fake / upscaled quality). */
    fun canEncode(w: Int, h: Int, fps: Double): Boolean = pickEncoder(w, h, fps) != null

    /** Highest resolution this phone can export exactly for the given settings. */
    fun maxExact(s: com.dk.videoeditor.model.ExportSettings, fps: Double): Resolution? =
        Resolution.entries.reversed().firstOrNull { r -> val (w, h) = s.copy(resolution = r).outputSize(); canEncode(w, h, fps) }

    /** Encoder (mime + codec) that supports the exact output size and frame rate, or null. */
    fun pickEncoder(w: Int, h: Int, fps: Double): Pair<String, MediaCodecInfo>? = runCatching {
        // Media3 rotates portrait frames to landscape before encoding, so check the landscape size.
        val lw = maxOf(w, h); val lh = minOf(w, h)
        val encoders = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filter { it.isEncoder }
        for (mime in listOf(MimeTypes.VIDEO_H264, MimeTypes.VIDEO_H265)) {
            val ok = encoders.filter { info ->
                info.supportedTypes.any { it.equals(mime, ignoreCase = true) } && runCatching {
                    val vc = info.getCapabilitiesForType(mime).videoCapabilities
                    vc.areSizeAndRateSupported(lw, lh, fps) || vc.areSizeAndRateSupported(lw, lh, minOf(fps, 30.0))
                }.getOrDefault(false)
            }.sortedBy { if (Build.VERSION.SDK_INT >= 29 && !it.isHardwareAccelerated) 1 else 0 }
            ok.firstOrNull()?.let { return@runCatching mime to it }
        }
        null
    }.getOrNull()
}
