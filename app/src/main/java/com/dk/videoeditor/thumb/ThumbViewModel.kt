package com.dk.videoeditor.thumb

import android.app.Application
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.dk.videoeditor.model.TextBg
import com.dk.videoeditor.model.TextItem
import com.dk.videoeditor.model.TextStyle
import com.dk.videoeditor.model.newId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/** Tool tabs of the thumbnail designer. */
enum class ThumbTool { NONE, TEMPLATES, BACKGROUND, SIZE, LAYERS, ADD, SHAPES, DRAW, TEXT_EDIT, TEXT_FONT, TEXT_STYLE, TEXT_COLOR, TEXT_PRESET,
    PHOTO_ART, PHOTO_FILTER, PHOTO_ADJUST, PHOTO_GRADE, TEXT_EFFECTS, PHOTO_CUT, PHOTO_OUTLINE, PHOTO_CROP, ARRANGE, SHAPE_STYLE, EXPORT }

enum class ExportFormat(val label: String, val mime: String, val ext: String) { PNG("PNG (best, keeps transparency)", "image/png", "png"), JPG("JPG (smaller file)", "image/jpeg", "jpg") }

class ThumbViewModel(app: Application) : AndroidViewModel(app) {
    private val ctx = app.applicationContext
    private val safeScope = com.dk.videoeditor.crash.safeScope(viewModelScope, app.applicationContext)
    val renderer = ThumbRenderer(ctx)
    private val store = ThumbStore(ctx)

    var project by mutableStateOf(ThumbProject()); private set
    var open by mutableStateOf(false); private set
    var selectedId by mutableStateOf<String?>(null)
    var tool by mutableStateOf(ThumbTool.NONE)
    var saved by mutableStateOf<List<ThumbSummary>>(emptyList()); private set
    var busy by mutableStateOf<String?>(null)
    var lastExport by mutableStateOf<Uri?>(null)
    /** Bumped when a background photo process finishes, so the canvas redraws. */
    var tick by mutableIntStateOf(0); private set
    var canUndo by mutableStateOf(false); private set
    var canRedo by mutableStateOf(false); private set
    // draw / brush settings
    var brushColor by mutableStateOf(0xFFFFD60A.toInt())
    var brushSize by mutableStateOf(0.012f)
    var brushNeon by mutableStateOf(false)
    /** null = brush off, true = erase, false = restore (on the selected photo). */
    var maskMode by mutableStateOf<Boolean?>(null)
    var maskSize by mutableStateOf(0.05f)

    private val undo = ArrayDeque<ThumbProject>()
    private val redo = ArrayDeque<ThumbProject>()
    private var liveBase: ThumbProject? = null
    private var saveJob: Job? = null

    private val _toast = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val toast: SharedFlow<String> = _toast
    fun toast(s: String) { _toast.tryEmit(s) }

    init {
        renderer.onReady = { safeScope.launch(Dispatchers.Main) { tick++ } }
        // a font finished downloading -> redraw with the real font
        safeScope.launch { com.dk.videoeditor.engine.render.FontLibrary.version.collect { if (it > 0) tick++ } }
        refresh()
    }

    val selected: ThumbLayer? get() = project.layers.firstOrNull { it.id == selectedId }

    fun refresh() { safeScope.launch(Dispatchers.IO) { val l = store.list(); withContext(Dispatchers.Main) { saved = l } } }

    // ------------------------------------------------------------------ projects

    /** Opens a new design. With [photoUri] the picked gallery photo becomes the first layer. */
    fun newDesign(photoUri: String? = null, size: ThumbSize = ThumbSize.YOUTUBE, videoMs: Long = -1) {
        val base = ThumbProject(size = size, title = "Thumbnail ${saved.size + 1}")
        undo.clear(); redo.clear(); liveBase = null
        project = base
        selectedId = null
        tool = ThumbTool.NONE
        open = true
        updateFlags()
        if (photoUri != null) addPhoto(photoUri, asBackground = true, videoMs = videoMs, record = false)
        save()
    }

    fun openDesign(id: String) {
        val p = store.load(id) ?: run { toast("Could not open this design"); return }
        undo.clear(); redo.clear(); liveBase = null
        project = p; selectedId = null; tool = ThumbTool.NONE; open = true
        updateFlags()
    }

