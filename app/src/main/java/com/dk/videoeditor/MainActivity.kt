package com.dk.videoeditor

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import com.dk.videoeditor.editor.EditorViewModel
import com.dk.videoeditor.ui.DkApp
import com.dk.videoeditor.ui.theme.DkTheme

class MainActivity : ComponentActivity() {
    private val vm: EditorViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { DkTheme { DkApp(vm) } }
    }

    override fun onPause() {
        super.onPause()
        vm.preview.pause()
        vm.saveNow()
    }
}
