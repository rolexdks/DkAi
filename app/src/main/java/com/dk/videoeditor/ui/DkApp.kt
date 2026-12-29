package com.dk.videoeditor.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dk.videoeditor.editor.EditorViewModel
import com.dk.videoeditor.thumb.ThumbViewModel
import com.dk.videoeditor.ui.theme.DkColors
import com.dk.videoeditor.ui.thumb.ThumbScreen

@Composable
fun DkApp(vm: EditorViewModel, tvm: ThumbViewModel) {
    var settings by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
    when {
        tvm.open -> ThumbScreen(tvm)
        vm.inEditor -> EditorScreen(vm)
        settings -> SettingsScreen(onBack = { settings = false })
        com.dk.videoeditor.voice.VoiceNav.open -> {
            val voice: com.dk.videoeditor.voice.VoiceStudioViewModel = androidx.lifecycle.viewmodel.compose.viewModel()
            VoiceStudioScreen(voice, onBack = { com.dk.videoeditor.voice.VoiceNav.open = false })
        }
        DownloaderNav.open -> DownloaderScreen(onBack = { DownloaderNav.open = false }, onEdit = { vm.pendingShare = listOf(it) })
        else -> HomeScreen(vm, tvm, onSettings = { settings = true })
    }
    DownloadPickerOverlay()
    com.dk.videoeditor.downloader.SharedVideoDialog(onEdit = { vm.pendingShare = listOf(it) })
    if (vm.pendingShare.isNotEmpty()) ShareDialog(vm, tvm)
    if (!vm.inEditor && !tvm.open) UpdatePopup(onOpenSettings = { settings = true })
    val screen = when {
        tvm.open -> "thumbnail"; vm.inEditor -> "video editor"; settings -> "settings"
        com.dk.videoeditor.voice.VoiceNav.open -> "voice studio"; DownloaderNav.open -> "downloader"; else -> "home"
    }
    androidx.compose.runtime.LaunchedEffect(screen) { com.dk.videoeditor.crash.CrashLog.breadcrumb("screen: $screen") }
    CrashReportDialog()
}

/** Shown once after the app closed by itself: what went wrong, with Copy / Share for the developer. */
@Composable
private fun CrashReportDialog() {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var report by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(com.dk.videoeditor.crash.CrashLog.pending(ctx)) }
    val text = report ?: return
    val close = { com.dk.videoeditor.crash.CrashLog.clearPending(ctx); report = null }
    AlertDialog(
        onDismissRequest = close,
        title = { androidx.compose.material3.Text("ऐप पिछली बार बंद हो गया था") },
        text = {
            androidx.compose.foundation.layout.Column {
                androidx.compose.material3.Text("इसकी रिपोर्ट नीचे है। \"कॉपी\" या \"शेयर\" दबाकर डेवलपर को भेजें, ताकि इसे ठीक किया जा सके।", fontSize = 13.sp)
                androidx.compose.foundation.layout.Spacer(androidx.compose.ui.Modifier.height(8.dp))
                androidx.compose.foundation.layout.Box(
                    androidx.compose.ui.Modifier.heightIn(max = 260.dp).verticalScroll(androidx.compose.foundation.rememberScrollState())
                ) { androidx.compose.material3.Text(text.take(6000), fontSize = 10.sp, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace, lineHeight = 12.sp) }
            }
        },
        confirmButton = {
            androidx.compose.material3.TextButton(onClick = {
                val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(android.content.Intent.EXTRA_SUBJECT, "DK crash report").putExtra(android.content.Intent.EXTRA_TEXT, text)
                runCatching { ctx.startActivity(android.content.Intent.createChooser(send, "क्रैश रिपोर्ट भेजें").addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
                close()
            }) { androidx.compose.material3.Text("शेयर") }
        },
        dismissButton = {
            androidx.compose.foundation.layout.Row {
                androidx.compose.material3.TextButton(onClick = {
                    val cm = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                    cm.setPrimaryClip(android.content.ClipData.newPlainText("DK crash", text))
                    android.widget.Toast.makeText(ctx, "रिपोर्ट कॉपी हो गई", android.widget.Toast.LENGTH_SHORT).show()
                }) { androidx.compose.material3.Text("कॉपी") }
                androidx.compose.material3.TextButton(onClick = close) { androidx.compose.material3.Text("बंद करें") }
            }
        },
    )
}

/** Popup after the automatic check on app start finds a newer build. */
@Composable
private fun UpdatePopup(onOpenSettings: () -> Unit) {
    val info = com.dk.videoeditor.update.AppUpdater.startupPrompt ?: return
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val close = { com.dk.videoeditor.update.AppUpdater.startupPrompt = null }
    AlertDialog(
        onDismissRequest = close,
        containerColor = DkColors.Panel,
        tonalElevation = 0.dp,
        title = { Text("Update available", color = DkColors.Text, fontWeight = FontWeight.SemiBold) },
        text = { Column { UpdateDetails(info) } },
        confirmButton = {
            TextButton(onClick = {
                close()
                onOpenSettings()
                com.dk.videoeditor.update.AppUpdater.download(ctx, info)
            }) { Text("Update now", color = DkColors.Yellow, fontWeight = FontWeight.SemiBold) }
        },
        dismissButton = { TextButton(onClick = close) { Text("Later", color = DkColors.TextDim) } },
    )
}

/** Shown when media is shared to DK from WhatsApp / Gallery / Files: choose where it goes. */
@Composable
private fun ShareDialog(vm: EditorViewModel, tvm: ThumbViewModel) {
    val list = vm.pendingShare
    val n = list.size
    AlertDialog(
        onDismissRequest = { vm.pendingShare = emptyList() },
        containerColor = DkColors.Panel,
        tonalElevation = 0.dp,
        title = { Text(if (n == 1) "Edit in DK" else "Edit $n files in DK", color = DkColors.Text, fontWeight = FontWeight.SemiBold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("The file is copied into the app first, so the project keeps working even after WhatsApp / Gallery is closed.", color = DkColors.TextDim, fontSize = 12.sp)
                PrimaryButton("New video project", Modifier.fillMaxWidth()) { if (tvm.open) tvm.close(); vm.importShared(list, intoCurrent = false) }
                if (vm.inEditor && !tvm.open) OutlinedButton(onClick = { vm.importShared(list, intoCurrent = true) }, modifier = Modifier.fillMaxWidth()) {
                    Text("Add to current project", color = DkColors.Text)
                }
                if (n == 1) OutlinedButton(onClick = {
                    vm.importSharedForThumbnail(list[0]) { local, isVideo ->
                        if (vm.inEditor) vm.closeEditor()
                        if (tvm.open) tvm.close()
                        tvm.newDesign(local.toString(), videoMs = if (isVideo) 1000 else -1)
                    }
                }, modifier = Modifier.fillMaxWidth()) { Text("Make a thumbnail", color = DkColors.Text) }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = { vm.pendingShare = emptyList() }) { Text("Cancel", color = DkColors.TextDim) } },
    )
}
