package com.dk.videoeditor.voice

import java.io.File

/** Export formats (all made by FFmpeg from the 32-bit float master). */
enum class ExportFormat(val ext: String, val mime: String, val label: String, val detail: String) {
    WAV("wav", "audio/wav", "WAV", "24-bit · 48 kHz · बिना नुकसान"),
    MP3("mp3", "audio/mpeg", "MP3", "320 kbps · हर जगह चलता है"),
    M4A("m4a", "audio/mp4", "M4A", "AAC 256 kbps · छोटी फ़ाइल, अच्छी आवाज़"),
    ;

    /** Bit rates the user can pick (lossy formats only). */
    val bitrates: List<Int> get() = when (this) { WAV -> emptyList(); MP3 -> listOf(192, 256, 320); M4A -> listOf(192, 256, 320) }
}

/** FFmpeg argument lists (pure, unit tested on the host FFmpeg). */
object VoiceArgs {
    /** Any audio / video file -> 48 kHz mono float WAV (first audio stream, video ignored). */
    fun importArgs(input: File, out: File): List<String> = listOf(
        "-i", input.absolutePath, "-map", "0:a:0", "-vn", "-sn", "-dn",
        "-ac", "1", "-ar", VoiceFormat.SR.toString(), "-c:a", "pcm_f32le", "-f", "wav", out.absolutePath,
    )

    /** Master (float WAV) -> the export file. [filter] = optional FFmpeg audio chain (Phase 3). */
    fun exportArgs(master: File, out: File, f: ExportFormat, filter: String? = null, title: String? = null, kbps: Int? = null): List<String> {
        val a = arrayListOf("-i", master.absolutePath)
        if (!filter.isNullOrBlank()) { a += "-af"; a += filter }
        a += listOf("-ar", VoiceFormat.SR.toString())
        when (f) {
            ExportFormat.WAV -> a += listOf("-c:a", "pcm_s24le", "-f", "wav")
            ExportFormat.MP3 -> a += listOf("-c:a", "libmp3lame", "-b:a", "${kbps ?: 320}k", "-id3v2_version", "3", "-f", "mp3")
            ExportFormat.M4A -> a += listOf("-c:a", "aac", "-b:a", "${kbps ?: 256}k", "-movflags", "+faststart", "-f", "ipod")
        }
        title?.takeIf { it.isNotBlank() }?.let { a += listOf("-metadata", "title=$it", "-metadata", "artist=DK Voice Studio") }
        a += out.absolutePath
        return a
    }
}
