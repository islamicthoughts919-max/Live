package com.example.ui.viewmodel

import android.app.Application
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.C
import androidx.media3.exoplayer.ExoPlayer
import com.example.data.local.PulseTvDatabase
import com.example.data.local.UserPreferences
import com.example.data.local.UserPreferencesRepository
import com.example.data.model.AspectMode
import com.example.data.model.BufferProfile
import com.example.data.model.CastUiState
import com.example.data.model.ChannelEntity
import com.example.data.model.ChannelWithNowPlaying
import com.example.data.model.DeviceLayoutMode
import com.example.data.model.EpgProgramEntity
import com.example.data.model.LocalMediaEntity
import com.example.data.model.PlayerTelemetry
import com.example.data.model.ResolvedStream
import com.example.data.model.StremioAddonEntity
import com.example.data.model.TrackOption
import com.example.data.model.VideoQuality
import com.example.data.repository.TvRepository
import com.example.player.CastManager
import com.example.player.TvPlayerManager
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class AppDestination(val route: String, val label: String) {
    LIVE_TV("live_tv", "Live TV"),
    EPG_GUIDE("epg_guide", "EPG Guide"),
    FAVORITES("favorites", "Favorites"),
    LOCAL_MEDIA("local_media", "Local"),
    SOURCES("sources", "Sources")
}

data class FilterState(
    val searchQuery: String = "",
    val selectedQuality: VideoQuality = VideoQuality.ALL,
    val selectedCategory: String = "All",
    val selectedLanguage: String = "All",
    val favoritesOnly: Boolean = false
)

data class PulseTvUiState(
    val destination: AppDestination = AppDestination.LIVE_TV,
    val isFullscreenPlayer: Boolean = false,
    val preferences: UserPreferences = UserPreferences(),
    val addons: List<StremioAddonEntity> = emptyList(),
    val allChannels: List<ChannelWithNowPlaying> = emptyList(),
    val filteredChannels: List<ChannelWithNowPlaying> = emptyList(),
    val favoriteChannels: List<ChannelWithNowPlaying> = emptyList(),
    val categories: List<String> = listOf("All"),
    val languages: List<String> = listOf("All"),
    val filters: FilterState = FilterState(),
    val activeChannel: ChannelWithNowPlaying? = null,
    val activeLocalMedia: LocalMediaEntity? = null,
    val localMediaLibrary: List<LocalMediaEntity> = emptyList(),
    val isResolvingStream: Boolean = false,
    val isImportingManifest: Boolean = false,
    val isRefreshingEpg: Boolean = false,
    val statusBanner: String? = null,
    val errorBanner: String? = null,
    val numericZapInput: String = "",
    val showAddManifestDialog: Boolean = false,
    val showCastSheet: Boolean = false
)

class PulseTvViewModel(application: Application) : AndroidViewModel(application) {

    private val database = PulseTvDatabase.getInstance(application)
    private val repository = TvRepository(database.pulseTvDao())
    private val prefsRepo = UserPreferencesRepository(application)
    val playerManager = TvPlayerManager(application)
    val castManager = CastManager(application)

    private val _filters = MutableStateFlow(FilterState())
    private val _destination = MutableStateFlow(AppDestination.LIVE_TV)
    private val _isFullscreen = MutableStateFlow(false)
    private val _activeChannelId = MutableStateFlow<String?>(null)
    private val _activeLocalMedia = MutableStateFlow<LocalMediaEntity?>(null)
    private val _isResolvingStream = MutableStateFlow(false)
    private val _isImportingManifest = MutableStateFlow(false)
    private val _isRefreshingEpg = MutableStateFlow(false)
    private val _statusBanner = MutableStateFlow<String?>(null)
    private val _errorBanner = MutableStateFlow<String?>(null)
    private val _numericZapInput = MutableStateFlow("")
    private val _showAddManifestDialog = MutableStateFlow(false)
    private val _showCastSheet = MutableStateFlow(false)

