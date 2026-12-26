package com.dk.videoeditor.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dk.videoeditor.ui.theme.DkColors
import com.dk.videoeditor.update.AppUpdater
import com.dk.videoeditor.update.UpdateInfo
import com.dk.videoeditor.update.UpdateState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun SettingsScreen(onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val ctx = LocalContext.current
    var auto by remember { mutableStateOf(AppUpdater.isAutoCheck(ctx)) }
    val state = AppUpdater.state

    Column(Modifier.fillMaxSize().background(DkColors.Bg).systemBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = DkColors.Text) }
            Text("Settings", color = DkColors.Text, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            SectionTitle("AI background remover")
            HdModelCard(compact = false)
            SectionTitle("Smooth playback")
            PlaybackSettings()
            SectionTitle("बैकग्राउंड में चलने दें")
            BackgroundCard()
            SectionTitle("App updates")
            Card {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.SystemUpdate, null, tint = DkColors.Yellow, modifier = Modifier.size(28.dp))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("DK Video Editor", color = DkColors.Text, fontWeight = FontWeight.SemiBold)
                        Text("Version ${AppUpdater.currentVersionName}", color = DkColors.TextDim, fontSize = 12.sp)
                    }
                }
                Spacer(Modifier.height(12.dp))
                UpdateStatus(state)
            }
            Card {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Check for updates automatically", color = DkColors.Text, fontSize = 14.sp)
                        Text("When the app opens, a popup shows if a new version is available.", color = DkColors.TextDim, fontSize = 12.sp)
                    }
                    Switch(
                        checked = auto,
                        onCheckedChange = { auto = it; AppUpdater.setAutoCheck(ctx, it) },
                        colors = SwitchDefaults.colors(checkedThumbColor = Color.Black, checkedTrackColor = DkColors.Yellow),
                    )
                }
                val last = AppUpdater.lastCheck(ctx)
                if (last > 0) Text(
                    "Last checked " + SimpleDateFormat("d MMM, HH:mm", Locale.getDefault()).format(Date(last)),
                    color = DkColors.TextDim, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp),
                )
            }
            Text("Updates come from github.com/${AppUpdater.repo} releases. Your projects stay on the phone when you update.", color = DkColors.TextDim, fontSize = 12.sp)
            Spacer(Modifier.height(20.dp))
        }
    }
}

@Composable
private fun PlaybackSettings() {
    val ctx = LocalContext.current
    var fix by remember { mutableStateOf(com.dk.videoeditor.engine.media3.PlaybackPrefs.autoFix(ctx)) }
    var opt by remember { mutableStateOf(com.dk.videoeditor.engine.media3.PlaybackPrefs.autoOptimize(ctx)) }
    Card {
        SwitchRow("Auto-fix frozen video", "If the video stops at a cut / transition or the picture freezes while the sound plays, the app restarts the video by itself (new decoder, new player, and if needed the plain video without live effects).", fix) {
            fix = it; com.dk.videoeditor.engine.media3.PlaybackPrefs.setAutoFix(ctx, it)
        }
        Spacer(Modifier.height(12.dp))
        SwitchRow("Auto-optimize clips that freeze", "Makes a light editing copy of a clip that keeps freezing, in the background. Export always uses the original quality.", opt) {
            opt = it; com.dk.videoeditor.engine.media3.PlaybackPrefs.setAutoOptimize(ctx, it)
        }
    }
}

@Composable
private fun SwitchRow(title: String, sub: String, checked: Boolean, onChange: (Boolean) -> Unit) =
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = DkColors.Text, fontSize = 14.sp)
            Text(sub, color = DkColors.TextDim, fontSize = 12.sp)
        }
        Spacer(Modifier.width(8.dp))
        Switch(checked = checked, onCheckedChange = onChange, colors = SwitchDefaults.colors(checkedThumbColor = Color.Black, checkedTrackColor = DkColors.Yellow))
    }

