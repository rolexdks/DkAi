package com.dk.videoeditor.engine.audio_ducking

import android.content.Context
import com.dk.videoeditor.engine.audio.AudioAnalysis
import com.dk.videoeditor.engine.audio.AudioSegment
import com.dk.videoeditor.engine.audio.TimeRange
import com.dk.videoeditor.engine.audio.TimelineMixer
import com.dk.videoeditor.model.AudioClip
import com.dk.videoeditor.model.DuckSource
import com.dk.videoeditor.model.GainKey
import com.dk.videoeditor.model.Project

sealed class DuckResult {
    data class Success(val keys: List<GainKey>, val speech: List<TimeRange>) : DuckResult()
    data object NoSpeech : DuckResult()
}

/**
 * Auto volume ducking (balanced):
 * 1. Renders the dialogue source (voice in video or voiceover tracks) to a mono analysis signal.
 * 2. Runs the on-device VAD (RMS energy + speech-band ratio + hangover).
 * 3. Builds a smooth gain curve on the music clip:
 *    - while someone talks: the "talking" level (e.g. 25 %),
 *    - short breaths / pauses (< 1.2 s) stay ducked - no pumping between words,
 *    - longer pauses and parts without dialogue: the "between dialogue" level (e.g. 40 %),
 *      never a jump to 100 %,
 *    - fades: down in 300 ms (starts before the first word), up slowly over about 1 s,
 *    - balance: the music's own loudness is evened out (loud parts a bit lower, quiet parts a
 *      bit higher, max ±4 dB), so the background stays even and the voice is always on top.
 */
object DuckingEngine {
    // defaults of buildKeys() = the "Smooth" preset; the app uses the clip's DuckSpeed (Fast by default)
    const val ATTACK_MS = 300L
    const val RELEASE_MS = 1000L
    /** Pauses shorter than this stay ducked (words / breaths). */
    const val HOLD_MS = 1200L
    const val STEP_MS = 50L

    /** Music loudness per clip (uri + trim + speed), so changing levels never re-decodes. */
    private val envCache = java.util.concurrent.ConcurrentHashMap<String, FloatArray>()

    fun detectSpeech(
        context: Context, project: Project, source: DuckSource, excludeClipId: String?,
        cancel: () -> Boolean = { false }, range: LongRange? = null, progress: (Float) -> Unit = {},
    ): List<TimeRange> {
        val want: (AudioSegment) -> Boolean = { seg ->
            val kindOk = when (source) {
                DuckSource.VOICE_IN_VIDEO -> seg.kind == AudioSegment.Kind.VIDEO
                DuckSource.VOICEOVER -> seg.kind == AudioSegment.Kind.VOICEOVER
            }
            // only the part of the timeline under the music matters
            kindOk && (range == null || (seg.timelineStartMs < range.last && seg.timelineStartMs + seg.durationMs > range.first))
        }
        // 1) decode the dialogue sources once (cached, with real progress). Later runs are instant.
        val uris = TimelineMixer.segments(project, includeGainKeys = false).filter(want).map { it.sourceUri }.distinct()
        // decode all sources at the same time (one thread each, max 3) instead of one after another
        val prog = FloatArray(uris.size)
        val pool = java.util.concurrent.Executors.newFixedThreadPool(uris.size.coerceIn(1, 3))
        try {
            val fut = uris.mapIndexed { i, u ->
                pool.submit {
                    com.dk.videoeditor.engine.audio.PcmDecoder.decode(context, u) { f ->
                        prog[i] = f
                        progress(prog.average().toFloat() * 0.8f)
                    }
                }
            }
            for (f in fut) {
                while (true) {
                    if (cancel()) { fut.forEach { it.cancel(true) }; throw kotlin.coroutines.cancellation.CancellationException("Ducking cancelled") }
                    try { f.get(100, java.util.concurrent.TimeUnit.MILLISECONDS); break } catch (_: java.util.concurrent.TimeoutException) { }
                }
            }
        } finally { pool.shutdown() }
        // 2) mono 11 kHz analysis signal + VAD (fast, a few hundred ms even for 10 minutes)
        val signal = TimelineMixer.renderMonoAnalysis(context, project, want, cancel = cancel)
        if (cancel()) throw kotlin.coroutines.cancellation.CancellationException("Ducking cancelled")
        progress(0.85f)
        return AudioAnalysis.detectSpeech(signal, TimelineMixer.ANALYSIS_SR)
    }

    /** RMS loudness of the music clip itself every [STEP_MS] (relative to the clip start). */
    fun musicEnvelope(context: Context, project: Project, music: AudioClip, cancel: () -> Boolean): FloatArray? {
        val ck = "${music.uri}#${music.trimStartMs}#${music.trimEndMs}#${music.speed}"
        envCache[ck]?.let { return it }
        return computeEnvelope(context, project, music, cancel)?.also { envCache[ck] = it }
    }

    /** Cached envelope only (instant, used while dragging the level sliders). */
    fun cachedEnvelope(music: AudioClip): FloatArray? = envCache["${music.uri}#${music.trimStartMs}#${music.trimEndMs}#${music.speed}"]

    private fun computeEnvelope(context: Context, project: Project, music: AudioClip, cancel: () -> Boolean): FloatArray? = runCatching {
        com.dk.videoeditor.engine.audio.PcmDecoder.decode(context, music.uri) { }
        val solo = music.copy(volume = 1f, fadeInMs = 0, fadeOutMs = 0, gainKeys = emptyList())
        val p = project.copy(clips = emptyList(), audio = listOf(solo), texts = emptyList(), overlays = emptyList())
        val sig = TimelineMixer.renderMonoAnalysis(context, p, { true }, cancel = cancel)
        val per = (TimelineMixer.ANALYSIS_SR * STEP_MS / 1000).toInt()
        val off = (music.startMs * TimelineMixer.ANALYSIS_SR / 1000).toInt()
        val n = (music.durationMs / STEP_MS).toInt() + 1
        FloatArray(n) { i ->
            var acc = 0.0; var c = 0
            val a = off + i * per
            for (j in a until minOf(a + per, sig.size)) { val v = sig[j]; acc += v * v; c++ }
            if (c == 0) 0f else kotlin.math.sqrt(acc / c).toFloat()
        }
    }.getOrNull()

