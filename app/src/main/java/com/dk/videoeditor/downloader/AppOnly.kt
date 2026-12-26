package com.dk.videoeditor.downloader

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dk.videoeditor.ui.PrimaryButton
import com.dk.videoeditor.ui.theme.DkColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Services whose videos play only inside their own app (the web page has no video, e.g. DiskWala).
 * DK does not break into those apps: it says so clearly and opens the link in that app.
 */
object AppOnly {
    data class Service(val name: String, val pkg: String, val hosts: List<String>)

    val services = listOf(
        Service("DiskWala", "com.diskwalaapp", listOf("diskwala.com")),
    )

    fun of(url: String): Service? {
        val h = runCatching { java.net.URI(url.trim()).host?.lowercase()?.removePrefix("www.") }.getOrNull() ?: return null
        return services.firstOrNull { s -> s.hosts.any { h == it || h.endsWith(".$it") } }
    }

    fun isInstalled(c: Context, s: Service): Boolean =
        runCatching { c.packageManager.getPackageInfo(s.pkg, 0); true }.getOrDefault(false)

    /** The link in the service's app; if the app is missing, its Play Store page. */
    fun openInApp(c: Context, s: Service, url: String) {
        val tries = listOf(
            Intent(Intent.ACTION_VIEW, Uri.parse(url)).setPackage(s.pkg),
            c.packageManager.getLaunchIntentForPackage(s.pkg),
            Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=${s.pkg}")),
            Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=${s.pkg}")),
        )
        for (i in tries) {
            if (i == null) continue
            if (runCatching { c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true }.getOrDefault(false)) return
        }
        Toast.makeText(c, "${s.name} ऐप नहीं खुला", Toast.LENGTH_SHORT).show()
    }
}

/** Shown in the picker instead of the quality list for an app-only link. */
@Composable
fun AppOnlyCard(s: AppOnly.Service, url: String, onClose: () -> Unit, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val installed = remember(s) { AppOnly.isInstalled(ctx, s) }
    Column(modifier.clip(RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)).background(DkColors.Panel).padding(16.dp)) {
        Row {
            DkDownloaderIcon(Modifier.size(26.dp))
            Spacer(Modifier.width(8.dp))
            Text("DK वीडियो डाउनलोडर", color = DkColors.Text, fontWeight = FontWeight.Bold, fontSize = 18.sp)
        }
        Spacer(Modifier.height(12.dp))
        Text("यह वीडियो सिर्फ़ ${s.name} ऐप में खुलता है", color = DkColors.Text, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
        Spacer(Modifier.height(6.dp))
        Text(
            "${s.name} की वेबसाइट पर वीडियो नहीं चलता, इसलिए DK इसे सीधे नहीं खोल सकता। " +
                "${s.name} ऐप में वीडियो खोलें। वहाँ से Share > DK Video Editor करेंगे तो DK में देख, फ़ोन में सेव या एडिट कर सकते हैं।",
            color = DkColors.TextDim, fontSize = 13.sp,
        )
        Spacer(Modifier.height(14.dp))
        PrimaryButton(if (installed) "${s.name} में खोलें" else "${s.name} ऐप इंस्टॉल करें", Modifier.fillMaxWidth()) {
            AppOnly.openInApp(ctx, s, url); onClose()
        }
        TextButton(onClick = onClose, modifier = Modifier.fillMaxWidth()) { Text("बंद करें", color = DkColors.TextDim) }
    }
}

/** A video file shared to DK from another app: watch, save to the phone, or edit. */
object SharedVideo {
    var pending by mutableStateOf<Uri?>(null)

    fun nameOf(c: Context, uri: Uri): String =
        runCatching {
            c.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
        }.getOrNull()?.takeIf { it.isNotBlank() } ?: "DK_${System.currentTimeMillis()}.mp4"

    /** Copies the file into Movies/DK Downloads (shows in the gallery). */
    suspend fun save(c: Context, uri: Uri): Uri? = withContext(Dispatchers.IO) {
        runCatching {
            val cr = c.contentResolver
            var name = nameOf(c, uri)
            val mime = cr.getType(uri)?.takeIf { it.startsWith("video/") } ?: "video/mp4"
            if (!name.contains('.')) name += "." + (android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(mime) ?: "mp4")
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/DK Downloads")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val out = cr.insert(MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values) ?: error("no uri")
            try {
                cr.openInputStream(uri)!!.use { i -> cr.openOutputStream(out)!!.use { o -> i.copyTo(o, 1 shl 20) } }
            } catch (e: Exception) { cr.delete(out, null, null); throw e }
            values.clear(); values.put(MediaStore.MediaColumns.IS_PENDING, 0)
            cr.update(out, values, null, null)
            out
        }.getOrNull()
    }
}

@Composable
fun SharedVideoDialog(onEdit: (Uri) -> Unit) {
    val uri = SharedVideo.pending ?: return
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var saving by remember(uri) { mutableStateOf(false) }
    val name = remember(uri) { SharedVideo.nameOf(ctx, uri) }
    AlertDialog(
        onDismissRequest = { if (!saving) SharedVideo.pending = null },
        containerColor = DkColors.Panel, tonalElevation = 0.dp,
        title = { Text("वीडियो मिला", color = DkColors.Text, fontWeight = FontWeight.SemiBold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(name, color = DkColors.TextDim, fontSize = 12.sp, maxLines = 2)
                PrimaryButton("देखें", Modifier.fillMaxWidth(), enabled = !saving) { StreamPlayer.playLocal(ctx, uri, name) }
                OutlinedButton(onClick = {
                    saving = true
                    scope.launch {
                        val r = SharedVideo.save(ctx, uri)
                        saving = false
                        Toast.makeText(ctx, if (r != null) "फ़ोन में सेव हो गया (Movies/DK Downloads)" else "सेव नहीं हुआ", Toast.LENGTH_LONG).show()
                        if (r != null) SharedVideo.pending = null
                    }
                }, enabled = !saving, modifier = Modifier.fillMaxWidth()) {
                    if (saving) { CircularProgressIndicator(Modifier.size(16.dp), color = DkColors.Yellow, strokeWidth = 2.dp); Spacer(Modifier.width(8.dp)) }
                    Text(if (saving) "सेव हो रहा है…" else "फ़ोन में सेव करें", color = DkColors.Text)
                }
                OutlinedButton(onClick = { SharedVideo.pending = null; onEdit(uri) }, enabled = !saving, modifier = Modifier.fillMaxWidth()) {
                    Text("एडिट करें", color = DkColors.Text)
                }
            }
        },
        confirmButton = { TextButton(onClick = { SharedVideo.pending = null }, enabled = !saving) { Text("बंद करें", color = DkColors.TextDim) } },
    )
}