    val playerFlow: StateFlow<ExoPlayer?> = playerManager.playerFlow
    val telemetryFlow: StateFlow<PlayerTelemetry> = playerManager.telemetry
    val availableStreamsFlow: StateFlow<List<ResolvedStream>> = playerManager.availableStreams
    val selectedStreamIndexFlow: StateFlow<Int> = playerManager.selectedStreamIndex
    val isMutedFlow: StateFlow<Boolean> = playerManager.isMuted
    val castStateFlow: StateFlow<CastUiState> = castManager.castState

    private var zapTimerJob: Job? = null
    private var prefetchJob: Job? = null
    private var lastProgressSavedAt: Long = 0L

    private val channelsWithEpgFlow = combine(
        repository.channelsFlow,
        repository.observeEpgWindow()
    ) { channels, programs ->
        val now = System.currentTimeMillis()
        val byChannel = programs.groupBy { it.channelId }
        channels.map { ch ->
            val list = byChannel[ch.id].orEmpty().sortedBy { it.startTimeMs }
            val current = list.firstOrNull { now in it.startTimeMs..it.endTimeMs }
                ?: list.firstOrNull { it.endTimeMs > now }
            val next = if (current != null) {
                list.firstOrNull { it.startTimeMs >= current.endTimeMs }
            } else {
                list.getOrNull(1)
            }
            ChannelWithNowPlaying(
                channel = ch,
                currentProgram = current,
                nextProgram = next,
                upcomingPrograms = list
            )
        }
    }

    private data class CoreDataBundle(
        val prefs: UserPreferences,
        val addons: List<StremioAddonEntity>,
        val channels: List<ChannelWithNowPlaying>,
        val localMedia: List<LocalMediaEntity>,
        val filters: FilterState
    )

    private val coreDataFlow = combine(
        prefsRepo.preferencesFlow,
        repository.addonsFlow,
        channelsWithEpgFlow,
        repository.localMediaFlow,
        _filters
    ) { prefs, addons, channels, localMedia, filters ->
        CoreDataBundle(prefs, addons, channels, localMedia, filters)
    }

    private data class NavigationOverlayBundle(
        val destination: AppDestination,
        val isFullscreen: Boolean,
        val activeChannelId: String?,
        val activeLocal: LocalMediaEntity?,
        val numericZap: String
    )

    private val navOverlayFlow = combine(
        _destination,
        _isFullscreen,
        _activeChannelId,
        _activeLocalMedia,
        _numericZapInput
    ) { dest, full, chId, local, zap ->
        NavigationOverlayBundle(dest, full, chId, local, zap)
    }

    private data class TransientFeedbackBundle(
        val isResolving: Boolean,
        val isImporting: Boolean,
        val isRefreshing: Boolean,
        val status: String?,
        val error: String?,
        val showAddDialog: Boolean,
        val showCast: Boolean
    )

    private val transientFlow = combine(
        _isResolvingStream,
        _isImportingManifest,
        _isRefreshingEpg,
        _statusBanner,
        _errorBanner
    ) { resolving, importing, refreshing, status, error ->
        TransientFeedbackBundle(resolving, importing, refreshing, status, error, false, false)
    }.combine(_showAddManifestDialog) { bundle, showAdd ->
        bundle.copy(showAddDialog = showAdd)
    }.combine(_showCastSheet) { bundle, showCast ->
        bundle.copy(showCast = showCast)
    }

