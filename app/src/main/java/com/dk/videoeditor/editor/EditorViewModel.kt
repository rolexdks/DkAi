package com.dk.videoeditor.editor

import kotlin.coroutines.coroutineContext
import android.app.Application
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.dk.videoeditor.data.DeviceProfile
import com.dk.videoeditor.data.ProjectStore
import com.dk.videoeditor.data.ProjectSummary
import com.dk.videoeditor.engine.audio.AudioAnalysis
import com.dk.videoeditor.engine.audio.PcmDecoder
import com.dk.videoeditor.engine.audio.SfxLibrary
import com.dk.videoeditor.engine.audio_ducking.DuckResult
import com.dk.videoeditor.engine.audio_ducking.DuckingEngine
import com.dk.videoeditor.engine.captions.CaptionEngine
import com.dk.videoeditor.engine.captions.CaptionResult
import com.dk.videoeditor.engine.captions.CaptionSource
import com.dk.videoeditor.engine.captions.SpokenLanguage
import com.dk.videoeditor.engine.cutout.CutoutEngine
import com.dk.videoeditor.engine.media3.ClipProcessor
import com.dk.videoeditor.engine.media3.ExportEngine
import com.dk.videoeditor.engine.media3.PreviewController
import com.dk.videoeditor.engine.media3.Thumbnails
import com.dk.videoeditor.engine.render.MediaFrameCache
import com.dk.videoeditor.engine.render.OverlayRenderer
import com.dk.videoeditor.model.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.isActive

data class Busy(val label: String, val progress: Float? = null, val cancellable: Boolean = false)

class EditorViewModel(app: Application) : AndroidViewModel(app) {
    private val ctx = app.applicationContext
    private val safeScope = com.dk.videoeditor.crash.safeScope(viewModelScope, app.applicationContext) { busy = null; toast("कुछ गड़बड़ हुई, ऐप चालू है। फिर से कोशिश करें।") }
    val profile = DeviceProfile.detect(ctx)
    private val store = ProjectStore(ctx)
    val frames = MediaFrameCache(ctx, profile.frameCacheBytes)
    val renderer = OverlayRenderer(ctx, frames)
    val thumbs = Thumbnails(ctx, profile.frameCacheBytes / 3)
    val preview = PreviewController(ctx, safeScope, profile.previewShortEdge)
    private val processor = ClipProcessor(ctx)
    private val cutout by lazy { CutoutEngine(ctx) }
    private var exporter: ExportEngine? = null

    // ------------------------------------------------------------------ state
    var project by mutableStateOf(Project())
        private set
    var selection by mutableStateOf<Selection>(Selection.None)
    var busy by mutableStateOf<Busy?>(null)
        private set
    var projects by mutableStateOf<List<ProjectSummary>>(emptyList())
        private set
    var inEditor by mutableStateOf(false)
        private set
    var clipboard by mutableStateOf<ClipboardItem?>(null)
        private set
    var exportedUri by mutableStateOf<Uri?>(null)
    /** Overlay redraw tick (async frames loaded). */
    var overlayTick by mutableStateOf(0)
        private set
    val waveforms = mutableStateMapOf<String, FloatArray>()
    val analysing = mutableStateMapOf<String, String>()

    private val undoStack = ArrayDeque<Project>()
    private val redoStack = ArrayDeque<Project>()
    var canUndo by mutableStateOf(false); private set
    var canRedo by mutableStateOf(false); private set
    private var liveBase: Project? = null
    private var saveJob: Job? = null

    private val _toast = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val toast: SharedFlow<String> = _toast
    fun toast(msg: String) { _toast.tryEmit(msg) }

    val playhead get() = preview.position.value

    init {
        frames.onAsyncLoaded = { safeScope.launch(Dispatchers.Main) { overlayTick++ } }
        com.dk.videoeditor.engine.effects.EffectLibrary.init(ctx)
        com.dk.videoeditor.engine.render.FontLibrary.init(ctx)
        com.dk.videoeditor.engine.lut.LutLibrary.init(ctx)
        // a font finished downloading -> preview redraws the texts with the real font
        safeScope.launch { com.dk.videoeditor.engine.render.FontLibrary.version.collect { if (it > 0) overlayTick++ } }
        refreshProjects()
    }

    // ------------------------------------------------------------------ projects / autosave
    fun refreshProjects() { safeScope.launch { projects = withContext(Dispatchers.IO) { store.list() } } }

    fun newProject(): Project {
        val p = Project(title = "New project")
        openInternal(p)
        return p
    }

    fun openProject(id: String) {
        safeScope.launch {
            val p = withContext(Dispatchers.IO) { store.load(id) }
            if (p == null) { toast("Project could not be opened"); return@launch }
            openInternal(p)
            p.audio.forEach { ensureWaveform(it) }
            p.clips.filter { it.hasAudio && !it.isPhoto }.map { it.uri }.distinct().forEach { prewarmAudio(it) }
            prefetchStrips(p.clips.distinctBy { it.proxyUri ?: it.uri })
        }
    }

    /** Opens an in-memory project (used by UI screenshot tests). */
    @androidx.annotation.VisibleForTesting
    fun openForScreenshot(p: Project) = openInternal(p)

    /** Last used Adjust tab (Adjust / WB / HSL / Style / Wheels / Curves) so it reopens where you left. */
    var adjustTab by mutableStateOf(0)

    private fun openInternal(p: Project) {
        undoStack.clear(); redoStack.clear(); updateUndoFlags()
        selection = Selection.None
        project = p
        inEditor = true
        // fonts used by this project that are not on the phone yet download by themselves
        com.dk.videoeditor.engine.render.FontLibrary.ensure(p.texts.map { it.style.fontId }.toSet())
        preview.update(p)
        preview.seekTo(0)
    }

    fun closeEditor() {
        preview.pause()
        saveNow()
        inEditor = false
        refreshProjects()
    }

    fun deleteProject(id: String) { safeScope.launch(Dispatchers.IO) { store.delete(id); projects = store.list() } }
    fun duplicateProject(id: String) { safeScope.launch(Dispatchers.IO) { store.duplicate(id); projects = store.list() } }
    /** Rename from the Home / Projects screen (the editor top bar has no title any more). */
    fun renameProject(id: String, title: String) {
        val t = title.trim().take(60).ifBlank { "New project" }
        if (project.id == id) project = project.copy(title = t)
        safeScope.launch(Dispatchers.IO) {
            runCatching { store.load(id)?.let { store.save(it.copy(title = t)) } }
            projects = store.list()
        }
    }

    fun saveNow() {
        val p = project
        if (p.clips.isEmpty() && p.audio.isEmpty() && p.texts.isEmpty() && p.overlays.isEmpty()) return
        safeScope.launch(Dispatchers.IO) { runCatching { store.save(p) } }
    }

    private fun scheduleSave() {
        saveJob?.cancel()
        saveJob = safeScope.launch { delay(700); saveNow() }
    }

    // ------------------------------------------------------------------ history
    /** Commits a change with undo history. */
    fun commit(p: Project) {
        val base = liveBase ?: project
        liveBase = null
        if (base != p) {
            undoStack.addLast(base)
            if (undoStack.size > 150) undoStack.removeFirst()
            redoStack.clear()
        }
        setProjectInternal(p.copy(updatedAt = System.currentTimeMillis()))
        updateUndoFlags()
        autoRetrack()
    }

    /** Live change during a gesture/slider; call [endLive] when finished to create one undo step. */
    fun live(p: Project) {
        if (liveBase == null) liveBase = project
        setProjectInternal(p)
    }

    fun endLive() {
        val base = liveBase ?: return
        liveBase = null
        if (base != project) {
            undoStack.addLast(base); redoStack.clear(); updateUndoFlags()
        }
        scheduleSave()
        autoRetrack()
    }

    private fun setProjectInternal(p: Project) {
        project = p
        preview.update(p)
        scheduleSave()
    }

    fun undo() {
        val prev = undoStack.removeLastOrNull() ?: return
        redoStack.addLast(project)
        setProjectInternal(prev)
        validateSelection(); updateUndoFlags()
    }

    fun redo() {
        val next = redoStack.removeLastOrNull() ?: return
        undoStack.addLast(project)
        setProjectInternal(next)
        validateSelection(); updateUndoFlags()
    }

    private fun updateUndoFlags() { canUndo = undoStack.isNotEmpty(); canRedo = redoStack.isNotEmpty() }

    private fun validateSelection() {
        val s = selection
        val ok = when (s) {
            is Selection.Clip -> project.clips.any { it.id == s.id }
            is Selection.Audio -> project.audio.any { it.id == s.id }
            is Selection.Text -> project.texts.any { it.id == s.id }
            is Selection.Overlay -> project.overlays.any { it.id == s.id }
            is Selection.Adjustment -> project.adjustments.any { it.id == s.id }
            else -> true
        }
        if (!ok) selection = Selection.None
    }

    // ------------------------------------------------------------------ transitions
    /** Index of the clip whose outgoing cut is being edited in the Transition panel. */
    var transitionCut by mutableStateOf(-1)
    private var trPreviewJob: kotlinx.coroutines.Job? = null

    fun setTransition(i: Int, type: com.dk.videoeditor.model.TransitionType, preview: Boolean = true) {
        val c = project.clips.getOrNull(i) ?: return
        if (i >= project.clips.lastIndex) return
        updateClip(c.id) { it.copy(transition = type) }
        if (preview && type != com.dk.videoeditor.model.TransitionType.NONE) previewTransition(i)
    }

    fun setTransitionMs(i: Int, ms: Long, live: Boolean) {
        val c = project.clips.getOrNull(i) ?: return
        updateClip(c.id, live) { it.copy(transitionMs = ms.coerceIn(200, 3000)) }
    }

    fun setTransitionEasing(i: Int, e: com.dk.videoeditor.model.TransitionEasing) {
        val c = project.clips.getOrNull(i) ?: return
        updateClip(c.id) { it.copy(transitionEasing = e) }
        previewTransition(i)
    }

    /** Moves the Transition panel to another cut and puts the playhead on it. */
    fun goToCut(i: Int) {
        if (i < 0 || i >= project.clips.lastIndex) return
        transitionCut = i
        trPreviewJob?.cancel()
        preview.pause()
        preview.seekTo(project.clipStartMs(i + 1))
    }

    /** Applies the transition of cut [i] to every cut of the main track. */
    fun applyTransitionToAll(i: Int) {
        val src = project.clips.getOrNull(i) ?: return
        val last = project.clips.lastIndex
        commit(project.copy(clips = project.clips.mapIndexed { k, c -> if (k < last) c.copy(transition = src.transition, transitionMs = src.transitionMs, transitionEasing = src.transitionEasing) else c }))
        toast("Applied ${src.transition.label} to all cuts")
    }

    /** Plays the cut [i] once around the transition, then pauses. */
    fun previewTransition(i: Int) {
        val d = com.dk.videoeditor.engine.opengl.FrameParams.transitionLength(project, i)
        if (d <= 0) return
        val cut = project.clipStartMs(i + 1)
        val from = (cut - d / 2 - 500).coerceAtLeast(0)
        val to = cut + d / 2 + 500
        trPreviewJob?.cancel()
        preview.seekTo(from)
        trPreviewJob = safeScope.launch {
            delay(150)
            preview.play()
            while (preview.playing.value && preview.position.value < to) delay(30)
            if (preview.position.value >= to) preview.pause()
        }
    }

    // ------------------------------------------------------------------ helpers
    fun selectedClip(): VideoClip? = (selection as? Selection.Clip)?.let { s -> project.clips.firstOrNull { it.id == s.id } }
    fun selectedAudio(): AudioClip? = (selection as? Selection.Audio)?.let { s -> project.audio.firstOrNull { it.id == s.id } }
    fun selectedText(): TextItem? = (selection as? Selection.Text)?.let { s -> project.texts.firstOrNull { it.id == s.id } }
    fun selectedOverlay(): OverlayItem? = (selection as? Selection.Overlay)?.let { s -> project.overlays.firstOrNull { it.id == s.id } }
    fun selectedAdjustment(): AdjustmentLayer? = (selection as? Selection.Adjustment)?.let { s -> project.adjustments.firstOrNull { it.id == s.id } }

    /** Auto colour grading is analysing frames. */
    var autoGrading by mutableStateOf(false)
        private set

    private suspend fun computeAuto(c: VideoClip): com.dk.videoeditor.model.ColorGrade? = withContext(Dispatchers.Default) {
        val px = if (c.isPhoto) com.dk.videoeditor.engine.opengl.AutoGrade.samplePhoto(ctx, c.uri)
        else com.dk.videoeditor.engine.opengl.AutoGrade.sampleVideo(ctx, c.uri, c.trimStartMs, c.trimEndMs)
        if (px.size < 300) null else com.dk.videoeditor.engine.opengl.AutoGrade.compute(px)
    }

    /** "Auto" in Adjust: looks at the whole clip and grades it (strength slider = [VideoClip.autoK]). */
    fun autoGradeClip(id: String) {
        val c = project.clips.firstOrNull { it.id == id } ?: return
        if (autoGrading) return
        autoGrading = true
        safeScope.launch {
            val g = try { computeAuto(c) } finally { autoGrading = false }
            if (g == null) { toast("इस क्लिप के फ़्रेम नहीं पढ़ पाए"); return@launch }
            updateClip(id) { it.copy(autoGrade = g, autoK = if (it.autoGrade != null) it.autoK else 1f) }
            toast("ऑटो कलर ग्रेडिंग: " + com.dk.videoeditor.engine.opengl.AutoGrade.describe(g))
        }
    }

    /** Auto grade for every clip (each clip is analysed on its own, so all shots match). */
    fun autoGradeAll() {
        if (autoGrading || project.clips.isEmpty()) return
        autoGrading = true
        safeScope.launch {
            val res = HashMap<String, com.dk.videoeditor.model.ColorGrade>()
            try { project.clips.forEach { c -> computeAuto(c)?.let { res[c.id] = it } } } finally { autoGrading = false }
            if (res.isEmpty()) { toast("फ़्रेम नहीं पढ़ पाए"); return@launch }
            commit(project.copy(clips = project.clips.map { c -> res[c.id]?.let { c.copy(autoGrade = it, autoK = if (c.autoGrade != null) c.autoK else 1f) } ?: c }))
            toast("${res.size} क्लिप पर ऑटो कलर ग्रेडिंग लगाई")
        }
    }

