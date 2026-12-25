package com.dk.videoeditor.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dk.videoeditor.engine.cutout.HdSegmenter
import com.dk.videoeditor.ui.theme.DkColors

/**
 * Download / status card for the HD background-removal model.
 * [compact] = hide the card once the model is ready (used inside tool panels).
 */
@Composable
fun HdModelCard(modifier: Modifier = Modifier, compact: Boolean = true) {
    val ctx = LocalContext.current
    val st = HdSegmenter.state
    if (compact && st == HdSegmenter.State.Ready) return
    val mb = HdSegmenter.SIZE_BYTES / 1_048_576
    val need = HdSegmenter.downloadMb(ctx)
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(DkColors.Panel2).padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(if (st == HdSegmenter.State.Ready) Icons.Default.CheckCircle else Icons.Default.AutoAwesome, null,
                tint = if (st == HdSegmenter.State.Ready) Color(0xFF30D158) else DkColors.Yellow, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text("HD बैकग्राउंड हटाएँ", color = DkColors.Text, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                Text(
                    when (st) {
                        HdSegmenter.State.Ready -> "इंस्टॉल है · ${HdSegmenter.MODEL_NAME} · बिना इंटरनेट चलता है"
                        is HdSegmenter.State.Downloading -> "डाउनलोड हो रहा है… ${(st.progress * 100).toInt()}% ($need MB में से)"
                        is HdSegmenter.State.Error -> st.message
                        HdSegmenter.State.NotDownloaded -> "साफ़ किनारे, बाल और चीज़ें भी सही कटेंगी। एक बार डाउनलोड ($need MB: मॉडल + इंजन), फिर बिना इंटरनेट चलेगा।"
                    },
                    color = if (st is HdSegmenter.State.Error) DkColors.Danger else DkColors.TextDim, fontSize = 12.sp,
                )
            }
        }
        when (st) {
            is HdSegmenter.State.Downloading -> {
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(progress = { st.progress }, modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(4.dp)), color = DkColors.Yellow, trackColor = DkColors.Panel3)
                TextButton(onClick = { HdSegmenter.cancel(ctx) }) { Text("रोकें", color = DkColors.TextDim) }
            }
            HdSegmenter.State.Ready -> TextButton(onClick = { HdSegmenter.delete(ctx) }) { Text("मॉडल हटाएँ ($mb MB खाली करें)", color = DkColors.Danger, fontSize = 13.sp) }
            else -> {
                Spacer(Modifier.height(8.dp))
                PrimaryButton(if (st is HdSegmenter.State.Error) "फिर कोशिश करें" else "HD मॉडल डाउनलोड करें ($need MB)") { HdSegmenter.download(ctx) }
            }
        }
    }
}
