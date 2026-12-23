package com.dk.videoeditor.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import com.dk.videoeditor.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** A release published by GitHub Actions (tag "build-<versionCode>"). */
data class UpdateInfo(
    val versionCode: Int,
    val title: String,
    val notes: String,
    val apkUrl: String,
    val sizeBytes: Long,
    val publishedAt: String,
) {
    /** Same format as the app's versionName (build.gradle.kts): 1.0.<versionCode> */
    val versionName: String get() = "1.0.$versionCode"
}

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object UpToDate : UpdateState
    data class Available(val info: UpdateInfo) : UpdateState
    data class Downloading(val info: UpdateInfo, val progress: Float) : UpdateState
    data class ReadyToInstall(val info: UpdateInfo, val file: File) : UpdateState
    data class NeedsPermission(val info: UpdateInfo, val file: File) : UpdateState
    data class Error(val message: String) : UpdateState
}

/**
 * In-app updater: checks the latest GitHub release of this repo, downloads the APK and
 * hands it to the Android package installer. Works because every CI build is signed with
 * the same release key (GitHub secrets) and gets an increasing versionCode (run number).
 */
object AppUpdater {
    private const val PREFS = "dk_update"
    private const val KEY_AUTO = "auto_check"
    private const val KEY_LAST = "last_check"
    private const val APK_NAME = "DK-Video-Editor.apk"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var job: Job? = null

    var state by mutableStateOf<UpdateState>(UpdateState.Idle)
        private set
    /** Set when the automatic check on app start finds a new build (Home shows a popup). */
    var startupPrompt by mutableStateOf<UpdateInfo?>(null)

    val currentVersionCode: Int get() = BuildConfig.VERSION_CODE
    val currentVersionName: String get() = BuildConfig.VERSION_NAME
    val repo: String get() = BuildConfig.UPDATE_REPO

    fun isAutoCheck(ctx: Context) = prefs(ctx).getBoolean(KEY_AUTO, true)
    fun setAutoCheck(ctx: Context, on: Boolean) = prefs(ctx).edit().putBoolean(KEY_AUTO, on).apply()
    fun lastCheck(ctx: Context) = prefs(ctx).getLong(KEY_LAST, 0L)
    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Silent check when the app opens (at most every 3 hours). */
    fun checkOnStart(ctx: Context) {
        val app = ctx.applicationContext
        if (!isAutoCheck(app)) return
        if (System.currentTimeMillis() - lastCheck(app) < 3 * 60 * 60 * 1000L) return
        check(app, fromStartup = true)
    }

    fun check(ctx: Context, fromStartup: Boolean = false) {
        if (state is UpdateState.Checking || state is UpdateState.Downloading) return
        val app = ctx.applicationContext
        if (!fromStartup) state = UpdateState.Checking
        job = scope.launch {
            val result = runCatching { withContext(Dispatchers.IO) { fetchLatest() } }
            prefs(app).edit().putLong(KEY_LAST, System.currentTimeMillis()).apply()
            result.onSuccess { info ->
                state = if (info != null && info.versionCode > currentVersionCode) {
                    if (fromStartup) startupPrompt = info
                    UpdateState.Available(info)
                } else UpdateState.UpToDate
            }.onFailure {
                if (!fromStartup) state = UpdateState.Error("Could not check for updates. Check your internet and try again.\n(${it.message})")
            }
        }
    }

