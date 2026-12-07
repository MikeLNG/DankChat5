package com.flxrs.dankchat.main.dual

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.util.TypedValue
import android.view.Gravity
import android.view.SurfaceView
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.annotation.OptIn
import androidx.core.view.isVisible
import androidx.media3.common.AudioAttributes
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import com.flxrs.dankchat.R
import com.google.android.material.slider.Slider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import kotlin.random.Random

/**
 * Experimental (DankChat Dual): a native stream player for one side of Dual Stream, written
 * along the lines of Xtra's: ExoPlayer playing the stream's HLS playlist, fetched through the
 * custom proxies first (see [DualSettings]), else straight from Twitch with a playback token.
 *
 * Tap the video for its controls: a big pause / play (playing again jumps to live), mute, volume,
 * quality and reload. Dropped streams reconnect; offline channels start when they go live.
 * Both players play together and neither takes audio focus from the other.
 */
@OptIn(UnstableApi::class)
class DualPlayer(
    private val context: Context,
    private val channel: String,
    private val scope: CoroutineScope,
    alternativeDrawing: Boolean,
) {

    val view: FrameLayout = FrameLayout(context).apply { setBackgroundColor(Color.BLACK) }

    private val player: ExoPlayer = ExoPlayer.Builder(context).build().apply {
        setAudioAttributes(AudioAttributes.DEFAULT, false) // both play; never pause each other
    }
    private val status = TextView(context)
    private val controls = LinearLayout(context)
    private val center = ImageButton(context)
    private val mute = ImageButton(context)
    private val slider = Slider(context)
    private val qualitySpinner = Spinner(context, Spinner.MODE_DROPDOWN)

    private var quality = DualSettings.quality(context)
    private var volume = 100
    private var muted = false
    private var paused = false
    private var stopped = false
    private var qualityApplied = false
    private var errors = 0
    private var job: Job? = null
    private var hideJob: Job? = null

    /** Proxies still to try for this stream (null = playing straight from Twitch). */
    private var proxies: List<String> = emptyList()
    private var proxyIndex = 0
    private val onProxy get() = proxyIndex < proxies.size

    init {
        val dp = context.resources.displayMetrics.density
        val video: View = if (alternativeDrawing) TextureView(context).also { player.setVideoTextureView(it) }
        else SurfaceView(context).also { player.setVideoSurfaceView(it) }
        view.addView(video, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        view.isClickable = true
        view.setOnClickListener { toggleControls() }

        view.addView(TextView(context).apply {
            text = channel
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setShadowLayer(4f, 0f, 0f, Color.BLACK)
            val pad = (6 * dp).toInt()
            setPadding(pad, pad / 2, pad, pad / 2)
            background = GradientDrawable().apply { setColor(0x66000000); cornerRadius = 4 * dp }
        }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.START).apply {
            val m = (6 * dp).toInt()
            setMargins(m, m, m, m)
        })
        status.apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setShadowLayer(4f, 0f, 0f, Color.BLACK)
            gravity = Gravity.CENTER
        }
        view.addView(status, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        center.apply {
            setImageResource(R.drawable.dual_pause)
            imageTintList = WHITE
            scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
            val pad = (14 * dp).toInt()
            setPadding(pad, pad, pad, pad)
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0x80000000.toInt()) }
            isVisible = false
            setOnClickListener { togglePause(); keepControls() }
        }
        view.addView(center, FrameLayout.LayoutParams((72 * dp).toInt(), (72 * dp).toInt(), Gravity.CENTER))
        view.addView(buildControls(dp), FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))

        player.addListener(object : Player.Listener {
            override fun onTracksChanged(tracks: Tracks) {
                if (!qualityApplied && tracks.groups.any { it.type == androidx.media3.common.C.TRACK_TYPE_VIDEO }) {
                    qualityApplied = true
                    applyQuality()
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                when (playbackState) {
                    Player.STATE_READY -> {
                        errors = 0
                        showStatus(null)
                    }
                    Player.STATE_ENDED -> {
                        showStatus("Stream ended")
                        load(after = 5000, fromFirstProxy = true)
                    }
                    else -> {}
                }
            }

            override fun onPlayerError(error: PlaybackException) = handleError(error)
        })
        applyVolume()
        load()
    }

    private fun buildControls(dp: Float): View {
        val pad = (8 * dp).toInt()
        fun button(icon: Int, onClick: () -> Unit) = ImageButton(context).apply {
            setImageResource(icon)
            imageTintList = WHITE
            background = null
            setPadding(pad, pad, pad, pad)
            setOnClickListener { onClick(); keepControls() }
        }
        controls.apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, intArrayOf(0xCC000000.toInt(), 0x00000000))
            setPadding(pad / 2, pad * 2, pad / 2, 0)
            isVisible = false
        }
        mute.apply {
            setImageResource(R.drawable.dual_volume_up)
            imageTintList = WHITE
            background = null
            setPadding(pad, pad, pad, pad)
            setOnClickListener {
                muted = !muted
                applyVolume()
                keepControls()
            }
        }
        slider.apply {
            valueFrom = 0f
            valueTo = 100f
            stepSize = 1f
            value = volume.toFloat()
            setLabelFormatter { "${it.toInt()}%" }
            addOnChangeListener { _, value, fromUser ->
                if (fromUser) {
                    volume = value.toInt()
                    muted = false
                    applyVolume()
                    keepControls()
                }
            }
        }
        qualitySpinner.apply {
            adapter = object : ArrayAdapter<String>(context, android.R.layout.simple_spinner_item, DualSettings.QUALITIES) {
                override fun getView(position: Int, convertView: View?, parent: ViewGroup): View =
                    (super.getView(position, convertView, parent) as TextView).apply { setTextColor(Color.WHITE) }
            }.also { it.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }
            setSelection(DualSettings.QUALITIES.indexOf(quality).coerceAtLeast(0), false)
            onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                    val picked = DualSettings.QUALITIES[position]
                    if (picked != quality) {
                        quality = picked
                        applyQuality()
                    }
                    keepControls()
                }

                override fun onNothingSelected(parent: AdapterView<*>?) {}
            }
        }
        val reload = button(R.drawable.dual_refresh) { paused = false; load(fromFirstProxy = true) }
        val wrap = ViewGroup.LayoutParams.WRAP_CONTENT
        controls.addView(mute, LinearLayout.LayoutParams(wrap, wrap))
        controls.addView(slider, LinearLayout.LayoutParams(0, wrap, 1f))
        controls.addView(qualitySpinner, LinearLayout.LayoutParams(wrap, wrap))
        controls.addView(reload, LinearLayout.LayoutParams(wrap, wrap))
        return controls
    }

    // ---- Controls ----

    private fun toggleControls() {
        if (controls.isVisible) hideControls() else {
            controls.isVisible = true
            updateCenter()
            keepControls()
        }
    }

    private fun keepControls() {
        hideJob?.cancel()
        hideJob = scope.launch {
            delay(CONTROLS_TIMEOUT)
            hideControls()
        }
    }

    private fun hideControls() {
        hideJob?.cancel()
        controls.isVisible = false
        updateCenter()
    }

    private fun updateCenter() {
        center.isVisible = paused || controls.isVisible
        center.setImageResource(if (paused) R.drawable.dual_play else R.drawable.dual_pause)
    }

    /** Pauses this side only; playing again jumps to live. */
    private fun togglePause() {
        if (paused) {
            paused = false
            if (player.playbackState == Player.STATE_IDLE) load() else {
                player.seekToDefaultPosition()
                player.play()
            }
        } else {
            paused = true
            player.pause()
        }
        updateCenter()
    }

    private fun applyVolume() {
        // Level = slider^(5/3), as in Xtra5s: the number matches how loud it sounds.
        player.volume = if (muted) 0f else Math.pow(volume / 100.0, 5.0 / 3.0).toFloat()
        mute.setImageResource(if (muted || volume == 0) R.drawable.dual_volume_off else R.drawable.dual_volume_up)
        slider.alpha = if (muted) 0.5f else 1f
    }

    private fun showStatus(text: String?) {
        status.text = text
        status.isVisible = text != null
    }

    // ---- Loading ----

    /** Loads the stream: custom proxies first (in order), then straight from Twitch. */
    fun load(after: Long = 0, fromFirstProxy: Boolean = false) {
        job?.cancel()
        job = scope.launch {
            if (after > 0) delay(after)
            if (fromFirstProxy || proxies.isEmpty()) {
                proxies = DualSettings.activeProxies(context)
                proxyIndex = 0
            }
            qualityApplied = false
            if (!player.isPlaying) showStatus("Loading…")
            val url = if (onProxy) proxyUrl(proxies[proxyIndex]) else try {
                directUrl()
            } catch (e: Exception) {
                showStatus("Couldn't load $channel")
                load(after = 10_000, fromFirstProxy = true)
                return@launch
            }
            play(url)
        }
    }

    private fun play(url: String) {
        val dataSource = DefaultHttpDataSource.Factory()
            .setConnectTimeoutMs(if (onProxy) PROXY_TIMEOUT else NETWORK_TIMEOUT)
            .setReadTimeoutMs(if (onProxy) PROXY_TIMEOUT * 2 else NETWORK_TIMEOUT)
            .setAllowCrossProtocolRedirects(true)
        val source = HlsMediaSource.Factory(dataSource)
            .setLoadErrorHandlingPolicy(DefaultLoadErrorHandlingPolicy(3))
            .createMediaSource(
                MediaItem.Builder()
                    .setUri(Uri.parse(url))
                    .setMimeType(MimeTypes.APPLICATION_M3U8)
                    .setLiveConfiguration(MediaItem.LiveConfiguration.Builder().setTargetOffsetMs(2000).build())
                    .build()
            )
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().apply {
            clearOverridesOfType(androidx.media3.common.C.TRACK_TYPE_VIDEO)
            setMaxVideoSize(Int.MAX_VALUE, DualSettings.targetHeight(quality))
        }.build()
        player.setMediaSource(source)
        player.prepare()
        player.playWhenReady = !stopped && !paused
        applyVolume()
        updateCenter()
    }

    /**
     * A playback error: offline (404) waits for the channel to go live; a failing proxy moves on
     * to the next one (then straight to Twitch); anything else reconnects.
     */
    private fun handleError(error: PlaybackException) {
        val code = (error.cause as? HttpDataSource.InvalidResponseCodeException)?.responseCode ?: 0
        val timeout = error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
            error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT
        when {
            code == 404 && !onProxy -> {
                showStatus("Offline")
                load(after = OFFLINE_RECHECK, fromFirstProxy = true)
            }
            code == 404 && onProxy -> {
                // Probably offline: ask Twitch itself (the proxies are tried again next time).
                proxyIndex = proxies.size
                load()
            }
            onProxy && (code >= 400 || timeout) -> {
                val host = proxyHost(proxies[proxyIndex])
                proxyIndex++
                val next = if (onProxy) "trying the next one" else "playing straight from Twitch"
                Toast.makeText(context, "$channel: proxy $host failed, $next", Toast.LENGTH_SHORT).show()
                load(after = 500)
            }
            else -> {
                errors++
                showStatus("Reconnecting…")
                load(after = (2000L * errors).coerceAtMost(15_000), fromFirstProxy = true)
            }
        }
    }

    /** Picks the variant closest to (not above) the chosen quality. */
    private fun applyQuality() {
        DualSettings.setQuality(context, quality)
        val height = DualSettings.targetHeight(quality)
        val params = player.trackSelectionParameters.buildUpon()
        params.setMaxVideoSize(Int.MAX_VALUE, height)
        val group = player.currentTracks.groups.firstOrNull { it.type == androidx.media3.common.C.TRACK_TYPE_VIDEO }
        if (group != null) {
            val formats = (0 until group.length).filter { group.isTrackSupported(it) }.map { it to group.getTrackFormat(it) }
            val best = formats.filter { it.second.height in 1..height }
                .maxWithOrNull(compareBy({ it.second.height }, { it.second.frameRate }, { it.second.bitrate }))
                ?: formats.minByOrNull { it.second.height.takeIf { h -> h > 0 } ?: Int.MAX_VALUE }
            if (best != null) params.setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, best.first))
        }
        player.trackSelectionParameters = params.build()
    }

    /** A custom proxy's playlist URL for this channel (Xtra's rules: https:// added, usual query added). */
    private fun proxyUrl(template: String): String {
        val raw = if (template.contains("://")) template else "https://$template"
        val uri = Uri.parse(raw)
        val builder = uri.buildUpon()
        fun add(key: String, value: String) {
            if (uri.getQueryParameter(key) == null) builder.appendQueryParameter(key, value)
        }
        add("allow_source", "true")
        add("allow_audio_only", "true")
        add("fast_bread", "true")
        add("include_unavailable", "true")
        add("supported_codecs", SUPPORTED_CODECS)
        return builder.build().toString().replace("\$channel", channel).replace("%24channel", channel)
    }

    private fun proxyHost(template: String) = Uri.parse(if (template.contains("://")) template else "https://$template").host ?: template

    /** Straight from Twitch: a playback access token, then Twitch's playlist URL. */
    private suspend fun directUrl(): String = withContext(Dispatchers.IO) {
        val body = JSONObject().apply {
            put("operationName", "PlaybackAccessToken")
            put("extensions", JSONObject().put("persistedQuery", JSONObject().put("version", 1).put("sha256Hash", TOKEN_QUERY_HASH)))
            put("variables", JSONObject().apply {
                put("isLive", true)
                put("login", channel)
                put("isVod", false)
                put("vodID", "")
                put("playerType", "site")
                put("platform", "web")
            })
        }.toString()
        val connection = (URL("https://gql.twitch.tv/gql").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = NETWORK_TIMEOUT
            readTimeout = NETWORK_TIMEOUT
            doOutput = true
            setRequestProperty("Client-ID", CLIENT_ID)
            setRequestProperty("X-Device-Id", UUID.randomUUID().toString().replace("-", ""))
            setRequestProperty("Content-Type", "application/json")
        }
        val response = try {
            connection.outputStream.use { it.write(body.toByteArray()) }
            connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
        val token = JSONObject(response).getJSONObject("data").getJSONObject("streamPlaybackAccessToken")
        Uri.parse("https://usher.ttvnw.net/api/v2/channel/hls/$channel.m3u8").buildUpon()
            .appendQueryParameter("allow_source", "true")
            .appendQueryParameter("allow_audio_only", "true")
            .appendQueryParameter("fast_bread", "true")
            .appendQueryParameter("include_unavailable", "true")
            .appendQueryParameter("p", Random.nextInt(9_999_999).toString())
            .appendQueryParameter("platform", "web")
            .appendQueryParameter("sig", token.getString("signature"))
            .appendQueryParameter("supported_codecs", SUPPORTED_CODECS)
            .appendQueryParameter("token", token.getString("value"))
            .build().toString()
    }

    // ---- Lifecycle ----

    /** The app went to the background: stop playing (it reconnects at live on [start]). */
    fun stop() {
        if (stopped) return
        stopped = true
        job?.cancel()
        player.stop()
    }

    fun start() {
        if (!stopped) return
        stopped = false
        load(fromFirstProxy = true)
    }

    fun release() {
        job?.cancel()
        hideJob?.cancel()
        player.release()
    }

    companion object {
        private val WHITE = ColorStateList.valueOf(Color.WHITE)
        private const val CONTROLS_TIMEOUT = 4000L
        private const val OFFLINE_RECHECK = 60_000L
        private const val NETWORK_TIMEOUT = 10_000
        private const val PROXY_TIMEOUT = 3000 // Xtra's default proxy timeout
        private const val SUPPORTED_CODECS = "av1,h265,h264"
        private const val CLIENT_ID = "kd1unb4b3q4t58fwlpcbzcbnm76a8fp" // Xtra's default
        private const val TOKEN_QUERY_HASH = "ed230aa1e33e07eebb8928504583da78a5173989fadfb1ac94be06a04f3cdbe9"
    }
}
