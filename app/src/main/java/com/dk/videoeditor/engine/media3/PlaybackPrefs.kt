package com.dk.videoeditor.engine.media3

import android.content.Context

/** Settings → Smooth playback. */
object PlaybackPrefs {
    private const val P = "dk_prefs"
    /** When the video freezes: restart the decoder, rebuild the player, pause live effects, optimize the clip. */
    fun autoFix(ctx: Context) = ctx.getSharedPreferences(P, 0).getBoolean("playback_autofix", true)
    fun setAutoFix(ctx: Context, v: Boolean) = ctx.getSharedPreferences(P, 0).edit().putBoolean("playback_autofix", v).apply()
    /** Automatically make the light editing copy of a clip that keeps freezing. */
    fun autoOptimize(ctx: Context) = ctx.getSharedPreferences(P, 0).getBoolean("playback_autooptimize", true)
    fun setAutoOptimize(ctx: Context, v: Boolean) = ctx.getSharedPreferences(P, 0).edit().putBoolean("playback_autooptimize", v).apply()
    /** Pre-warm a second video decoder for the next clip (seamless cuts). Off only for phones where it misbehaves. */
    fun prewarm(ctx: Context) = ctx.getSharedPreferences(P, 0).getBoolean("playback_prewarm", true)
    fun setPrewarm(ctx: Context, v: Boolean) = ctx.getSharedPreferences(P, 0).edit().putBoolean("playback_prewarm", v).apply()
}
