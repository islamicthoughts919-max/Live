package com.example.player

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.cast.CastPlayer
import androidx.media3.cast.SessionAvailabilityListener
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.mediarouter.media.MediaControlIntent
import androidx.mediarouter.media.MediaRouteSelector
import androidx.mediarouter.media.MediaRouter
import com.example.data.model.CastDeviceItem
import com.example.data.model.CastUiState
import com.google.android.gms.cast.CastMediaControlIntent
import com.google.android.gms.cast.framework.CastContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

@OptIn(UnstableApi::class)
class CastManager(private val context: Context) {

    private val _castState = MutableStateFlow(CastUiState())
    val castState: StateFlow<CastUiState> = _castState.asStateFlow()

    private var mediaRouter: MediaRouter? = null
    private var routeSelector: MediaRouteSelector? = null
    private var castContext: CastContext? = null
    private var castPlayer: CastPlayer? = null

    private var pendingUrl: String? = null
    private var pendingTitle: String = "PulseTV Live"
    private var pendingSubtitle: String = ""

    private val routerCallback = object : MediaRouter.Callback() {
        override fun onRouteAdded(router: MediaRouter, route: MediaRouter.RouteInfo) {
            refreshRoutes()
        }

        override fun onRouteRemoved(router: MediaRouter, route: MediaRouter.RouteInfo) {
            refreshRoutes()
        }

        override fun onRouteChanged(router: MediaRouter, route: MediaRouter.RouteInfo) {
            refreshRoutes()
        }

        override fun onRouteSelected(router: MediaRouter, route: MediaRouter.RouteInfo, reason: Int) {
            refreshRoutes()
            if (!route.isDefaultOrBluetooth) {
                _castState.update {
                    it.copy(
                        isConnected = true,
                        connectedDeviceName = route.name
                    )
                }
            }
        }

        override fun onRouteUnselected(router: MediaRouter, route: MediaRouter.RouteInfo, reason: Int) {
            refreshRoutes()
            _castState.update {
                it.copy(isConnected = false, connectedDeviceName = null)
            }
        }
    }

    init {
        initializeCastSafely()
    }

    private fun initializeCastSafely() {
        runCatching {
            val selector = MediaRouteSelector.Builder()
                .addControlCategory(
                    CastMediaControlIntent.categoryForCast(
                        CastMediaControlIntent.DEFAULT_MEDIA_RECEIVER_APPLICATION_ID
                    )
                )
                .addControlCategory(MediaControlIntent.CATEGORY_REMOTE_PLAYBACK)
                .build()
            routeSelector = selector
            mediaRouter = MediaRouter.getInstance(context)
        }

        runCatching {
            val ctx = CastContext.getSharedInstance(context)
            castContext = ctx
            val player = CastPlayer(ctx)
            player.setSessionAvailabilityListener(object : SessionAvailabilityListener {
                override fun onCastSessionAvailable() {
                    val deviceName = ctx.sessionManager.currentCastSession?.castDevice?.friendlyName ?: "Cast Receiver"
                    _castState.update {
                        it.copy(
                            isCastFrameworkAvailable = true,
                            isConnected = true,
                            connectedDeviceName = deviceName
                        )
                    }
                    pendingUrl?.let { loadIntoCastPlayer(it, pendingTitle, pendingSubtitle) }
                }

                override fun onCastSessionUnavailable() {
                    _castState.update {
                        it.copy(isConnected = false, connectedDeviceName = null)
                    }
                }
            })
            castPlayer = player
            _castState.update { it.copy(isCastFrameworkAvailable = true) }
        }.onFailure {
            _castState.update { it.copy(isCastFrameworkAvailable = false) }
        }
    }

    fun startDiscovery() {
        val router = mediaRouter ?: return
        val selector = routeSelector ?: return
        runCatching {
            router.addCallback(
                selector,
                routerCallback,
                MediaRouter.CALLBACK_FLAG_REQUEST_DISCOVERY or MediaRouter.CALLBACK_FLAG_PERFORM_ACTIVE_SCAN
            )
            _castState.update { it.copy(isScanning = true) }
            refreshRoutes()
        }
    }

    fun stopDiscovery() {
        runCatching {
            mediaRouter?.removeCallback(routerCallback)
            _castState.update { it.copy(isScanning = false) }
        }
    }

    fun refreshRoutes() {
        val router = mediaRouter ?: return
        val selector = routeSelector ?: return
        val routes = router.routes
            .filter { !it.isDefaultOrBluetooth && it.matchesSelector(selector) }
            .map { route ->
                CastDeviceItem(
                    id = route.id,
                    name = route.name,
                    description = route.description ?: "Google Cast / Remote Display",
                    isSelected = route.isSelected,
                    isConnecting = route.connectionState == MediaRouter.RouteInfo.CONNECTION_STATE_CONNECTING
                )
            }
        val selected = routes.firstOrNull { it.isSelected }
        _castState.update {
            it.copy(
                discoveredDevices = routes,
                isConnected = selected != null || castPlayer?.isCastSessionAvailable == true,
                connectedDeviceName = selected?.name ?: it.connectedDeviceName
            )
        }
    }

    fun selectRoute(routeId: String, streamUrl: String?, title: String, subtitle: String) {
        pendingUrl = streamUrl
        pendingTitle = title
        pendingSubtitle = subtitle
        val router = mediaRouter ?: return
        val route = router.routes.firstOrNull { it.id == routeId } ?: return
        router.selectRoute(route)
        if (castPlayer?.isCastSessionAvailable == true && streamUrl != null) {
            loadIntoCastPlayer(streamUrl, title, subtitle)
        }
    }

    fun castStreamIfConnected(url: String, title: String, subtitle: String) {
        pendingUrl = url
        pendingTitle = title
        pendingSubtitle = subtitle
        if (castPlayer?.isCastSessionAvailable == true) {
            loadIntoCastPlayer(url, title, subtitle)
        }
    }

    private fun loadIntoCastPlayer(url: String, title: String, subtitle: String) {
        val player = castPlayer ?: return
        val mime = when {
            url.contains(".m3u8", ignoreCase = true) -> MimeTypes.APPLICATION_M3U8
            url.contains(".mpd", ignoreCase = true) -> MimeTypes.APPLICATION_MPD
            else -> MimeTypes.VIDEO_MP4
        }
        val item = MediaItem.Builder()
            .setUri(url)
            .setMimeType(mime)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setSubtitle(subtitle)
                    .build()
            )
            .build()
        player.setMediaItem(item)
        player.prepare()
        player.play()
    }

    fun disconnect() {
        runCatching {
            castContext?.sessionManager?.endCurrentSession(true)
            mediaRouter?.unselect(MediaRouter.UNSELECT_REASON_DISCONNECTED)
            _castState.update { it.copy(isConnected = false, connectedDeviceName = null) }
            refreshRoutes()
        }
    }

    fun launchExternalCastOrPlayer(activityContext: Context, url: String, title: String): Boolean {
        return runCatching {
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(Uri.parse(url), "video/*")
                putExtra("title", title)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            activityContext.startActivity(Intent.createChooser(intent, "Cast or Open With"))
            true
        }.getOrDefault(false)
    }

    fun release() {
        stopDiscovery()
        runCatching { castPlayer?.release() }
        castPlayer = null
    }
}