    val uiState: StateFlow<PulseTvUiState> = combine(
        coreDataFlow,
        navOverlayFlow,
        transientFlow
    ) { core, nav, transient ->
        val categories = listOf("All") + core.channels.map { it.channel.category }.distinct().sorted()
        val languages = listOf("All") + core.channels.map { it.channel.language }.distinct().sorted()

        val filtered = core.channels.filter { item ->
            val ch = item.channel
            val q = core.filters.searchQuery.trim()
            val matchesQuery = q.isEmpty() ||
                ch.name.contains(q, ignoreCase = true) ||
                ch.channelNumber.toString().contains(q) ||
                ch.category.contains(q, ignoreCase = true) ||
                ch.language.contains(q, ignoreCase = true) ||
                item.currentProgram?.title?.contains(q, ignoreCase = true) == true
            val matchesQuality = core.filters.selectedQuality == VideoQuality.ALL ||
                ch.quality.equals(core.filters.selectedQuality.name, ignoreCase = true)
            val matchesCategory = core.filters.selectedCategory == "All" ||
                ch.category.equals(core.filters.selectedCategory, ignoreCase = true)
            val matchesLanguage = core.filters.selectedLanguage == "All" ||
                ch.language.equals(core.filters.selectedLanguage, ignoreCase = true)
            val matchesFav = !core.filters.favoritesOnly || ch.isFavorite
            matchesQuery && matchesQuality && matchesCategory && matchesLanguage && matchesFav
        }

        val favorites = core.channels.filter { it.channel.isFavorite }
        val activeChannel = core.channels.firstOrNull { it.channel.id == nav.activeChannelId }

        PulseTvUiState(
            destination = nav.destination,
            isFullscreenPlayer = nav.isFullscreen,
            preferences = core.prefs,
            addons = core.addons,
            allChannels = core.channels,
            filteredChannels = filtered,
            favoriteChannels = favorites,
            categories = categories,
            languages = languages,
            filters = core.filters,
            activeChannel = activeChannel,
            activeLocalMedia = nav.activeLocal,
            localMediaLibrary = core.localMedia,
            isResolvingStream = transient.isResolving,
            isImportingManifest = transient.isImporting,
            isRefreshingEpg = transient.isRefreshing,
            statusBanner = transient.status,
            errorBanner = transient.error,
            numericZapInput = nav.numericZap,
            showAddManifestDialog = transient.showAddDialog,
            showCastSheet = transient.showCast
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000L),
        initialValue = PulseTvUiState()
    )

    init {
        playerManager.onLocalProgressCallback = { uri, pos, dur ->
            val now = System.currentTimeMillis()
            if (now - lastProgressSavedAt > 4000L) {
                lastProgressSavedAt = now
                viewModelScope.launch {
                    repository.updateLocalMediaProgress(uri, pos, dur)
                }
            }
        }

        viewModelScope.launch {
            repository.ensureSeededShowcaseIfEmpty()
        }

        viewModelScope.launch {
            prefsRepo.preferencesFlow
                .map { Triple(it.bufferProfile, it.hardwareDecodingEnabled, it.tunneledPlaybackEnabled) }
                .distinctUntilChanged()
                .collect { (profile, hw, tunneled) ->
                    playerManager.reconfigureEngine(
                        profile = profile,
                        useHardwareDecoding = hw,
                        useTunneledPlayback = tunneled
                    )
                }
        }

        viewModelScope.launch {
            prefsRepo.preferencesFlow
                .map { it.defaultPlaybackSpeed }
                .distinctUntilChanged()
                .collect { speed ->
                    playerManager.setPlaybackSpeed(speed)
                }
        }
    }

    fun completeOnboarding(mode: DeviceLayoutMode, optionalManifestUrl: String? = null) {
        viewModelScope.launch {
            prefsRepo.completeOnboarding(mode)
            if (!optionalManifestUrl.isNullOrBlank()) {
                importManifest(optionalManifestUrl, null)
            } else {
                autoTuneInitialChannelIfIdle()
            }
        }
    }

    fun autoTuneInitialChannelIfIdle() {
        val state = uiState.value
        if (state.activeChannel != null || state.activeLocalMedia != null) return
        val preferred = state.allChannels.firstOrNull { it.channel.id == state.preferences.lastWatchedChannelId }
            ?: state.allChannels.firstOrNull()
        if (preferred != null) {
            tuneChannel(preferred, enterFullscreen = false)
        }
    }

