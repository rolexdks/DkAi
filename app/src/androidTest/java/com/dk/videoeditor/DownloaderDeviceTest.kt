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

    /**
     * Instagram / Facebook / YouTube give the picture and the sound as separate files (DASH).
     * Both kinds are checked: H.264 + AAC (Instagram, Facebook, YouTube up to 1080p) and VP9 + Opus
     * (YouTube 2K/4K). The saved gallery file must be an MP4 with H.264 video AND AAC sound,
     * so the gallery shows it, it plays with sound and Instagram accepts it.
     */
    @Test fun separateVideoAndAudioBecomeOneMp4WithSound() = runBlocking {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val base = InstrumentationRegistry.getArguments().getString("dkBase") ?: "https://raw.githubusercontent.com/rolexdks/DkAi/main/"
        YtDlp.pyBases.add(0, "${base}models/ytdlp-python-${YtDlp.PY_VERSION}/")
        assertTrue("engine: ${YtDlp.lastError}", YtDlp.ensure(ctx))
        Downloads.load(ctx)
        data class Case(val name: String, val v: com.dk.videoeditor.downloader.Fmt, val a: com.dk.videoeditor.downloader.Fmt, val convert: Boolean)
        val m = "${base}test-media/"
        val cases = listOf(
            Case("instagram-like h264+aac",
                com.dk.videoeditor.downloader.Fmt("dash-v", "mp4", vcodec = "avc1.4d401f", acodec = "none", width = 720, height = 1280, tbr = 800.0, url = m + "dash_video_h264.mp4"),
                com.dk.videoeditor.downloader.Fmt("dash-a", "m4a", vcodec = "none", acodec = "mp4a.40.2", abr = 96.0, url = m + "dash_audio_aac.m4a"), false),
            Case("youtube-4k-like vp9+opus",
                com.dk.videoeditor.downloader.Fmt("313", "webm", vcodec = "vp9", acodec = "none", width = 640, height = 360, tbr = 300.0, url = m + "vp9_video.webm"),
                com.dk.videoeditor.downloader.Fmt("251", "webm", vcodec = "none", acodec = "opus", abr = 64.0, url = m + "opus_audio.webm"), true),
        )
        for (cs in cases) {
            val info = com.dk.videoeditor.downloader.MediaInfo(url = m + cs.name, title = cs.name, durationSec = 6.0, formats = listOf(cs.v, cs.a))
            val choices = MediaParser.choices(info, android.os.Build.VERSION.SDK_INT)
            val ch = choices.first { !it.audioOnly }
            android.util.Log.i("DKTEST", "merge case=${cs.name} choices=${choices.map { it.label + "|" + it.ext + "|" + it.parts + "|conv=" + it.convert }}")
            assertEquals(cs.name, "mp4", ch.ext)
            assertEquals(cs.name, cs.convert, ch.convert)
            assertEquals(cs.name, 2, ch.parts.size)
            val t = System.currentTimeMillis()
            val job = Downloads.enqueue(ctx, info, ch)
            val done = withTimeout(240_000) {
                while (true) {
                    val j = Downloads.jobs.value.first { it.id == job.id }
                    if (!j.active) return@withTimeout j
                    delay(300)
                }
                @Suppress("UNREACHABLE_CODE") job
            }
            android.util.Log.i("DKTEST", "merge case=${cs.name} ${System.currentTimeMillis() - t} ms state=${done.state} err=${done.error} uri=${done.outUri}")
            assertEquals("${cs.name}: ${done.error}", DlJob.State.DONE, done.state)
            val tmp = java.io.File(ctx.cacheDir, "check.mp4")
            ctx.contentResolver.openInputStream(android.net.Uri.parse(done.outUri!!))!!.use { i -> tmp.outputStream().use { i.copyTo(it) } }
            val p = com.dk.videoeditor.downloader.MediaCompat.probe(tmp)
            android.util.Log.i("DKTEST", "merge case=${cs.name} result container=${p.container} video=${p.videoMime} audio=${p.audioMime} dur=${p.durationUs / 1000} ms size=${tmp.length()}")
            assertEquals(cs.name, "mp4", p.container)
            assertEquals(cs.name, "video/avc", p.videoMime)
            assertEquals("${cs.name}: no sound", "audio/mp4a-latm", p.audioMime)
            assertTrue("${cs.name}: duration ${p.durationUs}", p.durationUs > 4_000_000)
            // H.264 + AAC must be joined directly (no re-encoding: fast and the same quality)
            if (!cs.convert) assertTrue("${cs.name}: was re-encoded (${tmp.length()} bytes)", tmp.length() < 900_000)
            // gallery entry: MP4 type, dated now (shows at the top of the gallery)
            ctx.contentResolver.query(android.net.Uri.parse(done.outUri!!), arrayOf(android.provider.MediaStore.MediaColumns.MIME_TYPE, android.provider.MediaStore.MediaColumns.DISPLAY_NAME, "datetaken"), null, null, null)?.use { cur ->
                assertTrue(cur.moveToFirst())
                android.util.Log.i("DKTEST", "merge case=${cs.name} gallery mime=${cur.getString(0)} name=${cur.getString(1)} taken=${cur.getLong(2)}")
                assertEquals("video/mp4", cur.getString(0))
                assertTrue(cur.getString(1).endsWith(".mp4"))
                assertTrue("date taken", System.currentTimeMillis() - cur.getLong(2) < 10 * 60_000)
            }
            tmp.delete()
        }
    }
}
