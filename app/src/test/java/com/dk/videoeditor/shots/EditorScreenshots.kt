package com.dk.videoeditor.shots

import android.app.Application
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.core.app.ApplicationProvider
import com.dk.videoeditor.editor.EditorViewModel
import com.dk.videoeditor.model.*
import com.dk.videoeditor.ui.EditorScreen
import com.dk.videoeditor.ui.Panel
import com.dk.videoeditor.ui.canvas.LocalPreviewPlaceholder
import androidx.compose.ui.graphics.asImageBitmap
import com.dk.videoeditor.ui.theme.DkTheme
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Renders the real editor UI (portrait + landscape) to PNG for review. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class EditorScreenshots {
    @get:Rule val compose = createComposeRule()

    @Before fun only() = assumeTrue(System.getProperty("dk.screenshots") == "true")

    private fun vm(): EditorViewModel {
        val vm = EditorViewModel(ApplicationProvider.getApplicationContext<Application>())
        val clip = VideoClip(uri = "/sdcard/yt.mp4", name = "YouTube video", sourceDurationMs = 9 * 60_000L + 59_000, width = 1920, height = 1080, fps = 30f)
        val music = AudioClip(uri = "/sdcard/song.mp3", name = "Song.mp3", startMs = 0, sourceDurationMs = 180_000,
            gainKeys = listOf(GainKey(0, 1f), GainKey(4000, 1f), GainKey(4150, 0.25f), GainKey(9000, 0.25f), GainKey(9400, 1f)))
        val p = Project(
            title = "My video",
            settings = ExportSettings(aspect = AspectRatio.R16_9, resolution = Resolution.FHD),
            clips = listOf(clip),
            audio = listOf(music),
            texts = listOf(TextItem(text = "Hello DK", startMs = 2000, durationMs = 6000)),
        )
        vm.waveforms[music.uri] = FloatArray(9000) { i -> (0.35f + 0.6f * kotlin.math.abs(kotlin.math.sin(i / 7.0) * kotlin.math.sin(i / 53.0))).toFloat() }
        vm.openForScreenshot(p)
        vm.preview.seekTo(8_000)
        return vm
    }

    private fun twoClips(vm: EditorViewModel) {
        val a = vm.project.clips[0]
        val b = VideoClip(uri = "/sdcard/b.mp4", name = "Clip 2", sourceDurationMs = 20_000, width = 1920, height = 1080, fps = 30f)
        val c = b.copy(id = newId(), name = "Clip 3")
        vm.openForScreenshot(vm.project.copy(clips = listOf(
            a.copy(trimEndMs = 12_000, transition = TransitionType.CIRCLE, transitionMs = 800, transitionEasing = TransitionEasing.EASE_OUT),
            b.copy(transition = TransitionType.SLIDE_LEFT, transitionMs = 400, transitionEasing = TransitionEasing.LINEAR), c,
        )))
        vm.preview.seekTo(11_000)
        vm.transitionCut = 0
    }

    private fun shot(name: String, panel: Panel = Panel.NONE, setup: (EditorViewModel) -> Unit = {}) {
        val vm = vm()
        setup(vm)
        val frame = javaClass.classLoader!!.getResourceAsStream("sample_frame.png")?.use { android.graphics.BitmapFactory.decodeStream(it) }?.asImageBitmap()
        compose.setContent {
            androidx.compose.runtime.CompositionLocalProvider(LocalPreviewPlaceholder provides frame) {
                androidx.compose.runtime.CompositionLocalProvider(com.dk.videoeditor.ui.sheets.LocalTransitionThumbTime provides 0.42f) { DkTheme { EditorScreen(vm, panel) } }
            }
        }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("build/shots/$name.png")
    }

    @Config(qualifiers = "w393dp-h852dp-port-xxhdpi") @Test fun portrait() = shot("portrait")
    @Config(qualifiers = "w852dp-h393dp-land-xxhdpi") @Test fun landscape() = shot("landscape")
    @Config(qualifiers = "w393dp-h852dp-port-xxhdpi") @Test fun portraitAdjust() = shot("portrait_adjust", Panel.ADJUST) { it.selection = Selection.Clip(it.project.clips[0].id); it.adjustTab = 5 }
    @Config(qualifiers = "w852dp-h393dp-land-xxhdpi") @Test fun landscapeAdjust() = shot("landscape_adjust", Panel.ADJUST) { it.selection = Selection.Clip(it.project.clips[0].id); it.adjustTab = 5 }
    @Config(qualifiers = "w393dp-h852dp-port-xxhdpi") @Test fun portraitCuts() = shot("portrait_cuts") { twoClips(it) }
    @Config(qualifiers = "w393dp-h852dp-port-xxhdpi") @Test fun portraitTransition() = shot("portrait_transition", Panel.TRANSITION) { twoClips(it) }
    @Config(qualifiers = "w852dp-h393dp-land-xxhdpi") @Test fun landscapeTransition() = shot("landscape_transition", Panel.TRANSITION) { twoClips(it) }
    @Config(qualifiers = "w393dp-h852dp-port-xxhdpi") @Test fun portraitCrop() = shot("portrait_crop", Panel.CROP) {
        it.selection = Selection.Clip(it.project.clips[0].id)
        it.updateClip(it.project.clips[0].id) { c -> c.copy(crop = CropRect(0.22f, 0f, 0.54f, 1f)) }
    }
    @Config(qualifiers = "w393dp-h852dp-port-xxhdpi") @Test fun portraitAudio() = shot("portrait_audio") { it.selection = Selection.Audio(it.project.audio[0].id) }
}
