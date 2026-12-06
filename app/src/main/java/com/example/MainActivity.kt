package com.example

import android.app.UiModeManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddLink
import androidx.compose.material.icons.rounded.CalendarViewWeek
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.SettingsInputAntenna
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.model.DeviceLayoutMode
import com.example.ui.components.AddManifestDialog
import com.example.ui.components.CastDeviceSheet
import com.example.ui.components.VideoPlayerSurface
import com.example.ui.screens.DeviceOnboardingScreen
import com.example.ui.screens.EpgGuideScreen
import com.example.ui.screens.LiveTvScreen
import com.example.ui.screens.LocalMediaScreen
import com.example.ui.screens.SourcesAndSettingsScreen
import com.example.ui.theme.PulseTvTheme
import com.example.ui.viewmodel.AppDestination
import com.example.ui.viewmodel.PulseTvViewModel

class MainActivity : AppCompatActivity() {

    private val viewModel: PulseTvViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIncomingIntent(intent)

        val isHardwareTv = detectAndroidTv(this)

        setContent {
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()
            val player by viewModel.playerFlow.collectAsStateWithLifecycle()
            val telemetry by viewModel.telemetryFlow.collectAsStateWithLifecycle()
            val availableStreams by viewModel.availableStreamsFlow.collectAsStateWithLifecycle()
            val selectedStreamIdx by viewModel.selectedStreamIndexFlow.collectAsStateWithLifecycle()
            val isMuted by viewModel.isMutedFlow.collectAsStateWithLifecycle()
            val castState by viewModel.castStateFlow.collectAsStateWithLifecycle()

            // Toggle true immersive sticky system bars when entering/exiting fullscreen playback
            LaunchedEffect(uiState.isFullscreenPlayer) {
                val controller = WindowCompat.getInsetsController(window, window.decorView)
                controller.systemBarsBehavior =
                    WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                if (uiState.isFullscreenPlayer) {
                    controller.hide(WindowInsetsCompat.Type.systemBars())
                } else {
                    controller.show(WindowInsetsCompat.Type.systemBars())
                }
            }

            PulseTvTheme(darkTheme = uiState.preferences.darkThemeEnabled) {
                BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                    val isLandscape = maxWidth > maxHeight
                    val detectedMode = when {
                        isHardwareTv -> DeviceLayoutMode.TV
                        maxWidth >= 780.dp -> DeviceLayoutMode.TABLET
                        else -> DeviceLayoutMode.MOBILE
                    }

                    val effectiveMode = when (uiState.preferences.layoutMode) {
                        DeviceLayoutMode.AUTO -> detectedMode
                        else -> uiState.preferences.layoutMode
                    }

                    if (!uiState.preferences.onboardingCompleted) {
                        DeviceOnboardingScreen(
                            detectedMode = detectedMode,
                            onContinue = { mode, manifestUrl ->
                                viewModel.completeOnboarding(mode, manifestUrl)
                            }
                        )
                    } else {
                        LaunchedEffect(uiState.allChannels.size) {
                            if (uiState.allChannels.isNotEmpty() && uiState.activeChannel == null && uiState.activeLocalMedia == null) {
                                viewModel.autoTuneInitialChannelIfIdle()
                            }
                        }

                        PulseTvAppShell(
                            viewModel = viewModel,
                            effectiveMode = effectiveMode,
                            isLandscape = isLandscape,
                            player = player,
                            telemetry = telemetry,
                            availableStreams = availableStreams,
                            selectedStreamIdx = selectedStreamIdx,
                            isMuted = isMuted,
                            castState = castState
                        )
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingIntent(intent)
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) {
            viewModel.playerManager.pause()
        }
    }

    private fun handleIncomingIntent(intent: Intent?) {
        val dataUri = intent?.data ?: return
        when (dataUri.scheme?.lowercase()) {
            "stremio" -> viewModel.importManifest(dataUri.toString(), null)
            "content", "file" -> {
                if (intent.type?.startsWith("video/") == true) {
                    viewModel.openLocalVideoUri(dataUri, this)
                }
            }
        }
    }

    /**
     * Hardware TV remote & keyboard navigation support:
     * CH+/CH-, Media Play/Pause, Guide shortcut, and 0-9 direct channel number zapping.
     */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_PAGE_UP -> {
                    viewModel.zapNextChannel()
                    return true
                }
                KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_PAGE_DOWN -> {
                    viewModel.zapPreviousChannel()
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                    viewModel.playerManager.togglePlayPause()
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                    viewModel.playerManager.seekBy(10_000L)
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_REWIND -> {
                    viewModel.playerManager.seekBy(-10_000L)
                    return true
                }
                KeyEvent.KEYCODE_MUTE -> {
                    viewModel.playerManager.toggleMute()
                    return true
                }
                KeyEvent.KEYCODE_GUIDE -> {
                    viewModel.navigateTo(AppDestination.EPG_GUIDE)
                    return true
                }
                in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> {
                    if (viewModel.uiState.value.isFullscreenPlayer) {
                        viewModel.onRemoteNumberKey(event.keyCode - KeyEvent.KEYCODE_0)
                        return true
                    }
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun detectAndroidTv(context: Context): Boolean {
        val uiModeManager = context.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
        val isTvMode = uiModeManager?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION
        val hasLeanback = context.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
        return isTvMode || hasLeanback
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PulseTvAppShell(
    viewModel: PulseTvViewModel,
    effectiveMode: DeviceLayoutMode,
    isLandscape: Boolean,
    player: androidx.media3.exoplayer.ExoPlayer?,
    telemetry: com.example.data.model.PlayerTelemetry,
    availableStreams: List<com.example.data.model.ResolvedStream>,
    selectedStreamIdx: Int,
    isMuted: Boolean,
    castState: com.example.data.model.CastUiState
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    // Handle Android Back cleanly for fullscreen exit and returning to Live TV
    BackHandler(enabled = uiState.isFullscreenPlayer || uiState.destination != AppDestination.LIVE_TV) {
        when {
            uiState.isFullscreenPlayer -> viewModel.setFullscreen(false)
            uiState.destination != AppDestination.LIVE_TV -> viewModel.navigateTo(AppDestination.LIVE_TV)
        }
    }

    val playerComposable: @Composable (Modifier) -> Unit = { mod ->
        VideoPlayerSurface(
            player = player,
            telemetry = telemetry,
            activeChannel = uiState.activeChannel,
            activeLocalMedia = uiState.activeLocalMedia,
            availableStreams = availableStreams,
            selectedStreamIndex = selectedStreamIdx,
            allChannelsForDrawer = uiState.allChannels,
            aspectMode = uiState.preferences.aspectMode,
            castState = castState,
            isFullscreen = uiState.isFullscreenPlayer,
            isResolvingStream = uiState.isResolvingStream,
            showTelemetryHud = uiState.preferences.showTelemetryHud,
            isMuted = isMuted,
            numericZapInput = uiState.numericZapInput,
            onToggleFullscreen = { viewModel.setFullscreen(!uiState.isFullscreenPlayer) },
            onTogglePlayPause = { viewModel.playerManager.togglePlayPause() },
            onToggleMute = { viewModel.playerManager.toggleMute() },
            onSeekTo = { viewModel.playerManager.seekTo(it) },
            onSeekBy = { viewModel.playerManager.seekBy(it) },
            onJumpLiveEdge = { viewModel.playerManager.seekToLiveEdge() },
            onZapNext = { viewModel.zapNextChannel() },
            onZapPrevious = { viewModel.zapPreviousChannel() },
            onTuneChannel = { viewModel.tuneChannel(it, enterFullscreen = uiState.isFullscreenPlayer) },
            onToggleFavorite = { uiState.activeChannel?.channel?.let { viewModel.toggleFavorite(it) } },
            onSpeedChange = { viewModel.setPlaybackSpeed(it) },
            onSelectStream = { viewModel.selectStreamSource(it) },
            onSelectVideoTrack = { viewModel.selectVideoTrack(it) },
            onSelectAudioTrack = { viewModel.selectAudioTrack(it) },
            onSelectSubtitleTrack = { viewModel.selectSubtitleTrack(it) },
            onCycleAspectMode = { viewModel.cycleAspectMode() },
            onOpenCast = { viewModel.openCastSheet(true) },
            modifier = mod
        )
    }

    // Fullscreen Broadcast Cinema Mode
    if (uiState.isFullscreenPlayer) {
        Box(modifier = Modifier.fillMaxSize()) {
            playerComposable(Modifier.fillMaxSize())
        }
    } else {
        val useNavigationRail = effectiveMode == DeviceLayoutMode.TV ||
            effectiveMode == DeviceLayoutMode.TABLET ||
            isLandscape

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            topBar = {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background
                    ),
                    title = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.LiveTv,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Text("PulseTV", style = MaterialTheme.typography.titleLarge)
                            Surface(
                                color = MaterialTheme.colorScheme.primaryContainer,
                                shape = RoundedCornerShape(6.dp)
                            ) {
                                Text(
                                    text = when (effectiveMode) {
                                        DeviceLayoutMode.TV -> "TV"
                                        DeviceLayoutMode.TABLET -> "SPLIT"
                                        else -> "LIVE"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                    },
                    actions = {
                        IconButton(
                            onClick = { viewModel.openAddManifestDialog(true) },
                            modifier = Modifier.testTag("topbar_add_manifest_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AddLink,
                                contentDescription = "Add Stremio Manifest",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                        IconButton(
                            onClick = { viewModel.openCastSheet(true) },
                            modifier = Modifier.testTag("topbar_cast_button")
                        ) {
                            Icon(
                                imageVector = if (castState.isConnected) Icons.Rounded.CastConnected else Icons.Rounded.Cast,
                                contentDescription = "Cast",
                                tint = if (castState.isConnected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                )
            },
            bottomBar = {
                if (!useNavigationRail) {
                    NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                        AppDestination.entries.forEach { dest ->
                            NavigationBarItem(
                                selected = uiState.destination == dest,
                                onClick = { viewModel.navigateTo(dest) },
                                icon = { Icon(dest.icon(), contentDescription = dest.label) },
                                label = { Text(dest.label, maxLines = 1) },
                                modifier = Modifier.testTag("nav_${dest.route}")
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useNavigationRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxHeight()
                    ) {
                        AppDestination.entries.forEach { dest ->
                            NavigationRailItem(
                                selected = uiState.destination == dest,
                                onClick = { viewModel.navigateTo(dest) },
                                icon = { Icon(dest.icon(), contentDescription = dest.label) },
                                label = { Text(dest.label) },
                                modifier = Modifier.testTag("rail_${dest.route}")
                            )
                        }
                    }
                }

                Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    // Status / Error Toast Banner
                    AnimatedVisibility(visible = !uiState.statusBanner.isNullOrBlank() || !uiState.errorBanner.isNullOrBlank()) {
                        val isError = !uiState.errorBanner.isNullOrBlank()
                        val msg = uiState.errorBanner ?: uiState.statusBanner ?: ""
                        Surface(
                            color = if (isError) MaterialTheme.colorScheme.error.copy(alpha = 0.18f)
                            else MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 4.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = msg,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(
                                    onClick = { viewModel.dismissBanners() },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Dismiss", modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.background)
                    ) {
                        when (uiState.destination) {
                            AppDestination.LIVE_TV -> LiveTvScreen(
                                channels = uiState.filteredChannels,
                                activeChannel = uiState.activeChannel,
                                filters = uiState.filters,
                                categories = uiState.categories,
                                languages = uiState.languages,
                                isFavoritesScreen = false,
                                isTvLayout = effectiveMode == DeviceLayoutMode.TV,
                                onTuneChannel = { ch, full -> viewModel.tuneChannel(ch, full) },
                                onToggleFavorite = { viewModel.toggleFavorite(it) },
                                onSearchChange = { viewModel.updateSearch(it) },
                                onSelectQuality = { viewModel.selectQualityFilter(it) },
                                onSelectCategory = { viewModel.selectCategoryFilter(it) },
                                onSelectLanguage = { viewModel.selectLanguageFilter(it) },
                                onClearFilters = { viewModel.clearFilters() },
                                onOpenAddManifest = { viewModel.openAddManifestDialog(true) },
                                playerSlot = playerComposable
                            )

                            AppDestination.EPG_GUIDE -> EpgGuideScreen(
                                channels = uiState.filteredChannels,
                                activeChannelId = uiState.activeChannel?.channel?.id,
                                filters = uiState.filters,
                                categories = uiState.categories,
                                languages = uiState.languages,
                                isRefreshingEpg = uiState.isRefreshingEpg,
                                onTuneChannel = { ch, full -> viewModel.tuneChannel(ch, full) },
                                onToggleFavorite = { viewModel.toggleFavorite(it) },
                                onSearchChange = { viewModel.updateSearch(it) },
                                onSelectQuality = { viewModel.selectQualityFilter(it) },
                                onSelectCategory = { viewModel.selectCategoryFilter(it) },
                                onSelectLanguage = { viewModel.selectLanguageFilter(it) },
                                onClearFilters = { viewModel.clearFilters() },
                                onRefreshEpg = { viewModel.refreshAllEpg() }
                            )

                            AppDestination.FAVORITES -> LiveTvScreen(
                                channels = uiState.favoriteChannels,
                                activeChannel = uiState.activeChannel,
                                filters = uiState.filters,
                                categories = uiState.categories,
                                languages = uiState.languages,
                                isFavoritesScreen = true,
                                isTvLayout = effectiveMode == DeviceLayoutMode.TV,
                                onTuneChannel = { ch, full -> viewModel.tuneChannel(ch, full) },
                                onToggleFavorite = { viewModel.toggleFavorite(it) },
                                onSearchChange = { viewModel.updateSearch(it) },
                                onSelectQuality = { viewModel.selectQualityFilter(it) },
                                onSelectCategory = { viewModel.selectCategoryFilter(it) },
                                onSelectLanguage = { viewModel.selectLanguageFilter(it) },
                                onClearFilters = { viewModel.clearFilters() },
                                onOpenAddManifest = { viewModel.openAddManifestDialog(true) },
                                playerSlot = playerComposable
                            )

                            AppDestination.LOCAL_MEDIA -> LocalMediaScreen(
                                localMediaLibrary = uiState.localMediaLibrary,
                                currentPlaybackSpeed = uiState.preferences.defaultPlaybackSpeed,
                                onOpenLocalUri = { uri -> viewModel.openLocalVideoUri(uri, context) },
                                onPlaySavedLocal = { viewModel.playSavedLocalMedia(it) },
                                onDeleteLocal = { viewModel.deleteLocalMedia(it) },
                                onSetPlaybackSpeed = { viewModel.setPlaybackSpeed(it) }
                            )

                            AppDestination.SOURCES -> SourcesAndSettingsScreen(
                                addons = uiState.addons,
                                preferences = uiState.preferences,
                                isRefreshingEpg = uiState.isRefreshingEpg,
                                onOpenAddManifest = { viewModel.openAddManifestDialog(true) },
                                onRefreshEpg = { viewModel.refreshAllEpg() },
                                onToggleAddon = { addon, enabled -> viewModel.toggleAddonEnabled(addon, enabled) },
                                onRemoveAddon = { viewModel.removeAddon(it) },
                                onSelectLayoutMode = { viewModel.setLayoutMode(it) },
                                onSelectBufferProfile = { viewModel.setBufferProfile(it) },
                                onToggleHardwareDecoding = { viewModel.setHardwareDecoding(it) },
                                onToggleTunneledPlayback = { viewModel.setTunneledPlayback(it) },
                                onToggleTelemetryHud = { viewModel.setShowTelemetryHud(it) },
                                onToggleDarkTheme = { viewModel.setDarkTheme(it) }
                            )
                        }
                    }
                }
            }
        }
    }

    if (uiState.showAddManifestDialog) {
        AddManifestDialog(
            isLoading = uiState.isImportingManifest,
            errorMessage = uiState.errorBanner,
            onDismiss = {
                viewModel.dismissBanners()
                viewModel.openAddManifestDialog(false)
            },
            onImport = { manifestUrl, epgUrl ->
                viewModel.importManifest(manifestUrl, epgUrl)
            }
        )
    }

    if (uiState.showCastSheet) {
        CastDeviceSheet(
            castState = castState,
            onDismiss = { viewModel.openCastSheet(false) },
            onSelectDevice = { viewModel.selectCastDevice(it) },
            onDisconnect = { viewModel.disconnectCast() },
            onLaunchExternalCast = { viewModel.launchExternalCast(context) }
        )
    }
}

private fun AppDestination.icon(): ImageVector = when (this) {
    AppDestination.LIVE_TV -> Icons.Rounded.LiveTv
    AppDestination.EPG_GUIDE -> Icons.Rounded.CalendarViewWeek
    AppDestination.FAVORITES -> Icons.Rounded.Star
    AppDestination.LOCAL_MEDIA -> Icons.Rounded.FolderOpen
    AppDestination.SOURCES -> Icons.Rounded.SettingsInputAntenna
}
