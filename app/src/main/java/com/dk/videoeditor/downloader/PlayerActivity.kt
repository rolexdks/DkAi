package com.dk.videoeditor.downloader

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.TypedValue
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.math.abs

/** One quality of a site video: a video stream + (optional) separate audio stream. */
@Serializable
data class PlayQuality(
    val label: String,
    val height: Int,
    /** about how many kilobits per second it needs */
    val kbps: Double,
    val video: String,
    val audio: String? = null,
    val headers: Map<String, String> = emptyMap(),
    val audioHeaders: Map<String, String> = emptyMap(),
    val hls: Boolean = false,
    val dash: Boolean = false,
)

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
    /** all qualities of a site video (low to high); empty = single stream / local file */
    val qualities: List<PlayQuality> = emptyList(),
    /** index in [qualities] to start with; -1 = Auto (by internet speed) */
    val start: Int = -1,
)

/** Opens the in-app player ("देखें": watch without downloading). */
object StreamPlayer {
    private val json = Json { ignoreUnknownKeys = true }

    fun open(c: Context, item: PlayItem) {
        c.startActivity(Intent(c, PlayerActivity::class.java).putExtra("item", json.encodeToString(item)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun playLocal(c: Context, uri: Uri, title: String) = open(c, PlayItem(title, uri.toString()))

    /** Every playable quality of [info], low to high, one per height. */
    fun qualities(info: MediaInfo): List<PlayQuality> {
        val out = LinkedHashMap<Int, PlayQuality>()
        for (ch in MediaParser.choices(info, Build.VERSION.SDK_INT)) {
            if (ch.audioOnly) continue
            val parts = ch.parts.mapNotNull { id -> info.formats.firstOrNull { it.id == id } }
            val v = parts.firstOrNull { it.hasVideo } ?: continue
            val url = v.url ?: continue
            val a = parts.firstOrNull { it.hasAudio && !it.hasVideo && it != v }
            if (a != null && a.url == null) continue
            val h = (if (v.width > 0 && v.height > 0) minOf(v.width, v.height) else v.height).takeIf { it > 0 } ?: ch.height
            if (out.containsKey(h)) continue
            var kbps = parts.sumOf { maxOf(it.tbr, it.abr) }
            if (kbps <= 0 && ch.sizeBytes > 0 && info.durationSec > 0) kbps = ch.sizeBytes * 8 / 1000.0 / info.durationSec
            out[h] = PlayQuality(
                if (h > 0) "${h}p" else ch.label, h, kbps, url, a?.url, v.headers, a?.headers.orEmpty(),
                hls = v.isHls, dash = v.protocol.contains("dash"),
            )
        }
        return out.values.sortedBy { it.height }
    }

    /** Plays [picked] straight from the site; the player can switch to any other quality or Auto. */
    fun play(c: Context, info: MediaInfo, picked: DlChoice?) {
        val qs = qualities(info)
        if (qs.isEmpty()) {
            // no direct link (e.g. the site needs yt-dlp at download time): open the page in the in-app browser
            BrowserActivity.open(c, info.url); return
        }
        val start = picked?.takeIf { !it.audioOnly && it.height > 0 }?.let { p -> qs.indexOfFirst { it.height == p.height }.takeIf { it >= 0 } ?: qs.indexOfLast { it.height <= p.height } } ?: -1
        val first = qs[if (start >= 0) start else 0]
        open(c, PlayItem(info.title, first.video, first.audio, first.headers, first.audioHeaders, first.hls, first.dash, qs, start))
    }
}

/**
 * Full-screen player: turns with the phone, slide up/down on the left = brightness, on the right =
 * volume, double tap left/right = 10 s back/forward, quality menu with Auto (by internet speed).
 */
class PlayerActivity : ComponentActivity() {
    private var player: ExoPlayer? = null
    private lateinit var item: PlayItem
    private lateinit var view: PlayerView
    private lateinit var topBar: LinearLayout
    private lateinit var qualityBtn: TextView
    private lateinit var rotateBtn: TextView
    private lateinit var label: TextView
    private lateinit var hud: LinearLayout
    private lateinit var hudText: TextView
    private lateinit var hudBar: ProgressBar
    private val main = Handler(Looper.getMainLooper())

    /** -1 = Auto */
    private var picked = -1
    /** quality index playing now (site videos with several qualities) */
    private var current = 0
    private var bufferingSince = 0L
    private var lastSwitch = 0L
    /** 0 = turns with the phone, 1 = lock landscape, 2 = lock portrait */
    private var rotateMode = 0
    private var zoom = false

    private val audio by lazy { getSystemService(AUDIO_SERVICE) as AudioManager }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        item = runCatching { Json { ignoreUnknownKeys = true }.decodeFromString<PlayItem>(intent.getStringExtra("item")!!) }.getOrNull()
            ?: run { finish(); return }
        title = item.title
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
        fullScreen()
        volumeControlStream = AudioManager.STREAM_MUSIC

        val root = GestureFrame(this).apply { setBackgroundColor(Color.BLACK) }
        view = PlayerView(this).apply {
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            setShowNextButton(false); setShowPreviousButton(false)
            setShowFastForwardButton(true); setShowRewindButton(true)
            keepScreenOn = true
        }
        root.addView(view)

        // top bar: back · title · quality · fit/zoom · rotate
        topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0xAA000000.toInt(), 0x00000000))
            setPadding(dp(8), dp(8), dp(8), dp(20))
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP)
        }
        topBar.addView(button("←") { finish() })
        label = TextView(this).apply {
            text = item.title; setTextColor(Color.WHITE); textSize = 15f; maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(dp(6), 0, dp(6), 0)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        topBar.addView(label)
        qualityBtn = button("क्वालिटी") { qualityMenu() }
        topBar.addView(qualityBtn)
        topBar.addView(button("फ़िट / ज़ूम") { toggleZoom() })
        rotateBtn = button("ऑटो घुमाव") { toggleRotate() }
        topBar.addView(rotateBtn)
        root.addView(topBar)
        ViewCompat.setOnApplyWindowInsetsListener(topBar) { v, ins ->
            val i = ins.getInsets(WindowInsetsCompat.Type.displayCutout() or WindowInsetsCompat.Type.systemBars())
            v.setPadding(dp(8) + i.left, dp(8) + i.top, dp(8) + i.right, dp(20)); ins
        }

        // brightness / volume / seek indicator in the middle
        hud = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; visibility = View.GONE
            background = GradientDrawable().apply { cornerRadius = dp(14).toFloat(); setColor(0xCC000000.toInt()) }
            setPadding(dp(18), dp(12), dp(18), dp(14))
            layoutParams = FrameLayout.LayoutParams(dp(180), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER)
        }
        hudText = TextView(this).apply { setTextColor(Color.WHITE); textSize = 16f; gravity = Gravity.CENTER }
        hudBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100; progressTintList = android.content.res.ColorStateList.valueOf(0xFFFFD60A.toInt())
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(6)).apply { topMargin = dp(8) }
        }
        hud.addView(hudText); hud.addView(hudBar)
        root.addView(hud)
        setContentView(root)

        view.setControllerVisibilityListener(PlayerView.ControllerVisibilityListener { v -> topBar.visibility = v; if (v == View.GONE) fullScreen() })
        qualityBtn.visibility = View.GONE

        val p = ExoPlayer.Builder(this).setBandwidthMeter(DefaultBandwidthMeter.getSingletonInstance(this)).build()
        player = p
        view.player = p
        p.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                // Auto: try a lower quality before giving up
                if (item.qualities.size > 1 && picked < 0 && current > 0) { switchTo(current - 1, auto = true); return }
                label.text = "यह वीडियो यहाँ नहीं चल पाया (${error.errorCodeName}). डाउनलोड करके देखें।"
                view.showController()
            }
            override fun onPlaybackStateChanged(state: Int) {
                lastState = state
                if (state == Player.STATE_BUFFERING && p.playWhenReady) {
                    if (bufferingSince == 0L) bufferingSince = System.currentTimeMillis()
                    main.postDelayed(autoDown, 2500)
                } else { bufferingSince = 0L; main.removeCallbacks(autoDown) }
            }
            override fun onTracksChanged(tracks: Tracks) { updateQualityButton() }
            override fun onVideoSizeChanged(videoSize: VideoSize) { updateQualityButton() }
        })

        if (item.qualities.isNotEmpty()) {
            picked = item.start
            current = if (picked >= 0) picked else autoPick()
            p.setMediaSource(source(item.qualities[current]))
            main.postDelayed(autoUp, 20_000)
        } else p.setMediaSource(source(item))
        p.prepare()
        p.playWhenReady = true
        updateQualityButton()
    }

    // ------------------------------------------------------------------ full screen + rotation

    private fun fullScreen() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        if (Build.VERSION.SDK_INT >= 28) window.attributes = window.attributes.apply {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) { super.onWindowFocusChanged(hasFocus); if (hasFocus) fullScreen() }

    private fun toggleRotate() {
        rotateMode = (rotateMode + 1) % 3
        requestedOrientation = when (rotateMode) {
            1 -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            2 -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
            else -> ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
        }
        rotateBtn.text = when (rotateMode) { 1 -> "आड़ा"; 2 -> "खड़ा"; else -> "ऑटो घुमाव" }
    }

    private fun toggleZoom() {
        zoom = !zoom
        view.resizeMode = if (zoom) AspectRatioFrameLayout.RESIZE_MODE_ZOOM else AspectRatioFrameLayout.RESIZE_MODE_FIT
        showHud(if (zoom) "ज़ूम (पूरी स्क्रीन)" else "फ़िट (पूरा वीडियो)", -1)
    }

    // ------------------------------------------------------------------ quality

    /** Highest quality the measured internet speed can play smoothly (Auto). */
    private fun autoPick(): Int {
        val qs = item.qualities
        val bps = DefaultBandwidthMeter.getSingletonInstance(this).bitrateEstimate
        var best = 0
        for ((i, q) in qs.withIndex()) {
            if (q.height > 1080) break
            val need = if (q.kbps > 0) q.kbps * 1000 else q.height * 4000.0
            if (need <= bps * 0.7) best = i
        }
        // unknown speed: start around 480p, it goes up by itself
        if (best == 0 && bps <= 0) best = qs.indexOfLast { it.height in 1..480 }.coerceAtLeast(0)
        return best
    }

    private val autoDown = Runnable {
        val p = player ?: return@Runnable
        if (picked >= 0 || item.qualities.size < 2) return@Runnable
        if (p.playbackState == Player.STATE_BUFFERING && current > 0 && System.currentTimeMillis() - lastSwitch > 8000) switchTo(current - 1, auto = true)
    }

    private val autoUp: Runnable = object : Runnable {
        override fun run() {
            val p = player ?: return
            if (picked < 0 && item.qualities.size > 1 && p.isPlaying && current < item.qualities.lastIndex &&
                System.currentTimeMillis() - lastSwitch > 20_000) {
                val next = item.qualities[current + 1]
                val bps = DefaultBandwidthMeter.getSingletonInstance(this@PlayerActivity).bitrateEstimate
                val need = if (next.kbps > 0) next.kbps * 1000 else next.height * 4000.0
                if (next.height <= 1080 && bps > need * 1.4) switchTo(current + 1, auto = true)
            }
            main.postDelayed(this, 15_000)
        }
    }

    private fun switchTo(index: Int, auto: Boolean) {
        val p = player ?: return
        val pos = p.currentPosition
        val play = p.playWhenReady
        current = index
        lastSwitch = System.currentTimeMillis()
        p.setMediaSource(source(item.qualities[index]), pos)
        p.prepare()
        p.playWhenReady = play
        if (!auto) showHud(item.qualities[index].label, -1)
        updateQualityButton()
    }

    /** Video qualities inside one adaptive stream (HLS / DASH from the browser). */
    private fun streamHeights(): List<Pair<Tracks.Group, Int>> {
        val p = player ?: return emptyList()
        val out = ArrayList<Pair<Tracks.Group, Int>>()
        for (g in p.currentTracks.groups) {
            if (g.type != C.TRACK_TYPE_VIDEO) continue
            for (k in 0 until g.length) if (g.isTrackSupported(k) && g.getTrackFormat(k).height > 0) out += g to k
        }
        return out.distinctBy { it.first.getTrackFormat(it.second).height }.sortedBy { it.first.getTrackFormat(it.second).height }
    }

    private fun updateQualityButton() {
        val p = player ?: return
        val vs = p.videoSize
        val now = if (vs.height > 0 && vs.width > 0) "${minOf(vs.width, vs.height)}p" else null
        val many = item.qualities.size > 1 || streamHeights().size > 1
        qualityBtn.visibility = if (many) View.VISIBLE else View.GONE
        val auto = if (item.qualities.isNotEmpty()) picked < 0
            else p.trackSelectionParameters.overrides.keys.none { it.type == C.TRACK_TYPE_VIDEO }
        val playing = if (item.qualities.isNotEmpty()) item.qualities.getOrNull(current)?.label else now
        qualityBtn.text = if (auto) "ऑटो" + (playing?.let { " ($it)" } ?: "") else (playing ?: "क्वालिटी")
    }

    private fun qualityMenu() {
        val p = player ?: return
        if (item.qualities.isNotEmpty()) {
            val names = listOf("ऑटो (इंटरनेट के हिसाब से)") + item.qualities.map { q -> q.label + (if (q.kbps > 0) "  ·  ${"%.1f".format(q.kbps / 1000)} Mbps" else "") }
            val sel = if (picked < 0) 0 else picked + 1
            AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle("वीडियो क्वालिटी")
                .setSingleChoiceItems(names.toTypedArray(), sel) { d, w ->
                    d.dismiss()
                    if (w == 0) { picked = -1; val a = autoPick(); if (a != current) switchTo(a, auto = false) else updateQualityButton(); showHud("ऑटो", -1) }
                    else { picked = w - 1; if (picked != current) switchTo(picked, auto = false) else updateQualityButton() }
                }.show()
            return
        }
        val hs = streamHeights()
        if (hs.size < 2) return
        val names = listOf("ऑटो (इंटरनेट के हिसाब से)") + hs.map { "${it.first.getTrackFormat(it.second).height}p" }
        val forced = p.trackSelectionParameters.overrides.values.firstOrNull { it.type == C.TRACK_TYPE_VIDEO }
        val sel = if (forced == null) 0 else 1 + hs.indexOfFirst { it.first.mediaTrackGroup == forced.mediaTrackGroup && forced.trackIndices.contains(it.second) }.coerceAtLeast(0)
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle("वीडियो क्वालिटी")
            .setSingleChoiceItems(names.toTypedArray(), sel) { d, w ->
                d.dismiss()
                val b = p.trackSelectionParameters.buildUpon().clearOverridesOfType(C.TRACK_TYPE_VIDEO)
                if (w > 0) { val (g, k) = hs[w - 1]; b.setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, k)) }
                p.trackSelectionParameters = b.build()
                showHud(names[w].substringBefore(" ("), -1)
                updateQualityButton()
            }.show()
    }

    // ------------------------------------------------------------------ gestures

    private enum class Drag { NONE, BRIGHTNESS, VOLUME }

    /** Sees every touch first: vertical slides become brightness / volume, the rest goes to the player. */
    private inner class GestureFrame(c: Context) : FrameLayout(c) {
        private var drag = Drag.NONE
        private var startY = 0f
        private var startX = 0f
        private var startValue = 0f
        private val slop = dp(18)
        private val tapper = GestureDetector(c, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDoubleTap(e: MotionEvent): Boolean {
                val p = player ?: return false
                val back = e.x < width / 2f
                p.seekTo((p.currentPosition + if (back) -10_000 else 10_000).coerceIn(0, maxOf(0, p.duration)))
                showHud(if (back) "10 सेकंड पीछे" else "10 सेकंड आगे", -1)
                return true
            }
        })

        override fun dispatchTouchEvent(e: MotionEvent): Boolean {
            tapper.onTouchEvent(e)
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { drag = Drag.NONE; startX = e.x; startY = e.y }
                MotionEvent.ACTION_MOVE -> {
                    val dy = e.y - startY
                    if (drag == Drag.NONE && e.pointerCount == 1 && abs(dy) > slop && abs(dy) > abs(e.x - startX) * 1.5f &&
                        startY > height * 0.12f && startY < height * 0.82f) {
                        drag = if (startX < width / 2f) Drag.BRIGHTNESS else Drag.VOLUME
                        startY = e.y
                        startValue = if (drag == Drag.BRIGHTNESS) brightness() else audio.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat()
                        // the player must not see this slide as a tap
                        super.dispatchTouchEvent(MotionEvent.obtain(e).apply { action = MotionEvent.ACTION_CANCEL })
                    }
                    if (drag != Drag.NONE) {
                        val frac = -(e.y - startY) / (height * 0.7f)
                        if (drag == Drag.BRIGHTNESS) setBrightness(startValue + frac)
                        else {
                            val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                            val v = (startValue + frac * max).toInt().coerceIn(0, max)
                            if (v != audio.getStreamVolume(AudioManager.STREAM_MUSIC)) audio.setStreamVolume(AudioManager.STREAM_MUSIC, v, 0)
                            showHud("आवाज़ ${v * 100 / max}%", v * 100 / max)
                        }
                        return true
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (drag != Drag.NONE) { drag = Drag.NONE; return true }
            }
            return super.dispatchTouchEvent(e)
        }
    }

    private fun brightness(): Float {
        val b = window.attributes.screenBrightness
        if (b >= 0) return b
        return runCatching { Settings.System.getInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS) / 255f }.getOrDefault(0.5f)
    }

    private fun setBrightness(v: Float) {
        val b = v.coerceIn(0.01f, 1f)
        window.attributes = window.attributes.apply { screenBrightness = b }
        showHud("ब्राइटनेस ${(b * 100).toInt()}%", (b * 100).toInt())
    }

    private val hideHud = Runnable { hud.visibility = View.GONE }

    private fun showHud(text: String, percent: Int) {
        hudText.text = text
        hudBar.visibility = if (percent >= 0) View.VISIBLE else View.GONE
        if (percent >= 0) hudBar.progress = percent
        hud.visibility = View.VISIBLE
        main.removeCallbacks(hideHud); main.postDelayed(hideHud, 900)
    }

    // ------------------------------------------------------------------ media

    private fun button(text: String, onClick: () -> Unit) = TextView(this).apply {
        this.text = text; setTextColor(Color.WHITE); setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        setPadding(dp(10), dp(8), dp(10), dp(8))
        background = GradientDrawable().apply { cornerRadius = dp(16).toFloat(); setColor(0x33FFFFFF) }
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(6) }
        setOnClickListener { onClick() }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun factory(headers: Map<String, String>): DefaultMediaSourceFactory {
        val ua = headers.entries.firstOrNull { it.key.equals("User-Agent", true) }?.value
            ?: "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Mobile Safari/537.36"
        val http = DefaultHttpDataSource.Factory().setUserAgent(ua).setAllowCrossProtocolRedirects(true)
            .setDefaultRequestProperties(headers.filterKeys { !it.equals("User-Agent", true) && !it.equals("Accept-Encoding", true) })
            .setConnectTimeoutMs(15_000).setReadTimeoutMs(30_000)
            .setTransferListener(DefaultBandwidthMeter.getSingletonInstance(this))
        return DefaultMediaSourceFactory(DefaultDataSource.Factory(this, http))
    }

    private fun mediaItem(url: String, hls: Boolean, dash: Boolean): MediaItem {
        val b = MediaItem.Builder().setUri(url)
        if (hls || url.contains(".m3u8")) b.setMimeType(MimeTypes.APPLICATION_M3U8)
        else if (dash || url.contains(".mpd")) b.setMimeType(MimeTypes.APPLICATION_MPD)
        return b.build()
    }

    private fun source(it: PlayItem): MediaSource = source(it.video, it.audio, it.headers, it.audioHeaders, it.hls, it.dash)
    private fun source(q: PlayQuality): MediaSource = source(q.video, q.audio, q.headers, q.audioHeaders, q.hls, q.dash)

    private fun source(video: String, audioUrl: String?, headers: Map<String, String>, audioHeaders: Map<String, String>, hls: Boolean, dash: Boolean): MediaSource {
        val v = factory(headers).createMediaSource(mediaItem(video, hls, dash))
        val a = audioUrl ?: return v
        return MergingMediaSource(true, v, factory(audioHeaders.ifEmpty { headers }).createMediaSource(mediaItem(a, false, false)))
    }

    companion object {
        /** last player state (read by the device test) */
        @Volatile var lastState = 0
    }

    override fun onStop() { super.onStop(); player?.pause() }
    override fun onDestroy() {
        super.onDestroy()
        main.removeCallbacksAndMessages(null)
        player?.release(); player = null
    }
}
