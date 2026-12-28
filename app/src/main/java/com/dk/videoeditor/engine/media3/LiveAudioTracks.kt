package com.dk.videoeditor.engine.media3

import android.content.Context
import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.exoplayer.ExoPlayer
import com.dk.videoeditor.model.AudioClip
import com.dk.videoeditor.model.Project
import com.dk.videoeditor.model.gainAt
import java.io.File
import kotlin.math.abs

/**
 * Plays every added audio track (music, voice-over, SFX) live with its own small ExoPlayer,
 * synced to the timeline clock. Starts instantly - no pre-mixing - so imported audio is heard
 * immediately, even on a 50 minute project. Volume, fades and the ducking curve are applied live.
 */
class LiveAudioTracks(private val context: Context) {

    private class Track(val player: ExoPlayer, var key: Any, var clip: AudioClip, var retries: Int = 0)

    private val tracks = LinkedHashMap<String, Track>()
    /** Muted while a full DK mix (audio FX) is playing instead. */
    var muted = false
        set(v) { field = v; if (v) tracks.values.forEach { it.player.volume = 0f } }

    fun sync(p: Project) {
        val clips = p.audio.filter { it.volume > 0f }.take(MAX_TRACKS)
        val ids = clips.map { it.id }.toSet()
        tracks.keys.filter { it !in ids }.forEach { tracks.remove(it)?.player?.release() }
        clips.forEach { a ->
            val key = Triple(a.uri, a.trimStartMs, a.trimEndMs)
            val tr = tracks[a.id]
            if (tr == null) {
                // sound-only player: never opens a video decoder, even for "audio from a video"
                val pl = AudioOnlyPlayer.create(context)
                pl.addListener(object : androidx.media3.common.Player.Listener {
                    override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                        // one broken track must not stop the preview: retry quietly, then give up on this track only
                        val tr = tracks.values.firstOrNull { it.player === pl } ?: return
                        if (tr.retries++ < 2) { pl.setMediaItem(item(tr.clip)); pl.prepare() }
                        else android.util.Log.w("LiveAudio", "track ${tr.clip.name} can't play: ${error.errorCodeName}")
                    }
                })
                pl.setMediaItem(item(a))
                pl.prepare()
                pl.playbackParameters = PlaybackParameters(a.speed)
                tracks[a.id] = Track(pl, key, a)
            } else {
                if (tr.key != key) { tr.player.setMediaItem(item(a)); tr.player.prepare(); tr.key = key; tr.retries = 0 }
                if (tr.clip.speed != a.speed) tr.player.playbackParameters = PlaybackParameters(a.speed)
                tr.clip = a
            }
        }
    }

    private fun item(a: AudioClip): MediaItem = MediaItem.Builder()
        .setUri(if (a.uri.startsWith("/")) Uri.fromFile(File(a.uri)) else Uri.parse(a.uri))
        .setClippingConfiguration(
            MediaItem.ClippingConfiguration.Builder().setStartPositionMs(a.trimStartMs)
                .setEndPositionMs(if (a.trimEndMs >= a.sourceDurationMs) C.TIME_END_OF_SOURCE else a.trimEndMs).build(),
        ).build()

    private fun posFor(a: AudioClip, t: Long) = ((t - a.startMs) * a.speed).toLong()

    private fun volumeAt(a: AudioClip, t: Long): Float {
        if (muted) return 0f
        val rel = t - a.startMs
        var v = a.volume.coerceIn(0f, 1f)
        if (a.duckActive) v *= gainAt(a.gainKeys, rel)
        if (a.fadeInMs > 0 && rel < a.fadeInMs) v *= (rel.toFloat() / a.fadeInMs).coerceIn(0f, 1f)
        if (a.fadeOutMs > 0 && rel > a.durationMs - a.fadeOutMs) v *= ((a.durationMs - rel).toFloat() / a.fadeOutMs).coerceIn(0f, 1f)
        return v
    }

    /** Called ~60×/s while playing and on every seek. */
    fun tick(t: Long, playing: Boolean, forceSeek: Boolean = false) {
        tracks.values.forEach { tr ->
            val a = tr.clip
            val inRange = t >= a.startMs && t < a.endMs
            val pl = tr.player
            if (!inRange || !playing) {
                if (pl.playWhenReady) pl.pause()
                if (forceSeek && inRange) pl.seekTo(posFor(a, t))
                return@forEach
            }
            val want = posFor(a, t)
            if (!pl.playWhenReady) { pl.seekTo(want); pl.play() }
            else if (forceSeek || abs(pl.currentPosition - want) > 250) pl.seekTo(want) // only on real drift (no stutter)
            pl.volume = volumeAt(a, t)
        }
    }

    fun pause() = tracks.values.forEach { it.player.pause() }

    fun release() { tracks.values.forEach { it.player.release() }; tracks.clear() }

    val count get() = tracks.size

    companion object { const val MAX_TRACKS = 12 }
}
