package com.example.data.repository

import com.example.data.local.PulseTvDao
import com.example.data.model.AddonSourceType
import com.example.data.model.ChannelEntity
import com.example.data.model.EpgProgramEntity
import com.example.data.model.LocalMediaEntity
import com.example.data.model.ResolvedStream
import com.example.data.model.StremioAddonEntity
import com.example.data.remote.StremioManifestParser
import kotlinx.coroutines.flow.Flow
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

class TvRepository(
    private val dao: PulseTvDao,
    private val parser: StremioManifestParser = StremioManifestParser()
) {

    // Short-lived in-memory stream URL cache for ultra-fast channel zapping & prefetching
    private val streamCache = ConcurrentHashMap<String, Pair<Long, List<ResolvedStream>>>()
    private val cacheTtlMs = TimeUnit.MINUTES.toMillis(10)

    val addonsFlow: Flow<List<StremioAddonEntity>> = dao.observeAddons()
    val channelsFlow: Flow<List<ChannelEntity>> = dao.observeEnabledChannels()
    val localMediaFlow: Flow<List<LocalMediaEntity>> = dao.observeLocalMedia()

    fun observeEpgWindow(nowMs: Long = System.currentTimeMillis()): Flow<List<EpgProgramEntity>> {
        val windowStart = nowMs - TimeUnit.HOURS.toMillis(2)
        val windowEnd = nowMs + TimeUnit.HOURS.toMillis(16)
        return dao.observeEpgWindow(windowStart, windowEnd)
    }

    suspend fun ensureSeededShowcaseIfEmpty() {
        val existing = dao.getAllAddonsOnce()
        if (existing.isEmpty()) {
            val bundle = parser.buildOpenBroadcastShowcaseAddon()
            dao.replaceAddonData(bundle.addon, bundle.channels, bundle.programs)
        } else {
            // Refresh stale demo EPG window if needed
            val demo = existing.firstOrNull { it.sourceType == AddonSourceType.DEMO_SHOWCASE.name }
            if (demo != null && System.currentTimeMillis() - demo.lastSyncedAt > TimeUnit.HOURS.toMillis(4)) {
                val favs = dao.getFavoriteChannelIds().toSet()
                val bundle = parser.buildOpenBroadcastShowcaseAddon(favs)
                dao.replaceAddonData(bundle.addon.copy(isEnabled = demo.isEnabled), bundle.channels, bundle.programs)
            }
        }
    }

    suspend fun addOrRefreshManifest(
        rawUrl: String,
        optionalEpgUrl: String? = null
    ): Result<StremioAddonEntity> {
        val favorites = dao.getFavoriteChannelIds().toSet()
        val currentAddons = dao.getAllAddonsOnce()
        val startingNumber = (currentAddons.sumOf { it.channelCount } + 1) * 10 + 1
        val parsed = parser.fetchAndParseSource(
            rawUrl = rawUrl,
            optionalEpgUrl = optionalEpgUrl,
            existingFavorites = favorites,
            startingChannelNumber = startingNumber.coerceAtLeast(101)
        )
        return parsed.map { bundle ->
            dao.replaceAddonData(bundle.addon, bundle.channels, bundle.programs)
            streamCache.clear()
            bundle.addon
        }
    }

    suspend fun refreshAllEnabledAddons(): Int {
        val addons = dao.getAllAddonsOnce().filter { it.isEnabled }
        val favorites = dao.getFavoriteChannelIds().toSet()
        var refreshedCount = 0
        for (addon in addons) {
            if (addon.sourceType == AddonSourceType.DEMO_SHOWCASE.name) {
                val bundle = parser.buildOpenBroadcastShowcaseAddon(favorites)
                dao.replaceAddonData(bundle.addon.copy(isEnabled = addon.isEnabled), bundle.channels, bundle.programs)
                refreshedCount++
            } else {
                val res = parser.fetchAndParseSource(
                    rawUrl = addon.manifestUrl,
                    optionalEpgUrl = addon.epgUrl,
                    existingFavorites = favorites
                )
                res.getOrNull()?.let { bundle ->
                    dao.replaceAddonData(bundle.addon.copy(isEnabled = addon.isEnabled), bundle.channels, bundle.programs)
                    refreshedCount++
                }
            }
        }
        dao.pruneOldPrograms(System.currentTimeMillis() - TimeUnit.HOURS.toMillis(6))
        streamCache.clear()
        return refreshedCount
    }

    suspend fun toggleAddonEnabled(addonId: String, enabled: Boolean) {
        dao.setAddonEnabled(addonId, enabled)
    }

    suspend fun removeAddon(addonId: String) {
        dao.removeAddonCompletely(addonId)
        streamCache.clear()
    }

    suspend fun toggleFavorite(channelId: String, currentFav: Boolean) {
        dao.setChannelFavorite(channelId, !currentFav)
    }

    suspend fun markWatched(channelId: String) {
        dao.markChannelWatched(channelId, System.currentTimeMillis())
    }

    suspend fun resolveStreams(channel: ChannelEntity, forceRefresh: Boolean = false): List<ResolvedStream> {
        val now = System.currentTimeMillis()
        if (!forceRefresh) {
            val cached = streamCache[channel.id]
            if (cached != null && now - cached.first < cacheTtlMs) {
                return cached.second
            }
        }
        val addon = dao.getAddonById(channel.addonId) ?: return emptyList()
        val streams = parser.resolveStreamsForChannel(addon, channel)
        if (streams.isNotEmpty()) {
            streamCache[channel.id] = now to streams
        }
        return streams
    }

    suspend fun saveLocalMedia(uriString: String, title: String, mimeType: String) {
        dao.upsertLocalMedia(
            LocalMediaEntity(
                uriString = uriString,
                title = title,
                mimeType = mimeType,
                lastPlayedAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun updateLocalMediaProgress(uriString: String, positionMs: Long, durationMs: Long) {
        dao.updateLocalMediaProgress(
            uriString = uriString,
            positionMs = positionMs,
            durationMs = durationMs,
            playedAt = System.currentTimeMillis()
        )
    }

    suspend fun deleteLocalMedia(uriString: String) {
        dao.deleteLocalMedia(uriString)
    }
}
