package com.dk.videoeditor.voice

import kotlinx.serialization.Serializable

/**
 * A Voice Studio project. Nothing here ever changes a source file: recordings and imported audio
 * are written once into the project folder, every edit only changes the list of [clips]
 * (which parts of which source, in which order).
 */
@Serializable
data class VoiceProject(
    val id: String,
    val name: String,
    val createdAt: Long,
    val updatedAt: Long = createdAt,
    val sources: List<VoiceSource> = emptyList(),
    /** The voice track, played one after the other. */
    val clips: List<VoiceClip> = emptyList(),
    val version: Int = 1,
    /** Studio chain (cleanup, EQ, loudness, voice FX). Applied live and on export, sources never change. */
    val fx: VoiceFx = VoiceFx(),
    /** Optional background music under the voice. */
    val bgm: VoiceBgm? = null,
    val voiceTrack: TrackFlags = TrackFlags(),
    val bgmTrack: TrackFlags = TrackFlags(),
) {
    val durationFrames: Long get() = clips.sumOf { it.lengthFrames }
    val durationMs: Long get() = VoiceFormat.framesToMs(durationFrames)
    fun source(id: String): VoiceSource? = sources.firstOrNull { it.id == id }
}

@Serializable
data class VoiceSource(
    val id: String,
    /** File name inside the project's src folder (48 kHz float WAV, never modified). */
    val file: String,
    val frames: Long,
    val kind: SourceKind,
    /** What the user sees, e.g. "रिकॉर्डिंग 2" or the imported file's name. */
    val label: String,
    /** Room tone of this recording (separate file, the first 3 s before speaking), null = none. */
    val roomTone: String? = null,
    /** Measured room noise level (dBFS RMS), null = not measured. */
    val noiseFloorDb: Float? = null,
    /** Input used for the recording ("फ़ोन का माइक", "USB माइक" ..). */
    val mic: String? = null,
    val clipped: Int = 0,
)

@Serializable
/** EDIT = made by "जोड़ें" from two parts (the original files stay as they were). BGM = background music file. */
enum class SourceKind { RECORDING, IMPORT, EDIT, BGM }

@Serializable
data class VoiceClip(
    val id: String,
    val sourceId: String,
    val startFrame: Long,
    val endFrame: Long,
    /** "धीरे शुरू": fade-in length in ms (0 = none). */
    val fadeInMs: Int = 0,
    /** "धीरे खत्म": fade-out length in ms (0 = none). */
    val fadeOutMs: Int = 0,
) {
    val lengthFrames: Long get() = (endFrame - startFrame).coerceAtLeast(0)
    val fadeInFrames: Long get() = VoiceFormat.msToFrames(fadeInMs.toLong()).coerceIn(0, lengthFrames)
    val fadeOutFrames: Long get() = VoiceFormat.msToFrames(fadeOutMs.toLong()).coerceIn(0, lengthFrames)
}

/**
 * Takes of one recording session. Punch-in ("गलत हिस्सा फिर बोलना"): the take continues to be
 * written to the same file, but everything that was kept after the chosen point is dropped from the
 * kept list and new audio is kept from the end of the file on. The file is never cut.
 */
class TakeList {
    /** Kept ranges in the file, in order: [start, end) frames. */
    private val kept = ArrayList<LongArray>()
    private var openStart = -1L

    val ranges: List<LongArray> get() = kept.map { it.copyOf() }

    /** Length of the kept audio (what the user hears), including an open range up to [fileFrames]. */
    fun keptFrames(fileFrames: Long): Long = kept.sumOf { it[1] - it[0] } + if (openStart >= 0) fileFrames - openStart else 0

    fun startAt(fileFrame: Long) { if (openStart < 0) openStart = fileFrame }

    fun pauseAt(fileFrame: Long) {
        if (openStart >= 0 && fileFrame > openStart) kept += longArrayOf(openStart, fileFrame)
        openStart = -1
    }

    /**
     * Drops the kept audio after [keptPos] (a position in the kept audio, as the user sees it).
     * Returns the new kept length.
     */
    fun rewindTo(keptPos: Long): Long {
        require(openStart < 0) { "pause first" }
        var left = keptPos.coerceAtLeast(0)
        val out = ArrayList<LongArray>()
        for (r in kept) {
            val len = r[1] - r[0]
            if (left <= 0) break
            if (len <= left) { out += r; left -= len } else { out += longArrayOf(r[0], r[0] + left); left = 0 }
        }
        kept.clear(); kept.addAll(out)
        return kept.sumOf { it[1] - it[0] }
    }

    /** Maps a position in the kept audio onto the file frame (for playback of the take). */
    fun fileFrameOf(keptPos: Long): Long {
        var left = keptPos
        for (r in kept) {
            val len = r[1] - r[0]
            if (left < len) return r[0] + left
            left -= len
        }
        return kept.lastOrNull()?.get(1) ?: 0
    }
}
