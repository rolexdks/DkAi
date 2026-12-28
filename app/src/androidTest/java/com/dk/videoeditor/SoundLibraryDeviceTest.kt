package com.dk.videoeditor

import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dk.videoeditor.engine.audio.PcmDecoder
import com.dk.videoeditor.engine.audio.SoundInfo
import com.dk.videoeditor.engine.audio.SoundLibrary
import com.dk.videoeditor.engine.media3.AudioOnlyPlayer
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Sound library + audio import on a real Android:
 *  - the bundled list has hundreds of SFX / music tracks
 *  - one DK sound (repo copy), one Wikimedia Commons sound and one FreePD song really download and contain audio
 *  - the sound-only player plays them AND the sound of a video file, while never opening a video decoder
 */
@RunWith(AndroidJUnit4::class)
class SoundLibraryDeviceTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    private val tctx = InstrumentationRegistry.getInstrumentation().context
    private val base = InstrumentationRegistry.getArguments().getString("dkBase") ?: "https://raw.githubusercontent.com/rolexdks/DkAi/main/"
    private fun log(s: String) { Log.i("DKTEST", "SOUND $s") }

    private fun audioTrackOf(f: File): Boolean {
        val ex = MediaExtractor(); ex.setDataSource(f.absolutePath)
        val ok = (0 until ex.trackCount).any { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true }
        ex.release(); return ok
    }

    /** Plays [uri] with the sound-only player for a moment: returns null if fine, else the error. */
    private fun play(uri: String, ms: Long = 1500): String? {
        val main = Handler(Looper.getMainLooper())
        val ready = CountDownLatch(1)
        var err: String? = null
        var videoRenderers = -1
        var pos = 0L
        lateinit var pl: androidx.media3.exoplayer.ExoPlayer
        main.post {
            pl = AudioOnlyPlayer.create(ctx)
            videoRenderers = (0 until pl.rendererCount).count { pl.getRendererType(it) == C.TRACK_TYPE_VIDEO }
            pl.addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(s: Int) { if (s == Player.STATE_READY) ready.countDown() }
                override fun onPlayerError(e: PlaybackException) { err = e.errorCodeName + ": " + e.message; ready.countDown() }
            })
            pl.volume = 0f
            pl.setMediaItem(MediaItem.fromUri(uri)); pl.prepare(); pl.play()
        }
        val ok = ready.await(40, TimeUnit.SECONDS)
        Thread.sleep(ms)
        val done = CountDownLatch(1)
        main.post { pos = pl.currentPosition; pl.release(); done.countDown() }
        done.await(5, TimeUnit.SECONDS)
        log("play $uri ready=$ok pos=${pos}ms videoRenderers=$videoRenderers err=$err")
        assertEquals("sound-only player must have no video decoder", 0, videoRenderers)
        return err ?: if (!ok) "never ready" else if (pos < 300) "did not advance ($pos ms)" else null
    }

    @Test
    fun libraryDownloadsAndPlays() = runBlocking {
        SoundLibrary.useTestMirror(base)
        SoundLibrary.init(ctx)
        val c = SoundLibrary.catalog.value
        log("catalog sfx=${c.sfx.size} music=${c.music.size} sfxCats=${c.sfxCategories.size} musicCats=${c.musicCategories.size}")
        assertTrue(c.sfx.size >= 250); assertTrue(c.music.size >= 200)
        assertEquals("unique ids", (c.sfx + c.music).size, (c.sfx + c.music).map { it.id }.toSet().size)
        for (cat in c.sfxCategories) assertTrue("empty SFX section $cat", c.sfx.any { it.inCategory(cat) })
        for (cat in c.musicCategories) assertTrue("empty music section $cat", c.music.any { it.inCategory(cat) })

        val picks: List<SoundInfo> = listOfNotNull(
            c.sfx.firstOrNull { it.url.isEmpty() && it.cat == "Cartoon" },
            c.sfx.firstOrNull { it.url.contains("wikimedia") && it.size in 1..400_000 },
            c.music.filter { it.size in 1..3_000_000 }.minByOrNull { it.size },
        )
        assertEquals(3, picks.size)
        val failed = mutableListOf<String>()
        for (s in picks) {
            val t0 = System.currentTimeMillis()
            val f = SoundLibrary.download(ctx, s)
            val dt = System.currentTimeMillis() - t0
            log("download ${s.id} -> ${f?.name} ${f?.length()} bytes in ${dt}ms")
            if (f == null || !audioTrackOf(f)) { failed += "${s.id}: download"; continue }
            val d = PcmDecoder.durationMs(ctx, f.absolutePath)
            log("  duration ${d}ms (catalog ${s.durMs})")
            play(f.absolutePath)?.let { failed += "${s.id}: $it" }
        }
        // streaming preview straight from the internet (before "Use")
        play(SoundLibrary.previewUri(c.sfx.first { it.url.isEmpty() && SoundLibrary.localFile(it) == null }), 600)?.let { failed += "stream preview: $it" }
        assertTrue("failed: $failed", failed.isEmpty())
    }

    @Test
    fun audioFromVideoPlaysWithoutVideoDecoder() {
        val f = File(ctx.cacheDir, "test_av.mp4")
        tctx.assets.open("test_av.mp4").use { i -> f.outputStream().use { i.copyTo(it) } }
        assertTrue(PcmDecoder.hasAudio(ctx, Uri.fromFile(f).toString()))
        assertTrue(PcmDecoder.durationMs(ctx, f.absolutePath) in 2500..3500)
        // 4 parallel "extract from video" tracks: this used to steal the phone's video decoders
        val errs = java.util.Collections.synchronizedList(mutableListOf<String>())
        val ts = (1..4).map { Thread { runCatching { play(Uri.fromFile(f).toString(), 1200) }.fold({ e -> e?.let(errs::add) }, { errs += it.toString() }) } }
        ts.forEach { it.start() }; ts.forEach { it.join() }
        assertTrue("errors: $errs", errs.isEmpty())
    }
}
