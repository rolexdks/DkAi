package com.dk.videoeditor

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dk.videoeditor.downloader.DlJob
import com.dk.videoeditor.downloader.Downloads
import com.dk.videoeditor.downloader.MediaParser
import com.dk.videoeditor.downloader.YtDlp
import com.dk.videoeditor.downloader.fetchInfo
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Real-device check: Python + yt-dlp engine installs and runs, a video is downloaded into the gallery. */
@RunWith(AndroidJUnit4::class)
class DownloaderDeviceTest {
    @Test fun downloadsVideoIntoGallery() = runBlocking {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val base = InstrumentationRegistry.getArguments().getString("dkBase") ?: "https://raw.githubusercontent.com/rolexdks/DkAi/main/"
        YtDlp.pyBases.add(0, "${base}models/ytdlp-python-${YtDlp.PY_VERSION}/")

        val ok = YtDlp.ensure(ctx)
        android.util.Log.i("DKTEST", "ytdlp engine=$ok err=${YtDlp.lastError} ver=${YtDlp.version(ctx)} abi=${YtDlp.abi}")
        assertTrue("engine: ${YtDlp.lastError}", ok)
        var t = System.currentTimeMillis()
        val v = YtDlp.run(ctx, listOf("--version"))
        android.util.Log.i("DKTEST", "yt-dlp --version exit=${v.exit} out=${v.out.trim()} cold=${System.currentTimeMillis() - t} ms err=${v.err.takeLast(400)}")
        assertEquals(v.err, 0, v.exit)
        t = System.currentTimeMillis(); YtDlp.warm(ctx)
        android.util.Log.i("DKTEST", "warm(compile) ${System.currentTimeMillis() - t} ms")
        t = System.currentTimeMillis(); val v2 = YtDlp.run(ctx, listOf("--version"))
        android.util.Log.i("DKTEST", "yt-dlp --version warm=${System.currentTimeMillis() - t} ms exit=${v2.exit}")
        // YouTube fast path: log only (network from CI may be blocked)
        runCatching {
            t = System.currentTimeMillis()
            val yt = fetchInfo(ctx, "https://www.youtube.com/watch?v=jNQXAC9IVRw") { _, _ -> }
            android.util.Log.i("DKTEST", "youtube info ok=${yt.isSuccess} ${System.currentTimeMillis() - t} ms formats=${yt.getOrNull()?.formats?.size} err=${yt.exceptionOrNull()?.message}")
        }

        val url = "${base}backgrounds/videos/intro_blue_silk.mp4"
        t = System.currentTimeMillis()
        val info = fetchInfo(ctx, url) { _, _ -> }.getOrThrow()
        android.util.Log.i("DKTEST", "direct info ${System.currentTimeMillis() - t} ms")
        t = System.currentTimeMillis()
        val choices = MediaParser.choices(info, android.os.Build.VERSION.SDK_INT)
        android.util.Log.i("DKTEST", "formats=${info.formats.size} choices=${choices.map { it.label }}")
        assertTrue("no choices", choices.isNotEmpty())

        Downloads.load(ctx)
        val job = Downloads.enqueue(ctx, info, choices.first { !it.audioOnly })
        val done = withTimeout(240_000) {
            while (true) {
                val j = Downloads.jobs.value.first { it.id == job.id }
                if (!j.active) return@withTimeout j
                delay(500)
            }
            @Suppress("UNREACHABLE_CODE") job
        }
        android.util.Log.i("DKTEST", "download ${System.currentTimeMillis() - t} ms state=${done.state} err=${done.error} uri=${done.outUri}")
        assertEquals(done.error, DlJob.State.DONE, done.state)
        val size = ctx.contentResolver.openInputStream(android.net.Uri.parse(done.outUri!!))!!.use { it.readBytes().size }
        assertTrue("size $size", size > 10_000)

        // the player opens full screen and plays the downloaded file and the stream
        for (src in listOf(done.outUri!!, url)) {
            com.dk.videoeditor.downloader.PlayerActivity.lastState = 0
            val ins = InstrumentationRegistry.getInstrumentation()
            val i = android.content.Intent(ctx, com.dk.videoeditor.downloader.PlayerActivity::class.java)
                .putExtra("item", kotlinx.serialization.json.Json.encodeToString(com.dk.videoeditor.downloader.PlayItem.serializer(),
                    com.dk.videoeditor.downloader.PlayItem("test", src)))
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            val act = ins.startActivitySync(i)
            var st = 0
            for (k in 0 until 40) { st = com.dk.videoeditor.downloader.PlayerActivity.lastState; if (st == androidx.media3.common.Player.STATE_READY || st == androidx.media3.common.Player.STATE_ENDED) break; delay(500) }
            android.util.Log.i("DKTEST", "player state=$st src=${src.take(60)} finishing=${act.isFinishing}")
            act.finish()
            assertTrue("player state $st", st == androidx.media3.common.Player.STATE_READY || st == androidx.media3.common.Player.STATE_ENDED)
        }
    }
}