@Composable
private fun UpdateStatus(state: UpdateState) {
    val ctx = LocalContext.current
    when (state) {
        UpdateState.Idle -> PrimaryButton("Check for updates") { AppUpdater.check(ctx) }
        UpdateState.Checking -> Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(20.dp), color = DkColors.Yellow, strokeWidth = 2.dp)
            Spacer(Modifier.width(10.dp))
            Text("Checking for updates…", color = DkColors.Text)
        }
        UpdateState.UpToDate -> Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.CheckCircle, null, tint = Color(0xFF30D158), modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("You have the latest version", color = DkColors.Text)
            }
            Spacer(Modifier.height(10.dp))
            OutlinedButton(onClick = { AppUpdater.check(ctx) }, modifier = Modifier.fillMaxWidth()) { Text("Check again", color = DkColors.Text) }
        }
        is UpdateState.Available -> Column {
            UpdateDetails(state.info)
            Spacer(Modifier.height(10.dp))
            PrimaryButton("Download & install") { AppUpdater.download(ctx, state.info) }
        }
        is UpdateState.Downloading -> Column {
            Text("Downloading version ${state.info.versionName}… ${(state.progress * 100).toInt()}%", color = DkColors.Text)
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(progress = { state.progress }, modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(4.dp)), color = DkColors.Yellow, trackColor = DkColors.Panel3)
            TextButton(onClick = { AppUpdater.cancel() }) { Text("Cancel", color = DkColors.TextDim) }
        }
        is UpdateState.ReadyToInstall -> Column {
            Text("Version ${state.info.versionName} is downloaded. Tap Update / Install in the Android window.", color = DkColors.Text, fontSize = 14.sp)
            Spacer(Modifier.height(10.dp))
            PrimaryButton("Install now") { AppUpdater.install(ctx, state.info, state.file) }
        }
        is UpdateState.NeedsPermission -> Column {
            Text("One-time step: allow DK Video Editor to install updates. Turn on \"Allow from this source\", then come back.", color = DkColors.Text, fontSize = 14.sp)
            Spacer(Modifier.height(10.dp))
            PrimaryButton("Open permission setting") { AppUpdater.openInstallPermission(ctx) }
        }
        is UpdateState.Error -> Column {
            Row(verticalAlignment = Alignment.Top) {
                Icon(Icons.Default.ErrorOutline, null, tint = DkColors.Danger, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(state.message, color = DkColors.Text, fontSize = 13.sp)
            }
            Spacer(Modifier.height(10.dp))
            PrimaryButton("Try again") { AppUpdater.check(ctx) }
        }
    }
}

@Composable
fun UpdateDetails(info: UpdateInfo) {
    Text("New version available: ${info.versionName}", color = DkColors.Yellow, fontWeight = FontWeight.SemiBold)
    val mb = if (info.sizeBytes > 0) String.format(Locale.US, "%.1f MB", info.sizeBytes / 1_048_576.0) else ""
    val date = info.publishedAt.take(10)
    Text(listOf(mb, date).filter { it.isNotEmpty() }.joinToString(" · "), color = DkColors.TextDim, fontSize = 12.sp)
    if (info.notes.isNotEmpty()) {
        Spacer(Modifier.height(6.dp))
        Text(info.notes.take(600), color = DkColors.Text, fontSize = 13.sp)
    }
}

@Composable
private fun SectionTitle(t: String) = Text(t, color = DkColors.TextDim, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 6.dp))

@Composable
private fun Card(content: @Composable ColumnScope.() -> Unit) =
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(DkColors.Panel).padding(14.dp), content = content)

/** Lets exports and downloads keep going when the app is closed or the phone is locked. */
@Composable
private fun BackgroundCard() {
    val ctx = LocalContext.current
    val act = ctx as? android.app.Activity
    var ok by remember { mutableStateOf(com.dk.videoeditor.background.BackgroundHelper.isUnrestricted(ctx)) }
    val owner = androidx.compose.ui.platform.LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e ->
            if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) ok = com.dk.videoeditor.background.BackgroundHelper.isUnrestricted(ctx)
        }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }
    Card {
        Text(if (ok) "चालू है: वीडियो सेव और डाउनलोड बैकग्राउंड में और स्क्रीन बंद होने पर भी चलते रहेंगे" else "बैटरी पाबंदी लगी है: फ़ोन लॉक होने पर Android सेव / डाउनलोड रोक सकता है",
            color = if (ok) DkColors.Text else DkColors.Yellow, fontSize = 13.sp)
        Spacer(Modifier.height(10.dp))
        if (!ok && act != null) PrimaryButton("बैटरी पाबंदी हटाएँ", Modifier.fillMaxWidth()) { com.dk.videoeditor.background.BackgroundHelper.request(act) }
        val auto = remember { com.dk.videoeditor.background.BackgroundHelper.autostartIntent(ctx) }
        if (auto != null) TextButton(onClick = { runCatching { ctx.startActivity(auto) } }) { Text("Autostart चालू करें (Xiaomi / Vivo / Oppo…)", color = DkColors.Yellow) }
        TextButton(onClick = { runCatching { ctx.startActivity(com.dk.videoeditor.background.BackgroundHelper.appDetails(ctx)) } }) { Text("ऐप सेटिंग: बैटरी > Unrestricted चुनें", color = DkColors.TextDim) }
    }
}
