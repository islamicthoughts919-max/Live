package com.example.ui.components

import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.List
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.example.data.model.AspectMode
import com.example.data.model.CastUiState
import com.example.data.model.ChannelWithNowPlaying
import com.example.data.model.LocalMediaEntity
import com.example.data.model.PlayerTelemetry
import com.example.data.model.ResolvedStream
import com.example.data.model.TrackOption
import com.example.ui.theme.LiveCrimson
import com.example.ui.theme.LiveEmerald
import kotlinx.coroutines.delay

@OptIn(UnstableApi::class)
@Composable
fun VideoPlayerSurface(
    player: ExoPlayer?,
    telemetry: PlayerTelemetry,
    activeChannel: ChannelWithNowPlaying?,
    activeLocalMedia: LocalMediaEntity?,
    availableStreams: List<ResolvedStream>,
    selectedStreamIndex: Int,
    allChannelsForDrawer: List<ChannelWithNowPlaying>,
    aspectMode: AspectMode,
    castState: CastUiState,
    isFullscreen: Boolean,
    isResolvingStream: Boolean,
    showTelemetryHud: Boolean,
    isMuted: Boolean,
    numericZapInput: String,
    onToggleFullscreen: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onToggleMute: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onSeekBy: (Long) -> Unit,
    onJumpLiveEdge: () -> Unit,
    onZapNext: () -> Unit,
    onZapPrevious: () -> Unit,
    onTuneChannel: (ChannelWithNowPlaying) -> Unit,
    onToggleFavorite: () -> Unit,
    onSpeedChange: (Float) -> Unit,
    onSelectStream: (Int) -> Unit,
    onSelectVideoTrack: (TrackOption?) -> Unit,
    onSelectAudioTrack: (TrackOption?) -> Unit,
    onSelectSubtitleTrack: (TrackOption?) -> Unit,
    onCycleAspectMode: () -> Unit,
    onOpenCast: () -> Unit,
    modifier: Modifier = Modifier
) {
    var controlsVisible by remember { mutableStateOf(true) }
    var showChannelDrawer by remember { mutableStateOf(false) }
    var showSpeedSheet by remember { mutableStateOf(false) }
    var showTracksSheet by remember { mutableStateOf(false) }
    var dragAccumulated by remember { mutableFloatStateOf(0f) }

    // Auto-hide OSD overlay after 4.5s while playing
    LaunchedEffect(controlsVisible, telemetry.isPlaying, activeChannel?.channel?.id, showChannelDrawer) {
        if (controlsVisible && telemetry.isPlaying && !showChannelDrawer) {
            delay(4500L)
            controlsVisible = false
        }
    }

    // Briefly reveal OSD zap banner whenever channel changes
    LaunchedEffect(activeChannel?.channel?.id, activeLocalMedia?.uriString) {
        controlsVisible = true
    }

    Box(
        modifier = modifier
            .background(Color.Black)
            .pointerInput(isFullscreen, activeChannel?.channel?.id) {
                detectVerticalDragGestures(
                    onDragEnd = {
                        if (activeChannel != null) {
                            if (dragAccumulated < -110f) onZapNext()
                            else if (dragAccumulated > 110f) onZapPrevious()
                        }
                        dragAccumulated = 0f
                    },
                    onVerticalDrag = { _, dragAmount ->
                        dragAccumulated += dragAmount
                    }
                )
            }
            .clickable { controlsVisible = !controlsVisible }
            .testTag("video_player_container")
    ) {
        if (player != null) {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        useController = false
                        keepScreenOn = true
                        this.player = player
                    }
                },
                update = { view ->
                    if (view.player !== player) {
                        view.player = player
                    }
                    view.resizeMode = when (aspectMode) {
                        AspectMode.FIT -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                        AspectMode.FILL -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                        AspectMode.ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                        AspectMode.RATIO_16_9 -> AspectRatioFrameLayout.RESIZE_MODE_FIXED_WIDTH
                        AspectMode.RATIO_4_3 -> AspectRatioFrameLayout.RESIZE_MODE_FIXED_HEIGHT
                    }
                },
                onRelease = { view ->
                    view.player = null
                },
                modifier = Modifier.fillMaxSize()
            )
        }

        // Buffering or Stream Resolution Indicator
        if (telemetry.isBuffering || isResolvingStream) {
            Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CircularProgressIndicator(
                    color = MaterialTheme.colorScheme.primary,
                    strokeWidth = 3.dp,
                    modifier = Modifier.size(36.dp)
                )
                Text(
                    text = if (isResolvingStream) "Resolving Stremio stream…" else "Buffering low-latency feed…",
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White
                )
            }
        }

        // Error Recovery Banner
        if (!telemetry.errorMessage.isNullOrBlank()) {
            Surface(
                color = Color(0xCC1B0A0A),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(20.dp)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = telemetry.errorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Surface(
                            color = MaterialTheme.colorScheme.primary,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { onJumpLiveEdge() }
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                            ) {
                                Icon(Icons.Rounded.Refresh, contentDescription = null, tint = Color.Black, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Reconnect", style = MaterialTheme.typography.labelLarge, color = Color.Black)
                            }
                        }
                        if (activeChannel != null) {
                            Surface(
                                color = Color.White.copy(alpha = 0.16f),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { onZapNext() }
                            ) {
                                Text(
                                    text = "Next Channel",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = Color.White,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        // Direct TV Remote Number Zap OSD Badge (e.g. "CH 102")
        if (numericZapInput.isNotEmpty()) {
            Surface(
                color = Color(0xDD090C12),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(16.dp)
            ) {
                Text(
                    text = "CH $numericZapInput",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp)
                )
            }
        }

        // OSD Controls Overlay
        AnimatedVisibility(
            visible = controlsVisible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color(0xBB090C12),
                                Color.Transparent,
                                Color.Transparent,
                                Color(0xDD090C12)
                            )
                        )
                    )
            ) {
                // Top OSD Bar: Channel Info + Hardware/Latency Telemetry + Actions
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .then(if (isFullscreen) Modifier.statusBarsPadding() else Modifier)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (activeChannel != null) {
                                Surface(
                                    color = LiveCrimson,
                                    shape = RoundedCornerShape(5.dp)
                                ) {
                                    Text(
                                        text = "LIVE",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color.White,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                                Text(
                                    text = "${activeChannel.channel.channelNumber} • ${activeChannel.channel.name}",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            } else if (activeLocalMedia != null) {
                                Surface(
                                    color = MaterialTheme.colorScheme.secondary,
                                    shape = RoundedCornerShape(5.dp)
                                ) {
                                    Text(
                                        text = "LOCAL",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color.Black,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                                Text(
                                    text = activeLocalMedia.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            } else {
                                Text(
                                    text = "Select a channel to start watching",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = Color.White
                                )
                            }
                        }

                        if (showTelemetryHud && (telemetry.videoHeight > 0 || telemetry.videoCodec.isNotBlank())) {
                            Spacer(Modifier.height(3.dp))
                            val hwTag = if (telemetry.isHardwareAccelerated) "HW" else "SW"
                            val resTag = if (telemetry.videoHeight > 0) "${telemetry.videoWidth}×${telemetry.videoHeight}" else ""
                            val fpsTag = if (telemetry.frameRate > 0f) "${telemetry.frameRate.toInt()}fps" else ""
                            val speedTag = "${String.format("%.2f", telemetry.playbackSpeed).trimEnd('0').trimEnd('.')}x"
                            val hudLine = listOf(hwTag, resTag, telemetry.videoCodec, fpsTag, speedTag)
                                .filter { it.isNotBlank() }
                                .joinToString(" • ")
                            Text(
                                text = hudLine,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = onToggleMute,
                            modifier = Modifier
                                .tvFocusable(shape = CircleShape)
                                .testTag("player_mute_button")
                        ) {
                            Icon(
                                imageVector = if (isMuted) Icons.Rounded.VolumeOff else Icons.Rounded.VolumeUp,
                                contentDescription = if (isMuted) "Unmute" else "Mute",
                                tint = if (isMuted) LiveCrimson else Color.White
                            )
                        }
                        if (activeChannel != null) {
                            IconButton(
                                onClick = onToggleFavorite,
                                modifier = Modifier
                                    .tvFocusable(shape = CircleShape)
                                    .testTag("player_favorite_button")
                            ) {
                                Icon(
                                    imageVector = if (activeChannel.channel.isFavorite) Icons.Rounded.Star else Icons.Rounded.StarOutline,
                                    contentDescription = "Toggle Favorite",
                                    tint = if (activeChannel.channel.isFavorite) MaterialTheme.colorScheme.secondary else Color.White
                                )
                            }
                        }
                        IconButton(
                            onClick = onOpenCast,
                            modifier = Modifier
                                .tvFocusable(shape = CircleShape)
                                .testTag("player_cast_button")
                        ) {
                            Icon(
                                imageVector = if (castState.isConnected) Icons.Rounded.CastConnected else Icons.Rounded.Cast,
                                contentDescription = "Cast",
                                tint = if (castState.isConnected) MaterialTheme.colorScheme.primary else Color.White
                            )
                        }
                        if (isFullscreen && allChannelsForDrawer.isNotEmpty()) {
                            IconButton(
                                onClick = { showChannelDrawer = !showChannelDrawer },
                                modifier = Modifier
                                    .tvFocusable(shape = CircleShape)
                                    .testTag("player_channel_drawer_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.List,
                                    contentDescription = "Channel Drawer",
                                    tint = Color.White
                                )
                            }
                        }
                        IconButton(
                            onClick = onToggleFullscreen,
                            modifier = Modifier
                                .tvFocusable(shape = CircleShape)
                                .testTag("player_fullscreen_button")
                        ) {
                            Icon(
                                imageVector = if (isFullscreen) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
                                contentDescription = if (isFullscreen) "Exit Fullscreen" else "Fullscreen",
                                tint = Color.White
                            )
                        }
                    }
                }

                // Center Transport & Channel Zapping Controls
                Row(
                    modifier = Modifier.align(Alignment.Center),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    if (activeChannel != null) {
                        Surface(
                            color = Color(0x99090C12),
                            shape = CircleShape,
                            modifier = Modifier
                                .size(48.dp)
                                .tvFocusable(shape = CircleShape)
                                .clickable { onZapPrevious() }
                                .testTag("player_ch_down_button")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "Previous Channel", tint = Color.White)
                            }
                        }
                    } else if (activeLocalMedia != null) {
                        Surface(
                            color = Color(0x99090C12),
                            shape = CircleShape,
                            modifier = Modifier
                                .size(48.dp)
                                .tvFocusable(shape = CircleShape)
                                .clickable { onSeekBy(-10_000L) }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(Icons.Rounded.FastRewind, contentDescription = "Rewind 10s", tint = Color.White)
                            }
                        }
                    }

                    Surface(
                        color = MaterialTheme.colorScheme.primary,
                        shape = CircleShape,
                        modifier = Modifier
                            .size(56.dp)
                            .tvFocusable(shape = CircleShape)
                            .clickable { onTogglePlayPause() }
                            .testTag("player_play_pause_button")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (telemetry.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = if (telemetry.isPlaying) "Pause" else "Play",
                                tint = Color.Black,
                                modifier = Modifier.size(30.dp)
                            )
                        }
                    }

                    if (activeChannel != null) {
                        Surface(
                            color = Color(0x99090C12),
                            shape = CircleShape,
                            modifier = Modifier
                                .size(48.dp)
                                .tvFocusable(shape = CircleShape)
                                .clickable { onZapNext() }
                                .testTag("player_ch_up_button")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = "Next Channel", tint = Color.White)
                            }
                        }
                    } else if (activeLocalMedia != null) {
                        Surface(
                            color = Color(0x99090C12),
                            shape = CircleShape,
                            modifier = Modifier
                                .size(48.dp)
                                .tvFocusable(shape = CircleShape)
                                .clickable { onSeekBy(10_000L) }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(Icons.Rounded.FastForward, contentDescription = "Forward 10s", tint = Color.White)
                            }
                        }
                    }
                }

                // Bottom OSD Bar: EPG Now/Next OR Seekbar + Speed + Tracks + Aspect + Live Edge
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (activeLocalMedia != null || (telemetry.durationMs > 0L && !telemetry.isLive)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = formatDurationClock(telemetry.currentPositionMs),
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White
                            )
                            Slider(
                                value = if (telemetry.durationMs > 0L) {
                                    (telemetry.currentPositionMs.toFloat() / telemetry.durationMs.toFloat()).coerceIn(0f, 1f)
                                } else 0f,
                                onValueChange = { frac ->
                                    if (telemetry.durationMs > 0L) {
                                        onSeekTo((frac * telemetry.durationMs).toLong())
                                    }
                                },
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = formatDurationClock(telemetry.durationMs),
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White
                            )
                        }
                    } else if (activeChannel?.currentProgram != null) {
                        val prog = activeChannel.currentProgram
                        val now = System.currentTimeMillis()
                        val progress = ((now - prog.startTimeMs).toFloat() /
                            (prog.endTimeMs - prog.startTimeMs).coerceAtLeast(1L).toFloat()).coerceIn(0f, 1f)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Now: ${prog.title}",
                                style = MaterialTheme.typography.labelLarge,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            activeChannel.nextProgram?.let { next ->
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    text = "Next: ${next.title}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color(0xFFB8C7DC),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        LinearProgressIndicator(
                            progress = { progress },
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = Color.White.copy(alpha = 0.2f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(3.dp)
                                .clip(RoundedCornerShape(2.dp))
                        )
                    }

                    // Action Pills Row: Speed, Quality/Tracks, Aspect, Live Edge
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        item {
                            PlayerControlPill(
                                icon = Icons.Rounded.Speed,
                                label = "${String.format("%.2f", telemetry.playbackSpeed).trimEnd('0').trimEnd('.')}x",
                                onClick = { showSpeedSheet = true },
                                tag = "player_speed_button"
                            )
                        }
                        item {
                            PlayerControlPill(
                                icon = Icons.Rounded.HighQuality,
                                label = if (availableStreams.size > 1) {
                                    "Streams (${availableStreams.size})"
                                } else "Tracks",
                                onClick = { showTracksSheet = true },
                                tag = "player_tracks_button"
                            )
                        }
                        item {
                            PlayerControlPill(
                                icon = Icons.Rounded.AspectRatio,
                                label = aspectMode.label,
                                onClick = onCycleAspectMode,
                                tag = "player_aspect_button"
                            )
                        }
                        if (activeChannel != null) {
                            item {
                                PlayerControlPill(
                                    icon = Icons.Rounded.Refresh,
                                    label = if (telemetry.liveOffsetMs > 0L) {
                                        "Live (${String.format("%.1f", telemetry.liveOffsetMs / 1000f)}s)"
                                    } else "Sync Live",
                                    accent = LiveEmerald,
                                    onClick = onJumpLiveEdge,
                                    tag = "player_sync_live_button"
                                )
                            }
                        }
                    }
                }
            }
        }

        // Mini In-Player Channel Drawer for Instant Zapping while watching Fullscreen
        AnimatedVisibility(
            visible = showChannelDrawer && isFullscreen,
            enter = slideInHorizontally { it },
            exit = slideOutHorizontally { it },
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .fillMaxHeight()
                .width(300.dp)
        ) {
            Surface(
                color = Color(0xEE0D131F),
                modifier = Modifier.fillMaxSize()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .padding(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Quick Channel Zap", style = MaterialTheme.typography.titleMedium, color = Color.White)
                        IconButton(onClick = { showChannelDrawer = false }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Close Drawer", tint = Color.White)
                        }
                    }
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        contentPadding = PaddingValues(vertical = 8.dp)
                    ) {
                        items(allChannelsForDrawer, key = { it.channel.id }) { item ->
                            val isCurrent = item.channel.id == activeChannel?.channel?.id
                            Surface(
                                color = if (isCurrent) MaterialTheme.colorScheme.primaryContainer else Color.White.copy(alpha = 0.06f),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .tvFocusable(shape = RoundedCornerShape(10.dp))
                                    .clickable {
                                        onTuneChannel(item)
                                        showChannelDrawer = false
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = item.channel.channelNumber.toString(),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = item.channel.name,
                                            style = MaterialTheme.typography.titleSmall,
                                            color = Color.White,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = item.currentProgram?.title ?: item.channel.category,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = Color(0xFF94A3B8),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Text(
                                        text = qualityShortLabel(item.channel.quality),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = qualityBadgeColor(item.channel.quality)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showSpeedSheet) {
        PlaybackSpeedBottomSheet(
            currentSpeed = telemetry.playbackSpeed,
            onSpeedSelected = { onSpeedChange(it) },
            onDismiss = { showSpeedSheet = false }
        )
    }

    if (showTracksSheet) {
        StreamAndTracksBottomSheet(
            availableStreams = availableStreams,
            selectedStreamIndex = selectedStreamIndex,
            telemetry = telemetry,
            onSelectStream = {
                onSelectStream(it)
                showTracksSheet = false
            },
            onSelectVideoTrack = onSelectVideoTrack,
            onSelectAudioTrack = onSelectAudioTrack,
            onSelectSubtitleTrack = onSelectSubtitleTrack,
            onDismiss = { showTracksSheet = false }
        )
    }
}

@Composable
private fun PlayerControlPill(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    accent: Color = Color.White,
    onClick: () -> Unit,
    tag: String
) {
    Surface(
        color = Color(0x99141C2B),
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier
            .tvFocusable(shape = RoundedCornerShape(10.dp))
            .clickable { onClick() }
            .testTag(tag)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(16.dp))
            Text(label, style = MaterialTheme.typography.labelMedium, color = Color.White)
        }
    }
}

@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlaybackSpeedBottomSheet(
    currentSpeed: Float,
    onSpeedSelected: (Float) -> Unit,
    onDismiss: () -> Unit
) {
    val presets = listOf(0.25f, 0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f, 2.5f)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = "Playback Speed • ${String.format("%.2f", currentSpeed)}x",
                style = MaterialTheme.typography.titleLarge
            )
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(presets) { speed ->
                    FilterChip(
                        selected = kotlin.math.abs(currentSpeed - speed) < 0.03f,
                        onClick = { onSpeedSelected(speed) },
                        label = { Text("${speed}x") }
                    )
                }
            }
            Slider(
                value = currentSpeed.coerceIn(0.25f, 3.0f),
                onValueChange = { onSpeedSelected((it * 20).toInt() / 20f) },
                valueRange = 0.25f..3.0f
            )
            Text(
                text = "Fine-tune from 0.25x slow-motion up to 3.0x fast catch-up (supported on DVR timeshift & local files).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(16.dp))
        }
    }
}

