package com.dk.videoeditor.downloader

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
data class DlJob(
    val id: String,
    val url: String,
    val title: String,
    val thumbnail: String? = null,
    val site: String? = null,
    val choice: DlChoice,
    val state: State = State.QUEUED,
    val progress: Float = 0f,
    val status: String = "लाइन में…",
    val error: String? = null,
    val outUri: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val attempts: Int = 0,
) {
    enum class State { QUEUED, RUNNING, DONE, FAILED, CANCELLED }
    val active get() = state == State.QUEUED || state == State.RUNNING
}

/**
 * Download queue. Survives app close, phone lock, the app being killed and a phone restart:
 * the list is saved to a file, [DownloadService] (foreground service + wake/wifi lock) does the work,
 * yt-dlp resumes half-downloaded files (--continue) and [com.dk.videoeditor.background.BootReceiver]
 * restarts the queue after a reboot.
 */
object Downloads {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val _jobs = MutableStateFlow<List<DlJob>>(emptyList())
    val jobs: StateFlow<List<DlJob>> = _jobs
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var worker: Job? = null
    @Volatile private var loaded = false
    @Volatile private var process: Process? = null
    @Volatile private var cancelId: String? = null

    private fun file(c: Context) = File(c.applicationContext.filesDir, "downloads.json")
    fun workDir(c: Context) = File(c.applicationContext.getExternalFilesDir(null) ?: c.applicationContext.filesDir, "dl-work").apply { mkdirs() }

