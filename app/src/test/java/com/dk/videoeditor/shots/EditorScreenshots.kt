package com.dk.videoeditor.shots

import android.app.Application
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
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

    private fun shot(name: String, panel: Panel = Panel.NONE, textTab: Int = 0, tap: String? = null, setup: (EditorViewModel) -> Unit = {}) {
        val vm = vm()
        setup(vm)
        val frame = javaClass.classLoader!!.getResourceAsStream("sample_frame.png")?.use { android.graphics.BitmapFactory.decodeStream(it) }?.asImageBitmap()
        compose.setContent {
            androidx.compose.runtime.CompositionLocalProvider(LocalPreviewPlaceholder provides frame) {
                androidx.compose.runtime.CompositionLocalProvider(com.dk.videoeditor.ui.sheets.LocalTransitionThumbTime provides 0.42f) {
                    androidx.compose.runtime.CompositionLocalProvider(
                        com.dk.videoeditor.ui.sheets.LocalTextPanelTab provides textTab,
                        com.dk.videoeditor.ui.sheets.LocalTextAnimClock provides 0.3f,
                    ) { DkTheme { EditorScreen(vm, panel) } }
                }
            }
        }
        compose.waitForIdle()
        if (tap != null) {
            compose.onNode(androidx.compose.ui.test.hasText(tap) and androidx.compose.ui.test.hasClickAction()).performClick()
            compose.waitForIdle()
        }
        compose.onRoot().captureRoboImage("build/shots/$name.png")
    }

    @Config(qualifiers = "w393dp-h852dp-port-xxhdpi") @Test fun portraitDuckPanel() = shot("portrait_duck_panel", Panel.AUDIO_EDIT) { it.selection = Selection.Audio(it.project.audio[0].id) }
    @Config(qualifiers = "w393dp-h852dp-port-xxhdpi") @Test fun portraitMove() = shot("portrait_move", tap = "Move") { it.selection = Selection.Audio(it.project.audio[0].id) }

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

    private fun styledText(vm: EditorViewModel, preset: String) {
        val tx = vm.project.texts[0]
        val p = com.dk.videoeditor.ui.sheets.TEXT_PRESETS.first { it.name == preset }
        vm.updateText(tx.id) { it.copy(text = "DK FILMS", style = p.apply(it.style).copy(sizeSp = 44f), transform = it.transform.copy(y = 0.45f)) }
        vm.selection = Selection.Text(tx.id)
        vm.preview.seekTo(5_000)
    }

    @Config(qualifiers = "w393dp-h852dp-port-xxhdpi") @Test fun portraitTextCinematic() = shot("portrait_text_cinematic", Panel.TEXT, 1) { styledText(it, "Gold Title") }
    @Config(qualifiers = "w393dp-h852dp-port-xxhdpi") @Test fun portraitTextStyle() = shot("portrait_text_style", Panel.TEXT, 3) { styledText(it, "Sci-Fi") }
    @Config(qualifiers = "w393dp-h852dp-port-xxhdpi") @Test fun portraitTextAnim() = shot("portrait_text_anim", Panel.TEXT, 4) { styledText(it, "Blockbuster") }
    @Config(qualifiers = "w393dp-h852dp-port-xxhdpi") @Test fun portraitText3d() = shot("portrait_text_3d", Panel.TEXT, 6) { styledText(it, "3D Gamer") }
    @Config(qualifiers = "w393dp-h852dp-port-xxhdpi") @Test fun portraitTextNewStyles() = shot("portrait_text_new_styles", Panel.TEXT, 1) { styledText(it, "Double Outline") }
    @Config(qualifiers = "w393dp-h852dp-port-xxhdpi") @Test fun portraitAutoMotion() = shot("portrait_auto_motion", Panel.AUTO_MOTION) { v -> v.selection = Selection.Clip(v.project.clips[0].id) }
    @Config(qualifiers = "w393dp-h852dp-port-xxhdpi") @Test fun portraitTextFont() = shot("portrait_text_font", Panel.TEXT, 0) { styledText(it, "Action") }
    @Config(qualifiers = "w393dp-h852dp-port-xxhdpi") @Test fun portraitDuckFlow() = shot("portrait_duck_flow") {
        val a = it.project.audio[0]
        it.updateAudio(a.id) { x -> x.copy(duckOn = true) }
        it.selection = Selection.Audio(a.id)
        it.preview.seekTo(6_000)
    }
    @Config(qualifiers = "w393dp-h852dp-port-xxhdpi") @Test fun portraitKeyframes() = shot("portrait_keyframes") {
        val tx = it.project.texts[0]
        it.updateText(tx.id) { t -> t.copy(keyframes = listOf(
            Keyframe(0, t.transform, 1f), Keyframe(1500, t.transform.copy(x = 0.3f), 1f), Keyframe(3000, t.transform.copy(scale = 1.4f), 1f), Keyframe(5200, t.transform, 0.6f),
        )) }
        it.selection = Selection.Text(tx.id)
        it.preview.seekTo(5_000)
    }
}
