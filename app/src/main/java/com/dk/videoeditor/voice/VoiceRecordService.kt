package com.dk.videoeditor.voice

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.dk.videoeditor.MainActivity
import com.dk.videoeditor.R

/**
 * Keeps the app alive (microphone foreground service) while Voice Studio records, so the recording
 * does not stop when the screen turns off or the user switches apps. The recorder itself lives in
 * [VoiceStudioViewModel]; this service only shows the "रिकॉर्डिंग चालू है" notification.
 */
class VoiceRecordService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel(CH, "आवाज़ रिकॉर्डिंग", NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) })
        val open = PendingIntent.getActivity(this, 7, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(this, CH).setSmallIcon(R.drawable.ic_stat_dk)
            .setContentTitle("DK Voice Studio").setContentText("रिकॉर्डिंग चालू है")
            .setOngoing(true).setContentIntent(open).setOnlyAlertOnce(true).build()
        runCatching {
            if (Build.VERSION.SDK_INT >= 30) ServiceCompat.startForeground(this, ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            else startForeground(ID, n)
        }.onFailure { stopSelf() }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        runCatching { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE) }
        super.onDestroy()
    }

    companion object {
        private const val CH = "dk_voice_rec"
        private const val ID = 4711
        fun start(c: Context) { runCatching { ContextCompat.startForegroundService(c, Intent(c, VoiceRecordService::class.java)) } }
        fun stop(c: Context) { runCatching { c.stopService(Intent(c, VoiceRecordService::class.java)) } }
    }
}
