package com.dk.videoeditor.data

import android.content.Context
import com.dk.videoeditor.model.Project
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

data class ProjectSummary(val id: String, val title: String, val updatedAt: Long, val durationMs: Long, val clipCount: Int, val thumbUri: String?)

/**
 * Auto-save storage: every project is a JSON file in app storage. Editing state is saved continuously,
 * so if the app is closed mid-edit the project re-opens exactly where it was left.
 */
class ProjectStore(context: Context) {
    private val dir = File(context.filesDir, "projects").apply { mkdirs() }
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false; allowSpecialFloatingPointValues = true }

    fun save(p: Project) {
        val tmp = File(dir, "${p.id}.json.tmp")
        tmp.writeText(json.encodeToString(p))
        tmp.renameTo(File(dir, "${p.id}.json"))
    }

    fun load(id: String): Project? = try {
        json.decodeFromString<Project>(File(dir, "$id.json").readText())
    } catch (_: Exception) { null }

    fun delete(id: String) { File(dir, "$id.json").delete() }

    fun list(): List<ProjectSummary> = dir.listFiles { f -> f.name.endsWith(".json") }.orEmpty().mapNotNull { f ->
        try {
            val p = json.decodeFromString<Project>(f.readText())
            ProjectSummary(p.id, p.title, p.updatedAt, p.durationMs, p.clips.size, p.clips.firstOrNull()?.uri)
        } catch (_: Exception) { null }
    }.sortedByDescending { it.updatedAt }

    fun duplicate(id: String): Project? = load(id)?.let { p ->
        val c = p.copy(id = com.dk.videoeditor.model.newId(), title = p.title + " copy", updatedAt = System.currentTimeMillis())
        save(c); c
    }
}
