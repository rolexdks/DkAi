package com.dk.videoeditor.thumb

import android.content.Context
import android.graphics.Bitmap
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream

data class ThumbSummary(val id: String, val title: String, val updatedAt: Long, val preview: File?, val size: ThumbSize)

/** Thumbnail designs are auto-saved as JSON (plus a small preview PNG) in app storage, fully offline. */
class ThumbStore(context: Context) {
    private val dir = File(context.filesDir, "thumbs").apply { mkdirs() }
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false; allowSpecialFloatingPointValues = true }

    fun save(p: ThumbProject) {
        val tmp = File(dir, "${p.id}.json.tmp")
        tmp.writeText(json.encodeToString(p))
        tmp.renameTo(File(dir, "${p.id}.json"))
    }

    fun savePreview(id: String, b: Bitmap) {
        val tmp = File(dir, "$id.png.tmp")
        FileOutputStream(tmp).use { b.compress(Bitmap.CompressFormat.PNG, 90, it) }
        tmp.renameTo(File(dir, "$id.png"))
    }

    fun load(id: String): ThumbProject? = try { json.decodeFromString<ThumbProject>(File(dir, "$id.json").readText()) } catch (_: Exception) { null }

    fun delete(id: String) { File(dir, "$id.json").delete(); File(dir, "$id.png").delete() }

    fun list(): List<ThumbSummary> = dir.listFiles { f -> f.name.endsWith(".json") }.orEmpty().mapNotNull { f ->
        try {
            val p = json.decodeFromString<ThumbProject>(f.readText())
            ThumbSummary(p.id, p.title, p.updatedAt, File(dir, "${p.id}.png").takeIf { it.exists() }, p.size)
        } catch (_: Exception) { null }
    }.sortedByDescending { it.updatedAt }

    fun encode(p: ThumbProject) = json.encodeToString(p)
}