    fun navigateTo(destination: AppDestination) {
        _destination.value = destination
        _isFullscreen.value = false
    }

    fun setFullscreen(fullscreen: Boolean) {
        _isFullscreen.value = fullscreen
    }

    fun updateSearch(query: String) {
        _filters.update { it.copy(searchQuery = query) }
    }

    fun selectQualityFilter(quality: VideoQuality) {
        _filters.update { it.copy(selectedQuality = quality) }
    }

    fun selectCategoryFilter(category: String) {
        _filters.update { it.copy(selectedCategory = category) }
    }

    fun selectLanguageFilter(language: String) {
        _filters.update { it.copy(selectedLanguage = language) }
    }

    fun toggleFavoritesOnlyFilter() {
        _filters.update { it.copy(favoritesOnly = !it.favoritesOnly) }
    }

    fun clearFilters() {
        _filters.value = FilterState()
    }

    fun tuneChannel(item: ChannelWithNowPlaying, enterFullscreen: Boolean = false) {
        _activeLocalMedia.value = null
        _activeChannelId.value = item.channel.id
        if (enterFullscreen) _isFullscreen.value = true

        viewModelScope.launch {
            _isResolvingStream.value = true
            _errorBanner.value = null
            repository.markWatched(item.channel.id)
            prefsRepo.setLastWatchedChannelId(item.channel.id)

            val streams = repository.resolveStreams(item.channel)
            _isResolvingStream.value = false
            if (streams.isNotEmpty()) {
                playerManager.playLiveStreams(item.channel.name, streams)
                castManager.castStreamIfConnected(
                    url = streams.first().url,
                    title = item.channel.name,
                    subtitle = item.currentProgram?.title ?: item.channel.category
                )
            } else {
                _errorBanner.value = "Could not resolve a live stream for ${item.channel.name}."
            }
            prefetchAdjacentChannels(item.channel.id)
        }
    }

    private fun prefetchAdjacentChannels(currentChannelId: String) {
        prefetchJob?.cancel()
        prefetchJob = viewModelScope.launch {
            val list = uiState.value.filteredChannels.ifEmpty { uiState.value.allChannels }
            val idx = list.indexOfFirst { it.channel.id == currentChannelId }
            if (idx < 0) return@launch
            val next = list.getOrNull((idx + 1) % list.size)?.channel
            val prev = list.getOrNull((idx - 1 + list.size) % list.size)?.channel
            if (next != null && next.id != currentChannelId) {
                runCatching { repository.resolveStreams(next) }
            }
            if (prev != null && prev.id != currentChannelId) {
                runCatching { repository.resolveStreams(prev) }
            }
        }
    }

    fun zapNextChannel() {
        val list = activeZapList()
        if (list.isEmpty()) return
        val currentIdx = list.indexOfFirst { it.channel.id == _activeChannelId.value }
        val nextIdx = if (currentIdx < 0) 0 else (currentIdx + 1) % list.size
        tuneChannel(list[nextIdx], enterFullscreen = _isFullscreen.value)
    }

    fun zapPreviousChannel() {
        val list = activeZapList()
        if (list.isEmpty()) return
        val currentIdx = list.indexOfFirst { it.channel.id == _activeChannelId.value }
        val prevIdx = if (currentIdx <= 0) list.lastIndex else currentIdx - 1
        tuneChannel(list[prevIdx], enterFullscreen = _isFullscreen.value)
    }

    fun onRemoteNumberKey(digit: Int) {
        val updated = (_numericZapInput.value + digit.toString()).takeLast(4)
        _numericZapInput.value = updated
        zapTimerJob?.cancel()
        zapTimerJob = viewModelScope.launch {
            delay(1300L)
            val targetNum = _numericZapInput.value.toIntOrNull()
            _numericZapInput.value = ""
            if (targetNum != null) {
                val match = uiState.value.allChannels.firstOrNull { it.channel.channelNumber == targetNum }
                if (match != null) {
                    tuneChannel(match, enterFullscreen = _isFullscreen.value)
                } else {
                    showStatus("Channel $targetNum not found")
                }
            }
        }
    }

