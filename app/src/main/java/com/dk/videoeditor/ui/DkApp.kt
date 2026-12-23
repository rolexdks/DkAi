package com.dk.videoeditor.ui

import androidx.compose.runtime.Composable
import com.dk.videoeditor.editor.EditorViewModel
import com.dk.videoeditor.thumb.ThumbViewModel
import com.dk.videoeditor.ui.thumb.ThumbScreen

@Composable
fun DkApp(vm: EditorViewModel, tvm: ThumbViewModel) {
    when {
        tvm.open -> ThumbScreen(tvm)
        vm.inEditor -> EditorScreen(vm)
        else -> HomeScreen(vm, tvm)
    }
}
