package com.dk.videoeditor.editor

import android.content.Context
import com.dk.videoeditor.model.ClipCombo
import com.dk.videoeditor.model.ClipMotion
import com.dk.videoeditor.model.TransitionEasing
import com.dk.videoeditor.model.TransitionType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/*
 * Pro Template Factory: 500 templates (10 categories x 50) live in the repo under templates/ as JSON
 * (made by templates/tools/template_factory.py and checked by its ProQualityValidator).
 * The phone downloads the small JSON files once (cached, refreshed in the background), maps them
 * onto the normal [EditTemplate] and the same TemplateEngine applies them in one tap.
 * Templates that already exist in the app are only referenced ("builtin") and never duplicated.
 */

@Serializable
data class CloudIndex(
    val version: Int = 1,
    val categories: List<CloudCategory> = emptyList(),
)

@Serializable
data class CloudCategory(
    val key: String,
    val file: String,
    val label: String,
    val count: Int = 0,
)

@Serializable
data class CloudFile(
    val version: Int = 1,
    val category: String = "",
    val label: String = "",
    val templates: List<CloudTemplate> = emptyList(),
)

@Serializable
data class CloudText(val preset: String? = null, val text: String = "", val font: String? = null)

@Serializable
data class CloudFx(val intro: String? = null, val outro: String? = null, val whole: String? = null, val cut: String? = null)

@Serializable
data class CloudSfx(val transition: String? = null, val intro: String? = null)

@Serializable
data class CloudRamp(val fast: Float = 0f, val slow: Float = 0f)

@Serializable
data class CloudDucking(val enabled: Boolean = false, val bgmLevel: Float = 0.18f)

@Serializable
data class CloudTemplate(
    val id: String,
    val name: String,
    val desc: String = "",
    val filter: String = "none",
    val filterK: Float = 0.85f,
    val lut: String? = null,
    val lutK: Float = 0.8f,
    val transitions: List<String> = emptyList(),
    val trMs: Long = 500,
    val easing: String = "EXPO_OUT",
    val paceMs: Long = 2500,
    val beatSync: Boolean = true,
    val title: CloudText? = null,
    val end: CloudText? = null,
    val fx: CloudFx = CloudFx(),
    /** Sound ids the app plays (DK sound library / bundled synth). */
    val sfxApp: CloudSfx = CloudSfx(),
    val faceRetouch: Float = 0f,
    val brightness: Float = 0f,
    val autoAudioDucking: CloudDucking = CloudDucking(),
    val microZoom: Float = 0f,
    val speedRamp: CloudRamp? = null,
    val speed: Float = 1f,
    val clipIn: String = "NONE",
    val clipInMs: Long = 450,
    val clipCombo: String = "NONE",
    val audioBlendMs: Long = 0,
    val accent: String = "#FFD60A",
    val wholeK: Float = 0.7f,
    val sceneLabel: String? = null,
    val cardFx: Boolean = false,
)

object CloudTemplates {
    private val BASES = listOf(
        "https://raw.githubusercontent.com/rolexdks/DkAi/main/templates/",
        "https://cdn.jsdelivr.net/gh/rolexdks/DkAi@main/templates/",
    )
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var dir: File? = null
    private var lastFetch = 0L

    private val _templates = MutableStateFlow<List<EditTemplate>>(emptyList())
    /** Every cloud template that maps onto the app (bad / unknown entries are skipped). */
    val templates: StateFlow<List<EditTemplate>> = _templates
    private val _categories = MutableStateFlow<List<String>>(emptyList())
    /** Hindi chip labels of the cloud categories (in index order). */
    val categories: StateFlow<List<String>> = _categories

    /** Loads the cached copy right away and refreshes from GitHub in the background (at most every 6 h). */
    @Synchronized
    fun init(context: Context) {
        val d = dir ?: File(context.filesDir, "templates").apply { mkdirs() }.also { dir = it }
        if (_templates.value.isEmpty()) runCatching { loadFrom { name -> File(d, name).takeIf { it.exists() }?.readText() } }
        val now = System.currentTimeMillis()
        if (now - lastFetch < 6 * 3600_000L && _templates.value.isNotEmpty()) return
        lastFetch = now
        scope.launch {
            val idx = get("templates_index.json") ?: return@launch
            val index = runCatching { json.decodeFromString(CloudIndex.serializer(), idx) }.getOrNull() ?: return@launch
            val files = HashMap<String, String>()
            for (c in index.categories) get(c.file)?.let { files[c.file] = it }
            if (files.isEmpty()) return@launch
            File(d, "templates_index.json").writeText(idx)
            files.forEach { (n, t) -> File(d, n).writeText(t) }
            runCatching { loadFrom { name -> if (name == "templates_index.json") idx else files[name] ?: File(d, name).takeIf { it.exists() }?.readText() } }
        }
    }

