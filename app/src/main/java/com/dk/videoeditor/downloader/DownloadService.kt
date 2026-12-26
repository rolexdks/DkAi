package com.dk.videoeditor.downloader

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.dk.videoeditor.MainActivity
import com.dk.videoeditor.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Keeps downloads running in the background: when the app is closed, swiped away from Recents,
 * or the phone is locked. Foreground service + notification, CPU wake lock and Wi-Fi lock.
 * START_STICKY: if the system kills it anyway, it restarts and the queue continues.
 */
class DownloadService : Service() {
    private var wake: PowerManager.WakeLock? = null
    private var wifi: WifiManager.WifiLock? = null
    private var watch: Job? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        channels(this)
        val n = progress(this, null, 0)
        try {
            if (Build.VERSION.SDK_INT >= 29) ServiceCompat.startForeground(this, ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            else startForeground(ID, n)
        } catch (e: Exception) {
            // Android 12+ may refuse a foreground start from the background (e.g. sticky restart without
            // battery exemption). Tell the user one tap continues the downloads.
            resumeHint(this)
            stopSelf(); return
        }
        wake = (getSystemService(POWER_SERVICE) as PowerManager).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "DK:download").apply {
            setReferenceCounted(false); acquire(6 * 60 * 60 * 1000L)
        }
        @Suppress("DEPRECATION")
        wifi = runCatching {
            (applicationContext.getSystemService(WIFI_SERVICE) as WifiManager)
                .createWifiLock(if (Build.VERSION.SDK_INT >= 29) WifiManager.WIFI_MODE_FULL_HIGH_PERF else WifiManager.WIFI_MODE_FULL_HIGH_PERF, "DK:download")
                .apply { setReferenceCounted(false); acquire() }
        }.getOrNull()
        var lastPct = -2
        var lastId: String? = null
        watch = scope.launch {
            Downloads.jobs.collectLatest { list ->
                val cur = list.lastOrNull { it.state == DlJob.State.RUNNING } ?: list.lastOrNull { it.state == DlJob.State.QUEUED }
                val queued = list.count { it.active }
                val pct = ((cur?.progress ?: 0f) * 100).toInt()
                if (pct != lastPct || cur?.id != lastId) {
                    lastPct = pct; lastId = cur?.id
                    runCatching { nm(this@DownloadService).notify(ID, progress(this@DownloadService, cur, queued)) }
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_CANCEL -> intent.getStringExtra("id")?.let { Downloads.cancel(this, it) }
        }
        Downloads.runQueue(this) { scope.launch { stopForegroundCompat(); stopSelf() } }
        return START_STICKY
    }

    // swiping the app away from Recents does not stop downloads
    override fun onTaskRemoved(rootIntent: Intent?) {}

    private fun stopForegroundCompat() {
        runCatching { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE) }
    }

    override fun onDestroy() {
        watch?.cancel()
        runCatching { wake?.release() }
        runCatching { wifi?.release() }
        super.onDestroy()
    }

    companion object {
        private const val CH = "dk_download"
        private const val CH_DONE = "dk_download_done"
        private const val ID = 4201
        const val ACTION_CANCEL = "com.dk.videoeditor.CANCEL_DOWNLOAD"
        const val ACTION_OPEN_DOWNLOADS = "com.dk.videoeditor.OPEN_DOWNLOADS"

        private fun nm(c: Context) = c.getSystemService(NOTIFICATION_SERVICE) as NotificationManager

        fun channels(c: Context) {
            if (Build.VERSION.SDK_INT < 26) return
            nm(c).createNotificationChannel(NotificationChannel(CH, "वीडियो डाउनलोड", NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) })
            nm(c).createNotificationChannel(NotificationChannel(CH_DONE, "डाउनलोड पूरा हुआ", NotificationManager.IMPORTANCE_DEFAULT))
        }

        private fun openDownloads(c: Context) = PendingIntent.getActivity(
            c, 10, Intent(c, MainActivity::class.java).setAction(ACTION_OPEN_DOWNLOADS).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        private fun progress(c: Context, j: DlJob?, queued: Int): Notification {
            val b = NotificationCompat.Builder(c, CH)
                .setSmallIcon(R.drawable.ic_stat_dk)
                .setOngoing(true).setOnlyAlertOnce(true).setSilent(true)
                .setContentIntent(openDownloads(c))
            if (j == null) return b.setContentTitle("DK डाउनलोडर").setContentText("तैयारी…").setProgress(0, 0, true).build()
            val pct = (j.progress * 100).toInt()
            val more = if (queued > 1) " · ${queued - 1} और लाइन में" else ""
            val cancel = PendingIntent.getService(
                c, j.id.hashCode(), Intent(c, DownloadService::class.java).setAction(ACTION_CANCEL).putExtra("id", j.id),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            return b.setContentTitle("डाउनलोड $pct% · ${j.choice.label.substringBefore(" ·")}")
                .setContentText(j.title)
                .setStyle(NotificationCompat.BigTextStyle().bigText("${j.title}\n${j.status}$more\nऐप बंद करें या फ़ोन लॉक करें, डाउनलोड चलता रहेगा।"))
                .setProgress(100, pct, j.progress <= 0f && j.state == DlJob.State.RUNNING)
                .addAction(0, "रोकें", cancel)
                .build()
        }

        fun notifyDone(c: Context, j: DlJob) {
            channels(c)
            val b = NotificationCompat.Builder(c, CH_DONE).setSmallIcon(R.drawable.ic_stat_dk).setAutoCancel(true)
            if (j.state == DlJob.State.DONE && j.outUri != null) {
                val uri = Uri.parse(j.outUri)
                val mime = if (j.choice.audioOnly) "audio/*" else "video/*"
                val view = PendingIntent.getActivity(
                    c, j.id.hashCode(), Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
                    PendingIntent.FLAG_IMMUTABLE,
                )
                b.setContentTitle("डाउनलोड हो गया ✓ ${j.choice.label.substringBefore(" ·")}")
                    .setContentText(j.title)
                    .setContentIntent(view)
                if (!j.choice.audioOnly) {
                    val edit = PendingIntent.getActivity(
                        c, j.id.hashCode() + 1, Intent(c, MainActivity::class.java).setAction(Intent.ACTION_SEND)
                            .setType("video/*").putExtra(Intent.EXTRA_STREAM, uri)
                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
                        PendingIntent.FLAG_IMMUTABLE,
                    )
                    b.addAction(0, "DK में एडिट करें", edit)
                }
            } else {
                b.setContentTitle("डाउनलोड नहीं हुआ").setContentText(j.error ?: j.title).setContentIntent(openDownloads(c))
            }
            runCatching { nm(c).notify(j.id.hashCode(), b.build()) }
        }

        /** Shown when Android did not allow restarting in the background. */
        fun resumeHint(c: Context) {
            channels(c)
            val n = NotificationCompat.Builder(c, CH_DONE).setSmallIcon(R.drawable.ic_stat_dk).setAutoCancel(true)
                .setContentTitle("डाउनलोड रुका हुआ है")
                .setContentText("जारी रखने के लिए टैप करें")
                .setContentIntent(openDownloads(c)).build()
            runCatching { nm(c).notify(ID + 1, n) }
        }
    }
}
