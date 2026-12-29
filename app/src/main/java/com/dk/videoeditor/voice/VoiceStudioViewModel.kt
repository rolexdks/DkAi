package com.dk.videoeditor.voice

import android.app.Application
import android.content.ContentValues
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

private const val LOCKED = "ट्रैक लॉक है, पहले ताला खोलें"

/** Opens / closes the Voice Studio section (like the downloader). */
object VoiceNav {
    var open by mutableStateOf(false)
}

/** A long job (import / export) with progress; [cancel] stops FFmpeg at once. */
data class VoiceBusy(val label: String, val progress: Float, val job: FfmpegRunner.Job? = null)

class VoiceStudioViewModel(app: Application) : AndroidViewModel(app) {
    private val ctx get() = getApplication<Application>()
    private val safeScope = com.dk.videoeditor.crash.safeScope(viewModelScope, app.applicationContext) { busy = null; toast = "कुछ गड़बड़ हुई, ऐप चालू है। फिर से कोशिश करें।" }
    val store = VoiceStore(File(app.filesDir, "voice"))
    val ffmpeg = FfmpegRunner.forApp(app)
    val player = VoicePlayer()
    /** Project saves run one after another, in order (never two writers on project.json). */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val saveIo = Dispatchers.IO.limitedParallelism(1)

    var projects by mutableStateOf<List<VoiceProject>>(emptyList()); private set
    var project by mutableStateOf<VoiceProject?>(null); private set
    var busy by mutableStateOf<VoiceBusy?>(null); private set
    /** Short message at the bottom ("सहेजा गया", errors). */
    var toast by mutableStateOf<String?>(null)
    /** Last export (for "शेयर करें"). */
    var lastExport by mutableStateOf<Pair<Uri, String>?>(null); private set
    var recorder: StudioRecorder? = null; private set
    /** Peaks per source id (overview waveform of each part). */
    var peaks by mutableStateOf<Map<String, FloatArray>>(emptyMap()); private set

    fun refresh() { safeScope.launch { projects = withContext(Dispatchers.IO) { store.list() } } }

    fun newProject() {
        val now = System.currentTimeMillis()
        val p = VoiceProject(UUID.randomUUID().toString().take(12), "आवाज़ " + SimpleDateFormat("d MMM, HH:mm", Locale("hi", "IN")).format(Date(now)), now)
        save(p); openProject(p)
    }

    fun open(id: String) { store.load(id)?.let(::openProject) }

    private fun openProject(p: VoiceProject) {
        player.stop()
        project = p
        player.live.from(p); bypass = false; player.live.bypass = false; fxStart = null
        history.clear(); refreshHistoryFlags()
        cursor = 0; selection = null; selectedClip = -1
        recorder = StudioRecorder(ctx, store.srcDir(p.id))
        lastExport = null
        loadPeaks(p)
    }

    /** Screenshot tests: shows a ready project with drawn waveforms (no files, no recorder). */
    fun openForScreenshot(p: VoiceProject, fakePeaks: Map<String, FloatArray>, at: Long = 0) {
        project = p; player.live.from(p); peaks = fakePeaks; cursor = at
        if (recorder == null) recorder = runCatching { StudioRecorder(ctx, store.srcDir(p.id)) }.getOrNull()
        history.clear(); history.push(p); refreshHistoryFlags()
    }

    fun closeProject() {
        player.stop()
        val r = recorder
        val p = project
        recorder = null
        project = null
        if (r != null && p != null && r.state.value != RecState.IDLE) {
            // leaving while recording: keep what was spoken
            safeScope.launch(saveIo) {
                r.stop("रिकॉर्डिंग")?.let { (src, clips) -> store.load(p.id)?.let { cur -> store.save(cur.copy(sources = cur.sources + src, clips = cur.clips + clips, updatedAt = System.currentTimeMillis())) } }
                VoiceRecordService.stop(ctx)
                projects = store.list()
            }
        } else refresh()
    }

