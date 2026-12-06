package com.example.data.model

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

enum class DeviceLayoutMode(val label: String, val description: String) {
    AUTO("Auto Detect", "Automatically adapts between Phone, Tablet, and Android TV"),
    MOBILE("Mobile Touch", "Optimized for portrait & landscape phones with swipe zapping"),
    TABLET("Tablet Split", "Side-by-side player and EPG rail for wide touchscreens"),
    TV("Android TV Remote", "10-foot leanback UI with D-Pad focus rings & channel number zapping")
}

enum class BufferProfile(
    val label: String,
    val subtitle: String,
    val minBufferMs: Int,
    val maxBufferMs: Int,
    val bufferForPlaybackMs: Int,
    val bufferForPlaybackAfterRebufferMs: Int,
    val liveTargetOffsetMs: Long
) {
    ULTRA_LOW_LATENCY(
        label = "Ultra-Low Latency",
        subtitle = "Fastest channel zapping (~0.5s start, 2s live offset)",
        minBufferMs = 1500,
        maxBufferMs = 12000,
        bufferForPlaybackMs = 450,
        bufferForPlaybackAfterRebufferMs = 900,
        liveTargetOffsetMs = 2000L
    ),
    BALANCED(
        label = "Balanced Live",
        subtitle = "Smooth broadcast buffering (~1s start, 4s live offset)",
        minBufferMs = 3000,
        maxBufferMs = 25000,
        bufferForPlaybackMs = 1000,
        bufferForPlaybackAfterRebufferMs = 2000,
        liveTargetOffsetMs = 4000L
    ),
    STABLE(
        label = "High Stability",
        subtitle = "Anti-jitter buffer for weak networks (~2s start)",
        minBufferMs = 6000,
        maxBufferMs = 45000,
        bufferForPlaybackMs = 2000,
        bufferForPlaybackAfterRebufferMs = 4000,
        liveTargetOffsetMs = 7000L
    )
}

enum class VideoQuality(val label: String, val sortOrder: Int) {
    ALL("All", 0),
    UHD_4K("4K", 1),
    FHD("FHD", 2),
    HD("HD", 3),
    SD("SD", 4);

    companion object {
        fun detect(vararg hints: String?): VideoQuality {
            val combined = hints.filterNotNull().joinToString(" ").uppercase()
            return when {
                combined.contains("4K") || combined.contains("UHD") || combined.contains("2160") -> UHD_4K
                combined.contains("FHD") || combined.contains("1080") || combined.contains("FULL HD") -> FHD
                combined.contains("HD") || combined.contains("720") -> HD
                combined.contains("SD") || combined.contains("480") || combined.contains("360") || combined.contains("576") -> SD
                else -> HD
            }
        }
    }
}

enum class AspectMode(val label: String) {
    FIT("Fit"),
    FILL("Fill"),
    ZOOM("Zoom"),
    RATIO_16_9("16:9"),
    RATIO_4_3("4:3")
}

enum class AddonSourceType {
    STREMIO,
    M3U_PLAYLIST,
    DEMO_SHOWCASE
}

@Entity(tableName = "stremio_addons")
data class StremioAddonEntity(
    @PrimaryKey val id: String,
    val name: String,
    val description: String,
    val manifestUrl: String,
    val baseUrl: String,
    val version: String,
    val logoUrl: String?,
    val epgUrl: String?,
    val sourceType: String = AddonSourceType.STREMIO.name,
    val channelCount: Int = 0,
    val lastSyncedAt: Long = System.currentTimeMillis(),
    val isEnabled: Boolean = true
)

@Entity(
    tableName = "channels",
    indices = [
        Index(value = ["addonId"]),
        Index(value = ["category"]),
        Index(value = ["language"]),
        Index(value = ["quality"]),
        Index(value = ["isFavorite"])
    ]
)
data class ChannelEntity(
    @PrimaryKey val id: String,
    val addonId: String,
    val stremioType: String = "tv",
    val stremioId: String,
    val channelNumber: Int,
    val name: String,
    val logoUrl: String?,
    val posterUrl: String?,
    val category: String,
    val language: String,
    val country: String,
    val quality: String,
    val description: String,
    val directStreamUrl: String?,
    val streamHeadersJson: String? = null,
    val epgChannelId: String?,
    val isFavorite: Boolean = false,
    val lastWatchedAt: Long = 0L
)

@Entity(
    tableName = "epg_programs",
    indices = [
        Index(value = ["channelId", "startTimeMs"]),
        Index(value = ["endTimeMs"])
    ]
)
data class EpgProgramEntity(
    @PrimaryKey val id: String,
    val channelId: String,
    val title: String,
    val description: String,
    val category: String,
    val startTimeMs: Long,
    val endTimeMs: Long,
    val posterUrl: String? = null,
    val isLiveBroadcast: Boolean = true
)

@Entity(tableName = "local_media")
data class LocalMediaEntity(
    @PrimaryKey val uriString: String,
    val title: String,
    val mimeType: String,
    val durationMs: Long = 0L,
    val lastPositionMs: Long = 0L,
    val addedAt: Long = System.currentTimeMillis(),
    val lastPlayedAt: Long = System.currentTimeMillis()
)

data class ResolvedStream(
    val url: String,
    val name: String,
    val description: String,
    val quality: VideoQuality,
    val headers: Map<String, String> = emptyMap(),
    val isHls: Boolean = url.contains(".m3u8", ignoreCase = true),
    val isDash: Boolean = url.contains(".mpd", ignoreCase = true)
)

data class ChannelWithNowPlaying(
    val channel: ChannelEntity,
    val currentProgram: EpgProgramEntity?,
    val nextProgram: EpgProgramEntity?,
    val upcomingPrograms: List<EpgProgramEntity> = emptyList()
)

data class TrackOption(
    val id: String,
    val groupIndex: Int,
    val trackIndex: Int,
    val label: String,
    val detail: String,
    val isSelected: Boolean
)

data class PlayerTelemetry(
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val isLive: Boolean = false,
    val isLocalFile: Boolean = false,
    val playbackSpeed: Float = 1.0f,
    val currentPositionMs: Long = 0L,
    val durationMs: Long = 0L,
    val liveOffsetMs: Long = 0L,
    val bufferedPercent: Int = 0,
    val videoWidth: Int = 0,
    val videoHeight: Int = 0,
    val frameRate: Float = 0f,
    val videoCodec: String = "",
    val decoderName: String = "",
    val isHardwareAccelerated: Boolean = true,
    val errorMessage: String? = null,
    val activeStreamTitle: String = "",
    val videoTracks: List<TrackOption> = emptyList(),
    val audioTracks: List<TrackOption> = emptyList(),
    val subtitleTracks: List<TrackOption> = emptyList()
)

data class CastDeviceItem(
    val id: String,
    val name: String,
    val description: String,
    val isSelected: Boolean,
    val isConnecting: Boolean
)

data class CastUiState(
    val isCastFrameworkAvailable: Boolean = false,
    val isConnected: Boolean = false,
    val connectedDeviceName: String? = null,
    val discoveredDevices: List<CastDeviceItem> = emptyList(),
    val isScanning: Boolean = false
)
