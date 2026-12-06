package com.example.player

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLivePlaybackSpeedControl
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import com.example.data.model.BufferProfile
import com.example.data.model.PlayerTelemetry
import com.example.data.model.ResolvedStream
import com.example.data.model.TrackOption
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

@OptIn(UnstableApi::class)
class TvPlayerManager(private val context: Context) {

    private val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private var trackSelector: DefaultTrackSelector = DefaultTrackSelector(context)
    private var exoPlayer: ExoPlayer? = null
    private var currentProfile: BufferProfile = BufferProfile.ULTRA_LOW_LATENCY
    private var hardwareDecoding: Boolean = true
    private var tunneledPlayback: Boolean = false

    private var activeStreams: List<ResolvedStream> = emptyList()
    private var activeStreamIndex: Int = 0
    private var activeMediaTitle: String = ""
    private var activeIsLocal: Boolean = false
    private var activeLocalUri: String? = null
    private var desiredSpeed: Float = 1.0f
    private var activeHeaders: Map<String, String> = emptyMap()

    private val _playerFlow = MutableStateFlow<ExoPlayer?>(null)
    val playerFlow: StateFlow<ExoPlayer?> = _playerFlow.asStateFlow()

    private val _telemetry = MutableStateFlow(PlayerTelemetry())
    val telemetry: StateFlow<PlayerTelemetry> = _telemetry.asStateFlow()

    private val _availableStreams = MutableStateFlow<List<ResolvedStream>>(emptyList())
    val availableStreams: StateFlow<List<ResolvedStream>> = _availableStreams.asStateFlow()

    private val _selectedStreamIndex = MutableStateFlow(0)
    val selectedStreamIndex: StateFlow<Int> = _selectedStreamIndex.asStateFlow()

    private val _isMuted = MutableStateFlow(false)
    val isMuted: StateFlow<Boolean> = _isMuted.asStateFlow()

    var onLocalProgressCallback: ((uri: String, positionMs: Long, durationMs: Long) -> Unit)? = null

    private val mainHandler = Handler(Looper.getMainLooper())
    private val telemetryTicker = object : Runnable {
        override fun run() {
            pollPlayerTelemetry()
            mainHandler.postDelayed(this, 500L)
        }
    }

    fun reconfigureEngine(
        profile: BufferProfile,
        useHardwareDecoding: Boolean,
        useTunneledPlayback: Boolean
    ) {
        if (profile == currentProfile &&
            useHardwareDecoding == hardwareDecoding &&
            useTunneledPlayback == tunneledPlayback &&
            exoPlayer != null
        ) {
            return
        }
        currentProfile = profile
        hardwareDecoding = useHardwareDecoding
        tunneledPlayback = useTunneledPlayback

        val prevPosition = exoPlayer?.currentPosition ?: 0L
        val wasPlaying = exoPlayer?.playWhenReady ?: true

        buildPlayer(profile, useHardwareDecoding, useTunneledPlayback)

        if (activeIsLocal && activeLocalUri != null) {
            playLocalUri(Uri.parse(activeLocalUri), activeMediaTitle, prevPosition)
        } else if (activeStreams.isNotEmpty()) {
            playResolvedStreamAt(activeStreamIndex.coerceIn(0, activeStreams.lastIndex))
        }
        exoPlayer?.playWhenReady = wasPlaying
    }

    private fun buildPlayer(
        profile: BufferProfile,
        useHardwareDecoding: Boolean,
        useTunneledPlayback: Boolean
    ) {
        releaseInternalPlayer()

        trackSelector = DefaultTrackSelector(context).apply {
            parameters = buildUponParameters()
                .setTunnelingEnabled(useTunneledPlayback)
                .setAllowVideoMixedMimeTypeAdaptiveness(true)
                .setAllowAudioMixedMimeTypeAdaptiveness(true)
                .build()
        }

        val renderersFactory = DefaultRenderersFactory(context).apply {
            setExtensionRendererMode(
                if (useHardwareDecoding) {
                    DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON
                } else {
                    DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER
                }
            )
            setEnableDecoderFallback(true)
            forceEnableMediaCodecAsynchronousQueueing()
        }

        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                profile.minBufferMs,
                profile.maxBufferMs,
                profile.bufferForPlaybackMs,
                profile.bufferForPlaybackAfterRebufferMs
            )
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()

        val liveSpeedControl = DefaultLivePlaybackSpeedControl.Builder()
            .setFallbackMinPlaybackSpeed(0.97f)
            .setFallbackMaxPlaybackSpeed(1.04f)
            .setTargetLiveOffsetIncrementOnRebufferMs(500L)
            .build()