    fun close() {
        saveNow()
        open = false
        selectedId = null
        maskMode = null
        refresh()
    }

    fun deleteDesign(id: String) { store.delete(id); refresh() }

    fun duplicateDesign(id: String) {
        val p = store.load(id) ?: return
        store.save(p.copy(id = newId(), title = p.title + " copy", updatedAt = System.currentTimeMillis()))
        refresh()
    }

    // ------------------------------------------------------------------ history

    fun commit(p: ThumbProject) {
        val base = liveBase ?: project
        liveBase = null
        if (base != p) {
            undo.addLast(base); if (undo.size > 100) undo.removeFirst()
            redo.clear()
        }
        project = p.copy(updatedAt = System.currentTimeMillis())
        updateFlags(); save()
    }

    fun live(p: ThumbProject) { if (liveBase == null) liveBase = project; project = p }

    fun endLive() {
        val base = liveBase ?: return
        liveBase = null
        if (base != project) { undo.addLast(base); redo.clear() }
        updateFlags(); save()
    }

    fun undo() { val p = undo.removeLastOrNull() ?: return; redo.addLast(project); project = p; fixSelection(); updateFlags(); save() }
    fun redo() { val p = redo.removeLastOrNull() ?: return; undo.addLast(project); project = p; fixSelection(); updateFlags(); save() }
    private fun fixSelection() { if (selected == null) selectedId = null }
    private fun updateFlags() { canUndo = undo.isNotEmpty(); canRedo = redo.isNotEmpty() }

    private fun save() {
        saveJob?.cancel()
        saveJob = safeScope.launch { delay(900); saveNow() }
    }

    fun saveNow() {
        val p = project
        if (!open && p.layers.isEmpty()) return
        safeScope.launch(Dispatchers.IO) {
            runCatching { store.save(p) }
            runCatching { store.savePreview(p.id, renderer.render(p, 480)) }
        }
    }

    // ------------------------------------------------------------------ layer edits

    fun updateLayer(id: String, f: (ThumbLayer) -> ThumbLayer) = commit(project.copy(layers = project.layers.map { if (it.id == id) f(it) else it }))
    fun liveLayer(id: String, f: (ThumbLayer) -> ThumbLayer) = live(project.copy(layers = project.layers.map { if (it.id == id) f(it) else it }))
    fun applyGradeToAllPhotos(g: com.dk.videoeditor.model.ColorGrade) {
        commit(project.copy(layers = project.layers.map { if (it.type == LayerType.PHOTO) it.copy(grade = g) else it }))
        toast("Grade applied to all photos")
    }
    fun updateSelected(f: (ThumbLayer) -> ThumbLayer) { selectedId?.let { updateLayer(it, f) } }

    // ------------------------------------------------------------------ select & remove (manual mask)
    /** Photo + starting mask for the full screen select & remove editor (null = closed). */
    var maskEditor by mutableStateOf<Pair<Bitmap, Bitmap?>?>(null)
        private set

    fun openMaskEditor() {
        val l = selected ?: return
        val uri = l.uri ?: return
        if (busy != null) return
        busy = "Opening photo…"
        safeScope.launch {
            try {
                val src = withContext(Dispatchers.IO) { renderer.loadSource(uri, l.videoMs, 1600) } ?: run { toast("Cannot read the photo"); return@launch }
                val init: Bitmap? = withContext(Dispatchers.IO) {
                    l.maskFile?.let { BitmapFactory.decodeFile(it) }
                } ?: if (l.removeBg) runCatching { busy = "Removing background…"; renderer.autoCut(src) }.getOrNull() else null
                maskEditor = src to init
            } finally { busy = null }
        }
    }

    fun closeMaskEditor() { maskEditor = null }

    suspend fun autoCutForEditor(b: Bitmap): Bitmap {
        val r = renderer.autoCut(b)
        com.dk.videoeditor.engine.cutout.HdSegmenter.lastError?.let { toast(it) }
        return r
    }

