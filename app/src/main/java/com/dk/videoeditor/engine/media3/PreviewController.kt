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
import com.dk.videoeditor.engine.opengl.FrameRef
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
 *  - Cut transitions never freeze the picture: the video renderer is pre-warmed (a second decoder
 *    starts the next clip early), every shader is compiled when the pipeline starts, the first second
 *    of each incoming clip is decoded ahead into [transitionFrames], and if the decoder still needs a
 *    moment at the cut the master clock keeps running and the cut is drawn from those frames ([bridge]).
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
    private val audioPlayer: ExoPlayer = AudioOnlyPlayer.create(context) // pre-mixed sound: no video decoder needed
    /** Added music / voice-over / SFX tracks, playing live (instant, no pre-mix). */
    private val live = LiveAudioTracks(context)

    // ---- paused still preview (instant grading without re-seeking the decoder)
    private var stillSource = StillFrameSource(context, stillEdge(previewShortEdge))
    private val stillDispatcher = Dispatchers.IO.limitedParallelism(1)
    /** Frozen neighbour frames for cut transitions (prefetched, peeked on the GL thread). */
    val transitionFrames = TransitionFrameCache(context, maxOf(720, previewShortEdge * 16 / 9), seqEdge = 640, budgetBytes = 128L shl 20)
    private var trKey: List<com.dk.videoeditor.engine.opengl.FrameRef> = emptyList()
    private var trJob: Job? = null
    private var stillJob: Job? = null
    private val _still = MutableStateFlow<StillFrame?>(null)
    val still: StateFlow<StillFrame?> = _still
    private val _paramsFlow = MutableStateFlow(FrameParams())
    /** Current compositor params, emitted on every change (drives the paused GL preview). */
    val paramsFlow: StateFlow<FrameParams> = _paramsFlow
    /**
     * Frame drawn over the video while the decoder catches up at a transition cut (null = the live
     * video is shown). The clock, the transition animation, effects and audio keep running meanwhile.
     */
    private val _bridge = MutableStateFlow<BridgeFrame?>(null)
    val bridge: StateFlow<BridgeFrame?> = _bridge
    /** Playing close to a transition cut: the bridge view is created early so it is ready (GL + shaders). */
    private val _bridgeArmed = MutableStateFlow(false)
    val bridgeArmed: StateFlow<Boolean> = _bridgeArmed
    private val _buffering = MutableStateFlow(false)
    /** Play was pressed but the video is still loading (shows a spinner instead of a fake "playing"). */
    val buffering: StateFlow<Boolean> = _buffering
    private var errorCount = 0
    private var lastError = 0L
    private val _problem = MutableStateFlow<String?>(null)
    /** Why the video is not playing right now (shown in red under the preview), null when all is fine. */
    val problem: StateFlow<String?> = _problem
    /** The user pressed Play (the timeline clock runs even when the video decoder is still loading / failed). */
    @Volatile private var wantPlay = false
    /** The live GPU effects pipeline failed repeatedly on this phone: play the plain video instead. */
    private var effectsOff = false
    /** This video can't be decoded by the preview at all: audio + timeline still play on the clock. */
    private var videoBroken = false
    private val _scrubbing = MutableStateFlow(false)
    val scrubbing: StateFlow<Boolean> = _scrubbing
    /** True when the native ExoPlayer audio is used (no mix needed) - instant even for 50 min videos. */
    private var nativeAudio = true

    /** Live preview resolution; lowered automatically when this phone starts dropping frames. */
    private var shortEdge = previewShortEdge
    private var lastTune = 0L
    /** The user picked a preview quality: never change it automatically (only suggest). */
    private var userQuality = false

    /** Paused-preview frame size follows the preview quality (so Low / Ultra really look different). */
    // Paused frame is always full HD (sharp, like the cards), whatever the live quality is.
    private fun stillEdge(@Suppress("UNUSED_PARAMETER") edge: Int) = 1920

    /** Held "before" button: shows the video without filter / grade / LUT / effects (live and paused). */
    var compareOriginal = false
        set(v) { if (field == v) return; field = v; updateParams(); _paramsFlow.value = params }

    /** Current live preview size (short edge in px). */
    val previewEdge: Int get() = shortEdge

    /**
     * Preview quality chosen by the user (Low 360p … Ultra 1080p). Only the editing preview changes;
     * export always renders from the original files at the export quality.
     */
    fun setPreviewEdge(edge: Int, byUser: Boolean = true) {
        userQuality = byUser
        if (edge == shortEdge) return
        shortEdge = edge
        val wasPlaying = wantPlay
        if (wasPlaying) pause()
        runCatching { stillSource.release() }
        stillSource = StillFrameSource(context, stillEdge(edge))
        _still.value = null
        aspectKey = null
        update(project)
        if (wasPlaying) play()
    }

    private fun onDroppedFrames(dropped: Int, elapsedMs: Long) {
        if (elapsedMs <= 0 || !_playing.value) return
        // a transition draws 3 passes for a moment: a short dip there must not restart the player at a lower quality
        if (params.transition != null || nearCut(_position.value)) return
        if (dropped * 1000f / elapsedMs < 4f) return // < 4 dropped frames per second is fine
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastTune < 4000) return
        if (userQuality) {
            lastTune = now
            if (shortEdge > 144) _audioStatus.value = "Frames are dropping at ${shortEdge}p - choose a lower Preview quality for smoother playback"
            scope.launch { delay(4000); if (_audioStatus.value?.startsWith("Frames are dropping") == true) _audioStatus.value = null }
            return
        }
        // never below 540p automatically: lower looks blurry on a phone screen (the user can still pick Low)
        val next = when { shortEdge > 720 -> 720; shortEdge > 540 -> 540; else -> return }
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
        // local files: start again quickly after a short wait at a cut (default waits for 5 s of data)
        val load = androidx.media3.exoplayer.DefaultLoadControl.Builder()
            .setBufferDurationsMs(15_000, 30_000, 250, 400)
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()
        // NO pre-warming (second decoder): in this Media3 version a seek while it is active (the transition
        // bridge seeks at every cut) can leave the screen Surface with the disabled secondary renderer, so
        // the picture froze on the last frame while the position and the sound ran on (fixed upstream only
        // in 1.11.2). The cut is covered by the bridge from pre-decoded frames instead.
        val renderers = androidx.media3.exoplayer.DefaultRenderersFactory(context)
            .experimentalSetEnableMediaCodecVideoRendererPrewarming(false)
        val exo = ExoPlayer.Builder(context, renderers).setLoadControl(load).build()
        if (!effectsOff) exo.setVideoEffects(listOf(DkCompositorEffect(w, h, FrameParamsProvider { params }) { transitionFrames.peek(it) }))
        exo.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) { applySpeed() }
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                // the timeline clock (ticker) drives play state; the video only follows it
                if (isPlaying) { _problem.value = null; errorCount = 0 }
            }
            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                // recover instead of a dead Play button (and say why)
                recoverFromError(error)
            }
        })
        exo.addAnalyticsListener(object : androidx.media3.exoplayer.analytics.AnalyticsListener {
            override fun onDroppedVideoFrames(eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime, droppedFrames: Int, elapsedMs: Long) {
                onDroppedFrames(droppedFrames, elapsedMs)
            }
        })
        // ground truth for "the picture moves": called for every frame actually released to the screen
        com.dk.videoeditor.engine.opengl.PreviewFrameClock.videoFramesShown = 0
        exo.setVideoFrameMetadataListener { _, _, _, _ ->
            com.dk.videoeditor.engine.opengl.PreviewFrameClock.videoFramesShown++
            com.dk.videoeditor.engine.opengl.PreviewFrameClock.lastShownAt = android.os.SystemClock.elapsedRealtime()
        }
        playerCreatedAt = android.os.SystemClock.elapsedRealtime()
        com.dk.videoeditor.engine.opengl.PreviewFrameClock.lastVideoFrameAt = playerCreatedAt
        com.dk.videoeditor.engine.opengl.PreviewFrameClock.lastShownAt = playerCreatedAt
        exo.volume = if (mixReady && !nativeAudio) 0f else nativeVolume()
        _player.value = exo
        itemsKey = emptyList()
    }

    /** A player error happened with the pre-warming decoder on: this session plays without it. */
    private var prewarmOff = false
    @Volatile private var playerCreatedAt = 0L
    private var lastPicFix = 0L
    private var picFixes = 0

    private fun applySpeed() {
        val exo = _player.value ?: return
        val c = project.clips.getOrNull(firstClipOf(exo.currentMediaItemIndex)) ?: return
        exo.playbackParameters = PlaybackParameters(c.speed)
        if (nativeAudio) exo.volume = nativeVolume()
    }

    private fun nativeVolume(): Float {
        if (!nativeAudio) return 0f
        val exo = _player.value
        val c = project.clips.getOrNull(firstClipOf(exo?.currentMediaItemIndex ?: 0)) ?: return 1f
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
            if (key != itemsKey || groupsOf(p) != groups) {
                // new / replaced clips (e.g. the optimized copy is ready): give the video a fresh chance
                videoBroken = false; errorCount = 0
                if (autoEffectsOff) { autoEffectsOff = false; effectsOff = false; createVideoPlayer(p) }
                rebuildItems(p, _position.value.coerceAtMost(p.durationMs))
            }
        }
        updateParams()
        requestStill()
        live.sync(p)
        scheduleAudioMix(p)
        prefetchTransitions(p)
        // every transition / effect shader of the project is compiled ahead (never at the cut frame)
        com.dk.videoeditor.engine.opengl.ShaderWarmup.set(com.dk.videoeditor.engine.opengl.ShaderWarmup.from(p))
    }

    /**
     * Keeps the frames of the next transitions decoded ahead of the playhead: the end frames and the
     * moving frames of the other clip. Runs on its own background thread and only ever fills the cache;
     * the GL thread just peeks (a frame that is not ready yet falls back to the end frame, never waits).
     */
    private fun prefetchTransitions(p: Project) {
        val refs = FrameParams.transitionFrames(p, moving = false)
        if (refs == trKey && trJob?.isActive == true) return
        trKey = refs
        trJob?.cancel()
        if (refs.isEmpty()) return
        trJob = scope.launch(trDispatcher) {
            var lastAt = -1L
            // frames that could not be decoded are not retried endlessly (each try opens a codec)
            val tries = HashMap<String, Int>()
            while (isActive) {
                try {
                    val want = transitionFrames.affordable((liveBridgeFrames() + nearTransitionFrames(project, _position.value)).distinctBy { it.key }.filter { (tries[it.key] ?: 0) < 2 })
                    val next = want.firstOrNull { !transitionFrames.has(it) }
                    if (next == null) { delay(if (liveBridgeUntil >= 0) 30 else 250); continue }
                    // every missing frame of this file around [next] in one sequential decode pass, the end
                    // frames included (the in-point of B + its head + the bridge after it, or the tail of A).
                    // One exact grab per end frame first was slow: decoding from the keyframe for each one
                    // delayed the bridge frames past the cut.
                    val run = want.filter { it.uri == next.uri && kotlin.math.abs(it.srcMs - next.srcMs) <= RUN_SPAN_MS && !transitionFrames.has(it) }
                    val job = coroutineContext[kotlinx.coroutines.Job]
                    transitionFrames.loadRun(run) { job?.isActive == false }
                    if (!isActive) break
                    var missed = 0
                    for (r in run) if (!transitionFrames.has(r)) { tries[r.key] = (tries[r.key] ?: 0) + 1; missed++ }
                    if (tries.size > 4000) tries.clear()
                    val pos = _position.value
                    // paused on a transition: redraw it with the new frame
                    if (!_playing.value && pos != lastAt) {
                        lastAt = pos
                        withContext(Dispatchers.Main) { _paramsFlow.value = params.copy(); updateParams() }
                    }
                    // while playing, leave the video decoder room (small pauses between decodes)
                    if (_playing.value) delay(12)
                    if (missed > 0) delay(150)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    // never let a bad file / out of memory here close the app: wait, free memory, go on
                    com.dk.videoeditor.crash.CrashLog.note(context, "transition prefetch", e)
                    if (e is OutOfMemoryError) transitionFrames.trim()
                    delay(1000)
                }
            }
        }
    }

    /** While a cut is bridged: decode the clip's frames up to here (timeline ms), -1 = not bridging. */
    @Volatile private var liveBridgeUntil = -1L

    /** Frames from the clock to [liveBridgeUntil] while bridging (the bridge keeps going until the video takes over). */
    private fun liveBridgeFrames(): List<FrameRef> {
        val until = liveBridgeUntil
        if (until < 0) return emptyList()
        val p = project
        val t = _position.value
        val (idx, rel) = p.clipAt(t) ?: return emptyList()
        val c = p.clips[idx]
        if (c.isPhoto) return emptyList()
        val end = minOf(until - p.clipStartMs(idx), c.durationMs - 1)
        val out = ArrayList<FrameRef>()
        // on the bridge grid (fine near the cut, every 2nd frame after) so the bridge finds them
        var r = 0L
        val step2 = FrameParams.TR_STEP_MS * 2
        while (r <= end) {
            if (r >= rel - FrameParams.TR_STEP_MS) out += clipFrameRef(p, idx, r)
            r += if (r < BRIDGE_FINE_MS) FrameParams.TR_STEP_MS else step2
        }
        return out
    }

    /** The video player waits (paused) ahead of the clock while a cut is bridged. */
    @Volatile private var bridgeHold = false

    private val trDispatcher = Dispatchers.IO.limitedParallelism(1)

    /** End frames + moving frames of the transitions around / after [posMs], nearest first. */
    private fun nearTransitionFrames(p: Project, posMs: Long): List<FrameRef> {
        val cuts = ArrayList<Int>()
        for (i in 0 until p.clips.size - 1) {
            val d = FrameParams.transitionLength(p, i)
            if (d == 0L) continue
            val cut = p.clipStartMs(i + 1)
            if (cut + d / 2 >= posMs) cuts += i
            if (cuts.size >= 2) break
        }
        if (cuts.isEmpty()) return emptyList()
        val out = ArrayList<FrameRef>()
        val ends = FrameParams.transitionFrames(p, moving = false)
        for (i in cuts) {
            val a = p.clips[i]; val b = p.clips[i + 1]
            ends.filter { it.uri == b.playUri || it.uri == a.playUri }.let { out += it }
        }
        // the first part of the incoming clip, so the cut can be drawn while its decoder starts
        out += bridgeFrames(p, cuts.first())
        for (i in cuts) out += FrameParams.movingFrames(p, i)
        for (i in cuts.drop(1)) out += bridgeFrames(p, i)
        return out.distinctBy { it.key }
    }

    /** How long after the cut after clip [i] the bridge may draw from decoded frames. */
    private fun bridgeMs(p: Project, i: Int): Long {
        val d = FrameParams.transitionLength(p, i)
        if (d == 0L) return 0
        val b = p.clips.getOrNull(i + 1) ?: return 0
        return minOf(maxOf(d / 2, 300L) + BRIDGE_EXTRA_MS, b.durationMs)
    }

    /** Frame of clip [idx] at [relMs] (timeline ms inside the clip), quantised like the transition frames. */
    private fun clipFrameRef(p: Project, idx: Int, relMs: Long): FrameRef {
        val c = p.clips[idx]
        val src = c.playClipStartMs() + ((relMs * c.speed).toLong() / FrameParams.TR_STEP_MS * FrameParams.TR_STEP_MS)
        return FrameRef(c.playUri, src.coerceAtMost(maxOf(c.playClipStartMs(), c.playClipEndMs() - 40)), c.width, c.height, seq = src != c.playClipStartMs())
    }

    /** Visible frames of the clip after cut [i], from its in-point over the bridge window. */
    private fun bridgeFrames(p: Project, i: Int): List<FrameRef> {
        val b = p.clips.getOrNull(i + 1) ?: return emptyList()
        if (b.isPhoto) return emptyList()
        val n = bridgeMs(p, i)
        val out = ArrayList<FrameRef>()
        var t = 0L
        // every frame for the first part, then every 2nd (the bridge may need to run a few seconds)
        while (t <= n) { out += clipFrameRef(p, i + 1, t); t += if (t < BRIDGE_FINE_MS) FrameParams.TR_STEP_MS else FrameParams.TR_STEP_MS * 2 }
        return out
    }

    /** Clip index when [t] is inside the bridge window right after a transition cut, else -1. */
    private fun bridgeClipAt(t: Long): Int {
        val (idx, rel) = project.clipAt(t) ?: return -1
        if (idx == 0 || project.clips[idx].isPhoto) return -1
        return if (rel <= bridgeMs(project, idx - 1)) idx else -1
    }

    /** Playing towards a transition cut (or just after it): keep the bridge view ready. */
    private fun nearTransitionCut(t: Long): Boolean {
        val (idx, rel) = project.clipAt(t) ?: return false
        if (bridgeClipAt(t) >= 0) return true
        if (idx >= project.clips.lastIndex || FrameParams.transitionLength(project, idx) == 0L) return false
        return project.clips[idx].durationMs - rel < 2500
    }

    /** Newest decoded frame of the bridge window at or before [t] (falls back to the clip's first frame). */
    private fun bridgeBitmap(t: Long): android.graphics.Bitmap? {
        val (idx, rel) = project.clipAt(t) ?: return null
        var r = rel
        // never an old frame: a picture that stands still while the sound runs on looks like a freeze
        while (r >= 0 && r >= rel - BRIDGE_STALE_MS) {
            transitionFrames.peek(clipFrameRef(project, idx, r))?.takeIf { !it.isRecycled }?.let { return it }
            r -= FrameParams.TR_STEP_MS
        }
        return null
    }

    /**
     * Player items. Clips that simply continue each other in the same file (a video split in two, with or
     * without a transition on the cut) are ONE player item: at the cut the decoder just keeps going. As
     * separate items the decoder had to start again from the keyframe before the cut; meanwhile the
     * player's clock (and the sound) ran on, every new frame was already late and dropped, and the picture
     * stood on the last frame of the first clip while the sound played on.
     */
    private var groups: List<IntRange> = emptyList()
    private var groupOfClip = IntArray(0)

    private fun continues(a: com.dk.videoeditor.model.VideoClip, b: com.dk.videoeditor.model.VideoClip): Boolean =
        !a.isPhoto && !b.isPhoto && a.playUri == b.playUri && a.speed == b.speed && a.reversed == b.reversed &&
            a.volume == b.volume && a.hasAudio == b.hasAudio && a.audioExtracted == b.audioExtracted &&
            kotlin.math.abs(b.playClipStartMs() - a.playClipEndMs()) <= 2

    private fun buildGroups(p: Project) {
        val g = groupsOf(p)
        groups = g
        groupOfClip = IntArray(p.clips.size).also { a -> g.forEachIndexed { gi, r -> r.forEach { a[it] = gi } } }
    }

    private fun groupsOf(p: Project): List<IntRange> {
        val g = ArrayList<IntRange>()
        var start = 0
        for (i in 1..p.clips.size) {
            if (i == p.clips.size || !continues(p.clips[i - 1], p.clips[i])) { g += start until i; start = i }
        }
        return if (p.clips.isEmpty()) emptyList() else g
    }

    /** Player item + position in it for clip [idx] at [rel] ms of timeline inside the clip. */
    private fun playerTarget(idx: Int, rel: Long): Pair<Int, Long> {
        val c = project.clips[idx]
        val gi = groupOfClip.getOrElse(idx) { idx }
        val first = groups.getOrNull(gi)?.first ?: idx
        val off = c.playClipStartMs() - project.clips[first].playClipStartMs()
        return gi to (off + (rel * c.speed).toLong())
    }

    private fun seekExo(exo: ExoPlayer, idx: Int, rel: Long) {
        val (item, pos) = playerTarget(idx, rel)
        exo.seekTo(item, pos)
    }

    /** First clip of the player item [item]. */
    private fun firstClipOf(item: Int): Int = groups.getOrNull(item)?.first ?: item

    /** The clip the player is in right now (timeline clip index). */
    private fun playerClip(exo: ExoPlayer): Int {
        val r = groups.getOrNull(exo.currentMediaItemIndex) ?: return exo.currentMediaItemIndex.coerceIn(0, maxOf(0, project.clips.lastIndex))
        val src = project.clips[r.first].playClipStartMs() + exo.currentPosition
        for (i in r) if (src < project.clips[i].playClipEndMs()) return i
        return r.last
    }

    /** Length (player ms) of the player item [item]. */
    private fun itemLenMs(item: Int): Long {
        val r = groups.getOrNull(item) ?: return 0L
        return project.clips[r.last].playClipEndMs() - project.clips[r.first].playClipStartMs()
    }

    private fun rebuildItems(p: Project, posMs: Long) {
        val exo = _player.value ?: return
        itemsKey = p.clips.map { Triple(it.playUri, it.playClipStartMs(), it.playClipEndMs()) }
        buildGroups(p)
        val items = groups.map { r ->
            val c = p.clips[r.first]
            MediaItem.Builder()
                .setUri(if (c.playUri.startsWith("/")) Uri.fromFile(File(c.playUri)) else Uri.parse(c.playUri))
                .setClippingConfiguration(MediaItem.ClippingConfiguration.Builder().setStartPositionMs(c.playClipStartMs()).setEndPositionMs(p.clips[r.last].playClipEndMs()).build())
                .build()
        }
        if (items.isEmpty()) { exo.clearMediaItems(); return }
        val (idx, rel) = p.clipAt(posMs) ?: (0 to 0L)
        val (item, pos) = playerTarget(idx, rel)
        exo.setMediaItems(items, item, pos)
        exo.prepare()
        applySpeed()
    }

    private fun updateParams() {
        val p = project
        val t = _position.value
        val (idx, rel) = p.clipAt(t) ?: run { params = FrameParams.BLACK; return }
        params = FrameParams.buildAt(p, idx, rel).let { if (compareOriginal) it.original() else it }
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
            // the light editing copy (proxy) is 540/720p: replace the paused frame with the sharp original
            if (isActive && uri != c.uri && !c.reversed && !c.isPhoto) {
                val hd = withContext(stillDispatcher) { runCatching { stillSource.grab(c.uri, srcMs, t, c.width, c.height) }.getOrNull() }
                if (isActive && hd != null && !_playing.value && _position.value == t) _still.value = StillFrame(hd.bitmap, uri, srcMs, t)
                else hd?.bitmap?.recycle()
            }
        }
    }

    private fun timelineFromPlayer(): Long {
        val exo = _player.value ?: return _position.value
        if (project.clips.isEmpty() || exo.mediaItemCount == 0) return _position.value
        val idx = playerClip(exo)
        val c = project.clips[idx]
        val (_, at0) = playerTarget(idx, 0)
        return project.clipStartMs(idx) + ((exo.currentPosition - at0) / c.speed).toLong().coerceIn(0, c.durationMs)
    }

    /**
     * Timeline clock. While the video plays its position is the clock (perfect lip-sync).
     * Where there is no video (audio-only project, music after the last clip) or the video can't be
     * decoded, a wall clock runs instead, so added audio ALWAYS plays when Play is pressed.
     * While the video is still loading / seeking, audio waits for it (no drift) and a spinner shows.
     */
    private fun startTicker() {
        tickJob?.cancel()
        tickJob = scope.launch {
            var last = android.os.SystemClock.elapsedRealtime()
            var holdSince = 0L
            var n = 0
            var audioOn = false
            // stall watchdog ("Smooth playback" setting): a frozen decoder at a cut / transition is fixed
            // step by step - re-seek, fast keyframe seek, new player, plain video without live effects
            var lastPlayerPos = -1L; var posSince = last
            var stallStart = 0L; var level = 0; var lastFix = 0L
            val playStart = last
            val autoFix = PlaybackPrefs.autoFix(context)
            // continuous master clock at transition cuts (see [bridge])
            // While bridging, the video player is sent AHEAD of the clock (paused there) by about the time a
            // seek takes on this phone, and started exactly when the clock reaches that point. Seeking to the
            // clock itself never works: the seek takes as long as the stall, so the video was behind again,
            // froze and then jumped.
            var bridgeSince = 0L; var bridgeTarget = -1L; var bridgeSeekAt = 0L; var bridgeEndAt = 0L
            // the player was sent to the next keyframe (fast seek, no decoding from the previous one);
            // where it landed is only known once it is ready
            var syncSeek = false
            var seekLead = 900L
            fun endBridge(resume: Boolean = true) {
                if (_bridge.value != null) _bridge.value = null
                if (bridgeSince != 0L) bridgeEndAt = android.os.SystemClock.elapsedRealtime()
                bridgeSince = 0L; bridgeTarget = -1L; bridgeHold = false; syncSeek = false; liveBridgeUntil = -1L
                runCatching { _player.value?.setSeekParameters(SeekParameters.EXACT) }
                if (resume) _player.value?.let { if (!it.playWhenReady) it.play() }
            }
            /** The decoder is not showing frame [t] yet: keep the clock going and draw the cut ourselves. */
            fun tryBridge(now: Long, t: Long): Boolean {
                if (bridgeSince == 0L && bridgeClipAt(t) < 0) return false
                if (bridgeSince != 0L && now - bridgeSince > BRIDGE_MAX_MS) return false
                val bmp = bridgeBitmap(t) ?: return false
                if (bridgeSince == 0L) bridgeSince = now
                // ask for the next frames in chunks (each decode pass starts at a keyframe: few long passes, not many short ones)
                if (liveBridgeUntil < t + LIVE_BRIDGE_AHEAD_MS) liveBridgeUntil = maxOf(t + LIVE_BRIDGE_CHUNK_MS, bridgeTarget + 200)
                _bridge.value = BridgeFrame(bmp, params, t)
                return true
            }
            /** Sends the (paused) player [seekLead] ahead of the clock [clockT]. */
            fun seekAhead(now: Long, clockT: Long, exactOnly: Boolean = false) {
                val exo = _player.value ?: return
                val (idx, rel) = project.clipAt(clockT) ?: return
                val room = project.clips[idx].durationMs - rel - 80
                val lead = seekLead.coerceAtMost(maxOf(0L, room))
                bridgeTarget = clockT + lead; bridgeSeekAt = now; bridgeHold = true
                // first try: the next keyframe after the target. It is ready almost at once (an exact seek in
                // the middle of a long GOP decodes seconds of video first, the cut stood still meanwhile);
                // the bridge keeps drawing decoded frames until the clock gets there.
                syncSeek = !exactOnly
                liveBridgeUntil = maxOf(liveBridgeUntil, bridgeTarget + 200)
                runCatching { exo.pause(); seekPlayerTo(bridgeTarget, sync = syncSeek) }
            }
            com.dk.videoeditor.engine.opengl.PreviewFrameClock.lastFrameAt = last
            fun escalate(now: Long, t: Long) {
                val stalled = now - stallStart
                val maxLevel = if (autoFix) 4 else 2
                if (level >= maxLevel || now - lastFix < 700) return
                val need = when (level) { 0 -> 700L; 1 -> 2000L; 2 -> 3500L; else -> 5500L }
                if (stalled < need) return
                lastFix = now; level++
                when (level) {
                    1 -> nudgeVideo(t + 40, fast = false)
                    2 -> { nudgeVideo(t + 250, fast = true); if (autoFix) _audioStatus.value = FIXING }
                    3 -> hardRestart(t)
                    4 -> {
                        if (!effectsOff) {
                            effectsOff = true; autoEffectsOff = true
                            _problem.value = "Video kept freezing here, so the live effects preview is paused for smooth playback. Export still applies every effect."
                        }
                        hardRestart(t + 300)
                        project.clipAt(t)?.let { onClipStalls?.invoke(project.clips[it.first]) }
                    }
                }
                posSince = now; lastPlayerPos = -1L
                com.dk.videoeditor.engine.opengl.PreviewFrameClock.lastFrameAt = now
            }
            while (isActive && wantPlay) {
                val now = android.os.SystemClock.elapsedRealtime()
                val dt = (now - last).coerceIn(0, 200)
                last = now
                val exo = _player.value
                var t = _position.value
                val inVideo = project.clips.isNotEmpty() && !videoBroken && exo != null && t < project.videoDurationMs - 25
                var run = true
                if (inVideo && exo != null && bridgeSince != 0L) {
                    // ---- bridging a transition cut: the clock runs on wall time, the cut is drawn from decoded frames
                    val clockT = t + dt
                    holdSince = 0; _buffering.value = false
                    val pPos = timelineFromPlayer()
                    val raw = exo.currentMediaItemIndex * 1_000_000_000L + exo.currentPosition
                    if (raw != lastPlayerPos) { lastPlayerPos = raw; posSince = now }
                    t = clockT
                    when {
                        // the decoder caught up by itself (short hiccup): live video again
                        // (only when it plays the clip the clock is in: a player still counting past the end of
                        // the previous clip reads as "at the cut" and would pull the clock back every frame)
                        bridgeTarget < 0 && exo.isPlaying && now - posSince < 60 && playerClip(exo) == project.clipAt(clockT)?.first &&
                            pPos >= clockT - BRIDGE_CATCH_UP_MS -> {
                            t = maxOf(pPos, clockT - BRIDGE_CATCH_UP_MS); endBridge()
                        }
                        // still stuck / behind after a short grace: send the video ahead and wait for the clock there
                        bridgeTarget < 0 && now - bridgeSince > BRIDGE_GRACE_MS -> { seekAhead(now, clockT); if (!tryBridge(now, t)) { t = _position.value; run = false } }
                        // keyframe seek done: wait for the clock at the frame where the player really is
                        bridgeTarget >= 0 && syncSeek && now - bridgeSeekAt > 30 && exo.playbackState == Player.STATE_READY -> {
                            syncSeek = false
                            val landed = timelineFromPlayer()
                            val want = project.clipAt(bridgeTarget)
                            val clipEnd = want?.let { project.clipStartMs(it.first) + project.clips[it.first].durationMs } ?: 0L
                            if (want == null || playerClip(exo) != want.first || landed < bridgeTarget - 60 ||
                                landed - clockT > BRIDGE_SYNC_MAX_MS || landed > clipEnd - 150) {
                                // no keyframe close enough ahead: the exact seek it is
                                seekAhead(now, clockT, exactOnly = true)
                            } else {
                                bridgeTarget = landed
                                liveBridgeUntil = maxOf(liveBridgeUntil, landed + 200)
                            }
                            if (!tryBridge(now, t)) { t = _position.value; run = false; _buffering.value = true }
                        }
                        // the video is ready at the target and the clock got there: start it exactly in step
                        bridgeTarget >= 0 && !syncSeek && now - bridgeSeekAt > 30 && exo.playbackState == Player.STATE_READY && clockT >= bridgeTarget - 8 -> {
                            val took = now - bridgeSeekAt
                            if (clockT - bridgeTarget > 250) {
                                // the seek took longer than planned: once more, further ahead
                                seekLead = (took * 5 / 4 + 120).coerceIn(BRIDGE_MIN_LEAD_MS, BRIDGE_MAX_LEAD_MS)
                                seekAhead(now, clockT, exactOnly = true); if (!tryBridge(now, t)) { t = _position.value; run = false }
                            } else {
                                t = bridgeTarget
                                endBridge()
                                posSince = now; lastPlayerPos = -1L; stallStart = 0L; level = 0
                                com.dk.videoeditor.engine.opengl.PreviewFrameClock.lastFrameAt = now
                            }
                        }
                        else -> if (!tryBridge(now, t)) {
                            if (bridgeTarget >= 0 && now - bridgeSince <= BRIDGE_MAX_MS) {
                                // the frame for this moment is not decoded yet: wait right here. Picture, cursor and
                                // sound stay together (before, the last frame stood still while sound ran on).
                                t = _position.value; run = false
                                _buffering.value = true
                            } else {
                                // bridging too long: normal stall handling takes over
                                t = if (bridgeTarget >= 0) bridgeTarget.coerceAtMost(clockT) else pPos.coerceAtMost(clockT)
                                endBridge(); stallStart = now
                            }
                        }
                    }
                } else if (inVideo && exo != null) {
                    when {
                        exo.isPlaying -> {
                            val clockT = t
                            t = timelineFromPlayer(); holdSince = 0; _buffering.value = false
                            // just after a bridge the player starts a few ms behind the clock: never step back
                            if (now - bridgeEndAt < 400) t = maxOf(t, clockT)
                            val raw = exo.currentMediaItemIndex * 1_000_000_000L + exo.currentPosition
                            // At a cut whose next clip is not ready yet, the player keeps counting past the end of
                            // the clip (its clock runs on while nothing is shown) and the timeline stood still at
                            // the cut. That is a stall too: bridge it right away.
                            val pIdx = exo.currentMediaItemIndex
                            val pastEnd = pIdx in 0 until groups.lastIndex &&
                                (exo.currentPosition - itemLenMs(pIdx)) / project.clips[firstClipOf(pIdx)].speed > PAST_END_MS
                            if (raw != lastPlayerPos && !pastEnd) { lastPlayerPos = raw; posSince = now }
                            if ((pastEnd || now - posSince > BRIDGE_FROZEN_MS) && tryBridge(now, clockT + dt)) {
                                // decoder holds the position at the cut while "playing"
                                t = clockT + dt
                            }
                            val clip = project.clipAt(t)?.let { project.clips[it.first] }
                            // right after a cut the decoder first decodes up to the clip's start (no picture yet):
                            // give it a moment before the watchdog re-seeks (a re-seek there made it stop again)
                            val posFrozen = now - posSince > (if (nearCut(t)) 1400 else 600)
                            // picture frozen while the player position (and the dialogue) keeps going: frames no longer
                            // reach the screen. Measured on the player's own frames only (the bridge / still views
                            // used to refresh the old signal, so this freeze was never noticed).
                            val fc = com.dk.videoeditor.engine.opengl.PreviewFrameClock
                            val picAt = when {
                                fc.videoFramesShown > 0 -> fc.lastShownAt
                                !effectsOff -> fc.lastVideoFrameAt
                                else -> now
                            }
                            val picFrozen = clip != null && !clip.isPhoto && now - playStart > 1200 && now - bridgeEndAt > 300 &&
                                now - posSince < 250 && now - maxOf(picAt, playerCreatedAt) > PIC_FROZEN_MS
                            if (bridgeSince == 0L && picFrozen && !posFrozen && now - lastPicFix > 2500) {
                                // a seek does not bring the picture back here, a new player does (the bridge covers the gap)
                                lastPicFix = now; picFixes++
                                android.util.Log.w("DkPreview", "picture frozen ${now - picAt} ms at $t while the player runs: new player (#$picFixes)")
                                if (picFixes >= 3 && !effectsOff) {
                                    effectsOff = true; autoEffectsOff = true
                                    _problem.value = "Video kept freezing here, so the live effects preview is paused for smooth playback. Export still applies every effect."
                                }
                                hardRestart(t)
                                posSince = now; lastPlayerPos = -1L
                            } else if (bridgeSince == 0L && posFrozen) {
                                if (stallStart == 0L) stallStart = now - 600
                                escalate(now, t)
                            } else if (stallStart != 0L && now - lastFix > 2500) {
                                stallStart = 0; level = 0
                                exo.setSeekParameters(SeekParameters.EXACT)
                                if (_audioStatus.value == FIXING) _audioStatus.value = null
                            }
                        }
                        exo.playbackState == Player.STATE_ENDED -> t = project.videoDurationMs // continue on the clock (audio tail)
                        tryBridge(now, t + dt) -> {
                            // buffering at a transition cut: the clock, transition, effects and audio keep going
                            if (!exo.playWhenReady) exo.play()
                            t += dt; _buffering.value = false
                        }
                        else -> {
                            if (exo.playbackState == Player.STATE_IDLE && exo.mediaItemCount > 0) exo.prepare()
                            if (!exo.playWhenReady) exo.play()
                            if (holdSince == 0L) holdSince = now
                            if (stallStart == 0L) stallStart = now
                            val waited = now - holdSince
                            escalate(now, t)
                            val giveUp = if (autoFix) 8_000 else 12_000
                            if (now - stallStart > giveUp) {
                                // the decoder is still stuck: keep the timeline + audio going instead of a frozen Play
                                t += dt; _buffering.value = false
                                if (_problem.value == null) _problem.value = slowHint(true)
                            } else {
                                run = false
                                _buffering.value = waited > 150
                                if (!autoFix && waited > 4000 && _problem.value == null) _problem.value = slowHint(false)
                            }
                        }
                    }
                } else { t += dt; _buffering.value = false; if (bridgeSince != 0L) endBridge() }
                if (t >= project.durationMs) { _position.value = project.durationMs; endBridge(resume = false); pause(); break }
                _position.value = t
                updateParams()
                _bridge.value?.let { _bridge.value = BridgeFrame(bridgeBitmap(t) ?: it.bitmap, params, t) }
                val armed = nearTransitionCut(t)
                if (_bridgeArmed.value != armed) _bridgeArmed.value = armed
                if (run) {
                    if (!audioOn) { live.tick(t, true, forceSeek = true); if (mixReady && !nativeAudio) { audioPlayer.seekTo(t); audioPlayer.play() }; audioOn = true }
                    else live.tick(t, true)
                    if (++n % 30 == 0) syncAudio(force = false)
                } else if (audioOn) { live.pause(); audioPlayer.pause(); audioOn = false }
                delay(16)
            }
            endBridge(resume = false)
        }
    }

    /** Seeks the video player (only) to timeline [timelineMs], exact frame. */
    private fun seekPlayerTo(timelineMs: Long, sync: Boolean = false) {
        val exo = _player.value ?: return
        val (idx, rel) = project.clipAt(timelineMs.coerceIn(0, maxOf(0, project.videoDurationMs - 1))) ?: return
        runCatching {
            exo.setSeekParameters(if (sync) SeekParameters.NEXT_SYNC else SeekParameters.EXACT)
            seekExo(exo, idx, rel)
        }
    }

    /** [t] is within 700 ms of a clip boundary (where the decoder switches clips). */
    private fun nearCut(t: Long): Boolean {
        val at = project.clipAt(t) ?: return false
        val (idx, rel) = at
        return (idx > 0 && rel < 700) || (idx < project.clips.lastIndex && project.clips[idx].durationMs - rel < 300)
    }

    /** Re-seeks the video to [timelineMs] (flushes a stuck decoder / effects pipeline) and keeps playing. */
    private fun nudgeVideo(timelineMs: Long, fast: Boolean = false) {
        val exo = _player.value ?: return
        val t = timelineMs.coerceIn(0, maxOf(0, project.videoDurationMs - 1))
        val (idx, rel) = project.clipAt(t) ?: return
        runCatching {
            if (exo.playbackState == Player.STATE_IDLE) exo.prepare()
            // fast = jump to the nearest keyframe (no long decode from far away)
            exo.setSeekParameters(if (fast) SeekParameters.CLOSEST_SYNC else SeekParameters.EXACT)
            seekExo(exo, idx, rel)
            applySpeed()
            exo.play()
        }
    }

    /** A brand-new video player at [timelineMs] (frees a hung hardware decoder completely). */
    private fun hardRestart(timelineMs: Long) {
        val t = timelineMs.coerceIn(0, maxOf(0, project.videoDurationMs - 1))
        _position.value = t
        aspectKey = null
        update(project)
        _player.value?.let { if (wantPlay) it.play() }
    }

    /** Called when a clip keeps freezing (the editor can make its light editing copy automatically). */
    var onClipStalls: ((com.dk.videoeditor.model.VideoClip) -> Unit)? = null
    /** Live effects were switched off by the auto-fix (back on when the clips change, e.g. optimized copy). */
    private var autoEffectsOff = false

    private companion object {
        const val FIXING = "Video was stuck - fixing playback automatically…"
        /** No new frame on the screen for this long while the player position runs = frozen picture. */
        const val PIC_FROZEN_MS = 700L
        /** Decoded ahead after each transition cut, on top of the transition's second half. */
        const val BRIDGE_EXTRA_MS = 2600L
        /** Bridge frames: every frame up to here after the cut, every 2nd after it. */
        const val BRIDGE_FINE_MS = 800L
        /** A stall shorter than this at a cut may end by itself; after it the video is sent ahead. */
        const val BRIDGE_GRACE_MS = 90L
        /** How far ahead of the clock the video is sent (learned from how long seeks take here). */
        const val BRIDGE_MIN_LEAD_MS = 350L
        const val BRIDGE_MAX_LEAD_MS = 2400L
        /** Frames of one file this close together are decoded in one pass. */
        const val RUN_SPAN_MS = 6_000L
        /** Longest the cut is drawn from decoded frames before the normal stall handling takes over. */
        const val BRIDGE_MAX_MS = 9000L
        /** Decoded ahead of the clock while bridging. */
        const val LIVE_BRIDGE_AHEAD_MS = 900L
        const val LIVE_BRIDGE_CHUNK_MS = 3200L
        /** Keyframe seek: the next keyframe may be at most this far ahead of the clock. */
        const val BRIDGE_SYNC_MAX_MS = 5000L
        /** The bridge never shows a frame older than this (it waits for the right one instead). */
        const val BRIDGE_STALE_MS = 200L
        /** Player position that has not moved for this long at a cut counts as a stall. */
        const val BRIDGE_FROZEN_MS = 120L
        /** The live video may take over when it is at most this far behind the clock. */
        const val BRIDGE_CATCH_UP_MS = 90L
        /** Player position this far past the end of its clip = waiting for the next clip. */
        const val PAST_END_MS = 30L
    }

    private fun slowHint(stuck: Boolean): String {
        val c = project.clipAt(_position.value)?.let { project.clips[it.first] }
        val heavy = c != null && c.proxyUri == null && ProxyMaker.worthOptimizing(c, 720)
        val base = if (stuck) "Video is still stuck here after auto-fix - audio and timeline keep playing." else "Video is loading slowly…"
        return when {
            c == null -> base
            heavy -> "$base This clip is ${c.width}×${c.height}${if (c.fps > 31f) " ${c.fps.toInt()}fps" else ""} and not optimized: tap the clip → Optimize for smooth editing."
            else -> base
        }
    }

    private fun syncAudio(force: Boolean) {
        if (!mixReady || nativeAudio) return
        val t = _position.value
        // only correct real drift; seeking on tiny drifts made the sound stutter
        if (force || kotlin.math.abs(audioPlayer.currentPosition - t) > 250) audioPlayer.seekTo(t)
        if (wantPlay && !audioPlayer.playWhenReady) audioPlayer.play()
    }

    private fun recoverFromError(error: androidx.media3.common.PlaybackException) {
        val now = android.os.SystemClock.elapsedRealtime()
        errorCount = if (now - lastError < 20_000) errorCount + 1 else 1
        lastError = now
        val code = error.errorCode
        val fileProblem = code == androidx.media3.common.PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND ||
            code == androidx.media3.common.PlaybackException.ERROR_CODE_IO_NO_PERMISSION ||
            code == androidx.media3.common.PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED
        // first error: rule out the (experimental) pre-warming decoder before anything else
        if (!prewarmOff && PlaybackPrefs.prewarm(context)) prewarmOff = true
        val decoderProblem = code in 4001..4005 // decoder init / query / decoding failed, format exceeds capabilities / unsupported
        val effectsProblem = code == 7000 || code == 7001 // video frame processing (GPU effects) failed
        scope.launch {
            val msg: String
            when {
                fileProblem -> {
                    videoBroken = true
                    msg = "Video can't be read (${error.errorCodeName}). The file was moved / deleted or the permission was lost: remove and add it again. Audio still plays."
                }
                effectsProblem || (errorCount >= 3 && !effectsOff) -> {
                    effectsOff = true
                    msg = "Live effects preview failed on this phone (${error.errorCodeName}) - playing the plain video. Export still applies every effect."
                }
                errorCount >= 5 -> {
                    videoBroken = true
                    msg = "This phone can't play this video in the preview (${error.errorCodeName}). Tap the clip → Optimize to make an editable copy. Audio still plays."
                }
                decoderProblem || errorCount >= 2 -> {
                    if (shortEdge > 400) shortEdge = when { shortEdge > 720 -> 720; shortEdge > 540 -> 540; else -> 400 }
                    msg = "Video decoder was busy (${error.errorCodeName}) - preview lowered to ${shortEdge}p and restarted. Tip: Optimize the clip."
                }
                else -> msg = "Video restarted (${error.errorCodeName})"
            }
            aspectKey = null
            update(project)
            if (wantPlay && !videoBroken) _player.value?.play()
            _problem.value = msg
        }
    }

    fun play() {
        val p = project
        if (p.clips.isEmpty() && p.audio.isEmpty()) { _problem.value = "Add a video or audio first"; return }
        if (_scrubbing.value) endScrub()
        if (_position.value >= p.durationMs - 30) seekTo(0)
        _scrubbing.value = false
        val exo = _player.value
        if (exo != null && p.clips.isNotEmpty() && !videoBroken && _position.value < p.videoDurationMs) {
            // a player that hit an error / was never prepared would ignore play(): prepare it again
            if (exo.mediaItemCount == 0) rebuildItems(p, _position.value)
            else if (exo.playbackState == Player.STATE_IDLE) exo.prepare()
            exo.play()
        }
        wantPlay = true
        _playing.value = true
        Thumbnails.playbackActive = true // free the video decoder for playback (filmstrip waits)
        startTicker()
    }

    fun pause() {
        val was = wantPlay
        val held = bridgeHold; bridgeHold = false
        wantPlay = false
        tickJob?.cancel()
        _bridge.value = null; _bridgeArmed.value = false
        _player.value?.pause(); audioPlayer.pause(); live.pause(); _buffering.value = false
        Thumbnails.playbackActive = false
        if (_playing.value) _playing.value = false
        if (was) {
            val exo = _player.value
            // paused while the video waited ahead of the clock at a cut: put it back under the playhead
            if (held) seekPlayerTo(_position.value)
            else if (exo != null && !videoBroken && exo.isPlaying.not() && _position.value < project.videoDurationMs - 25 && exo.mediaItemCount > 0 && exo.playbackState == Player.STATE_READY)
                _position.value = timelineFromPlayer()
            syncAudio(force = true); audioPlayer.pause()
        }
        updateParams(); requestStill(0)
    }
    fun toggle() = if (wantPlay) pause() else play()
    fun dismissProblem() { _problem.value = null }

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
                    delay(30)
                    // don't queue seeks: wait (max 250 ms) until the decoder showed the last one
                    var w = 0
                    while (isActive && w < 22 && _player.value?.playbackState == Player.STATE_BUFFERING) { delay(10); w++ }
                } else break
            }
        }
    }

    private fun seekPlayerOnly(t: Long) {
        val exo = _player.value
        val at = project.clipAt(t)
        if (exo != null && at != null && exo.mediaItemCount > 0) {
            val (idx, rel) = at
            seekExo(exo, idx, rel)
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
            seekExo(exo, idx, rel)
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

/** A decoded frame shown at a transition cut while the decoder starts the next clip. */
class BridgeFrame(val bitmap: android.graphics.Bitmap, val params: FrameParams, val timelineMs: Long)
