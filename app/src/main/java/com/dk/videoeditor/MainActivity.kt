package com.dk.videoeditor

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import com.dk.videoeditor.editor.EditorViewModel
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import com.dk.videoeditor.ui.DkApp
import com.dk.videoeditor.ui.DownloaderNav
import com.dk.videoeditor.ui.clipboardLink
import com.dk.videoeditor.ui.theme.DkTheme

class MainActivity : ComponentActivity() {
    private val vm: EditorViewModel by viewModels()
    private val tvm: com.dk.videoeditor.thumb.ThumbViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { DkTheme { DkApp(vm, tvm) } }
        if (savedInstanceState == null) handleShare(intent)
        com.dk.videoeditor.update.AppUpdater.checkOnStart(this)
        com.dk.videoeditor.engine.cutout.HdSegmenter.init(this)
        com.dk.videoeditor.engine.face.FaceLandmarker.init(this)
        com.dk.videoeditor.engine.render.FontLibrary.init(this)
        askNotifications()
        // an export / download that Android stopped (or a phone restart) continues now
        com.dk.videoeditor.background.BackgroundHelper.resumePending(this, fromBoot = false)
        // first save: ask once to let DK run in the background (so a locked phone does not stop it)
        lifecycleScope.launch {
            com.dk.videoeditor.engine.export.BackgroundExport.state
                .map { it is com.dk.videoeditor.engine.export.BackgroundExport.State.Running }
                .distinctUntilChanged()
                .collect { if (it) com.dk.videoeditor.background.BackgroundHelper.askOnce(this@MainActivity) }
        }
    }

    /** A video link copied in another app: offer to download it when DK opens. */
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus || vm.inEditor || DownloaderNav.link != null) return
        val link = clipboardLink(this) ?: return
        val prefs = getSharedPreferences("dk_dl", MODE_PRIVATE)
        if (prefs.getString("last_clip", null) == link) return
        prefs.edit().putString("last_clip", link).apply()
        if (com.dk.videoeditor.downloader.MediaParser.isVideoSite(link)) DownloaderNav.link = link
    }

    /** Android 13+: the export progress / "video saved" notification needs this permission (asked once). */
    private fun askNotifications() {
        if (Build.VERSION.SDK_INT < 33) return
        val prefs = getSharedPreferences("dk_perm", MODE_PRIVATE)
        if (prefs.getBoolean("asked_notif", false)) return
        if (checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED) return
        prefs.edit().putBoolean("asked_notif", true).apply()
        requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 41)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleShare(intent)
    }

    /** Media shared to the app (Share / Open with / Edit with). */
    private fun handleShare(i: Intent?) {
        i ?: return
        if (i.action == com.dk.videoeditor.downloader.DownloadService.ACTION_OPEN_DOWNLOADS) {
            DownloaderNav.open = true; setIntent(Intent(Intent.ACTION_MAIN)); return
        }
        // a link (not a file) shared here: open the format picker
        if (i.action == Intent.ACTION_SEND && i.type?.startsWith("text/") == true) {
            com.dk.videoeditor.downloader.DownloadActivity.linkOf(i)?.let { DownloaderNav.link = it; DownloaderNav.open = true }
            setIntent(Intent(Intent.ACTION_MAIN)); return
        }
        val uris = LinkedHashSet<Uri>()
        @Suppress("DEPRECATION")
        when (i.action) {
            Intent.ACTION_SEND -> {
                (if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java) else i.getParcelableExtra(Intent.EXTRA_STREAM) as? Uri)?.let { uris += it }
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                (if (Build.VERSION.SDK_INT >= 33) i.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java) else i.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM))?.let { uris += it }
            }
            Intent.ACTION_VIEW, Intent.ACTION_EDIT -> i.data?.let { uris += it }
            else -> return
        }
        i.clipData?.let { cd -> for (k in 0 until cd.itemCount) cd.getItemAt(k).uri?.let { uris += it } }
        if (uris.isEmpty()) return
        // one video shared from another app (DiskWala, WhatsApp, Telegram…): watch / save / edit
        val one = uris.singleOrNull()
        if (i.action == Intent.ACTION_SEND && one != null &&
            ((i.type ?: "").startsWith("video/") || contentResolver.getType(one)?.startsWith("video/") == true)) {
            com.dk.videoeditor.downloader.SharedVideo.pending = one
            setIntent(Intent(Intent.ACTION_MAIN)); return
        }
        vm.pendingShare = uris.toList()
        // consume, so rotating the screen does not import the same files again
        setIntent(Intent(Intent.ACTION_MAIN))
    }

    override fun onResume() {
        super.onResume()
        com.dk.videoeditor.update.AppUpdater.onResume(this)
    }

    override fun onPause() {
        super.onPause()
        vm.preview.pause()
        vm.saveNow()
        if (tvm.open) tvm.saveNow()
    }
}
