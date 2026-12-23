package com.dk.videoeditor.engine.media3

import android.content.Context
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.dk.videoeditor.engine.audio.AudioSegment
import com.dk.videoeditor.engine.audio.TimelineMixer
import com.dk.videoeditor.engine.opengl.DkCompositorEffect
import com.dk.videoeditor.engine.opengl.FrameParams
import com.dk.videoeditor.engine.opengl.FrameParamsProvider
import com.dk.videoeditor.model.Project
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Live preview:
 *  - ExoPlayer plays the main track through the same DK OpenGL compositor used for export
 *    (so grading / transforms / effects are WYSIWYG, adjustable live).
 *  - A second ExoPlayer plays the DK audio-engine mix (ducking, fades, FX) in sync.
 */
class PreviewController(private val context: Context, private val scope: CoroutineScope, private val previewShortEdge: Int) {

    private val _player = MutableStateFlow<ExoPlayer?>(null)
    val player: StateFlow<ExoPlayer?> = _player
    private val _position = MutableStateFlow(0L)
    val position: StateFlow<Long> = _position
    private val _playing = MutableStateFlow(false)
    val playing: StateFlow<Boolean> = _playing
    private val _audioStatus = MutableStateFlow<String?>(null)
    val audioStatus: StateFlow<String?> = _audioStatus

    @Volatile private var params: FrameParams = FrameParams()
    private var project = Project()
    private var itemsKey: List<Any> = emptyList()
    private var aspectKey: Any? = null
    private var audioKey: List<AudioSegment>? = null
    private var audioJob: Job? = null
    private var tickJob: Job? = null
    private var refreshJob: Job? = null
    private var mixFile: File? = null
    private var mixReady = false
    private val audioPlayer: ExoPlayer = ExoPlayer.Builder(context).build()

