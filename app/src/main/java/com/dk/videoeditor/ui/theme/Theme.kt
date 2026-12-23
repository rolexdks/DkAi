package com.dk.videoeditor.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object DkColors {
    val Bg = Color(0xFF000000)
    val Panel = Color(0xFF141416)
    val Panel2 = Color(0xFF1F1F23)
    val Panel3 = Color(0xFF2A2A30)
    val Text = Color(0xFFFFFFFF)
    val TextDim = Color(0xFF9A9AA2)
    val Yellow = Color(0xFFFFD60A)
    val Adjust = Color(0xFFD95B16)
    val Effect = Color(0xFF6D3FD9)
    val Audio = Color(0xFF9C27B0)
    val Magenta = Color(0xFFE91E8C)
    val TextTrack = Color(0xFF2E7D32)
    val Overlay = Color(0xFF1565C0)
    val Caption = Color(0xFF00838F)
    val Danger = Color(0xFFFF453A)
}

private val scheme = darkColorScheme(
    primary = DkColors.Yellow,
    onPrimary = Color.Black,
    secondary = DkColors.Yellow,
    background = DkColors.Bg,
    surface = DkColors.Panel,
    onSurface = DkColors.Text,
    onBackground = DkColors.Text,
    surfaceVariant = DkColors.Panel2,
)

@Composable
fun DkTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = scheme, content = content)
}