    private fun activeZapList(): List<ChannelWithNowPlaying> {
        val state = uiState.value
        return when {
            state.destination == AppDestination.FAVORITES && state.favoriteChannels.isNotEmpty() -> state.favoriteChannels
            state.filteredChannels.isNotEmpty() -> state.filteredChannels
            else -> state.allChannels
        }
    }

    fun toggleFavorite(channel: ChannelEntity) {
        viewModelScope.launch {
            repository.toggleFavorite(channel.id, channel.isFavorite)
            showStatus(if (!channel.isFavorite) "Added ${channel.name} to Favorites" else "Removed ${channel.name} from Favorites")
        }
    }

    fun openAddManifestDialog(show: Boolean) {
        _showAddManifestDialog.value = show
    }

    fun importManifest(rawUrl: String, optionalEpgUrl: String?) {
        if (rawUrl.isBlank()) {
            _errorBanner.value = "Please enter a valid Stremio manifest.json or M3U playlist URL."
            return
        }
        viewModelScope.launch {
            _isImportingManifest.value = true
            _errorBanner.value = null
            val result = repository.addOrRefreshManifest(rawUrl, optionalEpgUrl)
            _isImportingManifest.value = false
            result.onSuccess { addon ->
                _showAddManifestDialog.value = false
                showStatus("Loaded ${addon.name} (${addon.channelCount} channels & EPG)")
                val firstNew = uiState.value.allChannels.firstOrNull { it.channel.addonId == addon.id }
                if (firstNew != null) {
                    tuneChannel(firstNew, enterFullscreen = false)
                }
            }.onFailure { err ->
                _errorBanner.value = err.message ?: "Failed to parse manifest URL. Verify the link is reachable."
            }
        }
    }

    fun refreshAllEpg() {
        viewModelScope.launch {
            _isRefreshingEpg.value = true
            val count = repository.refreshAllEnabledAddons()
            _isRefreshingEpg.value = false
            showStatus("EPG refreshed across $count source${if (count == 1) "" else "s"}")
        }
    }

    fun toggleAddonEnabled(addon: StremioAddonEntity, enabled: Boolean) {
        viewModelScope.launch {
            repository.toggleAddonEnabled(addon.id, enabled)
        }
    }

    fun removeAddon(addon: StremioAddonEntity) {
        viewModelScope.launch {
            repository.removeAddon(addon.id)
            showStatus("Removed ${addon.name}")
        }
    }

    fun openLocalVideoUri(uri: Uri, context: Context, explicitTitle: String? = null) {
        val title = explicitTitle ?: resolveDisplayName(context, uri)
        val mime = context.contentResolver.getType(uri) ?: "video/*"
        viewModelScope.launch {
            val existing = uiState.value.localMediaLibrary.firstOrNull { it.uriString == uri.toString() }
            val resumePos = existing?.lastPositionMs?.takeIf { it > 3000L && (existing.durationMs == 0L || it < existing.durationMs - 5000L) } ?: 0L
            repository.saveLocalMedia(uri.toString(), title, mime)
            val entity = existing?.copy(lastPlayedAt = System.currentTimeMillis())
                ?: LocalMediaEntity(uri.toString(), title, mime)
            _activeChannelId.value = null
            _activeLocalMedia.value = entity
            _isFullscreen.value = true
            playerManager.playLocalUri(uri, title, resumePos)
        }
    }

