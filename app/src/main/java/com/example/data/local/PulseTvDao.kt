package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.example.data.model.ChannelEntity
import com.example.data.model.EpgProgramEntity
import com.example.data.model.LocalMediaEntity
import com.example.data.model.StremioAddonEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface PulseTvDao {

    // --- Addons ---
    @Query("SELECT * FROM stremio_addons ORDER BY lastSyncedAt DESC")
    fun observeAddons(): Flow<List<StremioAddonEntity>>

    @Query("SELECT * FROM stremio_addons")
    suspend fun getAllAddonsOnce(): List<StremioAddonEntity>

    @Query("SELECT * FROM stremio_addons WHERE id = :addonId LIMIT 1")
    suspend fun getAddonById(addonId: String): StremioAddonEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAddon(addon: StremioAddonEntity)

    @Query("UPDATE stremio_addons SET isEnabled = :enabled WHERE id = :addonId")
    suspend fun setAddonEnabled(addonId: String, enabled: Boolean)

    @Query("DELETE FROM stremio_addons WHERE id = :addonId")
    suspend fun deleteAddon(addonId: String)

    // --- Channels ---
    @Query(
        """
        SELECT c.* FROM channels c
        INNER JOIN stremio_addons a ON c.addonId = a.id
        WHERE a.isEnabled = 1
        ORDER BY c.channelNumber ASC, c.name ASC
        """
    )
    fun observeEnabledChannels(): Flow<List<ChannelEntity>>

    @Query("SELECT * FROM channels WHERE id = :channelId LIMIT 1")
    suspend fun getChannelById(channelId: String): ChannelEntity?

    @Query("SELECT id FROM channels WHERE isFavorite = 1")
    suspend fun getFavoriteChannelIds(): List<String>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertChannels(channels: List<ChannelEntity>)

    @Query("DELETE FROM channels WHERE addonId = :addonId")
    suspend fun deleteChannelsByAddon(addonId: String)

    @Query("UPDATE channels SET isFavorite = :isFavorite WHERE id = :channelId")
    suspend fun setChannelFavorite(channelId: String, isFavorite: Boolean)

    @Query("UPDATE channels SET lastWatchedAt = :timestamp WHERE id = :channelId")
    suspend fun markChannelWatched(channelId: String, timestamp: Long)

    // --- EPG Programs ---
    @Query("SELECT * FROM epg_programs WHERE endTimeMs >= :windowStartMs AND startTimeMs <= :windowEndMs ORDER BY startTimeMs ASC")
    fun observeEpgWindow(windowStartMs: Long, windowEndMs: Long): Flow<List<EpgProgramEntity>>

    @Query("SELECT * FROM epg_programs WHERE channelId = :channelId ORDER BY startTimeMs ASC")
    suspend fun getProgramsForChannel(channelId: String): List<EpgProgramEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPrograms(programs: List<EpgProgramEntity>)

    @Query("DELETE FROM epg_programs WHERE channelId IN (SELECT id FROM channels WHERE addonId = :addonId)")
    suspend fun deleteProgramsByAddon(addonId: String)

    @Query("DELETE FROM epg_programs WHERE endTimeMs < :olderThanMs")
    suspend fun pruneOldPrograms(olderThanMs: Long)

    @Transaction
    suspend fun replaceAddonData(
        addon: StremioAddonEntity,
        channels: List<ChannelEntity>,
        programs: List<EpgProgramEntity>
    ) {
        deleteProgramsByAddon(addon.id)
        deleteChannelsByAddon(addon.id)
        upsertAddon(addon)
        upsertChannels(channels)
        upsertPrograms(programs)
    }

    @Transaction
    suspend fun removeAddonCompletely(addonId: String) {
        deleteProgramsByAddon(addonId)
        deleteChannelsByAddon(addonId)
        deleteAddon(addonId)
    }

    // --- Local Media History ---
    @Query("SELECT * FROM local_media ORDER BY lastPlayedAt DESC")
    fun observeLocalMedia(): Flow<List<LocalMediaEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertLocalMedia(media: LocalMediaEntity)

    @Query("UPDATE local_media SET lastPositionMs = :positionMs, durationMs = :durationMs, lastPlayedAt = :playedAt WHERE uriString = :uriString")
    suspend fun updateLocalMediaProgress(uriString: String, positionMs: Long, durationMs: Long, playedAt: Long)

    @Query("DELETE FROM local_media WHERE uriString = :uriString")
    suspend fun deleteLocalMedia(uriString: String)
}
