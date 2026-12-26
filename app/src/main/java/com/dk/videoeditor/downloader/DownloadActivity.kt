package com.dk.videoeditor.downloader

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.dk.videoeditor.background.BackgroundHelper
import com.dk.videoeditor.ui.theme.DkTheme

/**
 * Opens as a popup over Instagram / YouTube / Facebook when a link is shared to DK
 * (Share > DK Video Editor). Shows the qualities, starts the download in the background and closes.
 */
class DownloadActivity : ComponentActivity() {
    private var url by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        url = linkOf(intent)
        if (url == null) {
            Toast.makeText(this, "इसमें कोई वीडियो लिंक नहीं मिला", Toast.LENGTH_LONG).show()
            finish(); return
        }
        Downloads.load(this)
        setContent {
            DkTheme {
                val u = url ?: return@DkTheme
                Box(
                    Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f))
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { finish() },
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    DownloadPicker(
                        url = u,
                        onClose = { finish() },
                        onStarted = { started(it) },
                        modifier = Modifier.fillMaxWidth().navigationBarsPadding()
                            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        linkOf(intent)?.let { url = it }
    }

    private fun started(j: DlJob) {
        Toast.makeText(this, "डाउनलोड शुरू: ${j.choice.label.substringBefore(" ·")} · नोटिफ़िकेशन में प्रोग्रेस दिखेगी", Toast.LENGTH_LONG).show()
        // first time: ask Android to let DK run in the background (so it is not stopped when locked)
        if (BackgroundHelper.askOnce(this, REQ_BATTERY)) return
        finish()
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_BATTERY) finish()
    }

    companion object {
        private const val REQ_BATTERY = 71

        fun linkOf(i: Intent?): String? {
            i ?: return null
            val texts = listOfNotNull(
                i.getStringExtra(Intent.EXTRA_TEXT), i.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString(),
                i.dataString, i.getStringExtra(Intent.EXTRA_SUBJECT),
            ) + (0 until (i.clipData?.itemCount ?: 0)).mapNotNull { i.clipData?.getItemAt(it)?.text?.toString() }
            return texts.firstNotNullOfOrNull { MediaParser.findUrl(it) }
        }
    }
}