    /** Parses index + category files (unit-tested with the repo copies). */
    fun loadFrom(read: (String) -> String?) {
        val (cats, list) = parse(read)
        if (list.isNotEmpty()) { _categories.value = cats; _templates.value = list }
    }

    fun parse(read: (String) -> String?): Pair<List<String>, List<EditTemplate>> {
        val index = json.decodeFromString(CloudIndex.serializer(), read("templates_index.json") ?: return emptyList<String>() to emptyList())
        val cats = ArrayList<String>()
        val out = ArrayList<EditTemplate>()
        val seen = HashSet<String>(EDIT_TEMPLATES.map { it.id })
        for (c in index.categories) {
            val text = read(c.file) ?: continue
            val f = runCatching { json.decodeFromString(CloudFile.serializer(), text) }.getOrNull() ?: continue
            val label = "PRO · " + c.label
            var added = 0
            for (t in f.templates) {
                if (!seen.add(t.id)) continue
                toTemplate(t, label)?.let { out += it; added++ }
            }
            if (added > 0) cats += label
        }
        return cats to out
    }

    private inline fun <reified E : Enum<E>> enumOr(name: String?, def: E): E =
        name?.let { n -> enumValues<E>().firstOrNull { it.name == n } } ?: def

    fun toTemplate(t: CloudTemplate, category: String): EditTemplate? {
        val tr = t.transitions.mapNotNull { n -> TransitionType.entries.firstOrNull { it.name == n } }.filter { it != TransitionType.NONE }
        if (tr.isEmpty()) return null
        val accent = runCatching { java.lang.Long.parseLong(t.accent.removePrefix("#").let { if (it.length == 6) "FF$it" else it }, 16) }.getOrDefault(0xFFFFD60A)
        val ramp = t.speedRamp
        return EditTemplate(
            id = t.id, name = t.name, category = category, desc = t.desc,
            filter = t.filter, filterK = t.filterK.coerceIn(0f, 1f),
            transitions = tr, trMs = t.trMs.coerceIn(150, 1500),
            // pro templates never use linear easing
            easing = enumOr(t.easing, TransitionEasing.EXPO_OUT).let { if (it == TransitionEasing.LINEAR) TransitionEasing.EXPO_OUT else it },
            paceMs = t.paceMs.coerceIn(0, 10_000), beatSync = t.beatSync,
            title = t.title?.preset, titleText = t.title?.text.orEmpty(),
            end = t.end?.preset, endText = t.end?.text.orEmpty(),
            introFx = t.fx.intro, outroFx = t.fx.outro, wholeFx = t.fx.whole, cutFx = t.fx.cut,
            cutSfx = t.sfxApp.transition, introSfx = t.sfxApp.intro,
            videoPush = t.microZoom.coerceIn(0f, 0.12f),
            accent = accent,
            speed = t.speed.coerceIn(0.25f, 1f),
            clipIn = enumOr(t.clipIn, ClipMotion.NONE), clipInMs = t.clipInMs.coerceIn(150, 1500),
            clipCombo = enumOr(t.clipCombo, ClipCombo.NONE),
            faceRetouch = t.faceRetouch.coerceIn(0f, 0.5f),
            brightness = t.brightness.coerceIn(-0.3f, 0.3f),
            duckBgm = if (t.autoAudioDucking.enabled) t.autoAudioDucking.bgmLevel.coerceIn(0.05f, 0.8f) else 0f,
            rampFast = ramp?.fast?.coerceIn(0f, 4f) ?: 0f, rampSlow = ramp?.slow?.coerceIn(0f, 1f) ?: 0f,
            lutId = t.lut, lutK = t.lutK.coerceIn(0f, 1f),
            fontId = t.title?.font ?: t.end?.font,
            audioBlendMs = t.audioBlendMs.coerceIn(0, 800),
            pro = true,
            wholeK = t.wholeK.coerceIn(0.2f, 1f),
            sceneLabel = t.sceneLabel?.take(16),
            cardFx = t.cardFx && t.fx.whole != null,
        )
    }

    private fun get(name: String): String? {
        for (b in BASES) {
            try {
                val c = URL(b + name).openConnection() as HttpURLConnection
                c.connectTimeout = 8000; c.readTimeout = 15000
                try { if (c.responseCode == 200) return c.inputStream.use { it.readBytes().toString(Charsets.UTF_8) } } finally { c.disconnect() }
            } catch (_: Exception) { /* next mirror */ }
        }
        return null
    }
}
