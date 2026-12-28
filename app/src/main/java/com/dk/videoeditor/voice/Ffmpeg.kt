package com.dk.videoeditor.voice

import android.content.Context
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Runs the FFmpeg program that CI builds from the plain FFmpeg sources (tools/ffmpeg/build_ffmpeg.sh,
 * LGPL, audio only). It is not FFmpegKit: the program sits in the APK as lib/<abi>/libdkffmpeg.so and
 * runs as its own process, so a crash or a very long file never blocks the app.
 */
class FfmpegRunner(private val binary: String) {

    class Result(val exit: Int, val log: String, val cancelled: Boolean) {
        val ok: Boolean get() = exit == 0 && !cancelled
    }

    /** Cancel handle for a running job. */
    class Job {
        @Volatile internal var proc: Process? = null
        @Volatile var cancelled = false
            private set
        fun cancel() { cancelled = true; proc?.destroy() }
    }

    val available: Boolean get() = File(binary).let { it.exists() && it.canExecute() }

    /**
     * Runs ffmpeg with [args] (without the program name). [totalMs] > 0 turns the "-progress" output into
     * 0..1 [progress] calls. The last 64 KB of the log are kept for error messages.
     */
    fun run(args: List<String>, totalMs: Long = 0, job: Job = Job(), progress: (Float) -> Unit = {}): Result {
        val cmd = listOf(binary, "-hide_banner", "-nostdin", "-y", "-progress", "pipe:1", "-nostats") + args
        val p = ProcessBuilder(cmd).redirectErrorStream(false).start()
        job.proc = p
        if (job.cancelled) p.destroy()
        val log = StringBuilder()
        val err = thread(name = "dk-ffmpeg-log", isDaemon = true) {
            runCatching {
                p.errorStream.bufferedReader().forEachLine { line ->
                    synchronized(log) { log.append(line).append('\n'); if (log.length > 65536) log.delete(0, log.length - 65536) }
                }
            }
        }
        runCatching {
            p.inputStream.bufferedReader().forEachLine { line ->
                if (totalMs > 0 && line.startsWith("out_time_us=")) {
                    line.substringAfter('=').toLongOrNull()?.let { us -> progress((us / 1000f / totalMs).coerceIn(0f, 1f)) }
                }
            }
        }
        if (!p.waitFor(6, TimeUnit.HOURS)) p.destroyForcibly()
        err.join(2000)
        val exit = runCatching { p.exitValue() }.getOrDefault(-1)
        if (exit == 0 && !job.cancelled) progress(1f)
        return Result(exit, synchronized(log) { log.toString() }, job.cancelled)
    }

    companion object {
        /** The program inside the installed app (extracted to the native folder at install time). */
        fun forApp(c: Context): FfmpegRunner = FfmpegRunner(File(c.applicationInfo.nativeLibraryDir, "libdkffmpeg.so").absolutePath)

        /** Short Hindi reason from an FFmpeg log. */
        fun friendlyError(log: String): String = when {
            "No such file" in log -> "फ़ाइल नहीं मिली"
            "Invalid data found" in log || "could not find codec" in log.lowercase() -> "इस फ़ाइल की आवाज़ पढ़ी नहीं जा सकी"
            "does not contain any stream" in log || "matches no streams" in log -> "इस फ़ाइल में आवाज़ नहीं है"
            "No space left" in log -> "फ़ोन में जगह नहीं बची"
            "No such filter" in log -> "आवाज़ का प्रभाव उपलब्ध नहीं"
            else -> "प्रोसेस पूरा नहीं हुआ"
        }
    }
}