        val dataSourceFactory = createDataSourceFactory(activeHeaders)
        val mediaSourceFactory = DefaultMediaSourceFactory(dataSourceFactory)
            .setLiveTargetOffsetMs(profile.liveTargetOffsetMs)

        val audioAttributes = AudioAttributes.Builder()
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .setUsage(C.USAGE_MEDIA)
            .build()

        val player = ExoPlayer.Builder(context, renderersFactory)
            .setTrackSelector(trackSelector)
            .setLoadControl(loadControl)
            .setLivePlaybackSpeedControl(liveSpeedControl)
            .setMediaSourceFactory(mediaSourceFactory)
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .build()

        player.addListener(playerListener)
        player.addAnalyticsListener(analyticsListener)
        player.playbackParameters = PlaybackParameters(desiredSpeed)
        player.volume = if (_isMuted.value) 0f else 1f

        exoPlayer = player
        _playerFlow.value = player
    }

    private fun createDataSourceFactory(headers: Map<String, String>): DefaultDataSource.Factory {
        val defaultHeaders = buildMap {
            put("User-Agent", "PulseTV/1.0 (Android; Media3 ExoPlayer)")
            putAll(headers)
        }
        val httpFactory = OkHttpDataSource.Factory(okHttpClient)
            .setDefaultRequestProperties(defaultHeaders)
        return DefaultDataSource.Factory(context, httpFactory)
    }

    fun playLiveStreams(
        channelTitle: String,
        streams: List<ResolvedStream>,
        startIndex: Int = 0
    ) {
        activeIsLocal = false
        activeLocalUri = null
        activeMediaTitle = channelTitle
        activeStreams = streams
        _availableStreams.value = streams
        if (streams.isEmpty()) {
            _telemetry.update { it.copy(errorMessage = "No playable streams returned by add-on for $channelTitle") }
            return
        }
        playResolvedStreamAt(startIndex.coerceIn(0, streams.lastIndex))
    }

    fun selectStreamIndex(index: Int) {
        if (index in activeStreams.indices) {
            playResolvedStreamAt(index)
        }
    }

    private fun playResolvedStreamAt(index: Int) {
        val stream = activeStreams.getOrNull(index) ?: return
        activeStreamIndex = index
        _selectedStreamIndex.value = index

        if (stream.headers != activeHeaders) {
            activeHeaders = stream.headers
            buildPlayer(currentProfile, hardwareDecoding, tunneledPlayback)
        }

        val player = exoPlayer ?: return
        val mediaItemBuilder = MediaItem.Builder()
            .setUri(stream.url)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(activeMediaTitle)
                    .setSubtitle(stream.name)
                    .build()
            )
            .setLiveConfiguration(
                MediaItem.LiveConfiguration.Builder()
                    .setTargetOffsetMs(currentProfile.liveTargetOffsetMs)
                    .setMinPlaybackSpeed(0.97f)
                    .setMaxPlaybackSpeed(1.04f)
                    .build()
            )

        when {
            stream.isHls -> mediaItemBuilder.setMimeType(MimeTypes.APPLICATION_M3U8)
            stream.isDash -> mediaItemBuilder.setMimeType(MimeTypes.APPLICATION_MPD)
        }

        _telemetry.update {
            it.copy(
                errorMessage = null,
                isBuffering = true,
                isLocalFile = false,
                activeStreamTitle = "${stream.quality.label} • ${stream.name}"
            )
        }
        player.setMediaItem(mediaItemBuilder.build())
        player.playbackParameters = PlaybackParameters(desiredSpeed)
        player.prepare()
        player.playWhenReady = true
    }

    fun playLocalUri(uri: Uri, title: String, startPositionMs: Long = 0L) {
        activeIsLocal = true
        activeLocalUri = uri.toString()
        activeMediaTitle = title
        activeStreams = emptyList()
        _availableStreams.value = emptyList()
        _selectedStreamIndex.value = 0

        val player = exoPlayer ?: return
        val mediaItem = MediaItem.Builder()
            .setUri(uri)
            .setMediaMetadata(MediaMetadata.Builder().setTitle(title).build())
            .build()

        _telemetry.update {
            it.copy(
                errorMessage = null,
                isBuffering = true,
                isLocalFile = true,
                isLive = false,
                activeStreamTitle = "Local Media"
            )
        }
        player.setMediaItem(mediaItem)
        player.playbackParameters = PlaybackParameters(desiredSpeed)
        player.prepare()
        if (startPositionMs > 0L) {
            player.seekTo(startPositionMs)
        }
        player.playWhenReady = true
    }

    fun togglePlayPause() {
        val player = exoPlayer ?: return
        if (player.isPlaying) {
            player.pause()
        } else {
            if (player.playbackState == Player.STATE_ENDED) {
                player.seekTo(0L)
            } else if (player.playbackState == Player.STATE_IDLE) {
                player.prepare()
            }
            player.play()
        }
    }

    fun pause() {
        exoPlayer?.pause()
    }

    fun seekTo(positionMs: Long) {
        exoPlayer?.seekTo(positionMs.coerceAtLeast(0L))
    }

    fun seekBy(deltaMs: Long) {
        val player = exoPlayer ?: return
        val duration = player.duration.takeIf { it > 0 } ?: Long.MAX_VALUE
        val target = (player.currentPosition + deltaMs).coerceIn(0L, duration)
        player.seekTo(target)
    }

    fun seekToLiveEdge() {
        val player = exoPlayer ?: return
        player.seekToDefaultPosition()
        if (player.playbackState == Player.STATE_IDLE) {
            player.prepare()
        }
        player.play()
    }

    fun toggleMute() {
        val next = !_isMuted.value
        _isMuted.value = next
        exoPlayer?.volume = if (next) 0f else 1f
    }

    fun setPlaybackSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.25f, 3.0f)
        desiredSpeed = clamped
        exoPlayer?.playbackParameters = PlaybackParameters(clamped)
        _telemetry.update { it.copy(playbackSpeed = clamped) }
    }

    fun selectTrack(trackType: Int, option: TrackOption?) {
        val player = exoPlayer ?: return
        val currentTracks = player.currentTracks
        val builder = trackSelector.buildUponParameters()
        builder.clearOverridesOfType(trackType)
        if (option == null) {
            if (trackType == C.TRACK_TYPE_TEXT) {
                builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            }
        } else {
            builder.setTrackTypeDisabled(trackType, false)
            val group = currentTracks.groups.getOrNull(option.groupIndex)
            if (group != null) {
                builder.addOverride(TrackSelectionOverride(group.mediaTrackGroup, listOf(option.trackIndex)))
            }
        }
        trackSelector.parameters = builder.build()
    }

    fun currentStreamForCast(): ResolvedStream? {
        return activeStreams.getOrNull(activeStreamIndex)
    }

    private fun pollPlayerTelemetry() {
        val player = exoPlayer ?: return
        val pos = player.currentPosition.coerceAtLeast(0L)
        val dur = player.duration.takeIf { it != C.TIME_UNSET && it > 0L } ?: 0L
        val liveOffset = player.currentLiveOffset.takeIf { it != C.TIME_UNSET && it >= 0L } ?: 0L

        _telemetry.update { state ->
            state.copy(
                isPlaying = player.isPlaying,
                isBuffering = player.playbackState == Player.STATE_BUFFERING,
                isLive = player.isCurrentMediaItemLive || (!activeIsLocal && dur == 0L),
                currentPositionMs = pos,
                durationMs = dur,
                liveOffsetMs = liveOffset,
                bufferedPercent = player.bufferedPercentage,
                playbackSpeed = player.playbackParameters.speed
            )
        }

        if (activeIsLocal && activeLocalUri != null && dur > 0L && player.isPlaying) {
            onLocalProgressCallback?.invoke(activeLocalUri!!, pos, dur)
        }
    }

    private val playerListener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            _telemetry.update {
                it.copy(
                    isBuffering = playbackState == Player.STATE_BUFFERING,
                    isPlaying = exoPlayer?.isPlaying == true
                )
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _telemetry.update { it.copy(isPlaying = isPlaying) }
        }

        override fun onVideoSizeChanged(videoSize: VideoSize) {
            if (videoSize.width > 0 && videoSize.height > 0) {
                _telemetry.update {
                    it.copy(
                        videoWidth = videoSize.width,
                        videoHeight = videoSize.height
                    )
                }
            }
        }

        override fun onTracksChanged(tracks: Tracks) {
            val videoList = mutableListOf<TrackOption>()
            val audioList = mutableListOf<TrackOption>()
            val subtitleList = mutableListOf<TrackOption>()
            var selectedCodec = ""
            var selectedFps = 0f

            tracks.groups.forEachIndexed { groupIdx, group ->
                for (trackIdx in 0 until group.length) {
                    if (!group.isTrackSupported(trackIdx)) continue
                    val fmt = group.getTrackFormat(trackIdx)
                    val selected = group.isTrackSelected(trackIdx)
                    when (group.type) {
                        C.TRACK_TYPE_VIDEO -> {
                            val height = fmt.height.takeIf { it > 0 }
                            val label = if (height != null) "${height}p" else "Video ${trackIdx + 1}"
                            val bitrateKbps = if (fmt.bitrate > 0) "${fmt.bitrate / 1000} kbps" else ""
                            val fpsStr = if (fmt.frameRate > 0f) "${fmt.frameRate.toInt()} fps" else ""
                            val detail = listOf(bitrateKbps, fpsStr).filter { it.isNotBlank() }.joinToString(" • ")
                            videoList.add(TrackOption("v_${groupIdx}_$trackIdx", groupIdx, trackIdx, label, detail, selected))
                            if (selected) {
                                selectedCodec = friendlyCodecName(fmt.sampleMimeType ?: fmt.codecs)
                                if (fmt.frameRate > 0f) selectedFps = fmt.frameRate
                            }
                        }
                        C.TRACK_TYPE_AUDIO -> {
                            val lang = fmt.language?.uppercase() ?: "UND"
                            val label = fmt.label ?: "Audio ($lang)"
                            val ch = if (fmt.channelCount > 0) "${fmt.channelCount}ch" else ""
                            audioList.add(TrackOption("a_${groupIdx}_$trackIdx", groupIdx, trackIdx, label, "$lang $ch".trim(), selected))
                        }
                        C.TRACK_TYPE_TEXT -> {
                            val lang = fmt.language?.uppercase() ?: "CC"
                            val label = fmt.label ?: "Subtitles ($lang)"
                            subtitleList.add(TrackOption("t_${groupIdx}_$trackIdx", groupIdx, trackIdx, label, lang, selected))
                        }
                    }
                }
            }

            _telemetry.update { state ->
                state.copy(
                    videoCodec = selectedCodec.ifBlank { state.videoCodec },
                    frameRate = if (selectedFps > 0f) selectedFps else state.frameRate,
                    videoTracks = videoList.sortedByDescending { it.label.removeSuffix("p").toIntOrNull() ?: 0 },
                    audioTracks = audioList,
                    subtitleTracks = subtitleList
                )
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            if (error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
                exoPlayer?.seekToDefaultPosition()
                exoPlayer?.prepare()
                return
            }
            // Auto-failover to next Stremio stream if available
            if (!activeIsLocal && activeStreamIndex + 1 < activeStreams.size) {
                playResolvedStreamAt(activeStreamIndex + 1)
                return
            }
            _telemetry.update {
                it.copy(
                    isBuffering = false,
                    isPlaying = false,
                    errorMessage = "Playback issue (${error.errorCodeName}): ${error.localizedMessage ?: "Stream unreachable"}"
                )
            }
        }
    }

    private val analyticsListener = object : AnalyticsListener {
        override fun onVideoDecoderInitialized(
            eventTime: AnalyticsListener.EventTime,
            decoderName: String,
            initializedTimestampMs: Long,
            initializationDurationMs: Long
        ) {
            val isSoftware = decoderName.contains("c2.android", ignoreCase = true) ||
                decoderName.contains("OMX.google", ignoreCase = true) ||
                decoderName.contains("ffmpeg", ignoreCase = true)
            _telemetry.update {
                it.copy(
                    decoderName = decoderName,
                    isHardwareAccelerated = !isSoftware
                )
            }
        }
    }

    init {
        buildPlayer(currentProfile, hardwareDecoding, tunneledPlayback)
        mainHandler.post(telemetryTicker)
    }

    private fun friendlyCodecName(raw: String?): String {
        val s = raw?.lowercase() ?: return ""
        return when {
            s.contains("hevc") || s.contains("hvc") || s.contains("265") -> "HEVC/H.265"
            s.contains("av01") || s.contains("av1") -> "AV1"
            s.contains("vp9") -> "VP9"
            s.contains("avc") || s.contains("264") -> "H.264"
            else -> raw.substringAfter('/').uppercase()
        }
    }

    private fun releaseInternalPlayer() {
        exoPlayer?.removeListener(playerListener)
        exoPlayer?.removeAnalyticsListener(analyticsListener)
        exoPlayer?.release()
        exoPlayer = null
    }

    fun release() {
        mainHandler.removeCallbacks(telemetryTicker)
        releaseInternalPlayer()
        _playerFlow.value = null
    }
}