    fun updateClip(id: String, liveOnly: Boolean = false, f: (VideoClip) -> VideoClip) {
        val p = project.copy(clips = project.clips.map { if (it.id == id) f(it) else it })
        if (liveOnly) live(p) else commit(p)
    }
    fun updateAudio(id: String, liveOnly: Boolean = false, f: (AudioClip) -> AudioClip) {
        val p = project.copy(audio = project.audio.map { if (it.id == id) f(it) else it })
        if (liveOnly) live(p) else commit(p)
    }
    fun updateText(id: String, liveOnly: Boolean = false, f: (TextItem) -> TextItem) {
        val p = project.copy(texts = project.texts.map { if (it.id == id) f(it) else it })
        if (liveOnly) live(p) else commit(p)
    }
    fun updateOverlay(id: String, liveOnly: Boolean = false, f: (OverlayItem) -> OverlayItem) {
        val p = project.copy(overlays = project.overlays.map { if (it.id == id) f(it) else it })
        if (liveOnly) live(p) else commit(p)
    }
    fun updateAdjustment(id: String, liveOnly: Boolean = false, f: (AdjustmentLayer) -> AdjustmentLayer) {
        val p = project.copy(adjustments = project.adjustments.map { if (it.id == id) f(it) else it })
        if (liveOnly) live(p) else commit(p)
    }

    // ------------------------------------------------------------------ Effects library (downloadable)
    /** Layer whose effect the library panel replaces (null = add a new effect). */
    var fxReplaceId by mutableStateOf<String?>(null)
    /** Body tracking progress per effect layer id (0..1). */
    val fxTracking = mutableStateMapOf<String, Float>()
    private val tracker by lazy { com.dk.videoeditor.engine.effects.BodyTracker(ctx) }
    private val trackJobs = HashMap<String, Job>()
    private val trackFailed = HashSet<String>()

    fun selectedEffect(): AdjustmentLayer? = selectedAdjustment()?.takeIf { it.isEffect }

    /** Where new video / photo effects go: 0 = whole frame, 1 = background only, 2 = body only. */
    var fxArea by mutableStateOf(0)

    /**
     * One tap DSLR / portrait background blur: the person stays sharp, everything behind gets a smooth lens blur.
     * Covers the selected clip, else the whole video. Body tracking starts on its own (commit -> autoRetrack).
     */
    fun addBackgroundBlur() {
        if (project.clips.isEmpty()) { toast("Add a video first"); return }
        val bg = com.dk.videoeditor.engine.effects.BuiltinEffects.BG_BLUR
        project.adjustments.firstOrNull { it.effectId == bg && playhead >= it.startMs && playhead < it.endMs }?.let {
            selection = Selection.Adjustment(it.id); return
        }
        val ci = selectedClip()?.let { c -> project.clips.indexOfFirst { it.id == c.id } } ?: -1
        val start = if (ci >= 0) project.clipStartMs(ci) else 0L
        val dur = if (ci >= 0) project.clips[ci].durationMs else project.durationMs
        val a = AdjustmentLayer(
            name = "बैकग्राउंड ब्लर", startMs = start, durationMs = dur.coerceAtLeast(500), effectId = bg,
            effectCategory = "body", intensity = 0.55f, area = 1,
        )
        val a2 = a.copy(lane = adjustLane(a.startMs, a.endMs))
        commit(project.copy(adjustments = project.adjustments + a2))
        selection = Selection.Adjustment(a2.id)
        toast("बैकग्राउंड ब्लर लगा: व्यक्ति ढूँढा जा रहा है…")
    }

    /**
     * DSLR bokeh engine (works offline). [mode] 0 portrait (person sharp, background bokeh),
     * 1 full-frame bokeh, 2 floating light orbs. Covers the selected clip, else the whole video.
     */
    fun addBokeh(mode: Int = 0) {
        if (project.clips.isEmpty()) { toast("पहले वीडियो जोड़ें"); return }
        val id = com.dk.videoeditor.engine.effects.BuiltinEffects.BOKEH
        project.adjustments.firstOrNull { it.effectId == id && playhead >= it.startMs && playhead < it.endMs }?.let {
            selection = Selection.Adjustment(it.id); return
        }
        val ci = selectedClip()?.let { c -> project.clips.indexOfFirst { it.id == c.id } } ?: -1
        val start = if (ci >= 0) project.clipStartMs(ci) else 0L
        val dur = if (ci >= 0) project.clips[ci].durationMs else project.durationMs
        val H = com.dk.videoeditor.engine.bokeh.BokehSegmentationHelper
        val a = AdjustmentLayer(
            name = "DSLR बोके", startMs = start, durationMs = dur.coerceAtLeast(500), effectId = id,
            effectCategory = H.categoryFor(mode), intensity = 0.8f, bokeh = BokehSettings(mode = mode),
        )
        val a2 = a.copy(lane = adjustLane(a.startMs, a.endMs))
        commit(project.copy(adjustments = project.adjustments + a2))
        selection = Selection.Adjustment(a2.id)
        if (H.needsMask(mode)) toast("DSLR बोके लगा: व्यक्ति ढूँढा जा रहा है…")
    }

    /** Changes the bokeh settings of layer [id] (mode switch also turns person tracking on / off). */
    fun updateBokeh(id: String, liveOnly: Boolean = false, f: (BokehSettings) -> BokehSettings) {
        updateAdjustment(id, liveOnly) { a ->
            val b = f(a.bokeh)
            a.copy(bokeh = b, effectCategory = com.dk.videoeditor.engine.bokeh.BokehSegmentationHelper.categoryFor(b.mode), area = 0)
        }
    }

    /** Adds a downloaded effect at the playhead (or replaces the effect of [fxReplaceId]). */
    fun addEffect(e: com.dk.videoeditor.engine.effects.EffectInfo) {
        val body = e.mask || e.category == "body"
        val cat = if (body) "body" else e.category
        val rep = fxReplaceId?.let { id -> project.adjustments.firstOrNull { it.id == id && it.isEffect } }
        if (rep != null) {
            updateAdjustment(rep.id) { it.copy(effectId = e.id, name = e.name, effectCategory = cat) }
            selection = Selection.Adjustment(rep.id)
            return
        }
        val t = playhead.coerceAtLeast(0)
        // inside the video: do not run past the end of the project (min 0.5 s)
        val end = project.durationMs
        val dur = if (end - t >= 500) minOf(e.ms, end - t) else e.ms
        val a = AdjustmentLayer(name = e.name, startMs = t, durationMs = dur.coerceAtLeast(500), effectId = e.id, effectCategory = cat, area = if (body) 0 else fxArea)
        val a2 = a.copy(lane = adjustLane(a.startMs, a.endMs))
        commit(project.copy(adjustments = project.adjustments + a2))
        selection = Selection.Adjustment(a2.id)
        fxReplaceId = a2.id
    }

    /** Finds the person in every frame of a body effect (masks follow the person). */
    fun retrackEffect(id: String, onlyIfNeeded: Boolean = false) {
        val layer = project.adjustments.firstOrNull { it.id == id } ?: return
        if (onlyIfNeeded && layer.masksValid) return
        trackFailed.remove(id)
        if (project.clips.isEmpty()) { toast("Add a video first"); return }
        trackJobs[id]?.cancel()
        fxTracking[id] = 0f
        trackJobs[id] = safeScope.launch {
            try {
                val r = tracker.track(project, layer) { p -> fxTracking[id] = p }
                // masks are a cache, not an edit: patch the current project and the undo history (no undo step)
                fun patch(p: Project) = p.copy(adjustments = p.adjustments.map {
                    if (it.id == id && it.startMs >= r.startMs && it.endMs <= r.startMs + (r.count * 1000 / r.fps).toLong() + 200)
                        it.copy(maskDir = r.dir, maskFps = r.fps, maskCount = r.count, maskStartMs = r.startMs) else it
                })
                for (i in undoStack.indices) undoStack[i] = patch(undoStack[i])
                for (i in redoStack.indices) redoStack[i] = patch(redoStack[i])
                liveBase = liveBase?.let { patch(it) }
                setProjectInternal(patch(project))
                trackFailed.remove(id)
            } catch (c: kotlinx.coroutines.CancellationException) {
                throw c
            } catch (t: Throwable) {
                trackFailed += id
                toast("बॉडी ट्रैकिंग नहीं हुई: ${t.message ?: t.javaClass.simpleName}")
            } finally {
                val me = coroutineContext[Job]
                if (trackJobs[id] === me) {
                    fxTracking.remove(id); trackJobs.remove(id)
                    if (me?.isCancelled != true) autoRetrack()
                }
            }
        }
    }

    /** Body effects that were moved / trimmed / extended get tracked again automatically. */
    private fun autoRetrack() {
        project.adjustments.filter { it.isEffect && it.needsMask && !it.masksValid && it.id !in fxTracking && it.id !in trackFailed }.forEach { retrackEffect(it.id) }
    }

    // ------------------------------------------------------------------ Eye contact / face tracking
    private val faceTracker by lazy { com.dk.videoeditor.engine.face.FaceTracker(ctx) }

    /**
     * Eye contact for [clipId]: downloads the 5 MB face model once, finds the eyes in every frame
     * and turns them to the camera. [strength] 0..1.
     */
    fun startEyeContact(clipId: String, strength: Float = 1f, retrack: Boolean = false) {
        withFaceTrack(clipId, retrack) { _ ->
            updateClip(clipId) { it.copy(eyeContact = strength) }
            toast("आई कॉन्टैक्ट लग गया: आँखें अब कैमरे की तरफ़ हैं")
        }
    }

    /** Makes sure [clipId] has a face track (downloads the model once, tracks every frame), then runs [then]. */
    fun withFaceTrack(clipId: String, retrack: Boolean = false, then: (String) -> Unit) {
        val clip = project.clips.firstOrNull { it.id == clipId } ?: return
        val fm = com.dk.videoeditor.engine.face.FaceLandmarker
        fm.init(ctx)
        if (!fm.isReady) {
            toast("फेस मॉडल (5 MB) एक बार डाउनलोड हो रहा है…")
            fm.download(ctx) { withFaceTrack(clipId, retrack, then) }
            return
        }
        val old = clip.faceTrackPath
        if (!retrack && old != null && java.io.File(old).exists()) { then(old); return }
        runBusy("चेहरा और आँखें ढूँढ रहे हैं (हर फ्रेम)…", cancellable = true, block = { pr -> faceTracker.track(clip, pr) }) { path ->
            val t = com.dk.videoeditor.engine.face.FaceTracks.get(path)
            val found = t?.data?.count { it[0] > 0.5f } ?: 0
            if (found == 0) { toast("इस क्लिप में चेहरा नहीं मिला"); return@runBusy }
            // the track is a cache, not an edit: patch the project and the undo history
            fun patch(p: Project) = p.copy(clips = p.clips.map { if (it.id == clipId) it.copy(faceTrackPath = path) else it })
            for (i in undoStack.indices) undoStack[i] = patch(undoStack[i])
            for (i in redoStack.indices) redoStack[i] = patch(redoStack[i])
            liveBase = liveBase?.let { patch(it) }
            setProjectInternal(patch(project))
            then(path)
        }
    }

    /** Clips (main track) under [start, end) that need a face track. */
    private fun clipsIn(start: Long, end: Long): List<VideoClip> {
        val out = ArrayList<VideoClip>(); var acc = 0L
        project.clips.forEach { c -> if (acc < end && acc + c.durationMs > start) out += c; acc += c.durationMs }
        return out
    }

    private fun trackAll(clips: List<VideoClip>, then: () -> Unit) {
        val next = clips.firstOrNull { c -> c.faceTrackPath == null || !java.io.File(c.faceTrackPath).exists() }
        if (next == null) { then(); return }
        withFaceTrack(next.id) { trackAll(clips.drop(clips.indexOf(next) + 1), then) }
    }

    /**
     * Face tracking: the selected text / sticker / photo follows the face (position, and size when [withSize]).
     * Bakes smooth keyframes, so preview and export match and the user can still edit them.
     */
    fun followFace(withSize: Boolean) {
        val text = selectedText(); val ov = selectedOverlay()
        val start = text?.startMs ?: ov?.startMs ?: run { toast("पहले कोई टेक्स्ट, स्टिकर या फ़ोटो चुनें"); return }
        val dur = text?.durationMs ?: ov!!.durationMs
        val base = text?.transform ?: ov!!.transform
        trackAll(clipsIn(start, start + dur)) {
            val ff = com.dk.videoeditor.engine.face.FaceFollow
            val first = (0..dur step 100).firstNotNullOfOrNull { ff.at(project, start + it) }
            if (first == null) { toast("इस हिस्से में चेहरा नहीं मिला"); return@trackAll }
            val dx = base.x - first.x; val dy = base.y - first.y
            val keys = ArrayList<Keyframe>()
            var last = first!!
            var t = 0L
            while (t <= dur) {
                val f = ff.at(project, start + t) ?: last
                last = f
                val k = if (withSize) f.size / first.size.coerceAtLeast(1e-4f) else 1f
                keys += Keyframe(t, base.copy(x = f.x + dx * k, y = f.y + dy * k, scale = base.scale * k), text?.opacity ?: ov!!.opacity, linear = true)
                t += 80
            }
            if (text != null) updateText(text.id) { it.copy(keyframes = keys) } else updateOverlay(ov!!.id) { it.copy(keyframes = keys) }
            toast("फेस ट्रैकिंग लग गई: अब यह चेहरे के साथ चलेगा")
        }
    }

    fun stopFollowFace() {
        selectedText()?.let { t -> updateText(t.id) { it.copy(keyframes = emptyList()) } }
        selectedOverlay()?.let { o -> updateOverlay(o.id) { it.copy(keyframes = emptyList()) } }
    }

    /** Auto reframe: the clip zooms in [zoom]x and keeps the face at the same spot (smooth like a camera operator). */
    fun keepFaceInFrame(clipId: String, zoom: Float) {
        withFaceTrack(clipId) { _ ->
            val idx = project.clips.indexOfFirst { it.id == clipId }.takeIf { it >= 0 } ?: return@withFaceTrack
            val c = project.clips[idx]
            val t0 = project.clipStartMs(idx)
            val ff = com.dk.videoeditor.engine.face.FaceFollow
            val probe = Transform(0.5f, 0.5f, zoom, 0f)
            val raw = ArrayList<Pair<Long, com.dk.videoeditor.engine.face.FaceOnCanvas?>>()
            var t = 0L
            while (t <= c.durationMs) { raw += t to ff.at(project, t0 + t, probe); t += 100 }
            if (raw.none { it.second != null }) { toast("इस क्लिप में चेहरा नहीं मिला"); return@withFaceTrack }
            // fill gaps, then a wide average so the frame glides instead of shaking
            var lastF = raw.first { it.second != null }.second!!
            val pts = raw.map { (tm, f) -> (f ?: lastF).also { lastF = it }.let { tm to it } }
            val keys = pts.indices.map { i ->
                var sx = 0f; var sy = 0f; var n = 0
                for (j in (i - 6)..(i + 6)) pts.getOrNull(j)?.let { sx += it.second.x; sy += it.second.y; n++ }
                val fx = sx / n; val fy = sy / n
                Keyframe(pts[i].first, Transform(0.5f + (0.5f - fx), 0.5f + (0.42f - fy), zoom, 0f), c.opacity, linear = true)
            }
            updateClip(clipId) { it.copy(keyframes = keys) }
            toast("चेहरा फ्रेम में रहेगा (${String.format("%.1f", zoom)}x ज़ूम)")
        }
    }

