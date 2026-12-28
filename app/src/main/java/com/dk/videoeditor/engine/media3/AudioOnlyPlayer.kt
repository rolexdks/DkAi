package com.dk.videoeditor.engine.media3

import android.content.Context
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.RenderersFactory
import androidx.media3.exoplayer.audio.MediaCodecAudioRenderer
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector

/**
 * ExoPlayer that can only play sound. Music / SFX / "audio from a video" tracks never open a video
 * decoder, so they can't take the phone's (few) hardware video decoders away from the preview
 * (that was the red "Video decoder was busy" error after adding audio).
 */
object AudioOnlyPlayer {
    fun create(context: Context, focus: Boolean = false): ExoPlayer {
        val app = context.applicationContext
        val renderers = RenderersFactory { handler, _, audioListener, _, _ ->
            arrayOf<Renderer>(MediaCodecAudioRenderer(app, MediaCodecSelector.DEFAULT, /* enableDecoderFallback = */ true, handler, audioListener, androidx.media3.exoplayer.audio.DefaultAudioSink.Builder(app).build()))
        }
        return ExoPlayer.Builder(app, renderers)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), focus)
            .build()
    }
}