    fun rename(name: String) { project?.let { update(it.copy(name = name.trim().take(60).ifBlank { it.name })) } }

    fun deleteProject(id: String) {
        safeScope.launch(Dispatchers.IO) { store.delete(id); projects = store.list() }
    }

    private fun save(p: VoiceProject) { store.save(p) }

    /** Every change is saved at once (autosave). */
    private fun update(p: VoiceProject) {
        val n = p.copy(updatedAt = System.currentTimeMillis())
        project = n
        player.live.from(n)
        safeScope.launch(saveIo) { save(n) }
    }

    // ------------------------------------------------------------------ studio chain (non-destructive, live)
    /** "पहले/बाद": true = hear the raw recording (all DSP bypassed), playback keeps running. */
    var bypass by mutableStateOf(false); private set
    fun toggleBypass() { bypass = !bypass; player.live.bypass = bypass; toast = if (bypass) "पहले: बिना इफ़ेक्ट" else "बाद: स्टूडियो आवाज़" }

    /** Project before a slider drag started (one undo step per drag). */
    private var fxStart: VoiceProject? = null

    /** Live change while a slider moves: heard at once, saved and added to undo in [commitFx]. */
    fun previewFx(fx: VoiceFx) {
        val p = project ?: return
        if (p.voiceTrack.lock) { toast = LOCKED; return }
        if (fxStart == null) fxStart = p
        val n = p.copy(fx = fx)
        project = n
        player.live.fx = fx
    }

    fun commitFx() {
        val start = fxStart ?: return
        fxStart = null
        val p = project ?: return
        if (p.fx == start.fx) return
        history.push(start); refreshHistoryFlags()
        update(p)
    }

    /** One-step change of the chain (presets, reset buttons, toggles). */
    fun setFx(fx: VoiceFx) { previewFx(fx); commitFx() }

    fun applyPreset(id: String) {
        val pr = VoicePresets.byId(id) ?: return
        val cur = project?.fx ?: return
        // effects (pitch, speed, reverb, radio, deep) stay as the user set them; the template brings its own reverb
        setFx(pr.fx.copy(pitch = cur.pitch, speed = cur.speed, radio = cur.radio, deep = cur.deep, reverb = maxOf(pr.fx.reverb, 0)))
        toast = "टेम्प्लेट: ${pr.name}"
    }

    fun resetEq() { project?.let { setFx(it.fx.copy(preset = null, eq = List(5) { 0f })) } }

    /** Changes that are not slider drags (music, tracks): one undo step each. */
    private fun change(f: (VoiceProject) -> VoiceProject) {
        val p = project ?: return
        val n = f(p)
        if (n == p) return
        history.push(p); refreshHistoryFlags()
        update(n)
    }

    fun setBgm(b: VoiceBgm) { if (project?.bgmTrack?.lock == true) { toast = LOCKED; return }; change { it.copy(bgm = b) } }
    /** Live music volume while dragging. */
    fun previewBgm(b: VoiceBgm) {
        val p = project ?: return
        if (p.bgmTrack.lock) return
        if (fxStart == null) fxStart = p
        project = p.copy(bgm = b); player.live.bgm = b
    }
    fun commitBgm() {
        val start = fxStart ?: return
        fxStart = null
        val p = project ?: return
        if (p.bgm == start.bgm) return
        history.push(start); refreshHistoryFlags(); update(p)
    }
    fun removeBgm() { if (project?.bgmTrack?.lock == true) { toast = LOCKED; return }; change { it.copy(bgm = null) }; toast = "म्यूज़िक हटाया" }