    fun stopKeepFace(clipId: String) = updateClip(clipId) { it.copy(keyframes = emptyList(), transform = Transform()) }

    fun setEyeContactStrength(clipId: String, v: Float, live: Boolean) =
        updateClip(clipId, liveOnly = live) { it.copy(eyeContact = v.coerceIn(0f, 1.5f)) }

    fun removeEyeContact(clipId: String) = updateClip(clipId) { it.copy(eyeContact = 0f) }

    // ------------------------------------------------------------------ one-tap templates
    /** Project as it was before the first template of this session (switching = re-apply on it). */
    private var templateBase: Project? = null
    var templateId by mutableStateOf<String?>(null)
        internal set
    var templateOptions by mutableStateOf(TemplateOptions())

    /** Applies a whole-video template in one tap (one undo step). */
    fun applyTemplate(t: EditTemplate, opts: TemplateOptions = templateOptions) {
        if (project.clips.isEmpty()) { toast("पहले वीडियो या फ़ोटो जोड़ें"); return }
        templateOptions = opts
        val base0 = templateBase ?: project.also { templateBase = it }
        runBusy("\"${t.name}\" टेम्पलेट लग रहा है…", cancellable = true, block = { pr ->
            var base = base0
            // 1) music beats (once, kept on the music clip)
            val m = TemplateEngine.music(base)
            if (opts.autoCut && t.beatSync && m != null && m.beats.isEmpty()) {
                val b = withContext(Dispatchers.Default) { AudioAnalysis.beats(ctx, m.uri, m.trimStartMs, m.trimEndMs) }
                if (b.isNotEmpty()) { base = base.copy(audio = base.audio.map { if (it.id == m.id) it.copy(beats = b) else it }); templateBase = base }
            }
            pr(0.25f)
            // 2) effects + title fonts (download on first use; nothing bundled)
            val fxLib = com.dk.videoeditor.engine.effects.EffectLibrary
            val ok = HashSet<String>()
            t.effectIds.forEachIndexed { i, id -> if (fxLib.download(id)) ok += id; pr(0.25f + 0.5f * (i + 1) / t.effectIds.size.coerceAtLeast(1)) }
            val fonts = listOfNotNull(t.fontId, TemplateEngine.titleStyle(t.title)?.fontId, TemplateEngine.titleStyle(t.end)?.fontId).distinct()
            runCatching { com.dk.videoeditor.engine.render.FontLibrary.downloadAll(fonts) }
            // film colour grade (3D LUT, ~20 KB)
            val lutPath = t.lut?.let { runCatching { com.dk.videoeditor.engine.lut.LutLibrary.file(it) }.getOrNull() }
            pr(0.85f)
            // 3) sound effects (made on the phone)
            // (pro cloud templates use the DK sound library: downloaded once, ~20 KB each)
            val sfx = if (opts.sound) withContext(Dispatchers.IO) {
                val lib = com.dk.videoeditor.engine.audio.SoundLibrary
                if (t.sfxIds.any { id -> SfxLibrary.all.none { it.id == id } }) lib.init(ctx)
                t.sfxIds.mapNotNull { id ->
                    if (SfxLibrary.all.any { it.id == id }) id to SfxLibrary.file(ctx, id).absolutePath
                    else lib.catalog.value.sfx.firstOrNull { it.id == id }?.let { info -> runCatching { lib.download(ctx, info) }.getOrNull()?.let { id to it.absolutePath } }
                }.toMap()
            } else emptyMap()
            val missing = t.effectIds.size - ok.size
            var built = withContext(Dispatchers.Default) { TemplateEngine.build(base, t, opts, ok, sfx, lutPath) }
            // auto audio ducking: music goes down to t.duckBgm while people talk in the video
            val mus = TemplateEngine.music(built)
            if (t.duckBgm > 0f && mus != null && built.clips.any { it.hasAudio && !it.isPhoto }) {
                pr(0.9f)
                val job = coroutineContext[Job]
                val r = runCatching { withContext(Dispatchers.Default) { DuckingEngine.duck(ctx, built, mus, DuckSource.VOICE_IN_VIDEO, t.duckBgm, maxOf(t.duckBgm, mus.duckGapLevel), { job?.isActive == false }) } }.getOrNull()
                if (r is DuckResult.Success) built = built.copy(audio = built.audio.map {
                    if (it.id == mus.id) it.copy(gainKeys = r.keys, duckOn = true, duckLevel = t.duckBgm, duckSource = DuckSource.VOICE_IN_VIDEO,
                        duckSpeech = r.speech.map { s -> com.dk.videoeditor.model.SpeechSpan(s.startMs, s.endMs) }) else it
                })
            }
            built to missing
        }, done = { (p, missing) ->
            commit(p)
            templateId = t.id
            selection = Selection.None
            preview.seekTo(0)
            preview.play()
            toast(if (missing > 0) "\"${t.name}\" लग गया ($missing इफ़ेक्ट इंटरनेट न होने से नहीं लगे)" else "\"${t.name}\" लग गया - अब चलाकर देखें")
        })
    }

    /** Re-applies the current template with new options (title text, auto cut, sounds). */
    fun retuneTemplate(opts: TemplateOptions) {
        templateOptions = opts
        val t = templateId?.let { TemplateEngine.byId(it) } ?: return
        applyTemplate(t, opts)
    }

    /** Back to the video as it was before any template. */
    fun removeTemplate() {
        val b = templateBase ?: return
        commit(b)
        templateId = null
        toast("टेम्पलेट हटा दिया")
    }

    /** Template panel closed: keep the result, the next template starts from the current edit. */
    fun endTemplateSession() { templateBase = null; templateId = null }

    /** First lane where [start,end) does not overlap anything (unlimited lanes). */
    private fun freeLane(ranges: List<Triple<Int, Long, Long>>, start: Long, end: Long, excludeLane: Int? = null): Int {
        var lane = 0
        while (true) {
            if (lane != excludeLane && ranges.none { it.first == lane && it.second < end && it.third > start }) return lane
            lane++
        }
    }
    private fun audioLane(start: Long, end: Long, exclude: String? = null) = freeLane(project.audio.filter { it.id != exclude }.map { Triple(it.lane, it.startMs, it.endMs) }, start, end)
    private fun textLane(start: Long, end: Long, exclude: String? = null) = freeLane(project.texts.filter { it.id != exclude }.map { Triple(it.lane, it.startMs, it.endMs) }, start, end)
    private fun overlayLane(start: Long, end: Long, exclude: String? = null) = freeLane(project.overlays.filter { it.id != exclude }.map { Triple(it.lane, it.startMs, it.endMs) }, start, end)
    private fun adjustLane(start: Long, end: Long, exclude: String? = null) = freeLane(project.adjustments.filter { it.id != exclude }.map { Triple(it.lane, it.startMs, it.endMs) }, start, end)

    private var busyJob: Job? = null

    private fun <T> runBusy(label: String, cancellable: Boolean = false, block: suspend ((Float) -> Unit) -> T, done: (T) -> Unit = {}) {
        busyJob = safeScope.launch {
            busy = Busy(label, 0f, cancellable)
            try {
                val r = block { pr -> safeScope.launch(Dispatchers.Main) { busy = busy?.copy(progress = pr) } }
                done(r)
            } catch (e: kotlinx.coroutines.CancellationException) {
                busy = null
                if (cancellable) toast("Cancelled")
                throw e
            } catch (e: Throwable) {
                toast(e.message ?: "Something went wrong")
            } finally {
                busy = null
            }
        }
    }

    // ------------------------------------------------------------------ media info
    private data class MediaInfo(val durationMs: Long, val width: Int, val height: Int, val hasAudio: Boolean, val name: String, val fps: Float = 0f)

