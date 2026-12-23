package com.dk.videoeditor.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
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
    when {
        tvm.open -> ThumbScreen(tvm)
        vm.inEditor -> EditorScreen(vm)
        else -> HomeScreen(vm, tvm)
    }
    if (vm.pendingShare.isNotEmpty()) ShareDialog(vm, tvm)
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
