package com.dk.videoeditor.engine.export

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.dk.videoeditor.MainActivity
import com.dk.videoeditor.R
import com.dk.videoeditor.engine.media3.ExportEngine
import com.dk.videoeditor.engine.render.FontLibrary
import com.dk.videoeditor.model.Project
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Export that keeps running when you leave the app, switch apps or lock the phone:
 * the work runs in an app-wide scope (not tied to the screen), a foreground service with a
 * progress notification keeps the process alive and a wake lock keeps the CPU awake.
 */
object BackgroundExport {
    sealed class State {
        object Idle : State()
        data class Running(val progress: Float, val label: String) : State()
        data class Done(val uri: Uri, val real: String?, val downscaled: Boolean, val w: Int, val h: Int) : State()
        object Cancelled : State()
        data class Failed(val message: String) : State()
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state
    private var engine: ExportEngine? = null
    private var job: Job? = null

    val running get() = job?.isActive == true

    fun start(context: Context, project: Project) {
        if (running) return
        val app = context.applicationContext
        val e = ExportEngine(app)
        engine = e
        _state.value = State.Running(0f, "तैयारी…")
        runCatching { ContextCompat.startForegroundService(app, Intent(app, ExportService::class.java)) }
        job = scope.launch {
            try {
                // fonts used by the texts: download them first so the video gets the real fonts
                withTimeoutOrNull(20_000) { FontLibrary.downloadAll(project.texts.map { it.style.fontId }.distinct()) }
                val uri = e.export(project) { p, label -> scope.launch { _state.value = State.Running(p, hindi(label)) } }
                val (w, h) = project.settings.outputSize()
                _state.value = State.Done(uri, e.lastResult, e.lastDownscaled, w, h)
            } catch (ex: ExportEngine.ExportCancelled) {
                _state.value = State.Cancelled
            } catch (ex: kotlinx.coroutines.CancellationException) {
                _state.value = State.Cancelled
            } catch (ex: Throwable) {
                _state.value = State.Failed(ex.message ?: ex.javaClass.simpleName)
            } finally {
                engine = null
                ExportService.finish(app, _state.value)
            }
        }
    }

    fun cancel() { engine?.cancel() ?: job?.cancel() }

    /** The screen showed the result. */
    fun consume() { if (!running) _state.value = State.Idle }

    private fun hindi(label: String) = when {
        label.startsWith("Mixing") -> "ऑडियो मिक्स हो रहा है…"
        label.startsWith("Rendering") -> "वीडियो रेंडर हो रहा है…"
        label.startsWith("Saving") -> "गैलरी में सेव हो रहा है…"
        label.startsWith("Saved") -> "सेव हो गया"
        else -> label
    }
}

class ExportService : Service() {
    private var wake: PowerManager.WakeLock? = null
    private var watch: Job? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        channel(this)
        val n = progressNotification(this, 0f, "वीडियो एक्सपोर्ट शुरू हो रहा है…")
        if (Build.VERSION.SDK_INT >= 29) ServiceCompat.startForeground(this, ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        else startForeground(ID, n)
        wake = (getSystemService(POWER_SERVICE) as PowerManager).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "DK:export").apply {
            setReferenceCounted(false); acquire(3 * 60 * 60 * 1000L)
        }
        var last = -1
        watch = scope.launch {
            BackgroundExport.state.collect { s ->
                if (s is BackgroundExport.State.Running) {
                    val pct = (s.progress * 100).toInt()
                    if (pct != last) { last = pct; nm(this@ExportService).notify(ID, progressNotification(this@ExportService, s.progress, s.label)) }
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_CANCEL) BackgroundExport.cancel()
        if (!BackgroundExport.running && intent?.action != null) stopSelf()
        return START_NOT_STICKY
    }

    // Swiping the app away from Recents does NOT stop the export.
    override fun onTaskRemoved(rootIntent: Intent?) {}

    override fun onDestroy() {
        watch?.cancel()
        runCatching { wake?.release() }
        super.onDestroy()
    }

    companion object {
        private const val CH = "dk_export"
        private const val CH_DONE = "dk_export_done"
        private const val ID = 4101
        private const val ID_DONE = 4102
        const val ACTION_CANCEL = "com.dk.videoeditor.CANCEL_EXPORT"

        private fun nm(c: Context) = c.getSystemService(NOTIFICATION_SERVICE) as NotificationManager

        private fun channel(c: Context) {
            if (Build.VERSION.SDK_INT < 26) return
            nm(c).createNotificationChannel(NotificationChannel(CH, "वीडियो एक्सपोर्ट", NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) })
            nm(c).createNotificationChannel(NotificationChannel(CH_DONE, "एक्सपोर्ट पूरा हुआ", NotificationManager.IMPORTANCE_DEFAULT))
        }

        private fun openApp(c: Context) = PendingIntent.getActivity(
            c, 0, Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        private fun progressNotification(c: Context, p: Float, label: String): Notification {
            val cancel = PendingIntent.getService(c, 1, Intent(c, ExportService::class.java).setAction(ACTION_CANCEL), PendingIntent.FLAG_IMMUTABLE)
            return NotificationCompat.Builder(c, CH)
                .setSmallIcon(R.drawable.ic_stat_dk)
                .setContentTitle("DK: वीडियो सेव हो रहा है ${(p * 100).toInt()}%")
                .setContentText("$label  ऐप बंद करें या फ़ोन लॉक करें, एक्सपोर्ट चलता रहेगा।")
                .setProgress(100, (p * 100).toInt(), false)
                .setOngoing(true).setOnlyAlertOnce(true).setSilent(true)
                .setContentIntent(openApp(c))
                .addAction(0, "रोकें", cancel)
                .build()
        }

        /** Shows the result notification and stops the service. */
        fun finish(c: Context, s: BackgroundExport.State) {
            channel(c)
            val b = NotificationCompat.Builder(c, CH_DONE).setSmallIcon(R.drawable.ic_stat_dk).setAutoCancel(true)
            when (s) {
                is BackgroundExport.State.Done -> {
                    val view = PendingIntent.getActivity(
                        c, 2, Intent(Intent.ACTION_VIEW).setDataAndType(s.uri, "video/mp4").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
                        PendingIntent.FLAG_IMMUTABLE,
                    )
                    b.setContentTitle("वीडियो सेव हो गया ✓").setContentText("${s.real ?: "${s.w}×${s.h}"} · Movies/DK Video Editor · देखने के लिए टैप करें").setContentIntent(view)
                }
                is BackgroundExport.State.Failed -> b.setContentTitle("एक्सपोर्ट नहीं हुआ").setContentText(s.message).setContentIntent(openApp(c))
                else -> null
            }?.let { runCatching { nm(c).notify(ID_DONE, it.build()) } }
            c.stopService(Intent(c, ExportService::class.java))
        }
    }
}