    fun saveManualMask(mask: Bitmap) {
        val id = selectedId ?: return
        maskEditor = null
        safeScope.launch {
            val f = withContext(Dispatchers.IO) {
                val dir = File(ctx.filesDir, "thumb_masks").apply { mkdirs() }
                File(dir, "${id}_${System.currentTimeMillis()}.png").also { out -> FileOutputStream(out).use { mask.compress(Bitmap.CompressFormat.PNG, 100, it) } }
            }
            updateLayer(id) { it.copy(maskFile = f.absolutePath, removeBg = false) }
            toast("Background removed")
        }
    }

    fun clearManualMask() = updateSelected { it.copy(maskFile = null) }
    /** Auto colour grading is analysing the photo. */
    var autoGrading by mutableStateOf(false)
        private set

    /** "Auto" in Color grading: analyses the selected photo (or video frame) and grades it. */
    fun autoGradeSelected() {
        val l = selected ?: return
        val uri = l.uri ?: return
        if (autoGrading) return
        autoGrading = true
        safeScope.launch {
            val g = try {
                withContext(Dispatchers.Default) {
                    val px = if (l.videoMs >= 0) com.dk.videoeditor.engine.opengl.AutoGrade.sampleVideo(ctx, uri, l.videoMs, l.videoMs + 1, 1)
                    else com.dk.videoeditor.engine.opengl.AutoGrade.samplePhoto(ctx, uri)
                    if (px.size < 300) null else com.dk.videoeditor.engine.opengl.AutoGrade.compute(px)
                }
            } finally { autoGrading = false }
            if (g == null) { toast("फ़ोटो नहीं पढ़ पाए"); return@launch }
            updateLayer(l.id) { it.copy(autoGrade = g, autoK = if (it.autoGrade != null) it.autoK else 1f) }
            toast("ऑटो कलर ग्रेडिंग: " + com.dk.videoeditor.engine.opengl.AutoGrade.describe(g))
        }
    }

    fun liveSelected(f: (ThumbLayer) -> ThumbLayer) { selectedId?.let { liveLayer(it, f) } }

    private fun add(l: ThumbLayer, record: Boolean = true) {
        val p = project.copy(layers = project.layers + l)
        if (record) commit(p) else { project = p; save() }
        selectedId = l.id
    }

