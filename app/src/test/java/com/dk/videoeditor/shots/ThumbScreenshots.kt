package com.dk.videoeditor.shots

import android.app.Application
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.core.app.ApplicationProvider
import com.dk.videoeditor.editor.EditorViewModel
import com.dk.videoeditor.thumb.*
import com.dk.videoeditor.ui.HomeScreen
import com.dk.videoeditor.ui.theme.DkTheme
import com.dk.videoeditor.ui.thumb.ThumbScreen
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Renders the Thumbnail Designer UI to PNG for review. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w393dp-h852dp-port-xxhdpi")
class ThumbScreenshots {
    @get:Rule val compose = createComposeRule()

    @Before fun only() = assumeTrue(System.getProperty("dk.screenshots") == "true")

    private val app get() = ApplicationProvider.getApplicationContext<Application>()

    private fun photo(): String {
        val f = File(app.cacheDir, "person.png")
        if (!f.exists()) javaClass.classLoader!!.getResourceAsStream("sample_frame.png")!!.use { i -> f.outputStream().use { i.copyTo(it) } }
        return f.absolutePath
    }

    private fun design(vm: ThumbViewModel, template: String, art: ArtStyle = ArtStyle.NONE): ThumbProject {
        val ph = ThumbLayer(type = LayerType.PHOTO, name = "Photo", uri = photo(), aspect = 9f / 16, w = 0.5f, art = art)
        val t = ThumbTemplates.all.first { it.name == template }
        val (bg, layers) = t.build(ph, 16f / 9)
        // no ML Kit in unit tests: show the photo with outline but without background removal
        return ThumbProject(title = "My thumbnail", background = bg, layers = layers.map { if (it.type == LayerType.PHOTO) it.copy(removeBg = false, cornerRadius = 0.06f) else it })
    }

    private fun shot(name: String, setup: (ThumbViewModel) -> Unit) {
        val vm = ThumbViewModel(app)
        setup(vm)
        // warm the photo cache (the async redraw callback is not pumped reliably under Robolectric)
        vm.project.let { pr -> vm.renderer.render(pr, 640); var w = 0; while (vm.renderer.busyCount > 0 && w++ < 300) Thread.sleep(50) }
        compose.setContent { DkTheme { ThumbScreen(vm) } }
        compose.waitForIdle()
        var n = 0
        while (vm.renderer.busyCount > 0 && n++ < 600) { Thread.sleep(100); org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle(); compose.mainClock.advanceTimeBy(50) }
        Thread.sleep(300); org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle(); compose.mainClock.advanceTimeBy(100)
        Thread.sleep(200)
        println("THUMB $name busy=${vm.renderer.busyCount} err=${vm.renderer.lastError}")
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("build/shots/$name.png")
    }

    @Test fun thumbGaming() = shot("thumb_gaming") { it.openForScreenshot(design(it, "Gaming", ArtStyle.CARTOON_3D)) }
    @Test fun thumbHindiText() = shot("thumb_hindi_text") {
        val p = design(it, "हिंदी न्यूज़")
        it.openForScreenshot(p, p.layers.first { l -> l.type == LayerType.TEXT }.id, ThumbTool.TEXT_STYLE)
    }
    @Test fun thumbArt() = shot("thumb_art_oil") {
        val p = design(it, "Tech review", ArtStyle.OIL_PAINT)
        it.openForScreenshot(p, p.layers.first { l -> l.type == LayerType.PHOTO }.id, ThumbTool.PHOTO_ART)
    }
    @Test fun thumbTemplates() = shot("thumb_templates") { it.openForScreenshot(design(it, "Reaction"), null, ThumbTool.TEMPLATES) }
    @Test fun thumbPhotoTools() = shot("thumb_photo_tools") {
        val p = design(it, "Cartoon look", ArtStyle.CARTOON_2D)
        it.openForScreenshot(p, p.layers.first { l -> l.type == LayerType.PHOTO }.id)
    }

    @Test fun thumbGrade() = shot("thumb_grade") {
        val p0 = design(it, "Movie review")
        val p = p0.copy(layers = p0.layers.map { l -> if (l.type == LayerType.PHOTO) l.copy(grade = com.dk.videoeditor.engine.opengl.FilterPresets.byId("teal_orange").grade.copy(vignette = 40f)) else l })
        it.openForScreenshot(p, p.layers.first { l -> l.type == LayerType.PHOTO }.id, ThumbTool.PHOTO_GRADE)
    }
    @Test fun thumbText3d() = shot("thumb_text_3d") {
        val p = design(it, "Challenge")
        it.openForScreenshot(p, p.layers.first { l -> l.type == LayerType.TEXT }.id, ThumbTool.TEXT_EFFECTS)
    }
    @Test fun thumbExport() = shot("thumb_export") { it.openForScreenshot(design(it, "Versus"), null, ThumbTool.EXPORT) }
    @Test fun thumbNewTemplates() {
        listOf("Challenge", "Versus", "Mystery", "Travel", "Fitness", "Movie review", "Unboxing", "Study / Exam", "भक्ति", "शायरी", "Comedy", "Finance", "Music", "Minimal", "Sale / Offer", "Before / After").forEachIndexed { i, n ->
            val vm = ThumbViewModel(app)
            val p = design(vm, n)
            vm.renderer.render(p, 640); var w = 0; while (vm.renderer.busyCount > 0 && w++ < 300) Thread.sleep(50)
            val b = vm.renderer.render(p, 640)
            File("build/shots").mkdirs()
            File("build/shots/tpl_%02d.png".format(i)).outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
    @Test fun thumbExport2x() {
        val vm = ThumbViewModel(app)
        val p = design(vm, "Challenge")
        kotlinx.coroutines.runBlocking { vm.renderer.prepareExport(p, 2f) }
        val b = vm.renderer.render(p, scale = 2f)
        println("EXPORT2X ${b.width}x${b.height}")
        File("build/shots").mkdirs()
        File("build/shots/export_2x.png").outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun homeSections() {
        val vm = EditorViewModel(app)
        val tvm = ThumbViewModel(app)
        compose.setContent { DkTheme { HomeScreen(vm, tvm) } }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("build/shots/home_sections.png")
    }

    @OptIn(com.github.takahirom.roborazzi.ExperimentalRoborazziApi::class)
    @Test fun shareDialog() {
        val vm = EditorViewModel(app)
        val tvm = ThumbViewModel(app)
        vm.pendingShare = listOf(android.net.Uri.parse("content://media/external/video/media/42"))
        compose.setContent { DkTheme { com.dk.videoeditor.ui.DkApp(vm, tvm) } }
        compose.waitForIdle()
        com.github.takahirom.roborazzi.captureScreenRoboImage("build/shots/share_dialog.png")
    }
}