    fun playSavedLocalMedia(media: LocalMediaEntity) {
        _activeChannelId.value = null
        _activeLocalMedia.value = media
        _isFullscreen.value = true
        val resume = media.lastPositionMs.takeIf { it > 3000L && (media.durationMs == 0L || it < media.durationMs - 5000L) } ?: 0L
        playerManager.playLocalUri(Uri.parse(media.uriString), media.title, resume)
    }

    fun deleteLocalMedia(media: LocalMediaEntity) {
        viewModelScope.launch {
            repository.deleteLocalMedia(media.uriString)
        }
    }

    fun setPlaybackSpeed(speed: Float) {
        playerManager.setPlaybackSpeed(speed)
        viewModelScope.launch { prefsRepo.setPlaybackSpeed(speed) }
    }

    fun selectStreamSource(index: Int) {
        playerManager.selectStreamIndex(index)
    }

    fun selectVideoTrack(option: TrackOption?) {
        playerManager.selectTrack(C.TRACK_TYPE_VIDEO, option)
    }

    fun selectAudioTrack(option: TrackOption?) {
        playerManager.selectTrack(C.TRACK_TYPE_AUDIO, option)
    }

    fun selectSubtitleTrack(option: TrackOption?) {
        playerManager.selectTrack(C.TRACK_TYPE_TEXT, option)
    }

    fun cycleAspectMode() {
        val modes = AspectMode.entries
        val next = modes[(uiState.value.preferences.aspectMode.ordinal + 1) % modes.size]
        viewModelScope.launch { prefsRepo.setAspectMode(next) }
        showStatus("Aspect Ratio: ${next.label}")
    }

    fun setLayoutMode(mode: DeviceLayoutMode) {
        viewModelScope.launch { prefsRepo.setLayoutMode(mode) }
    }

    fun setBufferProfile(profile: BufferProfile) {
        viewModelScope.launch { prefsRepo.setBufferProfile(profile) }
    }

    fun setHardwareDecoding(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setHardwareDecoding(enabled) }
    }

    fun setTunneledPlayback(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setTunneledPlayback(enabled) }
    }

    fun setDarkTheme(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setDarkTheme(enabled) }
    }

    fun setShowTelemetryHud(show: Boolean) {
        viewModelScope.launch { prefsRepo.setShowTelemetryHud(show) }
    }

    fun openCastSheet(show: Boolean) {
        _showCastSheet.value = show
        if (show) castManager.startDiscovery() else castManager.stopDiscovery()
    }

    fun selectCastDevice(routeId: String) {
        val stream = playerManager.currentStreamForCast()
        val title = uiState.value.activeChannel?.channel?.name ?: uiState.value.activeLocalMedia?.title ?: "PulseTV"
        val subtitle = uiState.value.activeChannel?.currentProgram?.title ?: "Live Broadcast"
        castManager.selectRoute(routeId, stream?.url, title, subtitle)
        _showCastSheet.value = false
    }

    fun disconnectCast() {
        castManager.disconnect()
    }

    fun launchExternalCast(context: Context) {
        val url = playerManager.currentStreamForCast()?.url ?: uiState.value.activeLocalMedia?.uriString
        val title = uiState.value.activeChannel?.channel?.name ?: uiState.value.activeLocalMedia?.title ?: "PulseTV"
        if (url != null) {
            val ok = castManager.launchExternalCastOrPlayer(context, url, title)
            if (!ok) showStatus("No compatible external cast or media app found")
        } else {
            showStatus("Start playing a channel or local video first")
        }
    }

    fun dismissBanners() {
        _statusBanner.value = null
        _errorBanner.value = null
    }

    private fun showStatus(message: String) {
        _statusBanner.value = message
        viewModelScope.launch {
            delay(3500L)
            if (_statusBanner.value == message) _statusBanner.value = null
        }
    }

    private fun resolveDisplayName(context: Context, uri: Uri): String {
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) return cursor.getString(idx)
                }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/') ?: "Local Video"
    }

    override fun onCleared() {
        super.onCleared()
        playerManager.release()
        castManager.release()
    }
}