    fun toggleMute(bgm: Boolean) = change { if (bgm) it.copy(bgmTrack = it.bgmTrack.copy(mute = !it.bgmTrack.mute)) else it.copy(voiceTrack = it.voiceTrack.copy(mute = !it.voiceTrack.mute)) }
    fun toggleSolo(bgm: Boolean) = change {
        if (bgm) it.copy(bgmTrack = it.bgmTrack.copy(solo = !it.bgmTrack.solo), voiceTrack = it.voiceTrack.copy(solo = false))
        else it.copy(voiceTrack = it.voiceTrack.copy(solo = !it.voiceTrack.solo), bgmTrack = it.bgmTrack.copy(solo = false))
    }
    fun toggleLock(bgm: Boolean) {
        change { if (bgm) it.copy(bgmTrack = it.bgmTrack.copy(lock = !it.bgmTrack.lock)) else it.copy(voiceTrack = it.voiceTrack.copy(lock = !it.voiceTrack.lock)) }
        val p = project ?: return
        val on = if (bgm) p.bgmTrack.lock else p.voiceTrack.lock
        toast = if (on) "ट्रैक लॉक किया" else "ट्रैक खुला"
    }

    private fun loadPeaks(p: VoiceProject) {
        safeScope.launch(Dispatchers.IO) {
            val m = HashMap(peaks)
            for (s in p.sources) if (s.id !in m) runCatching { m[s.id] = VoiceRender.peaks(store.srcFile(p, s)) }
            peaks = m
        }
    }

    // ------------------------------------------------------------------ recording
    fun startRecording(mic: MicInput) {
        val r = recorder ?: return
        player.stop()
        r.start(mic)
        if (r.error.value == null) VoiceRecordService.start(ctx)
    }

    fun stopRecording() {
        val r = recorder ?: return
        val p = project ?: return
        val n = p.sources.count { it.kind == SourceKind.RECORDING } + 1
        safeScope.launch {
            // stop() waits for the mic thread and closes the file: never on the main thread
            val res = withContext(Dispatchers.IO) { r.stop("रिकॉर्डिंग $n") }
            VoiceRecordService.stop(ctx)
            if (res == null) { toast = "रिकॉर्डिंग बहुत छोटी थी, नहीं जोड़ी"; return@launch }
            val (src, clips) = res
            val cur = project ?: return@launch
            update(cur.copy(sources = cur.sources + src, clips = cur.clips + clips))
            loadPeaks(project!!)
            toast = "रिकॉर्डिंग जोड़ी गई" + if (src.clipped > 0) " (कुछ जगह आवाज़ फटी, अगली बार माइक थोड़ा दूर रखें)" else ""
        }
    }

    fun discardRecording() {
        val r = recorder ?: return
        safeScope.launch(Dispatchers.IO) { r.discard() }
        VoiceRecordService.stop(ctx)
        toast = "रिकॉर्डिंग हटा दी"
    }

    /** Listen to the current take while paused (only what is kept). */
    fun playTake() {
        val r = recorder ?: return
        val f = r.takeFileOrNull ?: return
        val ranges = r.keptRanges()
        if (ranges.isEmpty()) return
        val src = VoiceSource("take", f.name, WavReader(f).use { it.frames }, SourceKind.RECORDING, "take")
        val tmp = VoiceProject("take", "take", 0, sources = listOf(src), clips = ranges.mapIndexed { i, a -> VoiceClip("t$i", "take", a[0], a[1]) })
        player.play(tmp, f.parentFile!!)
    }

    // ------------------------------------------------------------------ parts
    /** Removes a part from the voice track (its file stays in the project, nothing is lost). */
    fun removeSource(id: String) {
        val p = project ?: return
        edit(p.clips.filter { it.sourceId != id })
    }

    fun play(from: Long = 0) { playOffset = 0; project?.let { player.play(it, store.srcDir(it.id), from, studio = true) } }
    fun playSource(id: String) {
        val p = project ?: return
        player.play(p.copy(clips = p.clips.filter { it.sourceId == id }), store.srcDir(p.id))
    }
    fun stopPlay() = player.stop()

