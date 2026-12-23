package com.dk.videoeditor.data

import android.app.ActivityManager
import android.content.Context
import android.os.Build

/**
 * Detects how powerful the phone is and tunes the editor so it stays smooth:
 * preview resolution, cache sizes, thumbnail density and analysis parallelism.
 */
data class DeviceProfile(
    val tier: Tier,
    val previewShortEdge: Int,
    val frameCacheBytes: Int,
    val thumbsPerSecond: Float,
    val thumbHeightPx: Int,
    val maxExport: com.dk.videoeditor.model.Resolution,
) {
    enum class Tier { LOW, MID, HIGH }

    companion object {
        fun detect(context: Context): DeviceProfile {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val mi = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
            val ramGb = mi.totalMem / (1024.0 * 1024 * 1024)
            val cores = Runtime.getRuntime().availableProcessors()
            val heapMb = am.memoryClass
            val tier = when {
                am.isLowRamDevice || ramGb < 3.5 || cores <= 4 -> Tier.LOW
                ramGb < 7 || Build.VERSION.SDK_INT < 29 -> Tier.MID
                else -> Tier.HIGH
            }
            return when (tier) {
                Tier.LOW -> DeviceProfile(tier, 480, minOf(24, heapMb / 6) * 1024 * 1024, 0.5f, 56, com.dk.videoeditor.model.Resolution.FHD)
                Tier.MID -> DeviceProfile(tier, 720, minOf(48, heapMb / 5) * 1024 * 1024, 1f, 64, com.dk.videoeditor.model.Resolution.K2)
                Tier.HIGH -> DeviceProfile(tier, 1080, minOf(96, heapMb / 4) * 1024 * 1024, 1f, 72, com.dk.videoeditor.model.Resolution.K4)
            }
        }
    }
}