    private fun createVideoPlayer(p: Project) {
        _player.value?.release()
        val (w, h) = p.settings.previewSize(previewShortEdge)
        val exo = ExoPlayer.Builder(context).build()
        exo.setVideoEffects(listOf(DkCompositorEffect(w, h, FrameParamsProvider { params })))
        exo.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) { applySpeed() }
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                _playing.value = isPlaying
                if (isPlaying) startTicker() else { syncAudio(force = true); audioPlayer.pause() }
            }
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_ENDED) { _playing.value = false; audioPlayer.pause() }
            }
        })
        exo.volume = if (mixReady) 0f else 1f
        _player.value = exo
        itemsKey = emptyList()
    }

    private fun applySpeed() {
        val exo = _player.value ?: return
        val c = project.clips.getOrNull(exo.currentMediaItemIndex) ?: return
        exo.playbackParameters = PlaybackParameters(c.speed)
    }

    /** Call on every project change. Cheap when only parameters changed. */
    fun update(p: Project) {
        project = p
        val ak = p.settings.aspect to previewShortEdge
        if (ak != aspectKey || _player.value == null) {
            aspectKey = ak
            val pos = _position.value
            createVideoPlayer(p)
            rebuildItems(p, pos)
        } else {
            val key = p.clips.map { Triple(it.playUri, it.playClipStartMs(), it.playClipEndMs()) }
            if (key != itemsKey) rebuildItems(p, _position.value.coerceAtMost(p.durationMs))
        }
        updateParams()
        refreshPausedFrame()
        scheduleAudioMix(p)
    }

    private fun rebuildItems(p: Project, posMs: Long) {
        val exo = _player.value ?: return
        itemsKey = p.clips.map { Triple(it.playUri, it.playClipStartMs(), it.playClipEndMs()) }
        val items = p.clips.map { c ->
            MediaItem.Builder()
                .setUri(if (c.playUri.startsWith("/")) Uri.fromFile(File(c.playUri)) else Uri.parse(c.playUri))
                .setClippingConfiguration(MediaItem.ClippingConfiguration.Builder().setStartPositionMs(c.playClipStartMs()).setEndPositionMs(c.playClipEndMs()).build())
                .build()
        }
        if (items.isEmpty()) { exo.clearMediaItems(); return }
        val (idx, rel) = p.clipAt(posMs) ?: (0 to 0L)
        exo.setMediaItems(items, idx, (rel * p.clips[idx].speed).toLong())
        exo.prepare()
        applySpeed()
    }

    private fun updateParams() {
        val p = project
        val t = _position.value
        val (idx, rel) = p.clipAt(t) ?: run { params = FrameParams.BLACK; return }
        params = FrameParams.build(p, p.clips[idx], p.clipStartMs(idx), rel)
    }

    private fun refreshPausedFrame() {
        if (_playing.value) return
        refreshJob?.cancel()
        refreshJob = scope.launch {
            delay(60)
            val exo = _player.value ?: return@launch
            if (exo.mediaItemCount > 0 && !exo.isPlaying) exo.seekTo(exo.currentMediaItemIndex, exo.currentPosition)
        }
    }

    private fun timelineFromPlayer(): Long {
        val exo = _player.value ?: return _position.value
        if (project.clips.isEmpty()) return audioPlayer.currentPosition
        val idx = exo.currentMediaItemIndex.coerceIn(0, project.clips.lastIndex)
        val c = project.clips[idx]
        return project.clipStartMs(idx) + (exo.currentPosition / c.speed).toLong().coerceIn(0, c.durationMs)
    }

    private fun startTicker() {
        tickJob?.cancel()
        tickJob = scope.launch {
            var n = 0
            while (isActive && _playing.value) {
                _position.value = timelineFromPlayer()
                updateParams()
                if (++n % 30 == 0) syncAudio(force = false)
                delay(16)
            }
        }
    }

    private fun syncAudio(force: Boolean) {
        if (!mixReady) return
        val t = _position.value
        if (force || kotlin.math.abs(audioPlayer.currentPosition - t) > 90) audioPlayer.seekTo(t)
    }

    fun play() {
        val exo = _player.value ?: return
        if (project.clips.isEmpty()) return
        if (_position.value >= project.videoDurationMs - 30) seekTo(0)
        if (mixReady) { audioPlayer.seekTo(_position.value); audioPlayer.play() }
        exo.play()
    }

    fun pause() { _player.value?.pause(); audioPlayer.pause() }
    fun toggle() = if (_playing.value) pause() else play()

    fun seekTo(timelineMs: Long) {
        val t = timelineMs.coerceIn(0, maxOf(0, project.durationMs))
        _position.value = t
        val exo = _player.value
        val at = project.clipAt(t)
        if (exo != null && at != null && exo.mediaItemCount > 0) {
            val (idx, rel) = at
            exo.seekTo(idx, (rel * project.clips[idx].speed).toLong())
            applySpeed()
        }
        if (mixReady) audioPlayer.seekTo(t)
        updateParams()
    }

    private fun scheduleAudioMix(p: Project) {
        val segs = TimelineMixer.segments(p)
        if (segs == audioKey) return
        audioKey = segs
        audioJob?.cancel()
        if (segs.isEmpty()) {
            mixReady = false; audioPlayer.clearMediaItems(); _player.value?.volume = 0f; return
        }
        audioJob = scope.launch {
            delay(500)
            _audioStatus.value = "Mixing audio…"
            val f = File(context.cacheDir, "preview_mix_${System.nanoTime()}.wav")
            val ok = withContext(Dispatchers.IO) { runCatching { TimelineMixer.renderMixWav(context, p, f) }.getOrDefault(false) }
            _audioStatus.value = null
            if (!ok || !isActive) { f.delete(); return@launch }
            val old = mixFile
            mixFile = f
            audioPlayer.setMediaItem(MediaItem.fromUri(Uri.fromFile(f)))
            audioPlayer.prepare()
            audioPlayer.seekTo(_position.value)
            mixReady = true
            _player.value?.volume = 0f
            if (_playing.value) audioPlayer.play()
            old?.delete()
        }
    }

    fun release() {
        tickJob?.cancel(); audioJob?.cancel()
        _player.value?.release(); _player.value = null
        audioPlayer.release()
        mixFile?.delete()
    }
}