    // ------------------------------------------------------------------ editing ("काट-छाँट")
    // Only the clip list changes. Source WAVs are never written to, so undo can always bring back the original.
    private val history = VoiceHistory(100)
    var canUndo by mutableStateOf(false); private set
    var canRedo by mutableStateOf(false); private set
    /** Cursor / playhead on the timeline (frames). */
    var cursor by mutableStateOf(0L)
    /** Selected range [a, b) in timeline frames, or null. */
    var selection by mutableStateOf<LongArray?>(null)
    /** Index of the selected part (tap on the waveform), -1 = none. */
    var selectedClip by mutableStateOf(-1)
    var clipboard by mutableStateOf<List<VoiceClip>>(emptyList()); private set

    private fun refreshHistoryFlags() { canUndo = history.canUndo; canRedo = history.canRedo }

    /** Applies an edit of the clip list: stops playback, keeps undo, autosaves. */
    private fun edit(newClips: List<VoiceClip>, newSources: List<VoiceSource>? = null, msg: String? = null): Boolean {
        val p = project ?: return false
        if (newClips == p.clips && newSources == null) return false
        if (p.voiceTrack.lock) { toast = LOCKED; return false }
        player.stop()
        history.push(p); refreshHistoryFlags()
        update(p.copy(clips = newClips, sources = newSources ?: p.sources))
        val total = project!!.durationFrames
        cursor = cursor.coerceIn(0, total)
        selectedClip = selectedClip.coerceAtMost(newClips.lastIndex)
        msg?.let { toast = it }
        return true
    }

    fun setCursorAt(frame: Long) {
        val p = project ?: return
        cursor = frame.coerceIn(0, p.durationFrames)
        selectedClip = VoiceEdit.clipAt(p.clips, cursor)
        player.seekShown(cursor)
    }

    fun select(a: Long, b: Long) {
        val p = project ?: return
        val lo = minOf(a, b).coerceIn(0, p.durationFrames); val hi = maxOf(a, b).coerceIn(0, p.durationFrames)
        selection = if (hi - lo >= VoiceFormat.SR / 100) longArrayOf(lo, hi) else null
    }

    fun clearSelection() { selection = null }

    /** Selects the whole part under the cursor. */
    fun selectPart() {
        val p = project ?: return
        val i = VoiceEdit.clipAt(p.clips, cursor); if (i < 0) return
        val st = VoiceEdit.starts(p.clips)
        selectedClip = i; selection = longArrayOf(st[i], st[i + 1])
    }

    fun split() {
        val p = project ?: return
        val before = p.clips.size
        val n = VoiceEdit.split(p.clips, cursor)
        if (n.size == before) { toast = "यहाँ बाँट नहीं सकते (हिस्से का किनारा है)"; return }
        edit(n, msg = "हिस्सा बाँटा गया")
        selectedClip = VoiceEdit.clipAt(n, cursor)
    }

    fun copySelection() {
        val p = project ?: return
        val s = selection ?: run { toast = "पहले आवाज़ का हिस्सा चुनें"; return }
        clipboard = VoiceEdit.range(p.clips, s[0], s[1])
        toast = "कॉपी हुआ (${formatSec(s[1] - s[0])})"
    }

    fun cutSelection() {
        val p = project ?: return
        val s = selection ?: run { toast = "पहले आवाज़ का हिस्सा चुनें"; return }
        clipboard = VoiceEdit.range(p.clips, s[0], s[1])
        cursor = s[0]; selection = null
        edit(VoiceEdit.delete(p.clips, s[0], s[1]), msg = "काटा गया (${formatSec(s[1] - s[0])}), चाहें तो कहीं भी चिपकाएँ")
    }

    fun deleteSelection() {
        val p = project ?: return
        val s = selection ?: run { toast = "पहले आवाज़ का हिस्सा चुनें"; return }
        cursor = s[0]; selection = null
        edit(VoiceEdit.delete(p.clips, s[0], s[1]), msg = "हटाया गया (${formatSec(s[1] - s[0])})")
    }