@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StreamAndTracksBottomSheet(
    availableStreams: List<ResolvedStream>,
    selectedStreamIndex: Int,
    telemetry: PlayerTelemetry,
    onSelectStream: (Int) -> Unit,
    onSelectVideoTrack: (TrackOption?) -> Unit,
    onSelectAudioTrack: (TrackOption?) -> Unit,
    onSelectSubtitleTrack: (TrackOption?) -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Text("Streams, Quality & Tracks", style = MaterialTheme.typography.titleLarge)
            }
            if (availableStreams.isNotEmpty()) {
                item {
                    Text(
                        text = "Stremio Add-on Streams",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                itemsIndexed(availableStreams) { idx, stream ->
                    FilterChip(
                        selected = idx == selectedStreamIndex,
                        onClick = { onSelectStream(idx) },
                        label = { Text("${stream.quality.label} • ${stream.name} — ${stream.description}", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
            if (telemetry.videoTracks.isNotEmpty()) {
                item {
                    Text("Adaptive Video Quality", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.height(6.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        item {
                            FilterChip(
                                selected = telemetry.videoTracks.none { it.isSelected },
                                onClick = { onSelectVideoTrack(null) },
                                label = { Text("Auto (ABR)") }
                            )
                        }
                        items(telemetry.videoTracks, key = { it.id }) { track ->
                            FilterChip(
                                selected = track.isSelected,
                                onClick = { onSelectVideoTrack(track) },
                                label = { Text(if (track.detail.isNotBlank()) "${track.label} (${track.detail})" else track.label) }
                            )
                        }
                    }
                }
            }
            if (telemetry.audioTracks.isNotEmpty()) {
                item {
                    Text("Audio Language", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.height(6.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(telemetry.audioTracks, key = { it.id }) { track ->
                            FilterChip(
                                selected = track.isSelected,
                                onClick = { onSelectAudioTrack(track) },
                                label = { Text(track.label) }
                            )
                        }
                    }
                }
            }
            item {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Rounded.ClosedCaption, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                    Text("Subtitles / Captions", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                }
                Spacer(Modifier.height(6.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        FilterChip(
                            selected = telemetry.subtitleTracks.none { it.isSelected },
                            onClick = { onSelectSubtitleTrack(null) },
                            label = { Text("Off") }
                        )
                    }
                    items(telemetry.subtitleTracks, key = { it.id }) { track ->
                        FilterChip(
                            selected = track.isSelected,
                            onClick = { onSelectSubtitleTrack(track) },
                            label = { Text(track.label) }
                        )
                    }
                }
            }
            item { Spacer(Modifier.height(20.dp)) }
        }
    }
}