    fun download(ctx: Context, info: UpdateInfo) {
        if (state is UpdateState.Downloading) return
        val app = ctx.applicationContext
        state = UpdateState.Downloading(info, 0f)
        job = scope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    val dir = File(app.cacheDir, "updates").apply { mkdirs() }
                    dir.listFiles()?.forEach { it.delete() }
                    val out = File(dir, "DK-update-${info.versionCode}.apk")
                    downloadTo(info.apkUrl, out, info.sizeBytes) { p ->
                        scope.launch { state = UpdateState.Downloading(info, p) }
                    }
                    verifyApk(app, out)
                    out
                }
            }
            result.onSuccess { file ->
                state = UpdateState.ReadyToInstall(info, file)
                install(app, info, file)
            }.onFailure {
                state = UpdateState.Error("Download failed: ${it.message}")
            }
        }
    }

    fun cancel() {
        job?.cancel()
        state = UpdateState.Idle
    }

    /** Opens the system installer. If "Install unknown apps" is not allowed yet, asks for it first. */
    fun install(ctx: Context, info: UpdateInfo, file: File) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !ctx.packageManager.canRequestPackageInstalls()) {
            state = UpdateState.NeedsPermission(info, file)
            return
        }
        state = UpdateState.ReadyToInstall(info, file)
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.updates", file)
        val i = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        ctx.startActivity(i)
    }

    fun openInstallPermission(ctx: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val i = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.startActivity(i)
    }

    /** Called when the app comes back (e.g. from the permission screen). */
    fun onResume(ctx: Context) {
        val s = state
        if (s is UpdateState.NeedsPermission && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            ctx.packageManager.canRequestPackageInstalls()
        ) install(ctx, s.info, s.file)
    }

    // ---------------------------------------------------------------- network

    private fun open(url: String): HttpURLConnection {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 15_000
        c.readTimeout = 30_000
        c.instanceFollowRedirects = true
        c.setRequestProperty("User-Agent", "DK-Video-Editor/${currentVersionName}")
        return c
    }

    private fun fetchLatest(): UpdateInfo? {
        val c = open("https://api.github.com/repos/$repo/releases/latest")
        c.setRequestProperty("Accept", "application/vnd.github+json")
        try {
            if (c.responseCode == 404) return null
            if (c.responseCode !in 200..299) error("GitHub HTTP ${c.responseCode}")
            val body = c.inputStream.bufferedReader().use { it.readText() }
            return parseRelease(Json.parseToJsonElement(body).jsonObject)
        } finally { c.disconnect() }
    }

    internal fun parseRelease(o: JsonObject): UpdateInfo? {
        val tag = o["tag_name"]?.jsonPrimitive?.contentOrNull ?: return null
        val code = Regex("(\\d+)$").find(tag)?.groupValues?.get(1)?.toIntOrNull() ?: return null
        val assets = o["assets"]?.jsonArray?.map { it.jsonObject } ?: emptyList()
        val apk = assets.firstOrNull { it["name"]?.jsonPrimitive?.contentOrNull == APK_NAME }
            ?: assets.firstOrNull {
                val n = it["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                n.endsWith(".apk") && !n.contains("debug", ignoreCase = true)
            } ?: return null
        return UpdateInfo(
            versionCode = code,
            title = o["name"]?.jsonPrimitive?.contentOrNull ?: tag,
            notes = o["body"]?.jsonPrimitive?.contentOrNull.orEmpty().trim(),
            apkUrl = apk["browser_download_url"]?.jsonPrimitive?.contentOrNull ?: return null,
            sizeBytes = apk["size"]?.jsonPrimitive?.longOrNull ?: 0L,
            publishedAt = o["published_at"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        )
    }

    private fun downloadTo(url: String, out: File, expected: Long, onProgress: (Float) -> Unit) {
        val c = open(url)
        try {
            if (c.responseCode !in 200..299) error("HTTP ${c.responseCode}")
            val total = c.contentLengthLong.takeIf { it > 0 } ?: expected
            var done = 0L
            var lastP = -1
            c.inputStream.use { inp ->
                out.outputStream().use { o ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = inp.read(buf)
                        if (n < 0) break
                        o.write(buf, 0, n)
                        done += n
                        if (total > 0) {
                            val p = (done * 100 / total).toInt()
                            if (p != lastP) { lastP = p; onProgress(p / 100f) }
                        }
                    }
                }
            }
            if (total > 0 && done != total) error("incomplete download ($done of $total bytes)")
        } finally { c.disconnect() }
    }

    /** Make sure the file really is a newer DK build before showing the installer. */
    private fun verifyApk(ctx: Context, f: File) {
        val pm = ctx.packageManager
        @Suppress("DEPRECATION")
        val info: PackageInfo = pm.getPackageArchiveInfo(f.absolutePath, 0) ?: run { f.delete(); error("downloaded file is not a valid APK") }
        if (info.packageName != ctx.packageName) { f.delete(); error("APK belongs to another app (${info.packageName})") }
        @Suppress("DEPRECATION")
        val code = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
        if (code <= currentVersionCode) { f.delete(); error("APK is not newer than the installed version") }
    }
}