    fun paste() {
        val p = project ?: return
        if (clipboard.isEmpty()) { toast = "पहले कुछ कॉपी या कट करें"; return }
        val len = clipboard.sumOf { it.lengthFrames }
        val at = cursor
        edit(VoiceEdit.insert(p.clips, at, clipboard), msg = "चिपकाया गया")
        selection = longArrayOf(at, at + len)
        cursor = at + len
    }

    fun moveSelected(delta: Int) {
        val p = project ?: return
        val i = selectedClip
        if (i !in p.clips.indices) { toast = "पहले वेवफ़ॉर्म पर किसी हिस्से को छुएँ"; return }
        val j = i + delta
        if (j !in p.clips.indices) { toast = if (delta < 0) "यह पहले से सबसे आगे है" else "यह पहले से सबसे पीछे है"; return }
        val n = VoiceEdit.move(p.clips, i, delta)
        edit(n, msg = if (delta < 0) "हिस्सा आगे खिसकाया" else "हिस्सा पीछे खिसकाया")
        selectedClip = j
        val st = VoiceEdit.starts(n)
        cursor = st[j]; selection = longArrayOf(st[j], st[j + 1])
    }

    /** Joins the selected part with the next one into a single part. */
    fun joinWithNext() {
        val p = project ?: return
        val i = selectedClip
        if (i !in 0 until p.clips.lastIndex) { toast = if (p.clips.size < 2) "जोड़ने के लिए कम से कम दो हिस्से चाहिए" else "किसी हिस्से को छुएँ, वो अगले हिस्से से जुड़ेगा"; return }
        VoiceEdit.joinNeighbours(p.clips, i)?.let { edit(it, msg = "दो हिस्से जुड़कर एक हुए"); selectedClip = i; return }
        // parts from different places: render them (with their fades and the click-free joint) into one new file
        player.stop()
        busy = VoiceBusy("हिस्से जोड़ रहे हैं…", 0f, FfmpegRunner.Job())
        val job = busy!!.job!!
        safeScope.launch(Dispatchers.IO) {
            val id = VoiceEdit.newId()
            val out = File(store.srcDir(p.id), "join_$id.wav")
            try {
                val pair = p.copy(clips = listOf(p.clips[i], p.clips[i + 1]))
                if (!VoiceRender.renderToWav(pair, store.srcDir(p.id), out, { job.cancelled }) { f -> busy = busy?.copy(progress = f) }) throw InterruptedException()
                val frames = WavReader(out).use { it.frames }
                val src = VoiceSource(id, out.name, frames, SourceKind.EDIT, "जुड़ा हिस्सा")
                val clip = VoiceClip(VoiceEdit.newId(), id, 0, frames)
                val pk = runCatching { VoiceRender.peaks(out) }.getOrNull()
                withContext(Dispatchers.Main) {
                    val cur = project ?: return@withContext
                    if (cur.clips != p.clips) { out.delete(); toast = "इस बीच बदलाव हुआ, फिर से जोड़ें"; return@withContext }
                    if (pk != null) peaks = peaks + (id to pk)
                    edit(VoiceEdit.replacePair(cur.clips, i, clip), cur.sources + src, "दो हिस्से जुड़कर एक हुए")
                    selectedClip = i
                }
            } catch (_: InterruptedException) { out.delete(); toast = "रोका गया" }
            catch (_: Throwable) { out.delete(); toast = "नहीं जुड़ा, फ़ोन में जगह देखें" }
            finally { busy = null }
        }
    }

    fun setFades(inMs: Int, outMs: Int) {
        val p = project ?: return
        val i = selectedClip
        if (i !in p.clips.indices) { toast = "पहले वेवफ़ॉर्म पर किसी हिस्से को छुएँ"; return }
        edit(VoiceEdit.setFades(p.clips, i, inMs, outMs))
    }

