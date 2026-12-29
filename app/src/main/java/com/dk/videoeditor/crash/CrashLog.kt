package com.dk.videoeditor.crash

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import android.util.Log
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Saves why the app closed so the user can share it:
 *  - Java/Kotlin crashes (any thread) through the default uncaught-exception handler;
 *  - native crashes, low-memory kills and ANRs through Android's exit history (Android 11+).
 * The report is shown once on the next launch.
 */
object CrashLog {
    private const val TAG = "DKCRASH"
    private const val PREFS = "dk_crash"

    private fun dir(ctx: Context) = File(ctx.filesDir, "crash").apply { mkdirs() }
    fun pendingFile(ctx: Context) = File(dir(ctx), "last_crash.txt")
    fun historyFile(ctx: Context) = File(dir(ctx), "history.txt")

    /** Last few actions (screen / tool) so the report says what the user was doing. */
    private val trail = ArrayDeque<String>()
    @Synchronized fun breadcrumb(s: String) {
        trail.addLast(SimpleDateFormat("HH:mm:ss", Locale.US).format(Date()) + " " + s)
        while (trail.size > 25) trail.removeFirst()
    }
    @Synchronized private fun trailText() = trail.joinToString("\n")

    fun install(ctx: Context) {
        val app = ctx.applicationContext
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            runCatching { write(app, "Crash on thread \"${t.name}\"", stack(e)) }
            if (prev != null) prev.uncaughtException(t, e) else { android.os.Process.killProcess(android.os.Process.myPid()); System.exit(10) }
        }
        runCatching { checkExitHistory(app) }
    }

    fun stack(e: Throwable): String = StringWriter().also { e.printStackTrace(PrintWriter(it)) }.toString()

    private fun header(ctx: Context): String {
        val v = runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0) }.getOrNull()
        val rt = Runtime.getRuntime()
        val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val mi = ActivityManager.MemoryInfo().also { am?.getMemoryInfo(it) }
        return buildString {
            append("Time: ").append(SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())).append('\n')
            append("App: ").append(v?.versionName).append(" (").append(if (Build.VERSION.SDK_INT >= 28) v?.longVersionCode else @Suppress("DEPRECATION") v?.versionCode?.toLong()).append(")\n")
            append("Device: ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append(", Android ").append(Build.VERSION.RELEASE).append(" (API ").append(Build.VERSION.SDK_INT).append(")\n")
            append("Heap: used ").append((rt.totalMemory() - rt.freeMemory()) shr 20).append(" MB / max ").append(rt.maxMemory() shr 20).append(" MB; ")
            append("RAM free ").append(mi.availMem shr 20).append(" MB / ").append(mi.totalMem shr 20).append(" MB").append(if (mi.lowMemory) " (LOW)" else "").append('\n')
        }
    }

    @Synchronized fun write(ctx: Context, title: String, body: String) {
        val text = header(ctx) + title + "\n\nRecent actions:\n" + trailText() + "\n\n" + body
        Log.e(TAG, text)
        pendingFile(ctx).writeText(text)
        val h = historyFile(ctx)
        h.appendText("\n==========\n$text\n")
        if (h.length() > 400_000) h.writeText(h.readText().takeLast(200_000))
    }

    /** Non-fatal problems that were caught (kept in history only, not shown as a crash). */
    fun note(ctx: Context, where: String, e: Throwable) {
        runCatching {
            Log.w(TAG, where, e)
            val h = historyFile(ctx)
            h.appendText("\n---------- handled: $where\n${stack(e).take(4000)}\n")
        }
    }

    /** Native crash / killed for memory / ANR since the last run (not seen by the Java handler). */
    private fun checkExitHistory(ctx: Context) {
        if (Build.VERSION.SDK_INT < 30) return
        val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val prefs = ctx.getSharedPreferences(PREFS, 0)
        val seen = prefs.getLong("seen_ts", 0L)
        val list = am.getHistoricalProcessExitReasons(ctx.packageName, 0, 5)
        val newest = list.maxOfOrNull { it.timestamp } ?: return
        prefs.edit().putLong("seen_ts", maxOf(newest, seen)).apply()
        if (seen == 0L) return // first run with this logger: older exits are not ours to report
        val e = list.filter { it.timestamp > seen && it.processName == ctx.packageName }.maxByOrNull { it.timestamp } ?: return
        val why = when (e.reason) {
            ApplicationExitInfo.REASON_CRASH_NATIVE -> "Native crash (graphics / video decoder)"
            ApplicationExitInfo.REASON_LOW_MEMORY -> "Closed by Android: phone ran out of memory"
            ApplicationExitInfo.REASON_ANR -> "App not responding (ANR)"
            ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "Closed by Android: too much resource use"
            ApplicationExitInfo.REASON_SIGNALED -> "Killed by signal ${e.status}"
            ApplicationExitInfo.REASON_CRASH -> return // already written by the Java handler
            else -> return
        }
        val trace = if (e.reason == ApplicationExitInfo.REASON_ANR || (e.reason == ApplicationExitInfo.REASON_CRASH_NATIVE && Build.VERSION.SDK_INT < 31))
            runCatching { e.traceInputStream?.bufferedReader()?.use { it.readText().take(30_000) } }.getOrNull().orEmpty()
        else ""
        val body = buildString {
            append("Exit: ").append(why).append('\n')
            append("Description: ").append(e.description).append('\n')
            append("At: ").append(SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(e.timestamp))).append('\n')
            append("Importance: ").append(e.importance).append(", PSS ").append(e.pss shr 10).append(" MB, RSS ").append(e.rss shr 10).append(" MB\n")
            if (trace.isNotEmpty()) append('\n').append(trace)
        }
        // keep a Java crash report written just before, if any
        if (!pendingFile(ctx).exists()) write(ctx, why, body)
    }

    fun pending(ctx: Context): String? = pendingFile(ctx).takeIf { it.exists() }?.readText()
    fun clearPending(ctx: Context) { pendingFile(ctx).delete() }
}

/**
 * [base] with an exception handler: an error inside a background job (import, export, analysis…)
 * is logged and reported with [onError] instead of closing the whole app.
 */
fun safeScope(base: kotlinx.coroutines.CoroutineScope, ctx: Context, onError: (Throwable) -> Unit = {}): kotlinx.coroutines.CoroutineScope =
    kotlinx.coroutines.CoroutineScope(base.coroutineContext + kotlinx.coroutines.CoroutineExceptionHandler { _, e ->
        CrashLog.note(ctx, "background job", e)
        android.os.Handler(android.os.Looper.getMainLooper()).post { runCatching { onError(e) } }
    })
