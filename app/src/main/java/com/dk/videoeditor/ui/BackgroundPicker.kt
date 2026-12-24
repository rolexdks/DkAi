package com.dk.videoeditor.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dk.videoeditor.engine.backgrounds.BackgroundLibrary
import com.dk.videoeditor.engine.backgrounds.BgFile
import com.dk.videoeditor.ui.theme.DkColors
import kotlinx.coroutines.launch

/**
 * Background chooser used by the video editor (behind a cut-out) and the thumbnail maker:
 * upload from gallery, colours made on the phone, and 90+ downloadable backgrounds.
 */
@Composable
fun BackgroundPicker(onGallery: () -> Unit, onPick: (BgFile) -> Unit, onRemove: (() -> Unit)? = null, gridHeight: Int = 210) {
    val ctx = LocalContext.current
    LaunchedEffect(Unit) { BackgroundLibrary.init(ctx) }
    val all by BackgroundLibrary.list.collectAsState()
    val cats by BackgroundLibrary.categories.collectAsState()
    val downloading by BackgroundLibrary.downloading.collectAsState()
    var cat by remember { mutableStateOf("All") }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    Column {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).background(DkColors.Yellow).clickable(onClick = onGallery).padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Default.PhotoLibrary, null, tint = Color.Black, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("गैलरी से अपना बैकग्राउंड", color = Color.Black, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, maxLines = 1)
            }
            if (onRemove != null) TextButton(onClick = onRemove) { Text("हटाएँ", color = DkColors.Danger, fontSize = 13.sp) }
        }
        Spacer(Modifier.height(6.dp))
        ChipRow {
            Chip("सभी", cat == "All") { cat = "All" }
            Chip(BackgroundLibrary.categoryHindi["Colours"] ?: "Colours", cat == "Colours") { cat = "Colours" }
            cats.forEach { c -> Chip(BackgroundLibrary.categoryHindi[c] ?: c, cat == c) { cat = c } }
        }
        Text(
            error ?: "टैप करते ही इंटरनेट से डाउनलोड होकर लग जाएगा (एक बार डाउनलोड के बाद बिना इंटरनेट भी चलेगा)",
            color = if (error != null) DkColors.Danger else DkColors.TextDim, fontSize = 11.sp, modifier = Modifier.padding(vertical = 4.dp),
        )
        val showColours = cat == "All" || cat == "Colours"
        val items = remember(cat, all) { if (cat == "All") all else if (cat == "Colours") emptyList() else all.filter { it.cat == cat } }
        LazyVerticalGrid(GridCells.Fixed(5), Modifier.fillMaxWidth().height(gridHeight.dp)) {
            if (showColours) items(BackgroundLibrary.colours, key = { "c_" + it.first }) { (name, top, bottom) ->
                Box(
                    Modifier.padding(3.dp).aspectRatio(9f / 16f).clip(RoundedCornerShape(8.dp))
                        .background(Brush.verticalGradient(listOf(Color(top), Color(bottom))))
                        .border(1.dp, DkColors.Panel3, RoundedCornerShape(8.dp))
                        .clickable { scope.launch { onPick(BackgroundLibrary.colour(ctx, top, bottom)) } },
                    contentAlignment = Alignment.BottomCenter,
                ) { Text(name, color = if ((top ushr 8 and 0xFF) > 200) Color.Black else Color.White, fontSize = 8.sp, maxLines = 1, modifier = Modifier.padding(2.dp)) }
            }
            items(items, key = { it.id }) { b ->
                var bmp by remember(b.id) { mutableStateOf<android.graphics.Bitmap?>(null) }
                LaunchedEffect(b.id) { bmp = BackgroundLibrary.preview(b.id) }
                Box(
                    Modifier.padding(3.dp).aspectRatio(9f / 16f).clip(RoundedCornerShape(8.dp)).background(DkColors.Panel2)
                        .clickable {
                            scope.launch {
                                val f = BackgroundLibrary.file(b.id)
                                if (f == null) error = "डाउनलोड नहीं हुआ। इंटरनेट चेक करें।" else { error = null; onPick(f) }
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    val im = bmp
                    if (im != null) Image(im.asImageBitmap(), b.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    else Icon(Icons.Default.Download, null, tint = DkColors.TextDim, modifier = Modifier.size(16.dp))
                    if (downloading == b.id) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = DkColors.Yellow)
                }
            }
        }
    }
}
