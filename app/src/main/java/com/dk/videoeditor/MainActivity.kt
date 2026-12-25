package com.dk.videoeditor

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import com.dk.videoeditor.editor.EditorViewModel
import com.dk.videoeditor.ui.DkApp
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