    /** Source frame rate from the container (falls back to frame count / duration). */
    private fun probeFps(uri: String, r: MediaMetadataRetriever, durationMs: Long): Float {
        runCatching {
            val ex = android.media.MediaExtractor()
            try {
                ex.setDataSource(ctx, Uri.parse(uri), null)
                for (i in 0 until ex.trackCount) {
                    val f = ex.getTrackFormat(i)
                    if (f.getString(android.media.MediaFormat.KEY_MIME)?.startsWith("video/") == true && f.containsKey(android.media.MediaFormat.KEY_FRAME_RATE)) {
                        val v = runCatching { f.getInteger(android.media.MediaFormat.KEY_FRAME_RATE).toFloat() }
                            .getOrElse { f.getFloat(android.media.MediaFormat.KEY_FRAME_RATE) }
                        if (v in 1f..1000f) return v
                    }
                }
            } finally { ex.release() }
        }
        if (android.os.Build.VERSION.SDK_INT >= 28 && durationMs > 0) {
            val n = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT)?.toLongOrNull() ?: 0
            if (n > 0) return (n * 1000f / durationMs).coerceIn(1f, 1000f)
        }
        return 0f
    }

    private fun probe(uri: String): MediaInfo {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(ctx, Uri.parse(uri))
            val d = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0
            var w = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            var h = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            val rot = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            if (rot % 180 != 0) { val t = w; w = h; h = t }
            val a = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes"
            val fps = if (w > 0) probeFps(uri, r, d) else 0f
            return MediaInfo(d, w, h, a, displayName(uri), fps)
        } catch (_: Exception) {
            return MediaInfo(PcmDecoder.durationMs(ctx, uri), 0, 0, PcmDecoder.hasAudio(ctx, uri), displayName(uri))
        } finally { r.release() }
    }

    private fun displayName(uri: String): String = try {
        ctx.contentResolver.query(Uri.parse(uri), arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        } ?: Uri.parse(uri).lastPathSegment ?: "Media"
    } catch (_: Exception) { "Media" }

    private fun persist(uri: Uri) {
        runCatching { ctx.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
    }

    private fun mimeOf(uri: Uri): String? = runCatching { ctx.contentResolver.getType(uri) }.getOrNull()
        ?: android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(android.webkit.MimeTypeMap.getFileExtensionFromUrl(uri.toString()).lowercase())
    private fun isImage(uri: Uri): Boolean = mimeOf(uri)?.startsWith("image/") == true

    // ------------------------------------------------------------------ share into the app
    /** Media shared to DK from WhatsApp / Gallery / Files, waiting for the user to choose where it goes. */
    var pendingShare by mutableStateOf<List<Uri>>(emptyList())

    /**
     * Copies shared files into the app's own storage first: WhatsApp and most apps only grant temporary
     * read access, which would be lost after the app closes and the project could not be reopened.
     * Copying streams with progress, so long videos of any length work (only limited by free storage).
     */
    /** Copies one shared item for the Thumbnail Designer (a photo, or a video whose frame is used). */
    fun importSharedForThumbnail(u: Uri, onReady: (local: Uri, isVideo: Boolean) -> Unit) {
        pendingShare = emptyList()
        safeScope.launch {
            val r = withContext(Dispatchers.IO) {
                runCatching {
                    val mime = mimeOf(u) ?: ""
                    val dir = java.io.File(ctx.filesDir, "shared").apply { mkdirs() }
                    val ext = android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(mime) ?: if (mime.startsWith("video")) "mp4" else "jpg"
                    val f = java.io.File(dir, "${System.currentTimeMillis()}_thumb.$ext")
                    ctx.contentResolver.openInputStream(u)!!.use { ins -> f.outputStream().use { ins.copyTo(it, 1 shl 20) } }
                    Uri.fromFile(f) to mime.startsWith("video")
                }.getOrNull()
            }
            if (r == null) toast("Could not read the shared file") else onReady(r.first, r.second)
        }
    }

    fun importShared(uris: List<Uri>, intoCurrent: Boolean) {
        if (uris.isEmpty()) return
        pendingShare = emptyList()
        if (!intoCurrent || !inEditor) { if (inEditor) saveNow(); newProject() }
        runBusy("Importing shared media…", cancellable = true, block = { prog ->
            withContext(Dispatchers.IO) {
                val dir = java.io.File(ctx.filesDir, "shared").apply { mkdirs() }
                val sizes = uris.map { u -> runCatching { ctx.contentResolver.query(u, arrayOf(android.provider.OpenableColumns.SIZE), null, null, null)?.use { c -> if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else -1L } ?: -1L }.getOrDefault(-1L) }
                val total = sizes.sumOf { if (it > 0) it else 0L }.coerceAtLeast(1L)
                var done = 0L
                val out = ArrayList<Pair<Uri, String>>()
                uris.forEachIndexed { i, u ->
                    val mime = mimeOf(u) ?: ""
                    val name = displayName(u.toString()).replace(Regex("[^A-Za-z0-9._-]"), "_").take(60).ifBlank { "media" }
                    val ext = if (name.contains('.')) "" else "." + (android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(mime) ?: "mp4")
                    val f = java.io.File(dir, "${System.currentTimeMillis()}_${i}_$name$ext")
                    val ok = runCatching {
                        ctx.contentResolver.openInputStream(u)!!.use { ins ->
                            f.outputStream().use { os ->
                                val buf = ByteArray(1 shl 20)
                                while (true) {
                                    if (kotlin.coroutines.coroutineContext[kotlinx.coroutines.Job]?.isActive == false) throw kotlinx.coroutines.CancellationException()
                                    val n = ins.read(buf); if (n < 0) break
                                    os.write(buf, 0, n); done += n
                                    if (sizes.all { it > 0 }) prog((done.toFloat() / total).coerceAtMost(0.99f)) else prog(i.toFloat() / uris.size)
                                }
                            }
                        }
                    }.isSuccess
                    if (!isActive) { f.delete(); out.forEach { java.io.File(it.first.path ?: "").delete() }; throw kotlinx.coroutines.CancellationException() }
                    if (ok && f.length() > 0) out += Uri.fromFile(f) to mime else { f.delete(); toast("Could not read a shared file") }
                }
                out
            }
        }, done = { files ->
            val media = files.filter { !it.second.startsWith("audio/") }.map { it.first }
            files.filter { it.second.startsWith("audio/") }.forEach { addAudioFile(it.first) }
            if (media.isNotEmpty()) addMainMedia(media)
        })
    }

    // ------------------------------------------------------------------ settings
    fun setTitle(t: String) = commit(project.copy(title = t.ifBlank { "New project" }))
    fun setSettings(s: ExportSettings) = commit(project.copy(settings = s))

    // ------------------------------------------------------------------ main track
    /** Adds videos / photos to the main track (append at end, or insert at playhead). */
    fun addMainMedia(uris: List<Uri>, atPlayhead: Boolean = false) {
        if (uris.isEmpty()) return
        runBusy("Importing…", block = { prog ->
            val clips = ArrayList<VideoClip>()
            uris.forEachIndexed { i, u ->
                persist(u)
                if (isImage(u)) {
                    val bmp = processor.loadBitmap(u.toString()) ?: return@forEachIndexed
                    val f = processor.bitmapToVideo(bmp) { prog((i + it) / uris.size) }
                    clips += VideoClip(uri = f.absolutePath, name = displayName(u.toString()), isPhoto = true, hasAudio = false,
                        sourceDurationMs = 15_000, trimEndMs = 3_000, width = bmp.width, height = bmp.height)
                } else {
                    val info = withContext(Dispatchers.IO) { probe(u.toString()) }
                    if (info.durationMs <= 0) { toast("Unsupported file: ${info.name}"); return@forEachIndexed }
                    clips += VideoClip(uri = u.toString(), name = info.name, hasAudio = info.hasAudio, sourceDurationMs = info.durationMs,
                        width = info.width, height = info.height, fps = info.fps)
                }
                prog((i + 1f) / uris.size)
            }
            clips
        }, done = { clips ->
            if (clips.isEmpty()) return@runBusy
            val list = project.clips.toMutableList()
            val insertAt = if (atPlayhead && list.isNotEmpty()) (project.clipAt(playhead)?.first ?: list.lastIndex) + 1 else list.size
            val wasEmpty = list.isEmpty()
            list.addAll(insertAt, clips)
            var settings = project.settings
            if (wasEmpty) {
                // first video decides the canvas: YouTube 16:9 fills a 16:9 frame, Reels 9:16 fills 9:16
                val first = clips.first()
                settings = settings.copy(aspect = AspectRatio.closestTo(first.width, first.height))
            }
            commit(project.copy(clips = list, settings = settings))
            selection = Selection.Clip(clips.first().id)
            offerOptimize(clips)
            clips.filter { it.hasAudio && !it.isPhoto }.forEach { prewarmAudio(it.uri) }
            prefetchStrips(clips)
        })
    }

    // ------------------------------------------------------------------ optimize for editing (proxy)
    private val prefs = ctx.getSharedPreferences("dk_prefs", android.content.Context.MODE_PRIVATE)
    /** Clips waiting for the user's "Optimize / Skip" answer (shows the dialog). */
    var optimizeAsk by mutableStateOf<List<VideoClip>>(emptyList())
    /** "Optimizing 1/2 · 45%" while proxies are being made (editing continues meanwhile). */
    var optimizeStatus by mutableStateOf<String?>(null)
    private var optimizeJob: Job? = null
    @Volatile private var optimizeCancelled = false
    val proxyEdge: Int get() = when (profile.tier) {
        com.dk.videoeditor.data.DeviceProfile.Tier.LOW -> 540
        com.dk.videoeditor.data.DeviceProfile.Tier.MID -> 720
        com.dk.videoeditor.data.DeviceProfile.Tier.HIGH -> 1080 // strong phones: Full HD editing copy, sharp live preview
    }
    val proxyFps = 30
    /** "ask", "always" or "never". */
    var optimizeMode: String
        get() = prefs.getString("optimize_mode", "ask") ?: "ask"
        set(v) { prefs.edit().putString("optimize_mode", v).apply() }

    private fun offerOptimize(clips: List<VideoClip>) {
        val heavy = clips.filter { com.dk.videoeditor.engine.media3.ProxyMaker.worthOptimizing(it, proxyEdge) }
        if (heavy.isEmpty()) return
        when (optimizeMode) {
            "always" -> optimize(heavy)
            "never" -> {}
            else -> optimizeAsk = heavy
        }
    }

    /** Optimize button in the clip tools: makes / removes the light editing copy of the selected clip. */
    fun toggleOptimizeSelected() {
        val c = selectedClip() ?: run { toast("Select a video clip"); return }
        if (c.isPhoto) { toast("Photos are already light"); return }
        if (c.proxyUri != null) {
            commit(project.copy(clips = project.clips.map { if (it.uri == c.uri) it.copy(proxyUri = null) else it }))
            toast("Editing the original file now")
        } else optimize(listOf(c))
    }

    fun answerOptimize(optimize: Boolean, remember: Boolean) {
        val list = optimizeAsk
        optimizeAsk = emptyList()
        if (remember) optimizeMode = if (optimize) "always" else "never"
        if (optimize) optimize(list) else toast("Skipped. You can optimize later from the clip tools.")
    }

    fun optimize(clips: List<VideoClip>) {
        val todo = clips.distinctBy { it.uri }.filter { !it.isPhoto }
        if (todo.isEmpty()) return
        optimizeJob?.cancel()
        optimizeCancelled = false
        optimizeJob = safeScope.launch {
            todo.forEachIndexed { i, c ->
                val label = if (todo.size > 1) "Optimizing ${i + 1}/${todo.size}" else "Optimizing for smooth editing"
                optimizeStatus = "$label · 0%"
                val f = try {
                    com.dk.videoeditor.engine.media3.ProxyMaker.make(ctx, c, proxyEdge, proxyFps, { optimizeCancelled }) { pr ->
                        optimizeStatus = "$label · ${(pr * 100).toInt()}%"
                    }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    optimizeStatus = null; toast("Optimizing cancelled - editing the original"); return@launch
                } catch (e: Exception) {
                    toast("Could not optimize ${c.name}: editing the original instead"); null
                }
                if (f != null) {
                    // swap in without an undo step (same timing, only the preview source changes)
                    setProjectInternal(project.copy(clips = project.clips.map { if (it.uri == c.uri) it.copy(proxyUri = f.absolutePath) else it }))
                    prefetchStrips(listOf(c.copy(proxyUri = f.absolutePath)))
                }
            }
            optimizeStatus = null
            toast("Optimized: smooth editing. Export still uses the original quality.")
        }
    }

    private val autoOptimized = HashSet<String>()
    init {
        // Settings → Smooth playback: a clip that keeps freezing gets its light editing copy automatically
        preview.onClipStalls = { c ->
            if (com.dk.videoeditor.engine.media3.PlaybackPrefs.autoOptimize(ctx) && !c.isPhoto && c.proxyUri == null &&
                optimizeJob?.isActive != true && autoOptimized.add(c.uri)) {
                toast("This clip keeps freezing - making a smooth editing copy (export keeps the original quality)")
                optimize(listOf(c))
            }
        }
    }

    fun cancelOptimize() { optimizeCancelled = true; optimizeJob?.cancel(); optimizeStatus = null }

    fun splitClip() {
        val c = selectedClip() ?: return
        val idx = project.clips.indexOfFirst { it.id == c.id }
        val rel = playhead - project.clipStartMs(idx)
        if (rel <= 100 || rel >= c.durationMs - 100) { toast("Move the playhead inside the clip to split"); return }
        val cut = c.sourceTimeAt(rel)
        val (a, b) = if (!c.reversed) c.copy(trimEndMs = cut) to c.copy(id = newId(), trimStartMs = cut)
        else c.copy(trimStartMs = cut) to c.copy(id = newId(), trimEndMs = cut)
        val a2 = a.copy(fadeOutMs = 0, transition = com.dk.videoeditor.model.TransitionType.NONE, keyframes = a.keyframes.filter { it.timeMs <= rel })
        val b2 = b.copy(fadeInMs = 0, keyframes = b.keyframes.filter { it.timeMs >= rel }.map { it.copy(timeMs = it.timeMs - rel) })
        val list = project.clips.toMutableList()
        list[idx] = a2; list.add(idx + 1, b2)
        commit(project.copy(clips = list))
        selection = Selection.Clip(b2.id)
    }

    fun deleteSelected() {
        when (val s = selection) {
            is Selection.Clip -> commit(project.copy(clips = project.clips.filter { it.id != s.id }))
            is Selection.Audio -> commit(project.copy(audio = project.audio.filter { it.id != s.id }))
            is Selection.Text -> commit(project.copy(texts = project.texts.filter { it.id != s.id }))
            is Selection.Overlay -> commit(project.copy(overlays = project.overlays.filter { it.id != s.id }))
            is Selection.Adjustment -> commit(project.copy(adjustments = project.adjustments.filter { it.id != s.id }))
            Selection.CaptionsTrack -> commit(project.copy(captions = Captions()))
            Selection.None -> {}
        }
        selection = Selection.None
    }

    fun copySelected() {
        clipboard = when (val s = selection) {
            is Selection.Clip -> selectedClip()?.let { ClipboardItem.ClipItem(it) }
            is Selection.Audio -> selectedAudio()?.let { ClipboardItem.AudioItem(it) }
            is Selection.Text -> selectedText()?.let { ClipboardItem.TextClip(it) }
            is Selection.Overlay -> selectedOverlay()?.let { ClipboardItem.OverlayClip(it) }
            is Selection.Adjustment -> selectedAdjustment()?.let { ClipboardItem.AdjustClip(it) }
            else -> { if (s == Selection.None) null else clipboard }
        }
        if (clipboard != null) toast("Copied")
    }

    /** Pastes the clipboard item at the playhead. */
    fun paste() {
        val t = playhead
        when (val c = clipboard) {
            null -> toast("Nothing copied yet. Select an item and tap Copy.")
            is ClipboardItem.ClipItem -> {
                val n = c.clip.copy(id = newId())
                val list = project.clips.toMutableList()
                val at = (project.clipAt(t)?.first ?: list.lastIndex) + 1
                list.add(at.coerceIn(0, list.size), n)
                commit(project.copy(clips = list)); selection = Selection.Clip(n.id)
            }
            is ClipboardItem.AudioItem -> {
                val n = c.clip.copy(id = newId(), startMs = t)
                commit(project.copy(audio = project.audio + n.copy(lane = audioLane(t, t + n.durationMs)))); selection = Selection.Audio(n.id)
            }
            is ClipboardItem.TextClip -> {
                val n = c.item.copy(id = newId(), startMs = t)
                commit(project.copy(texts = project.texts + n.copy(lane = textLane(t, t + n.durationMs)))); selection = Selection.Text(n.id)
            }
            is ClipboardItem.OverlayClip -> {
                val n = c.item.copy(id = newId(), startMs = t)
                commit(project.copy(overlays = project.overlays + n.copy(lane = overlayLane(t, t + n.durationMs)))); selection = Selection.Overlay(n.id)
            }
            is ClipboardItem.AdjustClip -> {
                val n = c.item.copy(id = newId(), startMs = t)
                commit(project.copy(adjustments = project.adjustments + n.copy(lane = adjustLane(t, t + n.durationMs)))); selection = Selection.Adjustment(n.id)
            }
        }
    }

    fun duplicateSelected() {
        when (selection) {
            is Selection.Clip -> selectedClip()?.let { c ->
                val idx = project.clips.indexOfFirst { it.id == c.id }
                val n = c.copy(id = newId())
                val list = project.clips.toMutableList(); list.add(idx + 1, n)
                commit(project.copy(clips = list)); selection = Selection.Clip(n.id)
            }
            is Selection.Audio -> selectedAudio()?.let { a ->
                val n = a.copy(id = newId(), startMs = a.endMs)
                commit(project.copy(audio = project.audio + n.copy(lane = audioLane(n.startMs, n.endMs)))); selection = Selection.Audio(n.id)
            }
            is Selection.Text -> selectedText()?.let { a ->
                val n = a.copy(id = newId(), startMs = a.endMs)
                commit(project.copy(texts = project.texts + n.copy(lane = textLane(n.startMs, n.endMs)))); selection = Selection.Text(n.id)
            }
            is Selection.Overlay -> selectedOverlay()?.let { a ->
                val n = a.copy(id = newId(), startMs = a.endMs)
                commit(project.copy(overlays = project.overlays + n.copy(lane = overlayLane(n.startMs, n.endMs)))); selection = Selection.Overlay(n.id)
            }
            is Selection.Adjustment -> selectedAdjustment()?.let { a ->
                val n = a.copy(id = newId(), startMs = a.endMs, name = if (a.isEffect) a.name else "Adjust ${project.adjustments.size + 1}")
                commit(project.copy(adjustments = project.adjustments + n.copy(lane = adjustLane(n.startMs, n.endMs)))); selection = Selection.Adjustment(n.id)
            }
            else -> {}
        }
    }

    fun moveClip(id: String, delta: Int) {
        val list = project.clips.toMutableList()
        val i = list.indexOfFirst { it.id == id }
        val j = i + delta
        if (i < 0 || j !in list.indices) return
        val c = list.removeAt(i); list.add(j, c)
        commit(project.copy(clips = list))
    }

    fun replaceClip(uri: Uri) {
        val c = selectedClip() ?: return
        persist(uri)
        runBusy("Replacing…", block = {
            if (isImage(uri)) {
                val bmp = processor.loadBitmap(uri.toString()) ?: error("Cannot read image")
                val f = processor.bitmapToVideo(bmp)
                c.copy(uri = f.absolutePath, isPhoto = true, hasAudio = false, sourceDurationMs = 15_000, trimStartMs = 0,
                    trimEndMs = (c.durationMs * c.speed).toLong().coerceAtMost(15_000), reversed = false, reversedUri = null, width = bmp.width, height = bmp.height, name = displayName(uri.toString()))
            } else {
                val info = withContext(Dispatchers.IO) { probe(uri.toString()) }
                val len = (c.durationMs * c.speed).toLong().coerceAtMost(info.durationMs)
                c.copy(uri = uri.toString(), isPhoto = false, hasAudio = info.hasAudio, sourceDurationMs = info.durationMs, trimStartMs = 0, trimEndMs = len,
                    reversed = false, reversedUri = null, width = info.width, height = info.height, name = info.name, audioExtracted = false)
            }
        }, done = { n -> commit(project.copy(clips = project.clips.map { if (it.id == c.id) n else it })) })
    }

    /** Slip: moves the source window under a fixed clip duration. */
    fun slipClip(id: String, deltaMs: Long, liveOnly: Boolean) {
        updateClip(id, liveOnly) { c ->
            val len = c.trimEndMs - c.trimStartMs
            val s = (c.trimStartMs + deltaMs).coerceIn(c.minTrimMs, c.maxTrimMs - len)
            c.copy(trimStartMs = s, trimEndMs = s + len)
        }
    }

    fun trimClip(id: String, newStartMs: Long?, newEndMs: Long?, liveOnly: Boolean = true) {
        updateClip(id, liveOnly) { c ->
            var s = newStartMs ?: c.trimStartMs
            var e = newEndMs ?: c.trimEndMs
            s = s.coerceIn(c.minTrimMs, e - 100)
            e = e.coerceIn(s + 100, c.maxTrimMs)
            c.copy(trimStartMs = s, trimEndMs = e)
        }
    }

    fun setPhotoDuration(id: String, ms: Long) = updateClip(id) { it.copy(trimEndMs = (it.trimStartMs + ms).coerceAtMost(it.sourceDurationMs)) }

    fun extractAudio() {
        val c = selectedClip() ?: return
        if (!c.hasAudio || c.isPhoto) { toast("This clip has no audio"); return }
        val idx = project.clips.indexOfFirst { it.id == c.id }
        val start = project.clipStartMs(idx)
        val a = AudioClip(uri = c.uri, name = "Audio · ${c.name}", startMs = start, sourceDurationMs = c.sourceDurationMs,
            trimStartMs = c.trimStartMs, trimEndMs = c.trimEndMs, volume = c.volume, speed = c.speed, isVoiceover = true,
            voiceEnhance = c.voiceEnhance, audioFx = c.audioFx)
        val a2 = a.copy(lane = audioLane(a.startMs, a.endMs))
        commit(project.copy(clips = project.clips.map { if (it.id == c.id) it.copy(audioExtracted = true) else it }, audio = project.audio + a2))
        ensureWaveform(a2)
        selection = Selection.Audio(a2.id)
        toast("Audio extracted to a new audio track")
    }

    fun freezeFrame() {
        val c = selectedClip() ?: return
        val idx = project.clips.indexOfFirst { it.id == c.id }
        val rel = (playhead - project.clipStartMs(idx)).coerceIn(0, c.durationMs - 1)
        runBusy("Creating freeze frame…", block = { prog ->
            val bmp = withContext(Dispatchers.IO) { processor.frameAt(c.uri, c.sourceTimeAt(rel)) } ?: error("Could not read frame")
            val f = processor.bitmapToVideo(bmp, 10_000, "freeze", prog)
            bmp to f
        }, done = { (bmp, f) ->
            val freeze = c.copy(id = newId(), uri = f.absolutePath, name = "Freeze", isPhoto = true, hasAudio = false, sourceDurationMs = 10_000,
                trimStartMs = 0, trimEndMs = 3000, speed = 1f, reversed = false, reversedUri = null, keyframes = emptyList(), width = bmp.width, height = bmp.height,
                fadeInMs = 0, fadeOutMs = 0)
            // split at playhead and insert freeze in between
            val list = project.clips.toMutableList()
            if (rel > 100 && rel < c.durationMs - 100) {
                val cut = c.sourceTimeAt(rel)
                val a = if (!c.reversed) c.copy(trimEndMs = cut) else c.copy(trimStartMs = cut)
                val b = if (!c.reversed) c.copy(id = newId(), trimStartMs = cut) else c.copy(id = newId(), trimEndMs = cut)
                list[idx] = a; list.add(idx + 1, freeze); list.add(idx + 2, b)
            } else list.add(idx + 1, freeze)
            commit(project.copy(clips = list))
            selection = Selection.Clip(freeze.id)
        })
    }

    fun reverseClip() {
        val c = selectedClip() ?: return
        if (c.reversed) { updateClip(c.id) { it.copy(reversed = false) }; toast("Reverse off"); return }
        if (c.reversedUri != null && c.reversedRangeStartMs <= c.trimStartMs && c.reversedRangeEndMs >= c.trimEndMs) {
            updateClip(c.id) { it.copy(reversed = true) }; return
        }
        runBusy("Reversing…", cancellable = true, block = { prog -> processor.reverse(c, prog) }, done = { f ->
            updateClip(c.id) { it.copy(reversed = true, reversedUri = f.absolutePath, reversedRangeStartMs = c.trimStartMs, reversedRangeEndMs = c.trimEndMs) }
        })
    }

    fun cutSilence() {
        val c = selectedClip() ?: return
        if (!c.hasAudio || c.isPhoto) { toast("This clip has no audio to analyse"); return }
        runBusy("Finding silent parts…", block = {
            withContext(Dispatchers.Default) { AudioAnalysis.silences(ctx, c.uri, c.trimStartMs, c.trimEndMs) }
        }, done = { silences ->
            if (silences.isEmpty()) { toast("No silent parts found"); return@runBusy }
            val pad = 120L
            val keep = ArrayList<Pair<Long, Long>>()
            var cur = c.trimStartMs
            for (s in silences) {
                val e = (s.startMs + pad).coerceAtMost(c.trimEndMs)
                if (e - cur > 150) keep += cur to e
                cur = (s.endMs - pad).coerceAtLeast(cur)
            }
            if (c.trimEndMs - cur > 150) keep += cur to c.trimEndMs
            val pieces = keep.mapIndexed { i, (s, e) -> c.copy(id = if (i == 0) c.id else newId(), trimStartMs = s, trimEndMs = e, reversed = false, keyframes = emptyList()) }
            val idx = project.clips.indexOfFirst { it.id == c.id }
            val list = project.clips.toMutableList()
            list.removeAt(idx); list.addAll(idx, pieces)
            val removed = silences.sumOf { it.durationMs } / 1000f
            commit(project.copy(clips = list))
            toast("Removed ${"%.1f".format(removed)}s of silence (${silences.size} parts)")
        })
    }

    fun applyFilter(id: String, filterId: String, intensity: Float, toAll: Boolean) {
        val p = project.copy(clips = project.clips.map { if (toAll || it.id == id) it.copy(filterId = filterId, filterIntensity = intensity) else it })
        commit(p)
    }

    // ------------------------------------------------------------------ cinematic colour grade (3D LUT)
    /** Which LUT is being downloaded right now (for the card spinner). */
    var lutBusy by mutableStateOf<String?>(null)
        private set

    /**
     * Puts LUT [lutId] on clip [clipId] (or every clip) with strength [k]. The LUT comes from the internet the
     * first time (~18 KB); [lutId] = null removes the grade.
     */
    fun applyLut(clipId: String, lutId: String?, k: Float, toAll: Boolean) {
        fun put(path: String?) {
            val p = project.copy(clips = project.clips.map {
                if (toAll || it.id == clipId) it.copy(lutId = lutId?.takeIf { path != null }, lutPath = path, lutIntensity = k) else it
            })
            commit(p)
        }
        if (lutId == null) { put(null); return }
        val lib = com.dk.videoeditor.engine.lut.LutLibrary
        lib.localPath(lutId)?.let { put(it); return }
        safeScope.launch {
            lutBusy = lutId
            val path = try { lib.file(lutId) } finally { lutBusy = null }
            if (path == null) toast("LUT डाउनलोड नहीं हुआ - इंटरनेट चालू करके फिर टैप करें") else put(path)
        }
    }

    /** Only changes the strength of the LUT already on the clip(s). */
    fun setLutStrength(clipId: String, k: Float, toAll: Boolean) {
        commit(project.copy(clips = project.clips.map { if ((toAll || it.id == clipId) && it.lutId != null) it.copy(lutIntensity = k) else it }))
    }

    /** Adds the user's own .cube file and puts it on [clipId]. */
    fun importLut(uri: android.net.Uri, clipId: String?, k: Float, toAll: Boolean) {
        safeScope.launch {
            val name = runCatching {
                ctx.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
            }.getOrNull()
            val info = com.dk.videoeditor.engine.lut.LutLibrary.importCube(ctx, uri, name)
            if (info == null) { toast("यह फ़ाइल 3D LUT (.cube) नहीं है"); return@launch }
            toast("\"${info.name}\" जुड़ गया - \"मेरे LUT\" में मिलेगा")
            if (clipId != null) applyLut(clipId, info.id, k, toAll)
        }
    }

    // ------------------------------------------------------------------ keyframes
    /** Adds/removes a keyframe at the playhead for the selected clip / text / overlay. */
    fun toggleKeyframe() {
        val t = playhead
        when (selection) {
            is Selection.Clip -> selectedClip()?.let { c ->
                val idx = project.clips.indexOfFirst { it.id == c.id }
                val rel = t - project.clipStartMs(idx)
                if (rel < 0 || rel > c.durationMs) return
                updateClip(c.id) { it.copy(keyframes = toggleKey(it.keyframes, it.transform, it.opacity, rel)) }
            }
            is Selection.Text -> selectedText()?.let { x ->
                val rel = t - x.startMs
                if (rel < 0 || rel > x.durationMs) return
                updateText(x.id) { it.copy(keyframes = toggleKey(it.keyframes, it.transform, it.opacity, rel)) }
            }
            is Selection.Overlay -> selectedOverlay()?.let { x ->
                val rel = t - x.startMs
                if (rel < 0 || rel > x.durationMs) return
                updateOverlay(x.id) { it.copy(keyframes = toggleKey(it.keyframes, it.transform, it.opacity, rel)) }
            }
            else -> toast("Select a clip, text or overlay to add a keyframe")
        }
    }

    /** Start time on the timeline of a clip / text / overlay (keyframe times are relative to it). */
    fun itemStartMs(sel: Selection): Long? = when (sel) {
        is Selection.Clip -> project.clips.indexOfFirst { it.id == sel.id }.takeIf { it >= 0 }?.let { project.clipStartMs(it) }
        is Selection.Text -> project.texts.firstOrNull { it.id == sel.id }?.startMs
        is Selection.Overlay -> project.overlays.firstOrNull { it.id == sel.id }?.startMs
        else -> null
    }

    fun keyframesOf(sel: Selection): List<Keyframe> = when (sel) {
        is Selection.Clip -> project.clips.firstOrNull { it.id == sel.id }?.keyframes
        is Selection.Text -> project.texts.firstOrNull { it.id == sel.id }?.keyframes
        is Selection.Overlay -> project.overlays.firstOrNull { it.id == sel.id }?.keyframes
        else -> null
    } ?: emptyList()

    private fun itemDurationMs(sel: Selection): Long = when (sel) {
        is Selection.Clip -> project.clips.firstOrNull { it.id == sel.id }?.durationMs
        is Selection.Text -> project.texts.firstOrNull { it.id == sel.id }?.durationMs
        is Selection.Overlay -> project.overlays.firstOrNull { it.id == sel.id }?.durationMs
        else -> null
    } ?: 0L

    private fun setKeys(sel: Selection, liveOnly: Boolean, f: (List<Keyframe>) -> List<Keyframe>) {
        when (sel) {
            is Selection.Clip -> updateClip(sel.id, liveOnly) { it.copy(keyframes = f(it.keyframes).sortedBy { k -> k.timeMs }) }
            is Selection.Text -> updateText(sel.id, liveOnly) { it.copy(keyframes = f(it.keyframes).sortedBy { k -> k.timeMs }) }
            is Selection.Overlay -> updateOverlay(sel.id, liveOnly) { it.copy(keyframes = f(it.keyframes).sortedBy { k -> k.timeMs }) }
            else -> {}
        }
    }

    /** Moves the keyframe at [fromMs] (item-relative) to [toMs]; returns the time it actually landed on. */
    fun moveKeyframe(sel: Selection, fromMs: Long, toMs: Long, liveOnly: Boolean): Long {
        val keys = keyframesOf(sel)
        val k = keys.firstOrNull { it.timeMs == fromMs } ?: return fromMs
        var to = toMs.coerceIn(0L, itemDurationMs(sel).coerceAtLeast(0L))
        // never land exactly on another keyframe (keeps every diamond grabbable)
        while (keys.any { it !== k && kotlin.math.abs(it.timeMs - to) < 1 }) to += 1
        if (to == fromMs) return fromMs
        setKeys(sel, liveOnly) { list -> list.map { if (it.timeMs == fromMs) it.copy(timeMs = to) else it } }
        return to
    }

    fun deleteKeyframe(sel: Selection, atMs: Long) {
        setKeys(sel, false) { list -> list.filterNot { it.timeMs == atMs } }
        toast("Keyframe removed")
    }

    fun clearKeyframes(sel: Selection) {
        if (keyframesOf(sel).isEmpty()) return
        setKeys(sel, false) { emptyList() }
        toast("All keyframes removed")
    }

    /** Plays the part of the selected clip / overlay where its animation shows ([part] 0 = In, 1 = Out, 2 = Combo). */
    fun previewAnimation(part: Int) {
        val sel = selection
        val s = itemStartMs(sel) ?: return
        val (anim, dur) = when (sel) {
            is Selection.Clip -> selectedClip()?.let { it.anim to it.durationMs }
            is Selection.Overlay -> selectedOverlay()?.let { it.anim to it.durationMs }
            else -> null
        } ?: return
        val at = when (part) { 1 -> (dur - anim.outMs - 300).coerceAtLeast(0); else -> 0L }
        preview.pause()
        preview.seekTo(s + at)
        preview.play()
    }

    /** Jumps the playhead to the keyframe (item-relative time). */
    fun seekToKeyframe(sel: Selection, relMs: Long) {
        val s = itemStartMs(sel) ?: return
        preview.pause()
        preview.seekTo(s + relMs)
    }

    /** Next / previous keyframe of the selected item relative to the playhead. */
    fun jumpKeyframe(next: Boolean) {
        val sel = selection
        val s = itemStartMs(sel) ?: return
        val rel = playhead - s
        val keys = keyframesOf(sel)
        val k = if (next) keys.firstOrNull { it.timeMs > rel + 40 } else keys.lastOrNull { it.timeMs < rel - 40 }
        if (k != null) seekToKeyframe(sel, k.timeMs) else toast(if (next) "No keyframe after the playhead" else "No keyframe before the playhead")
    }

    private fun toggleKey(keys: List<Keyframe>, base: Transform, op: Float, rel: Long): List<Keyframe> {
        val near = keys.firstOrNull { kotlin.math.abs(it.timeMs - rel) < 80 }
        if (near != null) { toast("Keyframe removed"); return keys - near }
        toast("Keyframe added at %.1fs · press & hold the diamond to move it".format(rel / 1000f))
        val (tr, o) = interpolate(keys, base, op, rel)
        return (keys + Keyframe(rel, tr, o)).sortedBy { it.timeMs }
    }

    fun keyframeAtPlayhead(): Boolean {
        val t = playhead
        return when (selection) {
            is Selection.Clip -> selectedClip()?.let { c -> val idx = project.clips.indexOfFirst { it.id == c.id }; val rel = t - project.clipStartMs(idx); c.keyframes.any { kotlin.math.abs(it.timeMs - rel) < 80 } } ?: false
            is Selection.Text -> selectedText()?.let { x -> x.keyframes.any { kotlin.math.abs(it.timeMs - (t - x.startMs)) < 80 } } ?: false
            is Selection.Overlay -> selectedOverlay()?.let { x -> x.keyframes.any { kotlin.math.abs(it.timeMs - (t - x.startMs)) < 80 } } ?: false
            else -> false
        }
    }

    /**
     * Canvas gesture on a transformable element. If the element has keyframes, the keyframe at
     * the playhead is created/updated (CapCut-style auto keyframing); otherwise the base transform changes.
     */
    // ------------------------------------------------------------------ fit / fill
    private fun fitTargetClip(): Pair<Int, VideoClip>? {
        (selection as? Selection.Clip)?.let { s -> val i = project.clips.indexOfFirst { it.id == s.id }; if (i >= 0) return i to project.clips[i] }
        return project.clipAt(playhead)?.let { (i, _) -> i to project.clips[i] }
    }

    private fun fillScale(c: VideoClip): Float {
        val (w, h) = project.settings.previewSize(1080)
        val cw = c.width * (c.crop.right - c.crop.left).coerceAtLeast(0.01f)
        val ch = c.height * (c.crop.bottom - c.crop.top).coerceAtLeast(0.01f)
        val fit = minOf(w / cw, h / ch)
        val fill = maxOf(w / cw, h / ch)
        return fill / fit
    }

    /** True when the clip under the playhead currently covers the whole canvas. */
    fun isClipFilled(): Boolean {
        val c = fitTargetClip()?.second ?: return false
        val fs = fillScale(c)
        return fs > 1.001f && kotlin.math.abs(c.transform.scale - fs) < 0.01f && kotlin.math.abs(c.transform.x - 0.5f) < 0.01f && kotlin.math.abs(c.transform.y - 0.5f) < 0.01f
    }

    /** One tap: Fit (whole video visible, centred) <-> Fill (covers the selected ratio, no black bars). */
    fun toggleFit() {
        val (_, c) = fitTargetClip() ?: return
        val target = if (isClipFilled()) 1f else fillScale(c)
        fun tr(t: Transform) = t.copy(x = 0.5f, y = 0.5f, scale = target, rotation = 0f)
        updateClip(c.id) { it.copy(transform = tr(it.transform), keyframes = it.keyframes.map { k -> k.copy(transform = tr(k.transform)) }) }
        toast(if (target == 1f) "Fit: full video visible" else "Fill: video covers the frame")
    }

    fun transformSelected(liveOnly: Boolean, f: (Transform) -> Transform) {
        val t = playhead
        fun apply(keys: List<Keyframe>, base: Transform, op: Float, rel: Long): Pair<List<Keyframe>, Transform> {
            if (keys.isEmpty()) return keys to f(base)
            val (cur, o) = interpolate(keys, base, op, rel)
            val near = keys.firstOrNull { kotlin.math.abs(it.timeMs - rel) < 80 }
            val nk = if (near != null) keys.map { if (it === near) it.copy(transform = f(it.transform)) else it }
            else (keys + Keyframe(rel, f(cur), o)).sortedBy { it.timeMs }
            return nk to base
        }
        when (selection) {
            is Selection.Clip -> selectedClip()?.let { c ->
                val rel = t - project.clipStartMs(project.clips.indexOfFirst { it.id == c.id })
                updateClip(c.id, liveOnly) { val (k, b) = apply(it.keyframes, it.transform, it.opacity, rel); it.copy(keyframes = k, transform = b) }
            }
            is Selection.Text -> selectedText()?.let { x ->
                updateText(x.id, liveOnly) { val (k, b) = apply(it.keyframes, it.transform, it.opacity, t - it.startMs); it.copy(keyframes = k, transform = b) }
            }
            is Selection.Overlay -> selectedOverlay()?.let { x ->
                updateOverlay(x.id, liveOnly) { val (k, b) = apply(it.keyframes, it.transform, it.opacity, t - it.startMs); it.copy(keyframes = k, transform = b) }
            }
            else -> {}
        }
    }

    // ------------------------------------------------------------------ audio track
    fun addAudioFile(uri: Uri, extractedFromVideo: Boolean = false) {
        val persisted = runCatching { ctx.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }.isSuccess
        runBusy(if (extractedFromVideo) "Extracting audio…" else "Adding audio…", block = {
            withContext(Dispatchers.IO) { readableAudio(uri, extractedFromVideo, copy = !persisted && !extractedFromVideo) }
        }, done = { (u, info) ->
            val start = playhead
            val a = AudioClip(uri = u, name = if (extractedFromVideo) "Extracted · ${info.name}" else info.name, startMs = start,
                sourceDurationMs = info.durationMs, isVoiceover = false)
            val a2 = a.copy(lane = audioLane(a.startMs, a.endMs))
            commit(project.copy(audio = project.audio + a2))
            selection = Selection.Audio(a2.id)
            ensureWaveform(a2)
        })
    }

    /**
     * Makes sure an audio file (or the sound of a video) can really be played and measured.
     * Some file managers / cloud apps give a link the media reader can't open, or only a temporary
     * permission (the music was gone after reopening the project): then a private copy is used.
     */
    private fun readableAudio(uri: Uri, fromVideo: Boolean, copy: Boolean): Pair<String, MediaInfo> {
        val name = displayName(uri.toString())
        fun check(u: String): MediaInfo? {
            if (!PcmDecoder.hasAudio(ctx, u)) return null
            val info = probe(u)
            val d = info.durationMs.takeIf { it > 0 } ?: PcmDecoder.durationMs(ctx, u)
            return if (d > 0) info.copy(durationMs = d, name = name) else null
        }
        if (!copy) check(uri.toString())?.let { return uri.toString() to it }
        val local = runCatching {
            val dir = java.io.File(ctx.filesDir, "audio").apply { mkdirs() }
            val ext = name.substringAfterLast('.', "").takeIf { it.length in 2..4 }
                ?: android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(mimeOf(uri) ?: "") ?: "m4a"
            val f = java.io.File(dir, "a_${System.currentTimeMillis()}.$ext")
            ctx.contentResolver.openInputStream(uri)!!.use { ins -> f.outputStream().use { ins.copyTo(it, 1 shl 20) } }
            f
        }.getOrNull()
        if (local != null) {
            check(local.absolutePath)?.let { return local.absolutePath to it }
            local.delete()
        }
        if (copy) check(uri.toString())?.let { return uri.toString() to it }
        error(if (fromVideo) "This video has no sound track" else "This audio format can't be read on this phone. Try an MP3, M4A, WAV or OGG file.")
    }

    /** Adds a downloaded library sound (SFX or background music) at the playhead. */
    /**
     * Adds a library sound at the playhead, or at [atMs]. [centerOnAt]: the middle of a short SFX lands on [atMs]
     * (a whoosh peaks right on the cut). [select] = false keeps the current panel / selection (Transition panel).
     */
    fun addLibrarySound(path: String, name: String, isSfx: Boolean, atMs: Long? = null, centerOnAt: Boolean = false, select: Boolean = true) {
        safeScope.launch {
            val d = withContext(Dispatchers.IO) { probe(path).durationMs.takeIf { it > 0 } ?: PcmDecoder.durationMs(ctx, path) }
            if (d <= 0) { toast("Could not read this sound, please try again"); return@launch }
            val at = atMs ?: playhead
            val start = (if (centerOnAt) at - minOf(d, 1200L) / 2 else at).coerceAtLeast(0)
            val a = AudioClip(uri = path, name = name, startMs = start, sourceDurationMs = d, isSfx = isSfx)
            // background music: not longer than the video
            val a1 = if (!isSfx && atMs != null && project.durationMs > 1000 && d > project.durationMs - start) a.copy(trimEndMs = project.durationMs - start) else a
            val a2 = a1.copy(lane = audioLane(a1.startMs, a1.endMs))
            commit(project.copy(audio = project.audio + a2))
            if (select) selection = Selection.Audio(a2.id)
            ensureWaveform(a2)
            toast(if (isSfx) "Sound effect added: $name" else "Music added: $name")
        }
    }

    private val prewarmDispatcher = Dispatchers.IO.limitedParallelism(1)

    // ------------------------------------------------------------------ preview quality
    private val qPrefs = ctx.getSharedPreferences("dk_prefs", android.content.Context.MODE_PRIVATE)
    /** Low / Medium / High / Ultra preview. Default follows how strong this phone is. */
    var previewQuality by mutableStateOf(
        qPrefs.getString("preview_quality", null)?.let { n -> runCatching { com.dk.videoeditor.model.PreviewQuality.valueOf(n) }.getOrNull() }
            ?: when (profile.tier) {
                // one step sharper than before: 360p looked blurry next to the HD cards
                com.dk.videoeditor.data.DeviceProfile.Tier.LOW -> com.dk.videoeditor.model.PreviewQuality.MEDIUM
                com.dk.videoeditor.data.DeviceProfile.Tier.MID -> com.dk.videoeditor.model.PreviewQuality.HIGH
                com.dk.videoeditor.data.DeviceProfile.Tier.HIGH -> com.dk.videoeditor.model.PreviewQuality.ULTRA
            }
    ); private set

    init { preview.setPreviewEdge(previewQuality.edge, byUser = qPrefs.contains("preview_quality")) }

    fun choosePreviewQuality(q: com.dk.videoeditor.model.PreviewQuality) {
        previewQuality = q
        qPrefs.edit().putString("preview_quality", q.name).apply()
        preview.setPreviewEdge(q.edge, byUser = true)
        toast("प्रीव्यू: ${q.label} (${q.edge}p)। रुका हुआ फ्रेम हमेशा HD दिखता है। एक्सपोर्ट क्वालिटी पर असर नहीं।")
    }

    /** Loads the whole filmstrip of these clips in the background (full video visible on the timeline). */
    fun prefetchStrips(clips: List<VideoClip>) {
        clips.filter { !it.isPhoto }.forEach { c ->
            safeScope.launch { runCatching { thumbs.prefetch(c.proxyUri ?: c.uri, 0, c.sourceDurationMs, profile.thumbHeightPx) } }
        }
    }

    /**
     * Decodes a video's / voice-over's sound in the background right after import, so speech
     * detection (ducking, captions) is almost instant when the user taps it.
     */
    fun prewarmAudio(uri: String) {
        if (PcmDecoder.isCached(ctx, uri)) return
        safeScope.launch(prewarmDispatcher) { runCatching { PcmDecoder.decode(ctx, uri) } }
    }

    fun addVoiceover(path: String, durationMs: Long, startMs: Long) {
        if (durationMs < 200) { toast("Recording too short"); return }
        val a = AudioClip(uri = path, name = "Voiceover ${project.audio.count { it.isVoiceover } + 1}", startMs = startMs, sourceDurationMs = durationMs, isVoiceover = true)
        val a2 = a.copy(lane = audioLane(a.startMs, a.endMs))
        commit(project.copy(audio = project.audio + a2))
        selection = Selection.Audio(a2.id)
        ensureWaveform(a2)
    }

    fun addSfx(id: String) {
        safeScope.launch {
            val f = withContext(Dispatchers.IO) { SfxLibrary.file(ctx, id) }
            val s = SfxLibrary.all.first { it.id == id }
            val a = AudioClip(uri = f.absolutePath, name = s.name, startMs = playhead, sourceDurationMs = s.durationMs, isSfx = true)
            val a2 = a.copy(lane = audioLane(a.startMs, a.endMs))
            commit(project.copy(audio = project.audio + a2))
            selection = Selection.Audio(a2.id)
            ensureWaveform(a2)
        }
    }

    fun addSfxFile(uri: Uri) {
        persist(uri)
        safeScope.launch {
            val info = withContext(Dispatchers.IO) { probe(uri.toString()) }
            val a = AudioClip(uri = uri.toString(), name = info.name, startMs = playhead, sourceDurationMs = info.durationMs, isSfx = true)
            val a2 = a.copy(lane = audioLane(a.startMs, a.endMs))
            commit(project.copy(audio = project.audio + a2)); selection = Selection.Audio(a2.id); ensureWaveform(a2)
        }
    }

    fun ensureWaveform(a: AudioClip) {
        if (waveforms.containsKey(a.uri) || analysing.containsKey(a.uri)) return
        analysing[a.uri] = "Analysing..."
        safeScope.launch {
            val w = withContext(Dispatchers.IO) { runCatching { AudioAnalysis.waveform(ctx, a.uri) }.getOrNull() }
            if (w != null) waveforms[a.uri] = w
            analysing.remove(a.uri)
        }
    }

    fun splitAudio() {
        val a = selectedAudio() ?: return
        val rel = playhead - a.startMs
        if (rel <= 50 || rel >= a.durationMs - 50) { toast("Move the playhead inside the audio to split"); return }
        val cut = a.trimStartMs + (rel * a.speed).toLong()
        val first = a.copy(trimEndMs = cut, fadeOutMs = 0, gainKeys = a.gainKeys.filter { it.timeMs <= rel })
        val second = a.copy(id = newId(), startMs = a.startMs + rel, trimStartMs = cut, fadeInMs = 0,
            gainKeys = a.gainKeys.filter { it.timeMs >= rel }.map { it.copy(timeMs = it.timeMs - rel) },
            beats = a.beats)
        commit(project.copy(audio = project.audio.flatMap { if (it.id == a.id) listOf(first, second) else listOf(it) }))
        selection = Selection.Audio(second.id)
    }

    fun replaceAudio(uri: Uri) {
        val a = selectedAudio() ?: return
        persist(uri)
        safeScope.launch {
            val info = withContext(Dispatchers.IO) { probe(uri.toString()) }
            if (info.durationMs <= 0) { toast("Unsupported audio file"); return@launch }
            val n = a.copy(uri = uri.toString(), name = info.name, sourceDurationMs = info.durationMs, trimStartMs = 0,
                trimEndMs = minOf(info.durationMs, (a.durationMs * a.speed).toLong()), gainKeys = emptyList(), beats = emptyList())
            updateAudio(a.id) { n }
            ensureWaveform(n)
        }
    }

    fun slipAudio(id: String, deltaMs: Long, liveOnly: Boolean) = updateAudio(id, liveOnly) { a ->
        val len = a.trimEndMs - a.trimStartMs
        val s = (a.trimStartMs + deltaMs).coerceIn(0, a.sourceDurationMs - len)
        a.copy(trimStartMs = s, trimEndMs = s + len)
    }

    fun detectBeats() {
        val a = selectedAudio() ?: return
        if (a.beats.isNotEmpty()) { updateAudio(a.id) { it.copy(beats = emptyList()) }; toast("Beat marks removed"); return }
        runBusy("Detecting beats…", block = { withContext(Dispatchers.Default) { AudioAnalysis.beats(ctx, a.uri, a.trimStartMs, a.trimEndMs) } }, done = { b ->
            if (b.isEmpty()) toast("No clear beats found") else {
                updateAudio(a.id) { it.copy(beats = b) }
                toast("${b.size} beats marked on the audio track")
            }
        })
    }

    /** Auto volume ducking of the selected music clip. */
    fun applyDucking(source: DuckSource, level: Float, gapLevel: Float? = null) {
        val a = selectedAudio() ?: return
        val gap = (gapLevel ?: a.duckGapLevel).coerceIn(level, 1f)
        runBusy("Detecting speech…", cancellable = true, block = { prog ->
            val job = coroutineContext[Job]
            withContext(Dispatchers.Default) { DuckingEngine.duck(ctx, project, a, source, level, gap, { job?.isActive == false }, prog) }
        }, done = { r ->
            when (r) {
                DuckResult.NoSpeech -> toast("Unable to duck volume because no speech was detected.")
                is DuckResult.Success -> {
                    updateAudio(a.id) { it.copy(gainKeys = r.keys, duckOn = true, duckLevel = level, duckGapLevel = gap, duckSource = source,
                        duckSpeech = r.speech.map { s -> com.dk.videoeditor.model.SpeechSpan(s.startMs, s.endMs) }) }
                    toast("Ducking applied to ${r.speech.size} speech parts")
                }
            }
        })
    }

    /**
     * Instant re-tune of an already analysed clip: new talking / between levels or speed are applied
     * straight away (no speech detection again), so the sliders work live while the video plays.
     */
    fun retuneDucking(level: Float? = null, gapLevel: Float? = null, speed: com.dk.videoeditor.model.DuckSpeed? = null, liveOnly: Boolean = false) {
        val a = selectedAudio() ?: return
        val lv = (level ?: a.duckLevel).coerceIn(0f, 1f)
        val gp = (gapLevel ?: a.duckGapLevel).coerceIn(lv, 1f)
        val sp = speed ?: a.duckSpeed
        if (a.duckSpeech.isEmpty()) {
            // not analysed yet: just remember the settings (Apply runs the analysis)
            updateAudio(a.id, liveOnly) { it.copy(duckLevel = lv, duckGapLevel = gp, duckSpeed = sp) }
            return
        }
        val speech = a.duckSpeech.map { com.dk.videoeditor.engine.audio.TimeRange(it.startMs, it.endMs) }
        val keys = DuckingEngine.buildKeys(speech, a.startMs, a.durationMs, lv, gp, DuckingEngine.cachedEnvelope(a), sp.attackMs, sp.releaseMs, sp.holdMs)
        updateAudio(a.id, liveOnly) { it.copy(gainKeys = keys, duckOn = true, duckLevel = lv, duckGapLevel = gp, duckSpeed = sp) }
    }

    /** One-tap ducking switch: first tap analyses, then toggles on/off without re-analysing. */
    fun toggleDucking() {
        val a = selectedAudio() ?: return
        if (a.gainKeys.isEmpty()) {
            val src = if (project.audio.any { it.isVoiceover && it.id != a.id }) DuckSource.VOICEOVER else a.duckSource
            applyDucking(src, a.duckLevel)
        } else {
            updateAudio(a.id) { it.copy(duckOn = !it.duckOn) }
            toast(if (!a.duckOn) "Ducking ON" else "Ducking OFF")
        }
    }

    /** Ducked gain (0..1) of [a] at timeline time [t], or null when not ducking right now. */
    fun duckGainAt(a: AudioClip, t: Long): Float? {
        if (!a.duckActive || t < a.startMs || t > a.endMs) return null
        val g = com.dk.videoeditor.model.gainAt(a.gainKeys, t - a.startMs)
        return if (g < 0.97f) g else null
    }

    fun clearDucking() { selectedAudio()?.let { a -> updateAudio(a.id) { it.copy(gainKeys = emptyList(), duckSpeech = emptyList()) } } }

    // ------------------------------------------------------------------ Move buttons (tap = step, hold = fast)
    val uiScope get() = viewModelScope

    fun layerStartMs(sel: Selection): Long? = when (sel) {
        is Selection.Clip -> project.clips.indexOfFirst { it.id == sel.id }.takeIf { it >= 0 }?.let { project.clipStartMs(it) }
        is Selection.Audio -> project.audio.firstOrNull { it.id == sel.id }?.startMs
        is Selection.Text -> project.texts.firstOrNull { it.id == sel.id }?.startMs
        is Selection.Overlay -> project.overlays.firstOrNull { it.id == sel.id }?.startMs
        is Selection.Adjustment -> project.adjustments.firstOrNull { it.id == sel.id }?.startMs
        else -> null
    }

    fun clipIndex(sel: Selection): Int = (sel as? Selection.Clip)?.let { s -> project.clips.indexOfFirst { it.id == s.id } } ?: -1

    /** Moves the selected main-track clip one place; the playhead jumps to its new start. */
    fun moveSelectedClip(dir: Int) {
        val s = selection as? Selection.Clip ?: return
        val i = clipIndex(s); val j = i + dir
        if (i < 0 || j !in project.clips.indices) return
        moveClip(s.id, dir)
        preview.seekTo(project.clipStartMs(j))
    }

    private var nudging = false
    private var gliding = false

    /**
     * Shifts the selected layer by [deltaMs] (live). The cursor / timeline moves by the same
     * amount, so the item glides along under the finger instead of jumping to the cursor.
     * False when it already sits at 0.
     */
    fun nudgeSelected(deltaMs: Long): Boolean {
        val sel = selection
        val cur = layerStartMs(sel) ?: return false
        val to = (cur + deltaMs).coerceAtLeast(0)
        if (to == cur) return false
        if (preview.playing.value) preview.pause()
        moveItem(sel, to, 0, liveOnly = true)
        nudging = true
        gliding = true
        preview.scrubTo(preview.position.value + (to - cur))
        return true
    }

    /** Glides the timeline (white cursor) by [deltaMs]; nothing on the timeline changes. */
    fun glideTimeline(deltaMs: Long): Boolean {
        val cur = preview.position.value
        val to = (cur + deltaMs).coerceIn(0, maxOf(0, project.durationMs))
        if (to == cur) return false
        if (preview.playing.value) preview.pause()
        gliding = true
        preview.scrubTo(to)
        return true
    }

    fun endGlide() {
        if (nudging) { nudging = false; endLive() }
        if (gliding) { gliding = false; preview.endScrub() }
    }

    // ------------------------------------------------------------------ generic timeline moves
    fun moveItem(sel: Selection, newStartMs: Long, laneDelta: Int, liveOnly: Boolean) {
        val s = newStartMs.coerceAtLeast(0)
        when (sel) {
            is Selection.Audio -> updateAudio(sel.id, liveOnly) { it.copy(startMs = s, lane = (it.lane + laneDelta).coerceAtLeast(0)) }
            is Selection.Text -> updateText(sel.id, liveOnly) { it.copy(startMs = s, lane = (it.lane + laneDelta).coerceAtLeast(0)) }
            is Selection.Overlay -> updateOverlay(sel.id, liveOnly) { it.copy(startMs = s, lane = (it.lane + laneDelta).coerceAtLeast(0)) }
            is Selection.Adjustment -> updateAdjustment(sel.id, liveOnly) { it.copy(startMs = s, lane = (it.lane + laneDelta).coerceAtLeast(0)) }
            else -> {}
        }
    }

    /**
     * Stretches a layer along the video. [full] = cover the whole video (start at 0),
     * otherwise extend from its current start up to the end of the video.
     */
    fun extendItem(sel: Selection, full: Boolean) {
        val end = project.videoDurationMs.takeIf { it > 0 } ?: run { toast("Add a video first"); return }
        fun range(start: Long): Pair<Long, Long> { val s = if (full) 0L else start.coerceAtMost(end - 100); return s to (end - s).coerceAtLeast(100) }
        when (sel) {
            is Selection.Text -> updateText(sel.id) { x -> val (s, d) = range(x.startMs); x.copy(startMs = s, durationMs = d) }
            is Selection.Adjustment -> updateAdjustment(sel.id) { x -> val (s, d) = range(x.startMs); x.copy(startMs = s, durationMs = d) }
            is Selection.Overlay -> updateOverlay(sel.id) { x ->
                val (s, d) = range(x.startMs)
                val limited = (x.kind == OverlayKind.VIDEO && !x.loop) || x.kind == OverlayKind.CUTOUT_SEQUENCE
                x.copy(startMs = s, durationMs = if (limited) d.coerceAtMost(x.sourceDurationMs - x.trimStartMs) else d)
            }
            is Selection.Audio -> updateAudio(sel.id) { a ->
                val (s, d) = range(a.startMs)
                val e = (a.trimStartMs + (d * a.speed).toLong()).coerceAtMost(a.sourceDurationMs)
                if (e - a.trimStartMs < (d * a.speed).toLong()) toast("Audio is shorter than the video, extended to its full length")
                a.copy(startMs = s, trimEndMs = e.coerceAtLeast(a.trimStartMs + 100))
            }
            else -> {}
        }
    }

    /** Trim of non-main items. [left] = trim the start edge. */
    fun trimItem(sel: Selection, left: Boolean, deltaMs: Long, liveOnly: Boolean) {
        when (sel) {
            is Selection.Audio -> updateAudio(sel.id, liveOnly) { a ->
                if (left) {
                    val d = deltaMs.coerceIn(-a.trimStartMs, a.durationMs - 100)
                    a.copy(startMs = (a.startMs + d).coerceAtLeast(0), trimStartMs = a.trimStartMs + (d * a.speed).toLong())
                } else {
                    val e = (a.trimEndMs + (deltaMs * a.speed).toLong()).coerceIn(a.trimStartMs + 100, a.sourceDurationMs)
                    a.copy(trimEndMs = e)
                }
            }
            is Selection.Text -> updateText(sel.id, liveOnly) { x ->
                if (left) { val d = deltaMs.coerceIn(-x.startMs, x.durationMs - 100); x.copy(startMs = x.startMs + d, durationMs = x.durationMs - d) }
                else x.copy(durationMs = (x.durationMs + deltaMs).coerceAtLeast(100))
            }
            is Selection.Overlay -> updateOverlay(sel.id, liveOnly) { x ->
                val limited = (x.kind == OverlayKind.VIDEO && !x.loop) || x.kind == OverlayKind.CUTOUT_SEQUENCE
                if (left) {
                    val minD = if (limited) -x.trimStartMs else -x.startMs
                    val d = deltaMs.coerceIn(maxOf(minD, -x.startMs), x.durationMs - 100)
                    x.copy(startMs = x.startMs + d, durationMs = x.durationMs - d, trimStartMs = if (limited) x.trimStartMs + d else 0)
                } else {
                    val maxDur = if (limited) x.sourceDurationMs - x.trimStartMs else Long.MAX_VALUE
                    x.copy(durationMs = (x.durationMs + deltaMs).coerceIn(100, maxDur))
                }
            }
            is Selection.Adjustment -> updateAdjustment(sel.id, liveOnly) { x ->
                if (left) { val d = deltaMs.coerceIn(-x.startMs, x.durationMs - 100); x.copy(startMs = x.startMs + d, durationMs = x.durationMs - d) }
                else x.copy(durationMs = (x.durationMs + deltaMs).coerceAtLeast(100))
            }
            else -> {}
        }
    }

    fun splitGeneric() {
        val t = playhead
        when (selection) {
            is Selection.Clip -> splitClip()
            is Selection.Audio -> splitAudio()
            is Selection.Text -> selectedText()?.let { x ->
                val rel = t - x.startMs; if (rel <= 50 || rel >= x.durationMs - 50) return toast("Move the playhead inside the text")
                val b = x.copy(id = newId(), startMs = t, durationMs = x.durationMs - rel, keyframes = emptyList())
                commit(project.copy(texts = project.texts.flatMap { if (it.id == x.id) listOf(it.copy(durationMs = rel), b) else listOf(it) })); selection = Selection.Text(b.id)
            }
            is Selection.Overlay -> selectedOverlay()?.let { x ->
                val rel = t - x.startMs; if (rel <= 50 || rel >= x.durationMs - 50) return toast("Move the playhead inside the overlay")
                val b = x.copy(id = newId(), startMs = t, durationMs = x.durationMs - rel, trimStartMs = x.trimStartMs + rel, keyframes = emptyList())
                commit(project.copy(overlays = project.overlays.flatMap { if (it.id == x.id) listOf(it.copy(durationMs = rel), b) else listOf(it) })); selection = Selection.Overlay(b.id)
            }
            is Selection.Adjustment -> selectedAdjustment()?.let { x ->
                val rel = t - x.startMs; if (rel <= 50 || rel >= x.durationMs - 50) return toast("Move the playhead inside the layer")
                val b = x.copy(id = newId(), startMs = t, durationMs = x.durationMs - rel, name = if (x.isEffect) x.name else "Adjust ${project.adjustments.size + 1}")
                commit(project.copy(adjustments = project.adjustments.flatMap { if (it.id == x.id) listOf(it.copy(durationMs = rel), b) else listOf(it) })); selection = Selection.Adjustment(b.id)
            }
            else -> {}
        }
    }

    // ------------------------------------------------------------------ text
    fun addText(): TextItem {
        val t = playhead
        val x = TextItem(text = "", startMs = t, durationMs = 3000)
        val x2 = x.copy(lane = textLane(x.startMs, x.endMs))
        commit(project.copy(texts = project.texts + x2))
        selection = Selection.Text(x2.id)
        return x2
    }

    private var textPreviewJob: Job? = null

    /** Plays the In (or Out) part of a text so a newly picked animation is seen right away. */
    fun previewText(id: String, inPhase: Boolean) {
        val tx = project.texts.firstOrNull { it.id == id } ?: return
        val st = tx.style
        val from = if (inPhase) tx.startMs else (tx.endMs - st.outMs - 300).coerceAtLeast(tx.startMs)
        val len = if (inPhase) (st.inMs + 400).toLong() else (tx.endMs - from)
        textPreviewJob?.cancel()
        preview.seekTo(from)
        if (project.clips.isEmpty()) return
        preview.play()
        textPreviewJob = safeScope.launch {
            delay(len.coerceIn(300, 4000))
            preview.pause()
            if (!inPhase) preview.seekTo(tx.startMs + tx.durationMs / 2)
        }
    }

    fun applyTextStyleToAll(style: TextStyle) = commit(project.copy(texts = project.texts.map { it.copy(style = style) }))

    fun removeEmptyTexts() {
        if (project.texts.any { it.text.isBlank() }) {
            val p = project.copy(texts = project.texts.filter { it.text.isNotBlank() })
            commit(p); validateSelection()
        }
    }

    // ------------------------------------------------------------------ overlays / stickers / doodle
    fun addOverlay(uri: Uri) {
        persist(uri)
        runBusy("Adding overlay…", block = {
            withContext(Dispatchers.IO) {
                if (isImage(uri)) {
                    val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    ctx.contentResolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it, null, o) }
                    OverlayItem(kind = OverlayKind.PHOTO, startMs = playhead, durationMs = 3000, uri = uri.toString(), width = o.outWidth, height = o.outHeight, name = displayName(uri.toString()))
                } else {
                    val info = probe(uri.toString())
                    OverlayItem(kind = OverlayKind.VIDEO, startMs = playhead, durationMs = info.durationMs, sourceDurationMs = info.durationMs, uri = uri.toString(),
                        width = info.width, height = info.height, name = info.name)
                }
            }
        }, done = { o ->
            val o2 = o.copy(lane = overlayLane(o.startMs, o.endMs))
            commit(project.copy(overlays = project.overlays + o2)); selection = Selection.Overlay(o2.id)
        })
    }

    fun addEmojiSticker(emoji: String) {
        val o = OverlayItem(kind = OverlayKind.STICKER_EMOJI, startMs = playhead, durationMs = 3000, emoji = emoji, transform = Transform(scale = 1f), name = emoji)
        val o2 = o.copy(lane = overlayLane(o.startMs, o.endMs))
        commit(project.copy(overlays = project.overlays + o2)); selection = Selection.Overlay(o2.id)
    }

    fun addImageSticker(uri: Uri) {
        persist(uri)
        safeScope.launch {
            val o = withContext(Dispatchers.IO) {
                val opt = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                ctx.contentResolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it, null, opt) }
                OverlayItem(kind = OverlayKind.STICKER_IMAGE, startMs = playhead, durationMs = 3000, uri = uri.toString(), width = opt.outWidth, height = opt.outHeight,
                    transform = Transform(scale = 0.35f), name = "Sticker")
            }
            val o2 = o.copy(lane = overlayLane(o.startMs, o.endMs))
            commit(project.copy(overlays = project.overlays + o2)); selection = Selection.Overlay(o2.id)
        }
    }

    fun addDoodle(strokes: List<DoodleStroke>) {
        if (strokes.none { !it.eraser }) return
        val o = OverlayItem(kind = OverlayKind.DOODLE, startMs = playhead, durationMs = 3000, strokes = strokes, transform = Transform(scale = 1f), name = "Doodle")
        val o2 = o.copy(lane = overlayLane(o.startMs, o.endMs))
        commit(project.copy(overlays = project.overlays + o2)); selection = Selection.Overlay(o2.id)
    }

    // ------------------------------------------------------------------ cutout
    /** Auto cutout (ML Kit) or custom brush mask, for the selected clip or photo overlay. */
    fun cutout(customMask: Bitmap?, hd: Boolean = com.dk.videoeditor.engine.cutout.HdSegmenter.isReady) {
        val clip = selectedClip()
        val ov = selectedOverlay()
        if (ov != null && (ov.kind == OverlayKind.PHOTO || ov.kind == OverlayKind.STICKER_IMAGE)) {
            runBusy(if (customMask != null) "Cutting out…" else if (hd) "Removing background (HD AI)…" else "Cutting out (on-device AI)…", block = {
                val src = withContext(Dispatchers.IO) { cutout.loadPhoto(ov.uri!!) } ?: error("Cannot read image")
                val res = if (customMask != null) cutout.customCut(src, customMask) else cutout.autoCut(src, hd)
                withContext(Dispatchers.IO) { cutout.savePng(res, "cut_${ov.id}_${System.currentTimeMillis()}") } to res
            }, done = { (f, b) ->
                updateOverlay(ov.id) { it.copy(uri = Uri.fromFile(f).toString(), width = b.width, height = b.height, kind = OverlayKind.STICKER_IMAGE) }
                if (customMask == null) com.dk.videoeditor.engine.cutout.HdSegmenter.lastError?.let { toast(it) }
            })
            return
        }
        if (clip == null) { toast("Select a video clip or a photo overlay"); return }
        val idx = project.clips.indexOfFirst { it.id == clip.id }
        val start = project.clipStartMs(idx)
        val placeholder = OverlayItem(kind = OverlayKind.CUTOUT_SEQUENCE, startMs = start, durationMs = clip.durationMs, status = "Cutting out...", name = "Cutout",
            transform = clip.transform.copy(scale = clip.transform.scale), sourceDurationMs = clip.durationMs)
        val ph = placeholder.copy(lane = overlayLane(placeholder.startMs, placeholder.endMs))
        project = project.copy(overlays = project.overlays + ph)
        val fps = when (profile.tier) { DeviceProfile.Tier.LOW -> 8f; DeviceProfile.Tier.MID -> 12f; DeviceProfile.Tier.HIGH -> 15f }
        safeScope.launch {
            try {
                val res = cutout.cutVideo(clip, fps, customMask, hd) { pr ->
                    safeScope.launch(Dispatchers.Main) {
                        project = project.copy(overlays = project.overlays.map { if (it.id == ph.id) it.copy(status = "Cutting out... ${(pr * 100).toInt()}%") else it })
                    }
                }
                // size the cut-out like the main clip (fit inside canvas)
                val (W, H) = project.settings.outputSize()
                val fit = minOf(W.toFloat() / res.width, H.toFloat() / res.height)
                val scale = res.width * fit / W * clip.transform.scale
                val done = ph.copy(status = null, frameDir = res.dir, frameFps = res.fps, frameCount = res.count, width = res.width, height = res.height,
                    transform = clip.transform.copy(scale = scale), mirror = clip.mirror)
                val base = project.copy(overlays = project.overlays.filter { it.id != ph.id })
                project = base
                commit(base.copy(overlays = base.overlays + done))
                selection = Selection.Overlay(done.id)
            } catch (e: Throwable) {
                project = project.copy(overlays = project.overlays.filter { it.id != ph.id })
                if (e !is kotlinx.coroutines.CancellationException) toast("Cutout failed: ${e.message}")
            }
        }
    }

    // ------------------------------------------------------------------ background behind a cut-out
    private fun isCutout(o: OverlayItem) = o.status == null &&
        (o.kind == OverlayKind.CUTOUT_SEQUENCE || (o.kind == OverlayKind.STICKER_IMAGE && o.uri?.contains("cut_") == true))

    /** Cut-out the background goes behind: the selected one, else the newest. */
    fun cutoutForBackground(): OverlayItem? {
        val sel = selectedOverlay()
        if (sel != null && isCutout(sel)) return sel
        if (sel?.bgFor != null) project.overlays.firstOrNull { it.id == sel.bgFor }?.let { return it }
        return project.overlays.lastOrNull { isCutout(it) }
    }

    fun hasCutoutBackground(): Boolean = cutoutForBackground()?.let { c -> project.overlays.any { it.bgFor == c.id } } == true

    /**
     * Puts a picture behind the cut-out (person / object) for the same time, filling the whole frame.
     * Picking again replaces it. Without a cut-out it explains what to do.
     */
    fun setCutoutBackground(uri: String, w: Int, h: Int, videoDurationMs: Long = 0) {
        val cut = cutoutForBackground()
        if (cut == null) {
            // no person cut out yet: use it as a clip (logo intro / title card)
            addMainMedia(listOf(Uri.parse(uri)), atPlayhead = project.clips.isNotEmpty())
            toast(if (videoDurationMs > 0) "एनिमेटेड बैकग्राउंड वीडियो में जुड़ गया। अब ऊपर लोगो / टेक्स्ट लगाएँ" else "बैकग्राउंड वीडियो में जुड़ गया। व्यक्ति के पीछे लगाने के लिए पहले Cutout करें")
            return
        }
        val isVideo = videoDurationMs > 0
        val (W, H) = project.settings.outputSize()
        val a = if (w > 0 && h > 0) h.toFloat() / w else 16f / 9f
        val scale = maxOf(1f, H / (W * a)) * 1.002f // cover the whole frame
        val old = project.overlays.firstOrNull { it.bgFor == cut.id }
        val bg = OverlayItem(
            id = old?.id ?: newId(), kind = if (isVideo) OverlayKind.VIDEO else OverlayKind.PHOTO, startMs = cut.startMs, durationMs = cut.durationMs,
            sourceDurationMs = if (isVideo) videoDurationMs else cut.durationMs, loop = isVideo,
            uri = uri, width = w, height = h, transform = Transform(scale = scale), name = "Background", bgFor = cut.id,
            lane = old?.lane ?: overlayLane(cut.startMs, cut.endMs),
        )
        val rest = project.overlays.filter { it.id != bg.id }
        val i = rest.indexOfFirst { it.id == cut.id }.coerceAtLeast(0)
        commit(project.copy(overlays = rest.take(i) + bg + rest.drop(i))) // drawn just under the cut-out
        selection = Selection.Overlay(cut.id)
        toast(if (old == null) "बैकग्राउंड लग गया" else "बैकग्राउंड बदल गया")
    }

    /** Gallery picture as background. */
    fun setCutoutBackgroundFromGallery(uri: Uri) {
        safeScope.launch {
            // keep a copy in "मेरे बैकग्राउंड" so it can be used again
            com.dk.videoeditor.engine.backgrounds.BackgroundLibrary.importUpload(ctx, uri)?.let { f ->
                setCutoutBackground(f.uri.toString(), f.width, f.height); return@launch
            }
            persist(uri)
            val o = withContext(Dispatchers.IO) {
                android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }.also { opt ->
                    runCatching { ctx.contentResolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it, null, opt) } }
                }
            }
            setCutoutBackground(uri.toString(), o.outWidth, o.outHeight)
        }
    }

    /** Gallery video as an (animated) background; loops behind the cut-out. */
    fun setCutoutBackgroundVideoFromGallery(uri: Uri) {
        persist(uri)
        safeScope.launch {
            val info = withContext(Dispatchers.IO) {
                runCatching {
                    val r = android.media.MediaMetadataRetriever()
                    try {
                        r.setDataSource(ctx, uri)
                        val d = r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                        var w = r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
                        var h = r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
                        val rot = r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
                        if (rot == 90 || rot == 270) { val t = w; w = h; h = t }
                        Triple(d, w, h)
                    } finally { r.release() }
                }.getOrNull()
            }
            if (info == null || info.first <= 0) { toast("यह वीडियो नहीं खुल सका"); return@launch }
            setCutoutBackground(uri.toString(), info.second, info.third, info.first)
        }
    }

    fun removeCutoutBackground() {
        val cut = cutoutForBackground() ?: return
        commit(project.copy(overlays = project.overlays.filter { it.bgFor != cut.id }))
        toast("बैकग्राउंड हटा दिया")
    }

    /** Auto background removal of one picture (HD model when downloaded), used by the select & remove editor. */
    suspend fun autoCutBitmap(b: Bitmap): Bitmap {
        val r = cutout.autoCut(b)
        com.dk.videoeditor.engine.cutout.HdSegmenter.lastError?.let { withContext(Dispatchers.Main) { toast(it) } }
        return r
    }

    fun cutoutCanvasFrame(): Bitmap? {
        selectedClip()?.let { c ->
            val idx = project.clips.indexOfFirst { it.id == c.id }
            return cutout.clipFrame(c, (playhead - project.clipStartMs(idx)).coerceIn(0, c.durationMs - 1))
        }
        selectedOverlay()?.uri?.let { return cutout.loadPhoto(it, 1080) }
        return null
    }

    // ------------------------------------------------------------------ adjustment layer
    fun addAdjustmentLayer(): AdjustmentLayer {
        val t = playhead
        val dur = (project.durationMs - t).coerceAtLeast(3000).coerceAtMost(maxOf(3000, project.durationMs))
        val a = AdjustmentLayer(name = "Adjust ${project.adjustments.size + 1}", startMs = t, durationMs = dur)
        val a2 = a.copy(lane = adjustLane(a.startMs, a.endMs))
        commit(project.copy(adjustments = project.adjustments + a2))
        selection = Selection.Adjustment(a2.id)
        return a2
    }

    // ------------------------------------------------------------------ captions
    var captionProgress by mutableStateOf<Pair<Float, String>?>(null)
        private set

    fun generateCaptions(source: CaptionSource, lang: SpokenLanguage, style: CaptionStyle) {
        safeScope.launch {
            captionProgress = 0f to "Starting…"
            val r = try {
                CaptionEngine.generate(ctx, project, source, lang) { p, s -> captionProgress = p to s }
            } catch (e: Throwable) { CaptionResult.Error(e.message ?: "Caption generation failed") }
            captionProgress = null
            when (r) {
                is CaptionResult.Done -> {
                    commit(project.copy(captions = project.captions.copy(segments = r.segments, style = style)))
                    selection = Selection.CaptionsTrack
                    toast("Captions generated (${r.segments.size} lines)")
                }
                is CaptionResult.Error -> {
                    if (r.emptySegments.isNotEmpty()) commit(project.copy(captions = project.captions.copy(segments = r.emptySegments, style = style)))
                    toast(r.message)
                }
            }
        }
    }

    fun setCaptionStyle(style: CaptionStyle) = commit(project.copy(captions = project.captions.copy(style = style)))
    fun editCaption(id: String, text: String) = live(project.copy(captions = project.captions.copy(segments = project.captions.segments.map { if (it.id == id) it.copy(text = text) else it })))
    fun deleteCaption(id: String) = commit(project.copy(captions = project.captions.copy(segments = project.captions.segments.filter { it.id != id })))
    fun addCaptionAtPlayhead() {
        val t = playhead
        val seg = CaptionSegment(startMs = t, endMs = t + 2000, text = "Caption")
        commit(project.copy(captions = project.captions.copy(segments = (project.captions.segments + seg).sortedBy { it.startMs })))
    }

    // ------------------------------------------------------------------ export
    /**
     * Export runs in [com.dk.videoeditor.engine.export.BackgroundExport]: it keeps going when you
     * leave the app or lock the phone (foreground service + wake lock + notification).
     */
    fun export() {
        if (project.clips.isEmpty()) { toast("पहले कोई वीडियो या फ़ोटो जोड़ें"); return }
        if (com.dk.videoeditor.engine.export.BackgroundExport.running) { toast("एक्सपोर्ट पहले से चल रहा है"); return }
        preview.pause()
        saveNow()
        com.dk.videoeditor.engine.export.BackgroundExport.start(ctx, project)
    }

    init {
        safeScope.launch {
            com.dk.videoeditor.engine.export.BackgroundExport.state.collect { s ->
                when (s) {
                    is com.dk.videoeditor.engine.export.BackgroundExport.State.Running ->
                        busy = Busy("${s.label} ${(s.progress * 100).toInt()}%\nऐप बंद करें या फ़ोन लॉक करें, एक्सपोर्ट चलता रहेगा", s.progress, true)
                    is com.dk.videoeditor.engine.export.BackgroundExport.State.Done -> {
                        busy = null
                        exportedUri = s.uri
                        toast(
                            if (s.downscaled && s.real != null) "Saved ${s.real}: this phone's encoder refused ${s.w}×${s.h}" else
                                "सेव हो गया ${s.real ?: "${s.w}×${s.h}"} → Movies/DK Video Editor",
                        )
                        com.dk.videoeditor.engine.export.BackgroundExport.consume()
                    }
                    is com.dk.videoeditor.engine.export.BackgroundExport.State.Cancelled -> {
                        busy = null; toast("एक्सपोर्ट रोक दिया गया"); com.dk.videoeditor.engine.export.BackgroundExport.consume()
                    }
                    is com.dk.videoeditor.engine.export.BackgroundExport.State.Failed -> {
                        busy = null; toast("एक्सपोर्ट नहीं हुआ: ${s.message}"); com.dk.videoeditor.engine.export.BackgroundExport.consume()
                    }
                    else -> Unit
                }
            }
        }
    }

    fun cancelBusy() {
        val e = exporter
        if (com.dk.videoeditor.engine.export.BackgroundExport.running) com.dk.videoeditor.engine.export.BackgroundExport.cancel()
        else if (e != null) e.cancel() else { busyJob?.cancel(); busy = null }
    }

    override fun onCleared() {
        saveNow()
        preview.release()
        frames.release()
        thumbs.release()
        super.onCleared()
    }
}