    /** Height / width of a photo or video frame. */
    private fun aspectOf(uri: String, videoMs: Long): Float = runCatching {
        if (videoMs >= 0) {
            val r = MediaMetadataRetriever()
            try {
                if (uri.startsWith("/")) r.setDataSource(uri) else r.setDataSource(ctx, Uri.parse(uri))
                var w = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)!!.toFloat()
                var h = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)!!.toFloat()
                val rot = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
                if (rot == 90 || rot == 270) { val t = w; w = h; h = t }
                h / w
            } finally { r.release() }
        } else {
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            val open = { if (uri.startsWith("/")) java.io.FileInputStream(uri) else ctx.contentResolver.openInputStream(Uri.parse(uri)) }
            open()?.use { BitmapFactory.decodeStream(it, null, o) }
            val rot = runCatching { open()?.use { ThumbRenderer.exifRotation(it) } ?: 0 }.getOrDefault(0)
            if (rot == 90 || rot == 270) o.outWidth.toFloat() / o.outHeight else o.outHeight.toFloat() / o.outWidth
        }
    }.getOrDefault(1f).takeIf { it.isFinite() && it > 0f } ?: 1f

    /** Adds a gallery photo / PNG. As background it covers the whole canvas. */
    fun addPhoto(uri: String, asBackground: Boolean = false, videoMs: Long = -1, png: Boolean = false, record: Boolean = true) {
        val a = aspectOf(uri, videoMs)
        val canvasAspect = project.h.toFloat() / project.w
        val w = when {
            asBackground -> if (a < canvasAspect) canvasAspect / a else 1f // cover
            png -> 0.4f
            else -> (0.6f).coerceAtMost(0.85f / (a / canvasAspect))
        }
        add(ThumbLayer(type = LayerType.PHOTO, name = if (png) "PNG" else if (videoMs >= 0) "Video frame" else "Photo", uri = uri, aspect = a, w = w, videoMs = videoMs), record)
        tool = ThumbTool.NONE
    }

    /** Background picture (library or gallery): covers the canvas, sits at the bottom, replaces the last one. */
    fun setBackgroundPhoto(uri: String) {
        val a = aspectOf(uri, -1)
        val canvasAspect = project.h.toFloat() / project.w
        val w = if (a < canvasAspect) canvasAspect / a else 1f
        val old = project.layers.filter { it.type == LayerType.PHOTO && it.name == "Background" }.map { it.id }.toSet()
        val l = ThumbLayer(type = LayerType.PHOTO, name = "Background", uri = uri, aspect = a, w = w)
        commit(project.copy(layers = listOf(l) + project.layers.filter { it.id !in old }))
        toast(if (old.isEmpty()) "बैकग्राउंड लग गया" else "बैकग्राउंड बदल गया")
    }

    /** Gallery picture: a copy is kept in "मेरे बैकग्राउंड" for next time. */
    fun setBackgroundFromGallery(uri: android.net.Uri) {
        safeScope.launch {
            val f = com.dk.videoeditor.engine.backgrounds.BackgroundLibrary.importUpload(getApplication(), uri)
            setBackgroundPhoto(f?.uri?.toString() ?: uri.toString())
        }
    }

    fun removeBackgroundPhoto() = commit(project.copy(layers = project.layers.filter { !(it.type == LayerType.PHOTO && it.name == "Background") }))

    val hasBackgroundPhoto get() = project.layers.any { it.type == LayerType.PHOTO && it.name == "Background" }

    fun addText(s: String = "YOUR TITLE", hindi: Boolean = false) {
        val l = ThumbTemplates.text(
            if (hindi) "आपका टाइटल" else s, 0.5f, 0.5f, if (hindi) "teko" else "anton", 48f, 0xFFFFFFFF.toInt(),
            stroke = 0.06f, bg = TextBg.SHADOW,
        )
        add(l)
        tool = ThumbTool.TEXT_EDIT
    }

    fun addShape(k: ShapeKind) {
        val label = when (k) { ShapeKind.SUBSCRIBE -> "SUBSCRIBE"; ShapeKind.BANNER -> "NEW"; ShapeKind.TAG -> "SALE"; ShapeKind.BADGE -> "1"; else -> "" }
        val fill = when (k) { ShapeKind.SUBSCRIBE, ShapeKind.PLAY -> 0xFFE50914.toInt(); ShapeKind.CHECK -> 0xFF30D158.toInt(); ShapeKind.CROSS -> 0xFFFF3B30.toInt(); ShapeKind.SPOTLIGHT -> 0x88FFFFFF.toInt(); ShapeKind.GRADIENT_BAR -> 0xEE000000.toInt(); else -> 0xFFFFD60A.toInt() }
        val w = when (k) { ShapeKind.GRADIENT_BAR -> 1f; ShapeKind.SPOTLIGHT -> 0.6f; ShapeKind.SUBSCRIBE, ShapeKind.BANNER -> 0.3f; else -> 0.2f }
        add(ThumbTemplates.shape(k, 0.5f, if (k == ShapeKind.GRADIENT_BAR) 0.85f else 0.5f, w, fill, label = label, stroke = if (k == ShapeKind.ARROW || k == ShapeKind.CURVED_ARROW) 0.025f else 0f))
        tool = ThumbTool.SHAPE_STYLE
    }

    /** Freehand: strokes go into one drawing layer (created on first use). */
    fun addStroke(s: DrawStroke) {
        val existing = project.layers.lastOrNull()?.takeIf { it.type == LayerType.DRAW && !it.locked }
        if (existing != null) updateLayer(existing.id) { it.copy(strokes = it.strokes + s) }
        else add(ThumbLayer(type = LayerType.DRAW, name = "Drawing", x = 0.5f, y = 0.5f, w = 1f, aspect = project.h.toFloat() / project.w, strokes = listOf(s)))
    }

    fun undoStroke() {
        val l = project.layers.lastOrNull { it.type == LayerType.DRAW } ?: return
        if (l.strokes.size <= 1) deleteLayer(l.id) else updateLayer(l.id) { it.copy(strokes = it.strokes.dropLast(1)) }
    }

    fun addMaskStroke(id: String, m: MaskStroke) = updateLayer(id) { it.copy(mask = it.mask + m) }

    fun duplicateSelected() {
        val l = selected ?: return
        add(l.copy(id = newId(), x = (l.x + 0.03f).coerceAtMost(1f), y = (l.y + 0.03f).coerceAtMost(1f), locked = false, text = l.text?.copy(id = newId())))
    }

    fun deleteLayer(id: String) {
        renderer.forget(id)
        commit(project.copy(layers = project.layers.filter { it.id != id }))
        if (selectedId == id) { selectedId = null; tool = ThumbTool.NONE; maskMode = null }
    }

    fun move(id: String, delta: Int) {
        val l = project.layers.toMutableList()
        val i = l.indexOfFirst { it.id == id }; if (i < 0) return
        val j = (i + delta).coerceIn(0, l.lastIndex); if (i == j) return
        val x = l.removeAt(i); l.add(j, x)
        commit(project.copy(layers = l))
    }

    fun toFront(id: String) = move(id, project.layers.size)
    fun toBack(id: String) = move(id, -project.layers.size)

    fun select(id: String?) {
        selectedId = id
        maskMode = null
        tool = when (project.layers.firstOrNull { it.id == id }?.type) {
            null -> if (tool == ThumbTool.DRAW) ThumbTool.DRAW else ThumbTool.NONE
            else -> ThumbTool.NONE
        }
    }

    fun setText(s: String) = updateSelected { l -> l.copy(text = l.text?.copy(text = s), name = s.take(18).ifBlank { "Text" }) }
    fun liveText(s: String) = liveSelected { l -> l.copy(text = l.text?.copy(text = s), name = s.take(18).ifBlank { "Text" }) }
    fun setStyle(f: (TextStyle) -> TextStyle) = updateSelected { l -> l.copy(text = l.text?.let { it.copy(style = f(it.style)) }) }
    fun liveStyle(f: (TextStyle) -> TextStyle) = liveSelected { l -> l.copy(text = l.text?.let { it.copy(style = f(it.style)) }) }

    fun setBackground(b: ThumbBackground) = commit(project.copy(background = b))
    fun liveBackground(b: ThumbBackground) = live(project.copy(background = b))

    fun setSize(s: ThumbSize) {
        if (s == project.size) return
        // keep photos looking the same: their box is normalised to the canvas width
        val oldAspect = project.h.toFloat() / project.w; val newAspect = s.h.toFloat() / s.w
        val layers = project.layers.map { l ->
            val wasCover = l.type == LayerType.PHOTO && l.w * l.aspect >= oldAspect * 0.98f && l.w >= 0.98f
            when {
                l.type == LayerType.DRAW -> l.copy(aspect = newAspect)
                wasCover -> l.copy(x = 0.5f, y = 0.5f, w = if (l.aspect < newAspect) newAspect / l.aspect else 1f) // background photo keeps covering
                l.type == LayerType.TEXT -> l
                // other boxes keep their on-screen height share so nothing gets huge on a tall canvas
                else -> if (newAspect > oldAspect) l else l.copy(w = (l.w * oldAspect / newAspect).coerceIn(0.05f, 1.5f).let { minOf(it, l.w) })
            }
        }
        commit(project.copy(size = s, layers = layers))
        toast("Canvas: ${s.label} (${s.w}×${s.h})")
    }

    fun applyTemplate(t: ThumbTemplate) {
        // keep the user's main photo (the biggest photo layer) and rebuild the layout around it
        val photo = project.layers.filter { it.type == LayerType.PHOTO }.maxByOrNull { it.w }
        val (bg, layers) = t.build(photo?.copy(crop = photo.crop), project.ratio)
        val extraPhotos = project.layers.filter { it.type == LayerType.PHOTO && it.id != photo?.id }
        commit(project.copy(background = bg, layers = layers + extraPhotos))
        selectedId = null
        toast(if (photo == null) "Template applied. Add your photo with + Photo." else "Template applied: background removed from your photo")
    }

    fun rename(t: String) = commit(project.copy(title = t.ifBlank { "Thumbnail" }))

    // ------------------------------------------------------------------ export

    /** Largest export multiplier that keeps the output within 7680 px on the long side (8K). */
    fun maxExportScale(p: ThumbProject = project): Int = (7680 / maxOf(p.w, p.h)).coerceIn(1, 4)

    fun export(format: ExportFormat, quality: Int = 98, share: Boolean = false, context: Context? = null, scale: Int = 1, fitBytes: Int = 0) {
        if (busy != null) return
        val p = project
        val sc = scale.coerceIn(1, maxExportScale(p))
        val ow = p.w * sc; val oh = p.h * sc
        safeScope.launch {
            busy = "Rendering ${ow}×${oh}…"
            try {
                renderer.prepareExport(p, sc.toFloat())
                val uri = withContext(Dispatchers.Default) {
                    val b = renderer.render(p, scale = sc.toFloat())
                    val out = if (format == ExportFormat.JPG) flatten(b) else b
                    val bytes = if (fitBytes > 0 && format == ExportFormat.JPG) jpegUnder(out, fitBytes) else null
                    saveToGallery(out, format, quality, p.title, bytes)
                }
                lastExport = uri
                toast("Saved ${ow}×${oh} ${format.ext.uppercase()} to Pictures/DK Thumbnails")
                if (share && context != null) shareUri(context, uri, format.mime)
            } catch (e: OutOfMemoryError) {
                toast("Not enough memory for ${ow}×${oh}. Try a smaller size.")
            } catch (e: Throwable) {
                toast("Export failed: ${e.message}")
            } finally { busy = null; renderer.exportScale = 1f }
        }
    }

    private fun flatten(b: Bitmap): Bitmap {
        val o = Bitmap.createBitmap(b.width, b.height, Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(o); c.drawColor(android.graphics.Color.BLACK); c.drawBitmap(b, 0f, 0f, null)
        return o
    }

    /** Highest JPG quality whose file still fits in [limit] bytes (binary search, YouTube's 2 MB rule). */
    private fun jpegUnder(b: Bitmap, limit: Int): ByteArray {
        fun enc(q: Int) = java.io.ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.JPEG, q, it) }.toByteArray()
        var lo = 40; var hi = 100; var best = enc(lo)
        while (lo <= hi) {
            val mid = (lo + hi) / 2
            val e = enc(mid)
            if (e.size <= limit) { best = e; lo = mid + 1 } else hi = mid - 1
        }
        return best
    }

    private fun saveToGallery(b: Bitmap, f: ExportFormat, quality: Int, title: String, bytes: ByteArray? = null): Uri {
        val safe = title.replace(Regex("[^\\p{L}\\p{N} _-]"), "").trim().ifBlank { "Thumbnail" }
        val name = "DK_${safe}_${System.currentTimeMillis()}.${f.ext}"
        val cf = if (f == ExportFormat.PNG) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
        val resolver = ctx.contentResolver
        return if (Build.VERSION.SDK_INT >= 29) {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, name)
                put(MediaStore.Images.Media.MIME_TYPE, f.mime)
                put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/DK Thumbnails")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values)!!
            resolver.openOutputStream(uri)!!.use { if (bytes != null) it.write(bytes) else b.compress(cf, quality, it) }
            values.clear(); values.put(MediaStore.Images.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            uri
        } else {
            @Suppress("DEPRECATION")
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "DK Thumbnails").apply { mkdirs() }
            val dst = File(dir, name)
            FileOutputStream(dst).use { if (bytes != null) it.write(bytes) else b.compress(cf, quality, it) }
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, name)
                put(MediaStore.Images.Media.MIME_TYPE, f.mime)
                @Suppress("DEPRECATION") put(MediaStore.Images.Media.DATA, dst.absolutePath)
            }
            resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: Uri.fromFile(dst)
        }
    }

    fun shareUri(context: Context, uri: Uri, mime: String) {
        val i = Intent(Intent.ACTION_SEND).apply { type = mime; putExtra(Intent.EXTRA_STREAM, uri); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        context.startActivity(Intent.createChooser(i, "Share thumbnail").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** Duration of a picked video (for the frame picker). */
    fun videoDurationMs(uri: String): Long = runCatching {
        val r = MediaMetadataRetriever()
        try { r.setDataSource(ctx, Uri.parse(uri)); r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong() } finally { r.release() }
    }.getOrDefault(0L)

    fun isVideo(uri: String): Boolean = ctx.contentResolver.getType(Uri.parse(uri))?.startsWith("video") == true

    /** Opens a design directly (tests / screenshots). */
    fun openForScreenshot(p: ThumbProject, sel: String? = null, t: ThumbTool = ThumbTool.NONE) {
        project = p; open = true; selectedId = sel; tool = t
    }

    override fun onCleared() { renderer.release() }
}
