package com.dk.videoeditor.voice

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Projects on the phone: <root>/<id>/project.json + <root>/<id>/src/ (the untouched source WAVs).
 * Saves are atomic (temp file + rename), so a crash in the middle never breaks a project.
 */
class VoiceStore(val root: File) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; prettyPrint = false }

    fun dir(id: String) = File(root, id)
    fun srcDir(id: String) = File(dir(id), "src").apply { mkdirs() }
    fun tmpDir(id: String) = File(dir(id), "tmp").apply { mkdirs() }

    fun save(p: VoiceProject) {
        val d = dir(p.id).apply { mkdirs() }
        val tmp = File(d, "project.json.tmp")
        tmp.writeText(json.encodeToString(p))
        val dst = File(d, "project.json")
        if (!tmp.renameTo(dst)) { dst.delete(); tmp.renameTo(dst) }
    }

    fun load(id: String): VoiceProject? = runCatching {
        json.decodeFromString<VoiceProject>(File(dir(id), "project.json").readText())
    }.getOrNull()

    fun list(): List<VoiceProject> =
        (root.listFiles { f -> f.isDirectory } ?: emptyArray()).mapNotNull { load(it.name) }.sortedByDescending { it.updatedAt }

    fun delete(id: String) { dir(id).deleteRecursively() }

    /** Source files no clip uses any more stay (undo may need them) until the project is deleted. */
    fun srcFile(p: VoiceProject, s: VoiceSource) = File(srcDir(p.id), s.file)
}
