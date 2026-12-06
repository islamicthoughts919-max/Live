package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.model.AspectMode
import com.example.data.model.BufferProfile
import com.example.data.model.DeviceLayoutMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "pulsetv_prefs")

data class UserPreferences(
    val onboardingCompleted: Boolean = false,
    val layoutMode: DeviceLayoutMode = DeviceLayoutMode.AUTO,
    val bufferProfile: BufferProfile = BufferProfile.ULTRA_LOW_LATENCY,
    val hardwareDecodingEnabled: Boolean = true,
    val tunneledPlaybackEnabled: Boolean = false,
    val defaultPlaybackSpeed: Float = 1.0f,
    val aspectMode: AspectMode = AspectMode.FIT,
    val darkThemeEnabled: Boolean = true,
    val showTelemetryHud: Boolean = true,
    val lastWatchedChannelId: String? = null
)

class UserPreferencesRepository(private val context: Context) {

    private object Keys {
        val ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
        val LAYOUT_MODE = stringPreferencesKey("layout_mode")
        val BUFFER_PROFILE = stringPreferencesKey("buffer_profile")
        val HARDWARE_DECODING = booleanPreferencesKey("hardware_decoding")
        val TUNNELED_PLAYBACK = booleanPreferencesKey("tunneled_playback")
        val PLAYBACK_SPEED = floatPreferencesKey("playback_speed")
        val ASPECT_MODE = stringPreferencesKey("aspect_mode")
        val DARK_THEME = booleanPreferencesKey("dark_theme")
        val SHOW_TELEMETRY_HUD = booleanPreferencesKey("show_telemetry_hud")
        val LAST_CHANNEL_ID = stringPreferencesKey("last_channel_id")
    }

    val preferencesFlow: Flow<UserPreferences> = context.dataStore.data.map { prefs ->
        UserPreferences(
            onboardingCompleted = prefs[Keys.ONBOARDING_COMPLETED] ?: false,
            layoutMode = prefs[Keys.LAYOUT_MODE]?.let { runCatching { DeviceLayoutMode.valueOf(it) }.getOrNull() }
                ?: DeviceLayoutMode.AUTO,
            bufferProfile = prefs[Keys.BUFFER_PROFILE]?.let { runCatching { BufferProfile.valueOf(it) }.getOrNull() }
                ?: BufferProfile.ULTRA_LOW_LATENCY,
            hardwareDecodingEnabled = prefs[Keys.HARDWARE_DECODING] ?: true,
            tunneledPlaybackEnabled = prefs[Keys.TUNNELED_PLAYBACK] ?: false,
            defaultPlaybackSpeed = prefs[Keys.PLAYBACK_SPEED] ?: 1.0f,
            aspectMode = prefs[Keys.ASPECT_MODE]?.let { runCatching { AspectMode.valueOf(it) }.getOrNull() }
                ?: AspectMode.FIT,
            darkThemeEnabled = prefs[Keys.DARK_THEME] ?: true,
            showTelemetryHud = prefs[Keys.SHOW_TELEMETRY_HUD] ?: true,
            lastWatchedChannelId = prefs[Keys.LAST_CHANNEL_ID]
        )
    }

    suspend fun completeOnboarding(layoutMode: DeviceLayoutMode) {
        context.dataStore.edit { prefs ->
            prefs[Keys.ONBOARDING_COMPLETED] = true
            prefs[Keys.LAYOUT_MODE] = layoutMode.name
        }
    }

    suspend fun setLayoutMode(mode: DeviceLayoutMode) {
        context.dataStore.edit { it[Keys.LAYOUT_MODE] = mode.name }
    }

    suspend fun setBufferProfile(profile: BufferProfile) {
        context.dataStore.edit { it[Keys.BUFFER_PROFILE] = profile.name }
    }

    suspend fun setHardwareDecoding(enabled: Boolean) {
        context.dataStore.edit { it[Keys.HARDWARE_DECODING] = enabled }
    }

    suspend fun setTunneledPlayback(enabled: Boolean) {
        context.dataStore.edit { it[Keys.TUNNELED_PLAYBACK] = enabled }
    }

    suspend fun setPlaybackSpeed(speed: Float) {
        context.dataStore.edit { it[Keys.PLAYBACK_SPEED] = speed.coerceIn(0.25f, 3.0f) }
    }

    suspend fun setAspectMode(mode: AspectMode) {
        context.dataStore.edit { it[Keys.ASPECT_MODE] = mode.name }
    }

    suspend fun setDarkTheme(enabled: Boolean) {
        context.dataStore.edit { it[Keys.DARK_THEME] = enabled }
    }

    suspend fun setShowTelemetryHud(show: Boolean) {
        context.dataStore.edit { it[Keys.SHOW_TELEMETRY_HUD] = show }
    }

    suspend fun setLastWatchedChannelId(channelId: String) {
        context.dataStore.edit { it[Keys.LAST_CHANNEL_ID] = channelId }
    }
}
