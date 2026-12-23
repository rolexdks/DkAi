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
 * Auto volume ducking:
 * 1. Renders the dialogue source (voice in video or voiceover tracks) to a mono analysis signal.
 * 2. Runs the on-device VAD (RMS energy + speech-band ratio + hangover).
 * 3. Generates smooth gain keyframes on the music clip: attack 150 ms, release 400 ms.
 */
object DuckingEngine {
    const val ATTACK_MS = 150L
    const val RELEASE_MS = 400L

    fun detectSpeech(context: Context, project: Project, source: DuckSource, excludeClipId: String?, cancel: () -> Boolean = { false }): List<TimeRange> {
        val signal = TimelineMixer.renderMonoAnalysis(context, project, { seg ->
            when (source) {
                DuckSource.VOICE_IN_VIDEO -> seg.kind == AudioSegment.Kind.VIDEO
                DuckSource.VOICEOVER -> seg.kind == AudioSegment.Kind.VOICEOVER
            }
        }, cancel = cancel)
        if (cancel()) throw kotlin.coroutines.cancellation.CancellationException("Ducking cancelled")
        return AudioAnalysis.detectSpeech(signal, TimelineMixer.ANALYSIS_SR)
    }

    fun duck(context: Context, project: Project, music: AudioClip, source: DuckSource, level: Float, cancel: () -> Boolean = { false }): DuckResult {
        // the music clip itself must not be used as a dialogue source
        val p = project.copy(audio = project.audio.filter { it.id != music.id })
        val speech = detectSpeech(context, p, source, music.id, cancel)
            .filter { it.endMs > music.startMs && it.startMs < music.endMs }
        if (speech.isEmpty()) return DuckResult.NoSpeech
        return DuckResult.Success(buildKeys(speech, music.startMs, music.durationMs, level), speech)
    }

    /** Pure function (unit-tested): speech ranges (timeline ms) -> gain keyframes relative to the clip. */
    fun buildKeys(speech: List<TimeRange>, clipStartMs: Long, clipDurationMs: Long, level: Float): List<GainKey> {
        // expand each speech range by attack/release and merge overlaps
        val ranges = ArrayList<TimeRange>()
        for (r in speech.sortedBy { it.startMs }) {
            val s = r.startMs - clipStartMs
            val e = r.endMs - clipStartMs
            val last = ranges.lastOrNull()
            if (last != null && s - ATTACK_MS <= last.endMs + RELEASE_MS) ranges[ranges.lastIndex] = TimeRange(last.startMs, maxOf(last.endMs, e))
            else ranges += TimeRange(s, e)
        }
        val keys = ArrayList<GainKey>()
        keys += GainKey(0, 1f)
        for (r in ranges) {
            val downStart = (r.startMs - ATTACK_MS).coerceAtLeast(0)
            val downEnd = r.startMs.coerceAtLeast(0)
            val upStart = r.endMs.coerceAtMost(clipDurationMs)
            val upEnd = (r.endMs + RELEASE_MS).coerceAtMost(clipDurationMs)
            if (upStart <= 0 || downStart >= clipDurationMs) continue
            if (downEnd <= 0) {
                keys.removeAll { it.timeMs == 0L }
                keys += GainKey(0, level)
            } else {
                keys += GainKey(downStart, 1f)
                keys += GainKey(downEnd, level)
            }
            keys += GainKey(upStart, level)
            if (upEnd > upStart) keys += GainKey(upEnd, 1f)
        }
        keys += GainKey(clipDurationMs, keys.last().gain.let { if (ranges.lastOrNull()?.endMs?.let { e -> e >= clipDurationMs } == true) level else 1f })
        return keys.sortedBy { it.timeMs }.distinctBy { it.timeMs }
    }
}
