package com.dk.videoeditor.shots

import android.app.Application
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import com.dk.videoeditor.editor.EditorViewModel
import com.dk.videoeditor.model.*
import com.dk.videoeditor.ui.EditorScreen
import com.dk.videoeditor.ui.Panel
import com.dk.videoeditor.ui.canvas.LocalPreviewPlaceholder
import androidx.compose.ui.graphics.asImageBitmap
import com.dk.videoeditor.ui.theme.DkTheme
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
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

    private fun shot(
        name: String, panel: Panel = Panel.NONE, textTab: Int = 0, tap: String? = null, cat: String? = null,
        lut: String? = null, lutCat: String? = null, waitAsync: Boolean = false, filter: String? = null, filterCat: String? = null, hold: String? = null,
        fontScale: Float = 1f, setup: (EditorViewModel) -> Unit = {},
    ) {
        org.robolectric.RuntimeEnvironment.setFontScale(fontScale)
        com.dk.videoeditor.engine.lut.LutLibrary.localMirror = java.io.File("../luts").absoluteFile
        val vm = vm()
        setup(vm)
        var raw = javaClass.classLoader!!.getResourceAsStream("sample_frame.png")?.use { android.graphics.BitmapFactory.decodeStream(it) }
        // the GPU grade does not run in this JVM test: show the preview through the same LUT on the CPU
        if (lut != null && raw != null) raw = com.dk.videoeditor.engine.lut.Lut.fromStrip(android.graphics.BitmapFactory.decodeFile(lutFile(lut)))!!.applyTo(raw)
        val plain = raw?.asImageBitmap()
        if (filter != null && raw != null) {
            val w = raw.width; val h = raw.height; val px = IntArray(w * h); raw.getPixels(px, 0, w, 0, 0, w, h)
            val g = com.dk.videoeditor.engine.opengl.LookGain.look(com.dk.videoeditor.engine.opengl.FilterPresets.byId(filter).grade, 1f)
            raw = android.graphics.Bitmap.createBitmap(com.dk.videoeditor.engine.opengl.CpuGrade.apply(px, w, h, g), w, h, android.graphics.Bitmap.Config.ARGB_8888)
        }
        val frame = raw?.asImageBitmap()
        compose.setContent {
            androidx.compose.runtime.CompositionLocalProvider(LocalPreviewPlaceholder provides frame, com.dk.videoeditor.ui.canvas.LocalPreviewSource provides plain) {
                androidx.compose.runtime.CompositionLocalProvider(com.dk.videoeditor.ui.sheets.LocalTransitionThumbTime provides 0.42f) {
                    androidx.compose.runtime.CompositionLocalProvider(
                        com.dk.videoeditor.ui.sheets.LocalTextPanelTab provides textTab,
                        com.dk.videoeditor.ui.sheets.LocalTextAnimClock provides 0.3f,
                        com.dk.videoeditor.ui.sheets.LocalTemplateCategory provides cat,
                        com.dk.videoeditor.ui.sheets.LocalLutCategory provides lutCat,
                    ) { DkTheme { EditorScreen(vm, panel) } }
                }
            }
        }
        compose.waitForIdle()
        if (waitAsync) repeat(25) { Thread.sleep(120); compose.mainClock.advanceTimeBy(100); compose.waitForIdle() }
        if (filterCat != null) {
            compose.onAllNodes(androidx.compose.ui.test.hasText(filterCat) and androidx.compose.ui.test.hasClickAction()).onFirst().performClick()
            compose.waitForIdle()
            repeat(25) { Thread.sleep(120); compose.mainClock.advanceTimeBy(100); compose.waitForIdle() }
        }
        if (tap != null) {
            compose.onAllNodes(androidx.compose.ui.test.hasText(tap) and androidx.compose.ui.test.hasClickAction()).onFirst().performClick()
            compose.waitForIdle()
        }
        if (hold != null) {
            compose.onAllNodes(androidx.compose.ui.test.hasContentDescription(hold)).onFirst().performTouchInput { down(center) }
            compose.mainClock.advanceTimeBy(400); compose.waitForIdle()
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
    private fun overlayVideo(vm: EditorViewModel, crop: CropRect = CropRect(), mask: Mask = Mask()) {
        val o = OverlayItem(kind = OverlayKind.VIDEO, startMs = 6_000, durationMs = 8_000, uri = "/sdcard/pip.mp4", name = "PIP video",
            sourceDurationMs = 20_000, width = 1280, height = 720, crop = crop, mask = mask)
        vm.openForScreenshot(vm.project.copy(overlays = listOf(o)))
        vm.preview.seekTo(8_000)
        vm.selection = Selection.Overlay(o.id)
    }
    @Config(qualifiers = "w393dp-h852dp-port-xxhdpi") @Test fun overlayToolbar() = shot("new_overlay_toolbar") { overlayVideo(it) }
    @Config(qualifiers = "w393dp-h852dp-port-xxhdpi") @Test fun overlayCrop() = shot("new_overlay_crop", Panel.CROP) { overlayVideo(it, CropRect(0.2f, 0.1f, 0.8f, 0.9f)) }
    @Config(qualifiers = "w393dp-h852dp-port-xxhdpi") @Test fun overlayMask() = shot("new_overlay_mask", Panel.MASK) {
        overlayVideo(it, mask = Mask(shape = MaskShape.STAR, size = 0.8f, feather = 0.15f))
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
    // ---- eye contact, face tracking, cinematic light text, new transitions
    private fun cine(vm: EditorViewModel, id: String) {
        val tx = vm.project.texts[0]
        val p = com.dk.videoeditor.ui.sheets.CINEMATIC_PRESETS.first { it.id == id }
        vm.updateText(tx.id) { it.copy(text = "DK FILMS", startMs = 3000, durationMs = 8000, style = p.style(it.style).copy(sizeSp = 46f), transform = it.transform.copy(y = 0.45f)) }
        vm.selection = Selection.Text(tx.id)
        vm.preview.seekTo(5_200)
    }
    @Config(qualifiers = "w393dp-h852dp-port-xxhdpi") @Test fun shotEyeContact() = shot("new_eye_contact", Panel.EYE_CONTACT) { it.selection = Selection.Clip(it.project.clips[0].id) }
    @Config(qualifiers = "w393dp-h852dp-port-xxhdpi") @Test fun shotFaceTrack() = shot("new_face_track", Panel.FACE_TRACK) { it.selection = Selection.Text(it.project.texts[0].id) }
    @Config(qualifiers = "w393dp-h852dp-port-xxhdpi") @Test fun shotCinematicAll() = shot("new_text_cinematic_160", Panel.TEXT, 1) { cine(it, "c0_0") }
    @Config(qualifiers = "w393dp-h852dp-port-xxhdpi") @Test fun shotCinematicFlare() = shot("new_text_flare", Panel.TEXT, 1) { cine(it, "c2_2") }
    @Config(qualifiers = "w393dp-h852dp-port-xxhdpi") @Test fun shotCinematicGold() = shot("new_text_rays", Panel.TEXT, 1) { cine(it, "c6_1") }
    @Config(qualifiers = "w393dp-h852dp-port-xxhdpi") @Test fun shotCinematicNeon() = shot("new_text_neon", Panel.TEXT, 1) { cine(it, "c4_4") }
    @Config(qualifiers = "w393dp-h852dp-port-xxhdpi") @Test fun shotTextLight() = shot("new_text_light_tab", Panel.TEXT, 34) { cine(it, "c8_3") }
    @Config(qualifiers = "w393dp-h852dp-port-xxhdpi") @Test fun shotTransitionsNew() = shot("new_transitions", Panel.TRANSITION, tap = "सिनेमैटिक") { twoClips(it); it.setTransition(0, TransitionType.LENS_FLARE, preview = false) }
    @Config(qualifiers = "w393dp-h852dp-port-xxhdpi") @Test fun shotTransitions3d() = shot("new_transitions_3d", Panel.TRANSITION, tap = "3D") { twoClips(it); it.setTransition(0, TransitionType.CUBE, preview = false) }

    // ---- one-tap templates
    private fun templated(vm: EditorViewModel, id: String) {
        twoClips(vm)
        val photo = VideoClip(uri = "/sdcard/p.jpg", name = "Photo", isPhoto = true, hasAudio = false, sourceDurationMs = 3000, width = 1080, height = 1350)
        val music = vm.project.audio[0].copy(beats = (1..90).map { it * 520L })
        val base = vm.project.copy(clips = vm.project.clips + photo, audio = listOf(music), texts = emptyList())
        val t = com.dk.videoeditor.editor.TemplateEngine.byId(id)!!
        val sfx = t.sfxIds.associateWith { "/sdcard/$it.wav" }
        vm.openForScreenshot(com.dk.videoeditor.editor.TemplateEngine.build(base, t, com.dk.videoeditor.editor.TemplateOptions(), t.effectIds.toSet(), sfx))
        vm.templateId = id
        vm.preview.seekTo(1_200)
    }
    // ---- compact phone tool panels (360 x 800 dp), normal and large phone font
    @Config(qualifiers = "w360dp-h800dp-port-xxhdpi") @Test fun phoneTemplates() = shot("p360_templates", Panel.TEMPLATES) { templated(it, "c_blockbuster") }
    @Config(qualifiers = "w360dp-h800dp-port-xxhdpi") @Test fun phoneLut() = shot("p360_lut", Panel.LUT, lut = "cine_teal_orange", lutCat = "cine", waitAsync = true) { graded(it, "cine_teal_orange") }
    @Config(qualifiers = "w360dp-h800dp-port-xxhdpi") @Test fun phoneText() = shot("p360_text", Panel.TEXT, 0) { styledText(it, "Action") }
    @Config(qualifiers = "w360dp-h800dp-port-xxhdpi") @Test fun phoneSfx() = shot("p360_sfx", Panel.SFX, waitAsync = true)
    @Config(qualifiers = "w360dp-h800dp-port-xxhdpi") @Test fun phoneEffects() = shot("p360_effects", Panel.FX_LIBRARY)
    @Config(qualifiers = "w360dp-h800dp-port-xxhdpi") @Test fun phoneTemplatesBig() = shot("p360big_templates", Panel.TEMPLATES, fontScale = 1.3f) { templated(it, "c_blockbuster") }
    @Config(qualifiers = "w360dp-h800dp-port-xxhdpi") @Test fun phoneLutBig() = shot("p360big_lut", Panel.LUT, lut = "cine_teal_orange", lutCat = "cine", waitAsync = true, fontScale = 1.3f) { graded(it, "cine_teal_orange") }
    @Config(qualifiers = "w360dp-h800dp-port-xxhdpi") @Test fun phoneTextBig() = shot("p360big_text", Panel.TEXT, 0, fontScale = 1.3f) { styledText(it, "Action") }
    @Config(qualifiers = "w360dp-h800dp-port-xxhdpi") @Test fun phoneSfxBig() = shot("p360big_sfx", Panel.SFX, waitAsync = true, fontScale = 1.3f)
    @Config(qualifiers = "w360dp-h800dp-port-xxhdpi") @Test fun phoneEffectsBig() = shot("p360big_effects", Panel.FX_LIBRARY, fontScale = 1.3f)
    @Config(qualifiers = "w800dp-h1280dp-port-xhdpi") @Test fun tabletTemplates() = shot("tab_templates", Panel.TEMPLATES) { templated(it, "c_blockbuster") }
    @Config(qualifiers = "w800dp-h1280dp-port-xhdpi") @Test fun tabletLut() = shot("tab_lut", Panel.LUT, lut = "cine_teal_orange", lutCat = "cine", waitAsync = true) { graded(it, "cine_teal_orange") }
    @Config(qualifiers = "w800dp-h1280dp-port-xhdpi") @Test fun tabletText() = shot("tab_text", Panel.TEXT, 0) { styledText(it, "Action") }
    @Config(qualifiers = "w800dp-h1280dp-port-xhdpi") @Test fun tabletSfx() = shot("tab_sfx", Panel.SFX, waitAsync = true)
    @Config(qualifiers = "w393dp-h852dp-port-xxhdpi") @Test fun shotTemplates() = shot("new_templates", Panel.TEMPLATES) { templated(it, "c_blockbuster") }
    @Config(qualifiers = "w393dp-h852dp-port-xxhdpi") @Test fun shotTemplatesWedding() = shot("new_templates_wedding", Panel.TEMPLATES, tap = "शादी / प्यार") { templated(it, "w_royal") }
    @Config(qualifiers = "w393dp-h852dp-port-xxhdpi") @Test fun shotTemplates3d() = shot("new_templates_3d", Panel.TEMPLATES, cat = "3D") { templated(it, "d_cube") }
    // ---- cinematic colour grade (3D LUT)
    private fun lutFile(id: String) = java.io.File("../luts/files/$id.png").absolutePath

    private fun graded(vm: EditorViewModel, id: String) {
        val c = vm.project.clips[0]
        vm.openForScreenshot(vm.project.copy(clips = listOf(c.copy(lutId = id, lutPath = lutFile(id), lutIntensity = 1f))))
        vm.selection = Selection.Clip(c.id)
        vm.preview.seekTo(8_000)
    }

    @Config(qualifiers = "w393dp-h852dp-port-xxhdpi") @Test fun shotLut() = shot("new_lut_panel", Panel.LUT, lut = "cine_teal_orange", lutCat = "cine", waitAsync = true) { graded(it, "cine_teal_orange") }
    @Config(qualifiers = "w393dp-h852dp-port-xxhdpi") @Test fun shotLutFilm() = shot("new_lut_film", Panel.LUT, lut = "film_2383", lutCat = "film", waitAsync = true) { graded(it, "film_2383") }
    @Config(qualifiers = "w393dp-h852dp-port-xxhdpi") @Test fun shotLutWedding() = shot("new_lut_wedding", Panel.LUT, lut = "wed_royal", lutCat = "wedding", waitAsync = true) { graded(it, "wed_royal") }
    @Config(qualifiers = "w393dp-h852dp-port-xxhdpi") @Test fun shotLutMine() = shot("new_lut_mine", Panel.LUT, lutCat = "mine", waitAsync = true)
    private fun filtered(vm: EditorViewModel, id: String) {
        val c = vm.project.clips[0]
        vm.openForScreenshot(vm.project.copy(clips = listOf(c.copy(filterId = id, filterIntensity = 1f))))
        vm.selection = Selection.Clip(c.id)
        vm.preview.seekTo(8_000)
    }

    @Config(qualifiers = "w393dp-h852dp-port-xxhdpi") @Test fun shotFiltersHd() = shot("new_filters_hd", Panel.FILTERS, filter = "hd_hdr_vivid", filterCat = "HDR / 4K / 8K") { filtered(it, "hd_hdr_vivid") }
    @Config(qualifiers = "w393dp-h852dp-port-xxhdpi") @Test fun shotFilters8k() = shot("new_filters_8k", Panel.FILTERS, filter = "hd_8k_detail", filterCat = "HDR / 4K / 8K") { filtered(it, "hd_8k_detail") }
    @Config(qualifiers = "w393dp-h852dp-port-xxhdpi") @Test fun shotFiltersWarm() = shot("new_filters_warm", Panel.FILTERS, filter = "teal_orange", filterCat = "सिनेमैटिक") { filtered(it, "teal_orange") }
    @Config(qualifiers = "w393dp-h852dp-port-xxhdpi") @Test fun shotFiltersPlain() = shot("new_filters_plain", Panel.FILTERS, filterCat = "सिनेमैटिक") { filtered(it, "teal_orange") }
    @Config(qualifiers = "w393dp-h852dp-port-xxhdpi") @Test fun shotTemplateTimeline() = shot("new_template_timeline") { templated(it, "t_reel_beat") }

    // ---------------- final screenshot set: editor on phone / tablet portrait / tablet landscape ----------------
    private fun nineSixteen(vm: EditorViewModel) = vm.openForScreenshot(vm.project.copy(settings = vm.project.settings.copy(aspect = AspectRatio.R9_16)))

    @Config(qualifiers = "w393dp-h852dp-port-xxhdpi") @Test fun setPhone() = shot("set_editor_phone")
    @Config(qualifiers = "w393dp-h852dp-port-xxhdpi") @Test fun setPhone916() = shot("set_editor_phone_9x16") { nineSixteen(it) }
    @Config(qualifiers = "w393dp-h852dp-port-xxhdpi") @Test fun setPhoneCompare() = shot("set_editor_phone_before_hold", hold = "Before / After")
    @Config(qualifiers = "w393dp-h852dp-port-xxhdpi") @Test fun setPhoneEffects() = shot("set_editor_phone_effects", Panel.FX_LIBRARY)
    @Config(qualifiers = "w393dp-h852dp-port-xxhdpi") @Test fun setPhoneTransition() = shot("set_editor_phone_transition", Panel.TRANSITION) { twoClips(it) }
    @Config(qualifiers = "w800dp-h1280dp-port-xhdpi") @Test fun setTabletPort() = shot("set_editor_tablet_port")
    @Config(qualifiers = "w800dp-h1280dp-port-xhdpi") @Test fun setTabletPortEffects() = shot("set_editor_tablet_port_effects", Panel.FX_LIBRARY)
    @Config(qualifiers = "w800dp-h1280dp-port-xhdpi") @Test fun setTabletPortTransition() = shot("set_editor_tablet_port_transition", Panel.TRANSITION) { twoClips(it) }
    @Config(qualifiers = "w1280dp-h800dp-land-xhdpi") @Test fun setTabletLand() = shot("set_editor_tablet_land")
    @Config(qualifiers = "w1280dp-h800dp-land-xhdpi") @Test fun setTabletLand916() = shot("set_editor_tablet_land_9x16") { nineSixteen(it) }
    @Config(qualifiers = "w1280dp-h800dp-land-xhdpi") @Test fun setTabletLandTransition() = shot("set_editor_tablet_land_transition", Panel.TRANSITION) { twoClips(it) }
    @Config(qualifiers = "w1280dp-h800dp-land-xhdpi") @Test fun setTabletLandEffects() = shot("set_editor_tablet_land_effects", Panel.FX_LIBRARY) { twoClips(it) }
    @Config(qualifiers = "w1280dp-h800dp-land-xhdpi") @Test fun setTabletLandFilters() = shot("set_editor_tablet_land_filters", Panel.FILTERS)

    // ---------------- Voice Studio ----------------
    private fun voicePeaks(frames: Long, seed: Int, music: Boolean): FloatArray {
        val n = (frames / com.dk.videoeditor.voice.VoiceRender.PEAK_FRAMES).toInt()
        val r = java.util.Random(seed.toLong())
        return FloatArray(n) { i ->
            if (music) (0.45f + 0.35f * kotlin.math.abs(kotlin.math.sin(i / 23.0)).toFloat() + 0.1f * r.nextFloat())
            else {
                val word = kotlin.math.sin(i / 9.0) * kotlin.math.sin(i / 37.0)
                val pause = (i / 260) % 5 == 4
                if (pause) 0.02f * r.nextFloat() else (0.1f + 0.75f * kotlin.math.abs(word).toFloat() * (0.7f + 0.3f * r.nextFloat()))
            }
        }
    }

    private fun voiceShot(name: String, tab: com.dk.videoeditor.ui.VoiceTab, withBgm: Boolean = true, setup: (com.dk.videoeditor.voice.VoiceStudioViewModel) -> Unit = {}) {
        val vm = com.dk.videoeditor.voice.VoiceStudioViewModel(ApplicationProvider.getApplicationContext<Application>())
        val sr = com.dk.videoeditor.voice.VoiceFormat.SR.toLong()
        val voice = com.dk.videoeditor.voice.VoiceSource("v1", "rec_1.wav", 97 * sr, com.dk.videoeditor.voice.SourceKind.RECORDING, "रिकॉर्डिंग 1")
        val music = com.dk.videoeditor.voice.VoiceSource("m1", "bgm_1.wav", 150 * sr, com.dk.videoeditor.voice.SourceKind.BGM, "Soft piano.mp3")
        val p = com.dk.videoeditor.voice.VoiceProject(
            "shot", "पॉडकास्ट एपिसोड", 0,
            sources = if (withBgm) listOf(voice, music) else listOf(voice),
            clips = listOf(com.dk.videoeditor.voice.VoiceClip("c1", "v1", 0, 52 * sr), com.dk.videoeditor.voice.VoiceClip("c2", "v1", 55 * sr, 97 * sr + 3 * sr)
                .let { it.copy(endFrame = minOf(it.endFrame, 97 * sr)) }),
            fx = com.dk.videoeditor.voice.VoicePresets.all[0].fx,
            bgm = if (withBgm) com.dk.videoeditor.voice.VoiceBgm("m1") else null,
        )
        val peaks = buildMap {
            put("v1", voicePeaks(voice.frames, 3, false))
            if (withBgm) put("m1", voicePeaks(music.frames, 5, true))
        }
        vm.openForScreenshot(p, peaks, 18 * sr)
        setup(vm)
        compose.setContent { DkTheme { com.dk.videoeditor.ui.VoiceStudioProject(vm, vm.project!!, initialTab = tab) } }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("build/shots/$name.png")
    }

    @Config(qualifiers = "w393dp-h852dp-port-xxhdpi") @Test fun voiceFix() = voiceShot("set_voice_phone_fix", com.dk.videoeditor.ui.VoiceTab.FIX)
    @Config(qualifiers = "w393dp-h852dp-port-xxhdpi") @Test fun voiceTrim() = voiceShot("set_voice_phone_trim", com.dk.videoeditor.ui.VoiceTab.TRIM)
    @Config(qualifiers = "w393dp-h852dp-port-xxhdpi") @Test fun voiceEq() = voiceShot("set_voice_phone_eq", com.dk.videoeditor.ui.VoiceTab.EQ) {
        it.setFx(it.project!!.fx.withEq(0, 4f).withEq(1, -2f).withEq(3, 3f).withEq(4, 5f))
    }
    @Config(qualifiers = "w393dp-h852dp-port-xxhdpi") @Test fun voiceTemplate() = voiceShot("set_voice_phone_template", com.dk.videoeditor.ui.VoiceTab.TEMPLATE)
    @Config(qualifiers = "w393dp-h852dp-port-xxhdpi") @Test fun voiceMusic() = voiceShot("set_voice_phone_music", com.dk.videoeditor.ui.VoiceTab.MUSIC)
    @Config(qualifiers = "w393dp-h852dp-port-xxhdpi") @Test fun voiceFx() = voiceShot("set_voice_phone_fx", com.dk.videoeditor.ui.VoiceTab.FX)
    @Config(qualifiers = "w393dp-h852dp-port-xxhdpi") @Test fun voiceNoBgm() = voiceShot("set_voice_phone_no_music", com.dk.videoeditor.ui.VoiceTab.FIX, withBgm = false)
    @Config(qualifiers = "w393dp-h852dp-port-xxhdpi") @Test fun voiceBefore() = voiceShot("set_voice_phone_before", com.dk.videoeditor.ui.VoiceTab.FIX) { it.toggleBypass() }
    @Config(qualifiers = "w800dp-h1280dp-port-xhdpi") @Test fun voiceTabletPort() = voiceShot("set_voice_tablet_port", com.dk.videoeditor.ui.VoiceTab.FIX)
    @Config(qualifiers = "w1280dp-h800dp-land-xhdpi") @Test fun voiceTabletLand() = voiceShot("set_voice_tablet_land", com.dk.videoeditor.ui.VoiceTab.EQ)

    @Config(qualifiers = "w393dp-h852dp-port-xxhdpi") @Test fun voiceRecordSheet() {
        val vm = com.dk.videoeditor.voice.VoiceStudioViewModel(ApplicationProvider.getApplicationContext<Application>())
        val p = com.dk.videoeditor.voice.VoiceProject("shot2", "नया", 0)
        vm.openForScreenshot(p, emptyMap())
        val rec = vm.recorder
        assumeTrue(rec != null)
        compose.setContent {
            DkTheme {
                androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color(0xCC000000)), contentAlignment = androidx.compose.ui.Alignment.BottomCenter) {
                    androidx.compose.foundation.layout.Column(
                        androidx.compose.ui.Modifier.fillMaxWidth()
                            .background(androidx.compose.ui.graphics.Color(0xFF161616), androidx.compose.foundation.shape.RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp))
                            .padding(16.dp)
                    ) { com.dk.videoeditor.ui.RecordPanel(vm, rec!!, com.dk.videoeditor.voice.RecState.IDLE) }
                }
            }
        }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("build/shots/set_voice_phone_record_sheet.png")
    }
}
