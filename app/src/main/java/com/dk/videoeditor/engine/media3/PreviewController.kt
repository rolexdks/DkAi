package com.dk.videoeditor.engine.media3

import android.content.Context
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.exoplayer.SeekParameters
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
    private var mixFile: File? = null
    private var mixReady = false
    private val audioPlayer: ExoPlayer = ExoPlayer.Builder(context).build()
    /** Added music / voice-over / SFX tracks, playing live (instant, no pre-mix). */
    private val live = LiveAudioTracks(context)

    // ---- paused still preview (instant grading without re-seeking the decoder)
    private val stillSource = StillFrameSource(context, maxOf(720, previewShortEdge * 16 / 9))
    private val stillDispatcher = Dispatchers.IO.limitedParallelism(1)
    /** Frozen neighbour frames for cut transitions (prefetched, peeked on the GL thread). */
    val transitionFrames = TransitionFrameCache(context, maxOf(720, previewShortEdge * 16 / 9))
    private var trKey: List<com.dk.videoeditor.engine.opengl.FrameRef> = emptyList()
    private var trJob: Job? = null
    private var stillJob: Job? = null
    private val _still = MutableStateFlow<StillFrame?>(null)
    val still: StateFlow<StillFrame?> = _still
    private val _paramsFlow = MutableStateFlow(FrameParams())
    /** Current compositor params, emitted on every change (drives the paused GL preview). */
    val paramsFlow: StateFlow<FrameParams> = _paramsFlow
    private val _buffering = MutableStateFlow(false)
    /** Play was pressed but the video is still loading (shows a spinner instead of a fake "playing"). */
    val buffering: StateFlow<Boolean> = _buffering
    private var errorCount = 0
    private var lastError = 0L
    private val _scrubbing = MutableStateFlow(false)
    val scrubbing: StateFlow<Boolean> = _scrubbing
    /** True when the native ExoPlayer audio is used (no mix needed) - instant even for 50 min videos. */
    private var nativeAudio = true

    /** Live preview resolution; lowered automatically when this phone starts dropping frames. */
    private var shortEdge = previewShortEdge
    private var lastTune = 0L

    private fun onDroppedFrames(dropped: Int, elapsedMs: Long) {
        if (elapsedMs <= 0 || !_playing.value) return
        if (dropped * 1000f / elapsedMs < 4f) return // < 4 dropped frames per second is fine
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastTune < 4000) return
        val next = when { shortEdge > 720 -> 720; shortEdge > 540 -> 540; shortEdge > 400 -> 400; else -> return }
        lastTune = now
        shortEdge = next
        scope.launch {
            val wasPlaying = _playing.value
            aspectKey = null
            update(project)
            if (wasPlaying) play()
            val msg = "Preview tuned to ${next}p for smooth playback (export quality unchanged)"
            _audioStatus.value = msg
            delay(3000)
            if (_audioStatus.value == msg) _audioStatus.value = null
        }
    }

    private fun createVideoPlayer(p: Project) {
        _player.value?.release()
        val (w, h) = p.settings.previewSize(shortEdge)
        val exo = ExoPlayer.Builder(context).build()
        exo.setVideoEffects(listOf(DkCompositorEffect(w, h, FrameParamsProvider { params }) { transitionFrames.peek(it) }))
        exo.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) { applySpeed() }
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                _playing.value = isPlaying
                if (isPlaying) { live.tick(timelineFromPlayer(), true, forceSeek = true); startTicker() }
                else { syncAudio(force = true); audioPlayer.pause(); live.pause(); _position.value = timelineFromPlayer(); updateParams(); requestStill(0) }
            }
            override fun onPlaybackStateChanged(state: Int) {
                _buffering.value = state == Player.STATE_BUFFERING && exo.playWhenReady
                if (state == Player.STATE_ENDED) { _playing.value = false; audioPlayer.pause(); live.pause() }
            }
            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                // e.g. the phone ran out of video decoders: recover instead of a dead Play button
                _playing.value = false; _buffering.value = false
                audioPlayer.pause(); live.pause()
                recoverFromError(error)
            }
        })
        exo.addAnalyticsListener(object : androidx.media3.exoplayer.analytics.AnalyticsListener {
            override fun onDroppedVideoFrames(eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime, droppedFrames: Int, elapsedMs: Long) {
                onDroppedFrames(droppedFrames, elapsedMs)
            }
        })
        exo.volume = if (mixReady && !nativeAudio) 0f else nativeVolume()
        _player.value = exo
        itemsKey = emptyList()
    }

    private fun applySpeed() {
        val exo = _player.value ?: return
        val c = project.clips.getOrNull(exo.currentMediaItemIndex) ?: return
        exo.playbackParameters = PlaybackParameters(c.speed)
        if (nativeAudio) exo.volume = nativeVolume()
    }

    private fun nativeVolume(): Float {
        if (!nativeAudio) return 0f
        val exo = _player.value
        val c = project.clips.getOrNull(exo?.currentMediaItemIndex ?: 0) ?: return 1f
        return if (!c.hasAudio || c.audioExtracted) 0f else c.volume.coerceIn(0f, 1f)
    }

    /**
     * The DK audio mix is only needed for extra tracks / fades / FX / boosts. A plain video plays its
     * own audio straight from ExoPlayer, so long videos have sound immediately.
     */
    private fun needsMix(p: Project): Boolean =
        p.audio.any { it.volume > 0f && (it.voiceEnhance || it.audioFx != com.dk.videoeditor.model.AudioFx.NONE || it.volume > 1f) } ||
            p.clips.any { c ->
                c.hasAudio && !c.audioExtracted && !c.isPhoto && c.volume > 0f &&
                    (c.volume > 1f || c.fadeInMs > 0 || c.fadeOutMs > 0 || c.voiceEnhance || c.audioFx != com.dk.videoeditor.model.AudioFx.NONE || (c.reversed))
            }

    /** Call on every project change. Cheap when only parameters changed. */
    fun update(p: Project) {
        project = p
        val ak = p.settings.aspect to shortEdge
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
        requestStill()
        live.sync(p)
        scheduleAudioMix(p)
        prefetchTransitions(p)
    }

    private fun prefetchTransitions(p: Project) {
        val refs = FrameParams.transitionFrames(p)
        if (refs == trKey) return
        trKey = refs
        trJob?.cancel()
        if (refs.isEmpty()) return
        trJob = scope.launch(Dispatchers.IO) {
            refs.forEach { if (isActive) transitionFrames.load(it) }
            withContext(Dispatchers.Main) { _paramsFlow.value = params.copy() ; updateParams() }
        }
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
        params = FrameParams.buildAt(p, idx, rel)
        // the paused GL still is the only consumer; skip the flow while playing (less UI work)
        if (!_playing.value) _paramsFlow.value = params
    }

    /** Grabs the exact frame under the playhead for the paused GL preview. */
    private fun requestStill(delayMs: Long = 40) {
        if (_playing.value || _scrubbing.value) return
        val p = project
        val t = _position.value
        val (idx, rel) = p.clipAt(t) ?: run { _still.value = null; return }
        val c = p.clips[idx]
        val uri = c.playUri
        val srcMs = c.playClipStartMs() + (rel * c.speed).toLong()
        val cur = _still.value
        if (cur != null && cur.uri == uri && cur.srcMs == srcMs) {
            if (cur.timelineMs != t) _still.value = StillFrame(cur.bitmap, uri, srcMs, t)
            return
        }
        stillJob?.cancel()
        stillJob = scope.launch {
            delay(delayMs)
            val f = withContext(stillDispatcher) { runCatching { stillSource.grab(uri, srcMs, t, c.width, c.height) }.getOrNull() }
            if (isActive && f != null && !_playing.value && _position.value == t) _still.value = f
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
                val now = timelineFromPlayer()
                _position.value = now
                updateParams()
                live.tick(now, true)
                if (++n % 60 == 0) syncAudio(force = false)
                delay(16)
            }
        }
    }

    private fun syncAudio(force: Boolean) {
        if (!mixReady || nativeAudio) return
        val t = _position.value
        // only correct real drift; seeking on tiny drifts made the sound stutter
        if (force || kotlin.math.abs(audioPlayer.currentPosition - t) > 250) audioPlayer.seekTo(t)
    }

    private fun recoverFromError(error: androidx.media3.common.PlaybackException) {
        val now = android.os.SystemClock.elapsedRealtime()
        errorCount = if (now - lastError < 10_000) errorCount + 1 else 1
        lastError = now
        scope.launch {
            val msg = if (errorCount >= 2 && shortEdge > 400) {
                shortEdge = when { shortEdge > 720 -> 720; shortEdge > 540 -> 540; else -> 400 }
                "Video decoder was busy - preview lowered to ${shortEdge}p. Tip: Optimize the clip for smooth editing."
            } else "Video decoder restarted"
            aspectKey = null
            update(project)
            _audioStatus.value = msg
            delay(3500)
            if (_audioStatus.value == msg) _audioStatus.value = null
        }
    }

    fun play() {
        val exo = _player.value ?: return
        if (project.clips.isEmpty()) return
        // a player that hit an error / was never prepared would ignore play(): prepare it again
        if (exo.playbackState == Player.STATE_IDLE) {
            if (exo.mediaItemCount == 0) rebuildItems(project, _position.value) else exo.prepare()
        }
        if (_scrubbing.value) endScrub()
        if (_position.value >= project.videoDurationMs - 30) seekTo(0)
        _scrubbing.value = false
        if (mixReady && !nativeAudio) { audioPlayer.seekTo(_position.value); audioPlayer.play() }
        exo.play()
    }

    fun pause() { _player.value?.pause(); audioPlayer.pause(); live.pause(); _buffering.value = false }
    fun toggle() = if (_playing.value) pause() else play()

    private var scrubTarget = -1L
    private var scrubJob: Job? = null

    /**
     * Seek while the finger drags the timeline. The playhead / timeline move instantly with the finger;
     * the actual video seek is coalesced (max ~25 per second, nearest keyframe) so the drag never
     * queues up seeks and stutters, even on long 4K videos.
     */
    fun scrubTo(timelineMs: Long) {
        if (!_scrubbing.value) {
            _scrubbing.value = true
            _player.value?.setSeekParameters(SeekParameters.CLOSEST_SYNC)
        }
        val t = timelineMs.coerceIn(0, maxOf(0, project.durationMs))
        _position.value = t
        scrubTarget = t
        if (scrubJob?.isActive == true) return
        scrubJob = scope.launch {
            var last = -1L
            while (isActive && _scrubbing.value) {
                val target = scrubTarget
                if (target != last) {
                    last = target
                    seekPlayerOnly(target)
                    delay(40)
                } else break
            }
        }
    }

    private fun seekPlayerOnly(t: Long) {
        val exo = _player.value
        val at = project.clipAt(t)
        if (exo != null && at != null && exo.mediaItemCount > 0) {
            val (idx, rel) = at
            exo.seekTo(idx, (rel * project.clips[idx].speed).toLong())
        }
        updateParams()
    }

    /** Finger lifted: land exactly on the frame. */
    fun endScrub() {
        if (!_scrubbing.value) return
        _scrubbing.value = false
        scrubJob?.cancel()
        _player.value?.setSeekParameters(SeekParameters.EXACT)
        seekTo(_position.value)
    }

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
        if (mixReady && !nativeAudio) audioPlayer.seekTo(t)
        live.tick(t, _playing.value, forceSeek = true)
        updateParams()
        requestStill()
    }

    private fun scheduleAudioMix(p: Project) {
        val native = !needsMix(p)
        val segs = TimelineMixer.segments(p)
        if (segs == audioKey && native == nativeAudio) return
        audioKey = segs
        audioJob?.cancel()
        if (native || segs.isEmpty()) {
            nativeAudio = true
            mixReady = false; audioPlayer.pause(); audioPlayer.clearMediaItems(); _audioStatus.value = null
            live.muted = false
            _player.value?.volume = nativeVolume()
            return
        }
        audioJob = scope.launch {
            delay(500)
            _audioStatus.value = "Preparing audio effects… (tracks already play live)"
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
            nativeAudio = false
            live.muted = true // the DK mix already contains the tracks (with their effects)
            _player.value?.volume = 0f
            if (_playing.value) audioPlayer.play()
            old?.delete()
        }
    }

    fun release() {
        tickJob?.cancel(); audioJob?.cancel()
        _player.value?.release(); _player.value = null
        audioPlayer.release()
        live.release()
        mixFile?.delete()
        stillJob?.cancel()
        runCatching { stillSource.release() }
        trJob?.cancel()
        runCatching { transitionFrames.release() }
    }
}
