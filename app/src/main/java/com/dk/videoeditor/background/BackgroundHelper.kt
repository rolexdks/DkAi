package com.dk.videoeditor.background

import android.annotation.SuppressLint
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import com.dk.videoeditor.downloader.Downloads
import com.dk.videoeditor.engine.export.BackgroundExport

/**
 * Helps long work (export / downloads) survive in the background.
 * Many phones (Xiaomi, Vivo, Oppo, Realme, Samsung…) stop apps a few minutes after the screen is
 * locked unless "battery optimisation" is turned off for the app, and some also need "Autostart".
 */
object BackgroundHelper {
    fun isUnrestricted(c: Context): Boolean {
        val pm = c.getSystemService(Context.POWER_SERVICE) as PowerManager
        return pm.isIgnoringBatteryOptimizations(c.packageName)
    }

    /** System popup "Allow DK to always run in the background?". */
    @SuppressLint("BatteryLife")
    fun request(a: Activity, requestCode: Int = 0): Boolean {
        if (isUnrestricted(a)) return false
        return runCatching {
            @Suppress("DEPRECATION")
            a.startActivityForResult(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + a.packageName)), requestCode)
            true
        }.getOrElse {
            runCatching { a.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }.isSuccess
        }
    }

    /** Asks once (and again later if the app was stopped in the background). Returns true if the popup opened. */
    fun askOnce(a: Activity, requestCode: Int = 0): Boolean {
        if (isUnrestricted(a)) return false
        val p = a.getSharedPreferences("dk_perm", Context.MODE_PRIVATE)
        val killed = p.getBoolean("was_killed", false)
        if (p.getBoolean("asked_battery", false) && !killed) return false
        p.edit().putBoolean("asked_battery", true).putBoolean("was_killed", false).apply()
        return request(a, requestCode)
    }

    /** Remember that Android stopped our work, so we ask for background permission again. */
    fun markKilled(c: Context) {
        c.getSharedPreferences("dk_perm", Context.MODE_PRIVATE).edit().putBoolean("was_killed", true).apply()
    }

    val maker: String get() = Build.MANUFACTURER.lowercase()

    /** OEM "Autostart" / "background activity" screen, when the phone has one. */
    fun autostartIntent(c: Context): Intent? {
        val list = listOf(
            "com.miui.securitycenter" to "com.miui.permcenter.autostart.AutoStartManagementActivity",
            "com.coloros.safecenter" to "com.coloros.safecenter.permission.startup.StartupAppListActivity",
            "com.coloros.safecenter" to "com.coloros.safecenter.startupapp.StartupAppListActivity",
            "com.oplus.safecenter" to "com.oplus.safecenter.permission.startup.StartupAppListActivity",
            "com.oppo.safe" to "com.oppo.safe.permission.startup.StartupAppListActivity",
            "com.vivo.permissionmanager" to "com.vivo.permissionmanager.activity.BgStartUpManagerActivity",
            "com.iqoo.secure" to "com.iqoo.secure.ui.phoneoptimize.BgStartUpManager",
            "com.huawei.systemmanager" to "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity",
            "com.letv.android.letvsafe" to "com.letv.android.letvsafe.AutobootManageActivity",
            "com.asus.mobilemanager" to "com.asus.mobilemanager.autostart.AutoStartActivity",
            "com.transsion.phonemaster" to "com.cyin.himgr.autostart.AutoStartActivity",
        )
        for ((pkg, cls) in list) {
            val i = Intent().setComponent(ComponentName(pkg, cls)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (i.resolveActivity(c.packageManager) != null) return i
        }
        return null
    }

    fun appDetails(c: Context) = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + c.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** Called on app start, after a phone restart and after an app update: continue unfinished work. */
    fun resumePending(c: Context, fromBoot: Boolean) {
        val app = c.applicationContext
        if (Downloads.hasPending(app)) Downloads.startService(app)
        if (BackgroundExport.hasPendingJob(app) && !BackgroundExport.running) BackgroundExport.resume(app, fromBoot)
    }
}

/** After the phone restarts (or DK is updated), unfinished exports and downloads continue by themselves. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED,
            "android.intent.action.QUICKBOOT_POWERON", "com.htc.intent.action.QUICKBOOT_POWERON" -> {
                runCatching { BackgroundHelper.resumePending(context, fromBoot = true) }
            }
        }
    }
}
