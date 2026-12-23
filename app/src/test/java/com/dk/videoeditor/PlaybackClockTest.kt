package com.dk.videoeditor

import android.app.Application
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.dk.videoeditor.engine.media3.PreviewController
import com.dk.videoeditor.model.AudioClip
import com.dk.videoeditor.model.Project
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

/** Play must work even without any video: the timeline clock runs and drives the added audio. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PlaybackClockTest {
    @Test fun audioOnlyProjectPlaysOnTheTimelineClock() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val pc = PreviewController(app, CoroutineScope(SupervisorJob() + Dispatchers.Main), 540)
        val p = Project(audio = listOf(AudioClip(uri = "/nonexistent/song.mp3", name = "Song", startMs = 0, sourceDurationMs = 3000)))
        pc.update(p)
        pc.seekTo(0)
        pc.play()
        assertTrue("Play button must switch to playing", pc.playing.value)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(1500))
        val t = pc.position.value
        assertTrue("timeline clock must move (was $t)", t in 1000..2000)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(2500))
        assertEquals("stops at the end", 3000L, pc.position.value)
        assertFalse(pc.playing.value)
        pc.release()
    }
}
