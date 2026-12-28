package com.dk.videoeditor.ui

import androidx.compose.foundation.layout.*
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
