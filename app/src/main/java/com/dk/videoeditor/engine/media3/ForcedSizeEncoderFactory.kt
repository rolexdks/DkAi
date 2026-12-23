package com.dk.videoeditor.engine.media3

import android.content.Context
import androidx.media3.common.Format
import androidx.media3.transformer.Codec
import androidx.media3.transformer.DefaultCodec

/**
 * Opens one named hardware encoder at exactly the frame size Media3 hands over (e.g. 3840×2160),
 * without the capability-table check that makes Media3 refuse 4K on phones whose table only lists
 * 2K. Audio is never encoded here (the mux step adds it), so audio goes to [audio].
 */
class ForcedSizeEncoderFactory(
    private val context: Context,
    private val codecName: String,
    private val mime: String,
    private val bitrate: Int,
    private val fps: Int,
    private val audio: Codec.EncoderFactory,
) : Codec.EncoderFactory {
    override fun createForAudioEncoding(format: Format): Codec = audio.createForAudioEncoding(format)

    override fun createForVideoEncoding(format: Format): Codec {
        val w = format.width; val h = format.height
        val mf = ExportQuality.videoFormat(mime, w, h, fps, bitrate)
        val cfg = format.buildUpon().setSampleMimeType(mime).setWidth(w).setHeight(h).setAverageBitrate(bitrate).build()
        return DefaultCodec(context, cfg, mf, codecName, /* isDecoder = */ false, /* outputSurface = */ null)
    }
}