    /** Fade of the whole track: start of the first part, end of the last one. */
    fun setTrackFades(inMs: Int, outMs: Int) {
        val p = project ?: return
        if (p.clips.isEmpty()) return
        var c = VoiceEdit.setFades(p.clips, 0, inMs, p.clips[0].fadeOutMs.takeIf { p.clips.size > 1 } ?: outMs)
        if (c.size > 1) c = VoiceEdit.setFades(c, c.lastIndex, c.last().fadeInMs, outMs)
        edit(c)
    }

    /** Result of the silence search, waiting for "हटाएँ" (shown in the dialog). */
    var silencePreview by mutableStateOf<SilenceFinder.Result?>(null); private set

    fun findSilence(settings: SilenceFinder.Settings) {
        val p = project ?: return
        if (p.durationFrames <= 0) { toast = "पहले आवाज़ रिकॉर्ड करें या फ़ाइल लाएँ"; return }
        player.stop()
        val job = FfmpegRunner.Job()
        busy = VoiceBusy("चुप्पी ढूँढ रहे हैं…", 0f, job)
        silencePreview = null
        safeScope.launch(Dispatchers.IO) {
            try {
                val r = SilenceFinder.find(p, store.srcDir(p.id), settings, { job.cancelled }) { f -> busy = busy?.copy(progress = f) }
                if (r == null) { toast = "रोका गया"; return@launch }
                withContext(Dispatchers.Main) {
                    if (project?.clips != p.clips) return@withContext
                    if (r.ranges.isEmpty()) toast = "कोई लंबी चुप्पी नहीं मिली" else silencePreview = r
                }
            } catch (_: Throwable) { toast = "आवाज़ पढ़ी नहीं गई" }
            finally { busy = null }
        }
    }

    fun applySilence() {
        val p = project ?: return
        val r = silencePreview ?: return
        silencePreview = null
        selection = null; cursor = 0
        edit(VoiceEdit.deleteAll(p.clips, r.ranges), msg = "${r.ranges.size} चुप्पियाँ हटीं, ${formatSec(r.removedFrames)} छोटा हुआ")
    }

    fun dismissSilence() { silencePreview = null }

    fun undo() {
        val p = project ?: return
        val b = history.undo(p) ?: return
        player.stop(); update(b); refreshHistoryFlags(); afterHistory(b); toast = "पूर्ववत किया"
    }

    fun redo() {
        val p = project ?: return
        val b = history.redo(p) ?: return
        player.stop(); update(b); refreshHistoryFlags(); afterHistory(b); toast = "दोबारा किया"
    }

    private fun afterHistory(p: VoiceProject) {
        cursor = cursor.coerceIn(0, p.durationFrames)
        selection = null
        selectedClip = VoiceEdit.clipAt(p.clips, cursor)
    }

    fun playFromCursor() {
        val p = project ?: return
        val s = selection
        if (s != null) player.play(p.copy(clips = VoiceEdit.range(p.clips, s[0], s[1])), store.srcDir(p.id), studio = true).also { playOffset = s[0] }
        else { playOffset = 0; player.play(p, store.srcDir(p.id), if (cursor >= p.durationFrames) 0 else cursor, studio = true) }
    }

    /** Timeline frame where the current playback stream starts (selection playback starts at 0 of the slice). */
    var playOffset = 0L; private set

    private fun formatSec(f: Long): String { val t = f / (VoiceFormat.SR / 10); return "${t / 10}.${t % 10} सेकंड" }

    // ------------------------------------------------------------------ import
    /** "म्यूज़िक जोड़ें": a file from the phone becomes the background music track. */
    fun importBgm(uri: Uri) = importAudio(uri, asBgm = true)