    fun load(c: Context) {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            _jobs.value = runCatching { json.decodeFromString<List<DlJob>>(file(c).readText()) }.getOrDefault(emptyList())
                // a job that was running when the app died continues where it stopped
                .map { if (it.state == DlJob.State.RUNNING) it.copy(state = DlJob.State.QUEUED, status = "फिर से शुरू हो रहा है…") else it }
            loaded = true
        }
    }

    private fun save(c: Context) {
        val f = file(c)
        val tmp = File(f.parentFile, f.name + ".tmp")
        runCatching { tmp.writeText(json.encodeToString(_jobs.value)); tmp.renameTo(f) }
    }

    private fun update(c: Context, id: String, persist: Boolean = true, f: (DlJob) -> DlJob) {
        synchronized(this) { _jobs.value = _jobs.value.map { if (it.id == id) f(it) else it } }
        if (persist) save(c)
    }

    fun hasPending(c: Context): Boolean { load(c); return _jobs.value.any { it.active } }

    fun enqueue(c: Context, info: MediaInfo, choice: DlChoice): DlJob {
        load(c)
        val job = DlJob(
            id = "dl" + System.currentTimeMillis().toString(36) + (100..999).random(),
            url = info.url, title = info.title, thumbnail = info.thumbnail, site = info.site, choice = choice,
        )
        synchronized(this) { _jobs.value = listOf(job) + _jobs.value }
        save(c)
        startService(c)
        return job
    }

    fun cancel(c: Context, id: String) {
        val j = _jobs.value.firstOrNull { it.id == id } ?: return
        if (j.state == DlJob.State.RUNNING) { cancelId = id; process?.destroy() }
        update(c, id) { it.copy(state = DlJob.State.CANCELLED, status = "रोक दिया") }
        cleanup(c, id)
    }

    fun retry(c: Context, id: String) {
        update(c, id) { it.copy(state = DlJob.State.QUEUED, status = "लाइन में…", error = null, attempts = 0) }
        startService(c)
    }

    fun remove(c: Context, id: String) {
        if (_jobs.value.firstOrNull { it.id == id }?.active == true) cancel(c, id)
        synchronized(this) { _jobs.value = _jobs.value.filter { it.id != id } }
        save(c); cleanup(c, id)
    }

    fun clearFinished(c: Context) {
        synchronized(this) { _jobs.value = _jobs.value.filter { it.active } }
        save(c)
    }

    fun startService(c: Context) {
        val app = c.applicationContext
        runCatching { ContextCompat.startForegroundService(app, Intent(app, DownloadService::class.java)) }
    }

    private fun cleanup(c: Context, id: String) {
        workDir(c).listFiles { f -> f.name.startsWith(id) }?.forEach { it.delete() }
    }

    // ------------------------------------------------------------------ worker (called by the service)

    val running get() = worker?.isActive == true

    fun runQueue(c: Context, onIdle: () -> Unit) {
        load(c)
        if (running) return
        val app = c.applicationContext
        worker = scope.launch {
            while (isActive) {
                val next = _jobs.value.lastOrNull { it.state == DlJob.State.QUEUED } // oldest first
                if (next == null) break
                if (!online(app)) {
                    update(app, next.id, persist = false) { it.copy(status = "इंटरनेट का इंतज़ार… (नेट आते ही अपने आप शुरू होगा)") }
                    delay(4000); continue
                }
                runJob(app, next)
            }
            onIdle()
        }
    }

    private fun online(c: Context): Boolean {
        val cm = c.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val caps = cm.getNetworkCapabilities(cm.activeNetwork ?: return false) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private suspend fun runJob(c: Context, job: DlJob) {
        cancelId = null
        update(c, job.id) { it.copy(state = DlJob.State.RUNNING, status = "तैयारी…", attempts = it.attempts + 1) }
        try {
            if (!YtDlp.ensure(c) { p, s -> update(c, job.id, persist = false) { it.copy(status = "$s ${(p * 100).toInt()}%") } }) {
                error(YtDlp.lastError ?: "डाउनलोड इंजन तैयार नहीं हुआ")
            }
            val ch = job.choice
            val dir = workDir(c)
            val sizes = ch.parts.map { 1f }.toMutableList()
            if (ch.parts.size == 2) { sizes[0] = 0.85f; sizes[1] = 0.15f } // video is most of the bytes
            val weightAll = sizes.sum()
            val files = ArrayList<File>()
            var before = 0f
            for ((i, fmt) in ch.parts.withIndex()) {
                val prefix = "${job.id}_p$i"
                val existing = dir.listFiles { f -> f.name.startsWith("$prefix.") && !f.name.endsWith(".part") && !f.name.endsWith(".ytdl") }?.firstOrNull()
                val f = existing ?: downloadPart(c, job, fmt, prefix, dir) { p, s ->
                    update(c, job.id, persist = false) { it.copy(progress = ((before + p * sizes[i]) / weightAll) * 0.95f, status = s) }
                }
                files += f
                before += sizes[i]
            }
            if (cancelId == job.id) return
            // merge / clean / extract audio
            val out = File(dir, "${job.id}_final.${ch.ext}")
            when {
                ch.parts.size == 2 -> {
                    update(c, job.id, persist = false) { it.copy(progress = 0.95f, status = "वीडियो और ऑडियो जोड़े जा रहे हैं…") }
                    StreamMerger.merge(files, out, webm = ch.ext == "webm", cancelled = { cancelId == job.id })
                }
                ch.extractAudio -> {
                    update(c, job.id, persist = false) { it.copy(progress = 0.95f, status = "ऑडियो निकाला जा रहा है…") }
                    StreamMerger.merge(files, out, webm = false, keep = { it.startsWith("audio/") }, cancelled = { cancelId == job.id })
                }
                ch.remux -> {
                    update(c, job.id, persist = false) { it.copy(progress = 0.95f, status = "फ़ाइल तैयार हो रही है…") }
                    runCatching { StreamMerger.merge(files, out, webm = false, cancelled = { cancelId == job.id }) }
                        .onFailure { files[0].copyTo(out, true) }
                }
                else -> if (!files[0].renameTo(out)) files[0].copyTo(out, true)
            }
            update(c, job.id, persist = false) { it.copy(progress = 0.98f, status = "गैलरी में सेव हो रहा है…") }
            val realExt = if (ch.parts.size == 1 && !ch.extractAudio && !ch.remux) files[0].extension.ifBlank { ch.ext } else ch.ext
            val uri = saveToGallery(c, out, job.title, ch, realExt)
            out.delete(); cleanup(c, job.id)
            update(c, job.id) { it.copy(state = DlJob.State.DONE, progress = 1f, status = "सेव हो गया", outUri = uri.toString()) }
            DownloadService.notifyDone(c, _jobs.value.first { it.id == job.id })
        } catch (e: Throwable) {
            if (cancelId == job.id || _jobs.value.firstOrNull { it.id == job.id }?.state == DlJob.State.CANCELLED) return
            val msg = e.message ?: e.javaClass.simpleName
            val cur = _jobs.value.firstOrNull { it.id == job.id } ?: return
            if (!online(c)) {
                // network dropped: wait and resume from the same byte
                update(c, job.id) { it.copy(state = DlJob.State.QUEUED, status = "इंटरनेट का इंतज़ार…", attempts = it.attempts - 1) }
                return
            }
            if (cur.attempts < 3) {
                // sites change often: get the newest yt-dlp once, then try again
                if (cur.attempts == 1) runCatching { YtDlp.installYtDlp(c, force = false) }
                update(c, job.id) { it.copy(state = DlJob.State.QUEUED, status = "फिर से कोशिश… (${cur.attempts}/3)") }
                delay(3000)
                return
            }
            update(c, job.id) { it.copy(state = DlJob.State.FAILED, status = "डाउनलोड नहीं हुआ", error = msg) }
            DownloadService.notifyDone(c, _jobs.value.first { it.id == job.id })
        }
    }

    private fun downloadPart(c: Context, job: DlJob, fmt: String, prefix: String, dir: File, progress: (Float, String) -> Unit): File {
        val args = listOf(
            "-f", fmt, "--no-playlist", "--newline", "--continue", "--no-mtime", "--no-warnings", "--fixup", "never",
            "--retries", "15", "--fragment-retries", "15", "--socket-timeout", "30", "--concurrent-fragments", "4",
            "--progress-template", "download:DKP %(progress.downloaded_bytes)s|%(progress.total_bytes)s|%(progress.total_bytes_estimate)s|%(progress.speed)s|%(progress.eta)s",
            "-o", File(dir, "$prefix.%(ext)s").absolutePath,
            job.url,
        )
        var last = 0L
        val r = YtDlp.run(c, args, onStart = { process = it }) { line ->
            if (!line.startsWith("DKP ")) return@run
            val p = line.removePrefix("DKP ").split('|')
            val done = p.getOrNull(0)?.toDoubleOrNull() ?: return@run
            val total = p.getOrNull(1)?.toDoubleOrNull() ?: p.getOrNull(2)?.toDoubleOrNull() ?: 0.0
            val speed = p.getOrNull(3)?.toDoubleOrNull() ?: 0.0
            val eta = p.getOrNull(4)?.toDoubleOrNull()?.toLong()
            val now = System.currentTimeMillis()
            if (now - last < 400) return@run
            last = now
            val frac = if (total > 0) (done / total).toFloat().coerceIn(0f, 1f) else 0f
            val s = buildString {
                append(MediaParser.humanSize(done.toLong()))
                if (total > 0) append(" / ").append(MediaParser.humanSize(total.toLong()))
                if (speed > 0) append(" · ").append(MediaParser.humanSize(speed.toLong())).append("/s")
                if (eta != null && eta > 0) append(" · ").append(if (eta >= 60) "${eta / 60} मिनट" else "$eta सेकंड").append(" बाकी")
            }
            progress(frac, s)
        }
        process = null
        if (cancelId == job.id) throw InterruptedException("cancelled")
        val f = dir.listFiles { f -> f.name.startsWith("$prefix.") && !f.name.endsWith(".part") && !f.name.endsWith(".ytdl") && !f.name.contains(".part-Frag") }?.maxByOrNull { it.length() }
        if (r.exit != 0 || f == null || f.length() == 0L) throw IllegalStateException(YtDlp.friendlyError(r.err))
        return f
    }

    private fun safeName(title: String) = title.replace(Regex("""[\\/:*?"<>|\n\r\t]"""), " ").replace(Regex("\\s+"), " ").trim().take(80).ifBlank { "video" }

    private fun saveToGallery(c: Context, file: File, title: String, ch: DlChoice, ext: String): Uri {
        val audio = ch.audioOnly
        val q = if (audio) "audio" else MediaParser.qualityName(ch.height).takeIf { ch.height > 0 } ?: "video"
        val name = "${safeName(title)} ($q).$ext"
        val mime = when (ext) {
            "mp4" -> if (audio) "audio/mp4" else "video/mp4"
            "m4a" -> "audio/mp4"
            "webm" -> if (audio) "audio/webm" else "video/webm"
            "mkv" -> "video/x-matroska"
            "mp3" -> "audio/mpeg"
            else -> if (audio) "audio/*" else "video/*"
        }
        val resolver = c.contentResolver
        return if (Build.VERSION.SDK_INT >= 29) {
            val coll = if (audio) MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) else MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, (if (audio) Environment.DIRECTORY_MUSIC else Environment.DIRECTORY_MOVIES) + "/DK Downloads")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = resolver.insert(coll, values) ?: error("गैलरी में फ़ाइल नहीं बनी")
            try {
                resolver.openOutputStream(uri)!!.use { os -> file.inputStream().use { it.copyTo(os, 1 shl 20) } }
            } catch (e: Throwable) { resolver.delete(uri, null, null); throw e }
            values.clear(); values.put(MediaStore.MediaColumns.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            uri
        } else {
            @Suppress("DEPRECATION")
            val root = Environment.getExternalStoragePublicDirectory(if (audio) Environment.DIRECTORY_MUSIC else Environment.DIRECTORY_MOVIES)
            val dir = File(root, "DK Downloads").apply { mkdirs() }
            val dst = runCatching { File(dir, name).also { file.copyTo(it, true) } }.getOrElse {
                // no storage permission on old Android: keep it in the app's folder
                File(c.getExternalFilesDir(if (audio) Environment.DIRECTORY_MUSIC else Environment.DIRECTORY_MOVIES), name).also { file.copyTo(it, true) }
            }
            // the gallery's content:// link (a file:// link can't be opened by other apps)
            val latch = java.util.concurrent.CountDownLatch(1)
            var scanned: Uri? = null
            android.media.MediaScannerConnection.scanFile(c, arrayOf(dst.absolutePath), arrayOf(mime)) { _, u -> scanned = u; latch.countDown() }
            latch.await(8, java.util.concurrent.TimeUnit.SECONDS)
            scanned ?: Uri.fromFile(dst)
        }
    }
}
