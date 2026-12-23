package com.dk.videoeditor.ui

import androidx.compose.runtime.Composable
import com.dk.videoeditor.editor.EditorViewModel

@Composable
fun DkApp(vm: EditorViewModel) {
    if (vm.inEditor) EditorScreen(vm) else HomeScreen(vm)
}