    fun importAudio(uri: Uri, asBgm: Boolean = false) {
        val p = project ?: return
        if (asBgm && p.bgmTrack.lock) { toast = LOCKED; return }
        if (!ffmpeg.available) { toast = "आवाज़ इंजन (FFmpeg) इस ऐप में नहीं मिला, ऐप अपडेट करें"; return }
        val job = FfmpegRunner.Job()
        busy = VoiceBusy("फ़ाइल ला रहे हैं…", 0f, job)
        safeScope.launch(Dispatchers.IO) {
            val tmp = store.tmpDir(p.id)
            val name = displayName(uri) ?: "audio"
            val copy = File(tmp, "in_" + UUID.randomUUID().toString().take(6) + "." + name.substringAfterLast('.', "bin").take(5))
            val id = UUID.randomUUID().toString().take(10)
            val out = File(store.srcDir(p.id), (if (asBgm) "bgm_" else "imp_") + "$id.wav")
            try {
                val total = runCatching { ctx.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } }.getOrNull() ?: -1L
                ctx.contentResolver.openInputStream(uri)!!.use { ins ->
                    copy.outputStream().use { os ->
                        val b = ByteArray(1 shl 16); var done = 0L; var last = 0L
                        while (true) {
                            if (job.cancelled) throw InterruptedException()
                            val n = ins.read(b); if (n < 0) break
                            os.write(b, 0, n); done += n
                            if (total > 0 && done - last > (1 shl 20)) { last = done; busy = busy?.copy(progress = 0.3f * done / total) }
                        }
                    }
                }
                val durMs = com.dk.videoeditor.engine.audio.PcmDecoder.durationMs(ctx, Uri.fromFile(copy).toString())
                busy = busy?.copy(label = "आवाज़ निकाल रहे हैं…", progress = 0.3f)
                val r = ffmpeg.run(VoiceArgs.importArgs(copy, out), durMs, job) { f -> busy = busy?.copy(progress = 0.3f + 0.7f * f) }
                if (r.cancelled) throw InterruptedException()
                if (!r.ok || !out.exists()) { out.delete(); toast = FfmpegRunner.friendlyError(r.log); return@launch }
                val frames = WavReader(out).use { it.frames }
                if (frames < VoiceFormat.SR / 10) { out.delete(); toast = "इस फ़ाइल में आवाज़ नहीं है"; return@launch }
                val src = VoiceSource(id, out.name, frames, if (asBgm) SourceKind.BGM else SourceKind.IMPORT, name.substringBeforeLast('.').take(40))
                val clip = VoiceClip(UUID.randomUUID().toString().take(10), id, 0, frames)
                withContext(Dispatchers.Main) {
                    val cur = project ?: return@withContext
                    if (asBgm) {
                        history.push(cur); refreshHistoryFlags()
                        update(cur.copy(sources = cur.sources + src, bgm = (cur.bgm ?: VoiceBgm(id)).copy(sourceId = id)))
                        toast = "म्यूज़िक जोड़ा: ${src.label}"
                    } else {
                        update(cur.copy(sources = cur.sources + src, clips = cur.clips + clip))
                        toast = "\"${src.label}\" की आवाज़ जोड़ी गई"
                    }
                    loadPeaks(project!!)
                }
            } catch (_: InterruptedException) {
                out.delete(); toast = "रोका गया"
            } catch (e: Throwable) {
                out.delete(); toast = "फ़ाइल नहीं खुली"
            } finally {
                copy.delete()
                busy = null
            }
        }
    }

    private fun displayName(uri: Uri): String? = runCatching {
        ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
    }.getOrNull()

    // ------------------------------------------------------------------ export
    fun export(format: ExportFormat, kbps: Int? = null) {
        val p = project ?: return
        if (p.durationFrames <= 0) { toast = "पहले आवाज़ रिकॉर्ड करें या फ़ाइल लाएँ"; return }
        if (!ffmpeg.available) { toast = "आवाज़ इंजन (FFmpeg) इस ऐप में नहीं मिला, ऐप अपडेट करें"; return }
        player.stop()
        val job = FfmpegRunner.Job()
        busy = VoiceBusy("तैयार कर रहे हैं…", 0f, job)
        safeScope.launch(Dispatchers.IO) {
            val tmp = store.tmpDir(p.id)
            val master = File(tmp, "master.wav")
            val out = File(tmp, "export.${format.ext}")
            try {
                // the same MixStream as the player: what you heard is what you get
                busy = busy?.copy(label = "स्टूडियो मिक्स बन रहा है…")
                if (!VoiceRender.renderMixToWav(p, store.srcDir(p.id), master, { job.cancelled }) { f -> busy = busy?.copy(progress = 0.6f * f) }) throw InterruptedException()
                busy = busy?.copy(label = "${format.label} बना रहे हैं…", progress = 0.6f)
                val outMs = VoiceFormat.framesToMs(MixStream.outputFrames(p))
                val r = ffmpeg.run(VoiceArgs.exportArgs(master, out, format, title = p.name, kbps = kbps), outMs, job) { f -> busy = busy?.copy(progress = 0.6f + 0.38f * f) }
                if (r.cancelled) throw InterruptedException()
                if (!r.ok || !out.exists() || out.length() == 0L) { toast = FfmpegRunner.friendlyError(r.log); return@launch }
                val name = safeName(p.name) + "." + format.ext
                val uri = saveToMusic(out, name, format.mime)
                lastExport = uri to format.mime
                toast = "सहेजा गया: Music/DK Voice/$name"
            } catch (_: InterruptedException) {
                toast = "रोका गया"
            } catch (e: Throwable) {
                toast = "सहेजा नहीं गया: ${e.message ?: "फ़ोन में जगह देखें"}"
            } finally {
                master.delete(); out.delete()
                busy = null
            }
        }
    }

    fun cancelBusy() { busy?.job?.cancel() }

    fun shareIntent(): Intent? = lastExport?.let { (u, mime) ->
        Intent.createChooser(Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, u).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "आवाज़ भेजें")
    }

    private fun safeName(s: String) = s.replace(Regex("""[\\/:*?"<>|\n\r\t,]"""), " ").replace(Regex("\\s+"), " ").trim().take(60).ifBlank { "DK Voice" }

    private fun saveToMusic(file: File, name: String, mime: String): Uri {
        val resolver = ctx.contentResolver
        return if (Build.VERSION.SDK_INT >= 29) {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_MUSIC + "/DK Voice")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values) ?: error("फ़ाइल नहीं बनी")
            try { resolver.openOutputStream(uri)!!.use { os -> file.inputStream().use { it.copyTo(os, 1 shl 20) } } }
            catch (e: Throwable) { resolver.delete(uri, null, null); throw e }
            values.clear(); values.put(MediaStore.MediaColumns.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            uri
        } else {
            @Suppress("DEPRECATION")
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC), "DK Voice").apply { mkdirs() }
            val dst = runCatching { File(dir, name).also { file.copyTo(it, true) } }.getOrElse {
                File(ctx.getExternalFilesDir(Environment.DIRECTORY_MUSIC), name).also { file.copyTo(it, true) }
            }
            android.media.MediaScannerConnection.scanFile(ctx, arrayOf(dst.absolutePath), arrayOf(mime), null)
            androidx.core.content.FileProvider.getUriForFile(ctx, ctx.packageName + ".updates", dst).let { it }
        }
    }

    override fun onCleared() {
        player.stop()
        val r = recorder; val p = project
        if (r != null && p != null && r.state.value != RecState.IDLE) {
            r.stop("रिकॉर्डिंग")?.let { (src, clips) -> store.load(p.id)?.let { cur -> store.save(cur.copy(sources = cur.sources + src, clips = cur.clips + clips)) } }
            VoiceRecordService.stop(ctx)
        }
        super.onCleared()
    }
}