    fun duck(
        context: Context, project: Project, music: AudioClip, source: DuckSource, level: Float,
        gapLevel: Float = music.duckGapLevel, cancel: () -> Boolean = { false }, progress: (Float) -> Unit = {},
    ): DuckResult {
        // the music clip itself must not be used as a dialogue source
        val p = project.copy(audio = project.audio.filter { it.id != music.id })
        // the music loudness is measured on another thread while speech is detected
        val envJob = java.util.concurrent.CompletableFuture.supplyAsync { musicEnvelope(context, project, music, cancel) }
        val speech = detectSpeech(context, p, source, music.id, cancel, music.startMs..music.endMs, progress)
            .filter { it.endMs > music.startMs && it.startMs < music.endMs }
        if (speech.isEmpty()) { progress(1f); return DuckResult.NoSpeech }
        val env = runCatching { envJob.get() }.getOrNull()
        if (cancel()) throw kotlin.coroutines.cancellation.CancellationException("Ducking cancelled")
        progress(1f)
        val sp = music.duckSpeed
        return DuckResult.Success(buildKeys(speech, music.startMs, music.durationMs, level, gapLevel, env, sp.attackMs, sp.releaseMs, sp.holdMs), speech)
    }

    /**
     * Pure function (unit-tested): speech ranges (timeline ms) -> gain keyframes relative to the clip.
     * [gapLevel] = music level between dialogue (1 = old behaviour, full volume in pauses).
     * [musicEnv] = optional loudness of the music every [STEP_MS] for the balance step.
     */
    fun buildKeys(
        speech: List<TimeRange>, clipStartMs: Long, clipDurationMs: Long, level: Float,
        gapLevel: Float = 1f, musicEnv: FloatArray? = null,
        attackMs: Long = ATTACK_MS, releaseMs: Long = RELEASE_MS, holdMs: Long = HOLD_MS,
    ): List<GainKey> {
        val duck = level.coerceIn(0f, 1f)
        val gap = gapLevel.coerceIn(duck, 1f)
        val n = (clipDurationMs / STEP_MS).toInt() + 1
        // 1) speech mask, short pauses bridged
        val talk = BooleanArray(n)
        var lastEnd = Long.MIN_VALUE
        for (r in speech.sortedBy { it.startMs }) {
            var s = r.startMs - clipStartMs
            val e = r.endMs - clipStartMs
            if (lastEnd != Long.MIN_VALUE && s - lastEnd < holdMs) s = lastEnd
            val a = (s / STEP_MS).toInt().coerceIn(0, n - 1)
            val b = ((e + STEP_MS - 1) / STEP_MS).toInt().coerceIn(0, n - 1)
            for (i in a..b) talk[i] = true
            lastEnd = maxOf(lastEnd, e)
        }
        // 2) target level per step
        val g = FloatArray(n) { if (talk[it]) duck else gap }
        // 3) balance the music's own loudness (max +-4 dB, slow 1.5 s window, silence untouched)
        if (musicEnv != null && musicEnv.isNotEmpty()) {
            val w = (1500 / STEP_MS).toInt()
            val m = minOf(n, musicEnv.size)
            val pre = DoubleArray(m + 1)
            for (i in 0 until m) pre[i + 1] = pre[i] + musicEnv[i]
            val sm = FloatArray(m) { i -> val a = maxOf(0, i - w / 2); val b = minOf(m, i + w / 2 + 1); ((pre[b] - pre[a]) / (b - a)).toFloat() }
            val loud = sm.filter { it > 1e-4f }.sorted()
            if (loud.size > 10) {
                val ref = loud[loud.size / 2]
                for (i in 0 until m) {
                    val e = sm[i]
                    if (e < ref * 0.15f) continue // near-silence / fade: leave alone
                    g[i] = (g[i] * (ref / e).coerceIn(0.63f, 1.58f)).coerceAtMost(if (talk[i]) duck * 1.2f else 1f).coerceIn(0f, 1f)
                }
            }
        }
        // 4) smooth fades: release (rise) limited going forward, attack (fall) starts early going backward
        val up = STEP_MS.toFloat() / releaseMs.coerceAtLeast(STEP_MS)
        val down = STEP_MS.toFloat() / attackMs.coerceAtLeast(STEP_MS)
        val start = gap
        var prev = start
        for (i in 0 until n) { g[i] = minOf(g[i], prev + up); prev = g[i] }
        for (i in n - 2 downTo 0) g[i] = minOf(g[i], g[i + 1] + down)
        // 5) keys, collinear points dropped
        val keys = ArrayList<GainKey>()
        for (i in 0 until n) {
            val t = minOf(i * STEP_MS, clipDurationMs)
            val k = GainKey(t, g[i])
            if (keys.size >= 2) {
                val a = keys[keys.size - 2]; val b = keys[keys.size - 1]
                val f = (b.timeMs - a.timeMs).toFloat() / (t - a.timeMs).coerceAtLeast(1)
                if (kotlin.math.abs(a.gain + (k.gain - a.gain) * f - b.gain) < 0.004f) keys[keys.size - 1] = k else keys += k
            } else keys += k
        }
        if (keys.last().timeMs < clipDurationMs) keys += GainKey(clipDurationMs, g[n - 1])
        return keys
    }
}
