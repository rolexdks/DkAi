package com.dk.videoeditor.ui

import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Download
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dk.videoeditor.downloader.DownloadList
import com.dk.videoeditor.downloader.DownloadPicker
import com.dk.videoeditor.downloader.MediaParser
import com.dk.videoeditor.ui.theme.DkColors

/** App-wide navigation for the downloader (opened from a notification / shared link / Home). */
object DownloaderNav {
    var open by mutableStateOf(false)
    /** Link waiting for the format picker. */
    var link by mutableStateOf<String?>(null)
}

fun clipboardLink(c: Context): String? = runCatching {
    val cm = c.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    val clip = cm.primaryClip ?: return null
    (0 until clip.itemCount).firstNotNullOfOrNull { MediaParser.findUrl(clip.getItemAt(it).coerceToText(c)?.toString()) }
}.getOrNull()

/** Paste a link (Instagram / YouTube / Facebook / any site), pick a quality, see all downloads. */
@Composable
fun DownloaderScreen(onBack: () -> Unit, onEdit: (android.net.Uri) -> Unit) {
    BackHandler(onBack = onBack)
    val ctx = LocalContext.current
    var text by remember { mutableStateOf("") }
    var hint by remember { mutableStateOf<String?>(null) }
    val go = {
        val u = MediaParser.findUrl(text)
        if (u == null) hint = "सही लिंक डालें (https://…)" else { hint = null; DownloaderNav.link = u }
    }
    Column(Modifier.fillMaxSize().background(DkColors.Bg).systemBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = DkColors.Text) }
            Text("वीडियो डाउनलोडर", color = DkColors.Text, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        }
        Column(Modifier.padding(horizontal = 16.dp)) {
            Text("Instagram, YouTube, Facebook या किसी भी साइट का लिंक डालें। या उस ऐप में Share > DK वीडियो डाउनलोडर दबाएँ।", color = DkColors.TextDim, fontSize = 13.sp)
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = text, onValueChange = { text = it; hint = null },
                modifier = Modifier.fillMaxWidth(), singleLine = true,
                placeholder = { Text("https://…", color = DkColors.TextDim) },
                trailingIcon = {
                    IconButton(onClick = { clipboardLink(ctx)?.let { text = it; DownloaderNav.link = it } ?: run { hint = "क्लिपबोर्ड में कोई लिंक नहीं है" } }) {
                        Icon(Icons.Default.ContentPaste, "पेस्ट करें", tint = DkColors.Yellow)
                    }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { go() }),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = DkColors.Text, unfocusedTextColor = DkColors.Text,
                    focusedBorderColor = DkColors.Yellow, unfocusedBorderColor = DkColors.Panel3, cursorColor = DkColors.Yellow,
                ),
            )
            hint?.let { Text(it, color = DkColors.Danger, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp)) }
            Spacer(Modifier.height(10.dp))
            PrimaryButton("फॉर्मेट देखें", Modifier.fillMaxWidth()) { go() }
            Spacer(Modifier.height(16.dp))
            Text("डाउनलोड", color = DkColors.TextDim, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
        }
        DownloadList(onEdit = onEdit, modifier = Modifier.weight(1f).padding(horizontal = 16.dp))
    }
}

/** The format picker as a bottom popup inside the app. */
@Composable
fun DownloadPickerOverlay() {
    val u = DownloaderNav.link ?: return
    val close = { DownloaderNav.link = null }
    BackHandler(onBack = close)
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { close() },
        contentAlignment = Alignment.BottomCenter,
    ) {
        DownloadPicker(
            url = u, onClose = close,
            onStarted = { close(); DownloaderNav.open = true },
            modifier = Modifier.fillMaxWidth().navigationBarsPadding()
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
        )
    }
}

/** Home card that opens the downloader. */
@Composable
fun DownloaderCard(modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(DkColors.Panel)
            .clickable { DownloaderNav.open = true }.padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Default.Download, null, tint = DkColors.Yellow, modifier = Modifier.size(28.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text("Video Downloader", color = DkColors.Text, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            Text("Instagram · YouTube · Facebook · 4K तक, वीडियो और ऑडियो", color = DkColors.TextDim, fontSize = 12.sp)
        }
    }
}
