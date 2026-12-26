package com.dk.videoeditor.downloader

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** What to play: a downloaded file, or a stream (video + optional separate audio) from the site. */
@Serializable
data class PlayItem(
    val title: String,
    val video: String,
    val audio: String? = null,
    val headers: Map<String, String> = emptyMap(),
    val audioHeaders: Map<String, String> = emptyMap(),
    val hls: Boolean = false,
    val dash: Boolean = false,
)

/** Opens the in-app player ("देखें": watch without downloading). */
object StreamPlayer {
    private val json = Json { ignoreUnknownKeys = true }

    fun open(c: Context, item: PlayItem) {
        c.startActivity(Intent(c, PlayerActivity::class.java).putExtra("item", json.encodeToString(item)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun playLocal(c: Context, uri: Uri, title: String) = open(c, PlayItem(title, uri.toString()))

    /**
     * Plays the picked quality straight from the site. For a video + audio pair both streams are
     * played together; very big qualities fall back to 1080p so the phone can play them smoothly.
     */
    fun play(c: Context, info: MediaInfo, picked: DlChoice) {
        val ch = if (picked.height > 1440) MediaParser.choices(info, android.os.Build.VERSION.SDK_INT).firstOrNull { !it.audioOnly && it.height in 1..1080 } ?: picked else picked
        val parts = ch.parts.mapNotNull { id -> info.formats.firstOrNull { it.id == id } }
        val v = parts.firstOrNull { it.hasVideo } ?: parts.firstOrNull()
        val a = parts.firstOrNull { it.hasAudio && !it.hasVideo && it != v }
        if (v?.url == null) {
            // no direct link (e.g. the site needs yt-dlp at download time): open the page in the in-app browser
            BrowserActivity.open(c, info.url); return
        }
        open(c, PlayItem(info.title, v.url, a?.url, v.headers, a?.headers.orEmpty(), hls = v.isHls, dash = v.protocol.contains("dash")))
    }
}

class PlayerActivity : ComponentActivity() {
    private var player: ExoPlayer? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val item = runCatching { Json { ignoreUnknownKeys = true }.decodeFromString<PlayItem>(intent.getStringExtra("item")!!) }.getOrNull()
            ?: run { finish(); return }
        title = item.title
        val root = FrameLayout(this).apply { setBackgroundColor(android.graphics.Color.BLACK) }
        val view = PlayerView(this).apply { layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT) }
        val label = TextView(this).apply {
            text = item.title; setTextColor(android.graphics.Color.WHITE); textSize = 15f; maxLines = 2
            setPadding(36, 48, 36, 24); setBackgroundColor(0x66000000)
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        root.addView(view); root.addView(label)
        setContentView(root)
        view.setControllerVisibilityListener(PlayerView.ControllerVisibilityListener { label.visibility = it })

        val p = ExoPlayer.Builder(this).build()
        player = p
        view.player = p
        p.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                label.text = "यह वीडियो यहाँ नहीं चल पाया (${error.errorCodeName}). डाउनलोड करके देखें।"
                label.visibility = android.view.View.VISIBLE
            }
        })
        p.setMediaSource(source(item))
        p.prepare()
        p.playWhenReady = true
    }

    private fun factory(headers: Map<String, String>): DefaultMediaSourceFactory {
        val ua = headers.entries.firstOrNull { it.key.equals("User-Agent", true) }?.value
            ?: "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Mobile Safari/537.36"
        val http = DefaultHttpDataSource.Factory().setUserAgent(ua).setAllowCrossProtocolRedirects(true)
            .setDefaultRequestProperties(headers.filterKeys { !it.equals("User-Agent", true) && !it.equals("Accept-Encoding", true) })
            .setConnectTimeoutMs(15_000).setReadTimeoutMs(30_000)
        return DefaultMediaSourceFactory(DefaultDataSource.Factory(this, http))
    }

    private fun item(url: String, hls: Boolean, dash: Boolean): MediaItem {
        val b = MediaItem.Builder().setUri(url)
        if (hls || url.contains(".m3u8")) b.setMimeType(MimeTypes.APPLICATION_M3U8)
        else if (dash || url.contains(".mpd")) b.setMimeType(MimeTypes.APPLICATION_MPD)
        return b.build()
    }

    private fun source(it: PlayItem): MediaSource {
        val v = factory(it.headers).createMediaSource(item(it.video, it.hls, it.dash))
        val a = it.audio ?: return v
        return MergingMediaSource(true, v, factory(it.audioHeaders.ifEmpty { it.headers }).createMediaSource(item(a, false, false)))
    }

    override fun onStop() { super.onStop(); player?.pause() }
    override fun onDestroy() { super.onDestroy(); player?.release(); player = null }
}
