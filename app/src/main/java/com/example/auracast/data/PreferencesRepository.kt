package com.example.auracast.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.auracast.protocol.QualityPreset
import com.example.auracast.protocol.StreamConfig
import com.example.auracast.protocol.VideoCodec
import com.example.ui.theme.ThemePreference
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "auracast_settings")

data class UserPreferences(
    val deviceUuid: String = "",
    val qualityPreset: QualityPreset = QualityPreset.BALANCED,
    val customWidth: Int = 1920,
    val customHeight: Int = 1080,
    val customFps: Int = 60,
    val customBitrateKbps: Int = 8000,
    val preferredCodec: VideoCodec = VideoCodec.H264,
    val audioEnabled: Boolean = true,
    val audioBitrateKbps: Int = 128,
    val adaptiveBitrate: Boolean = true,
    val localNetworkOnly: Boolean = true,
    val autoReconnect: Boolean = true,
    val remoteControlEnabled: Boolean = true,
    val clipboardSyncConsent: Boolean = false,
    val themePreference: ThemePreference = ThemePreference.DARK
) {
    fun toStreamConfig(): StreamConfig = StreamConfig.fromPreset(
        preset = qualityPreset,
        customWidth = customWidth,
        customHeight = customHeight,
        customFps = customFps,
        customBitrateKbps = customBitrateKbps,
        codec = preferredCodec,
        audioEnabled = audioEnabled,
        audioBitrateKbps = audioBitrateKbps,
        localOnly = localNetworkOnly
    ).copy(adaptiveBitrate = adaptiveBitrate)
}

class PreferencesRepository(private val context: Context) {
    private object Keys {
        val DEVICE_UUID = stringPreferencesKey("device_uuid")
        val PRESET = stringPreferencesKey("quality_preset")
        val CUSTOM_WIDTH = intPreferencesKey("custom_width")
        val CUSTOM_HEIGHT = intPreferencesKey("custom_height")
        val CUSTOM_FPS = intPreferencesKey("custom_fps")
        val CUSTOM_BITRATE = intPreferencesKey("custom_bitrate")
        val CODEC = stringPreferencesKey("preferred_codec")
        val AUDIO_ENABLED = booleanPreferencesKey("audio_enabled")
        val AUDIO_BITRATE = intPreferencesKey("audio_bitrate")
        val ADAPTIVE_BITRATE = booleanPreferencesKey("adaptive_bitrate")
        val LOCAL_ONLY = booleanPreferencesKey("local_network_only")
        val AUTO_RECONNECT = booleanPreferencesKey("auto_reconnect")
        val REMOTE_CONTROL = booleanPreferencesKey("remote_control_enabled")
        val CLIPBOARD_SYNC = booleanPreferencesKey("clipboard_sync_consent")
        val THEME = stringPreferencesKey("theme_preference")
    }

    val preferences: Flow<UserPreferences> = context.dataStore.data.map { prefs ->
        UserPreferences(
            deviceUuid = prefs[Keys.DEVICE_UUID].orEmpty(),
            qualityPreset = runCatching {
                QualityPreset.valueOf(prefs[Keys.PRESET] ?: QualityPreset.BALANCED.name)
            }.getOrDefault(QualityPreset.BALANCED),
            customWidth = prefs[Keys.CUSTOM_WIDTH] ?: 1920,
            customHeight = prefs[Keys.CUSTOM_HEIGHT] ?: 1080,
            customFps = prefs[Keys.CUSTOM_FPS] ?: 60,
                customBitrateKbps = prefs[Keys.CUSTOM_BITRATE] ?: 8000,
            preferredCodec = runCatching {
                VideoCodec.valueOf(prefs[Keys.CODEC] ?: VideoCodec.H264.name)
            }.getOrDefault(VideoCodec.H264),
            audioEnabled = prefs[Keys.AUDIO_ENABLED] ?: true,
            audioBitrateKbps = prefs[Keys.AUDIO_BITRATE] ?: 128,
            adaptiveBitrate = prefs[Keys.ADAPTIVE_BITRATE] ?: true,
            localNetworkOnly = prefs[Keys.LOCAL_ONLY] ?: true,
            autoReconnect = prefs[Keys.AUTO_RECONNECT] ?: true,
            remoteControlEnabled = prefs[Keys.REMOTE_CONTROL] ?: true,
            clipboardSyncConsent = prefs[Keys.CLIPBOARD_SYNC] ?: false,
            themePreference = runCatching {
                ThemePreference.valueOf(prefs[Keys.THEME] ?: ThemePreference.DARK.name)
            }.getOrDefault(ThemePreference.DARK)
        )
    }

    suspend fun ensureDeviceId(): String {
        var id = ""
        context.dataStore.edit { prefs ->
            val existing = prefs[Keys.DEVICE_UUID]
            if (existing.isNullOrBlank()) {
                val created = "android-" + UUID.randomUUID().toString().take(12)
                prefs[Keys.DEVICE_UUID] = created
                id = created
            } else {
                id = existing
            }
        }
        return id
    }

    suspend fun setQualityPreset(preset: QualityPreset) {
        context.dataStore.edit { it[Keys.PRESET] = preset.name }
    }

    suspend fun setCustomStreamParams(width: Int, height: Int, fps: Int, bitrateKbps: Int) {
        context.dataStore.edit {
            it[Keys.PRESET] = QualityPreset.CUSTOM.name
            it[Keys.CUSTOM_WIDTH] = width.coerceIn(640, 3840)
            it[Keys.CUSTOM_HEIGHT] = height.coerceIn(480, 2160)
            it[Keys.CUSTOM_FPS] = fps.coerceIn(15, 120)
            it[Keys.CUSTOM_BITRATE] = bitrateKbps.coerceIn(1000, 35000)
        }
    }

    suspend fun setPreferredCodec(codec: VideoCodec) {
        context.dataStore.edit { it[Keys.CODEC] = codec.name }
    }

    suspend fun setAudioEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AUDIO_ENABLED] = enabled }
    }

    suspend fun setAudioBitrateKbps(kbps: Int) {
        context.dataStore.edit { it[Keys.AUDIO_BITRATE] = kbps.coerceIn(64, 320) }
    }

    suspend fun setAdaptiveBitrate(enabled: Boolean) {
        context.dataStore.edit { it[Keys.ADAPTIVE_BITRATE] = enabled }
    }

    suspend fun setLocalNetworkOnly(localOnly: Boolean) {
        context.dataStore.edit { it[Keys.LOCAL_ONLY] = localOnly }
    }

    suspend fun setAutoReconnect(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AUTO_RECONNECT] = enabled }
    }

    suspend fun setRemoteControlEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.REMOTE_CONTROL] = enabled }
    }

    suspend fun setClipboardSyncConsent(consented: Boolean) {
        context.dataStore.edit { it[Keys.CLIPBOARD_SYNC] = consented }
    }

    suspend fun setThemePreference(theme: ThemePreference) {
        context.dataStore.edit { it[Keys.THEME] = theme.name }
    }

    suspend fun resetDefaults() {
        context.dataStore.edit { prefs ->
            val uuid = prefs[Keys.DEVICE_UUID]
            prefs.clear()
            if (!uuid.isNullOrBlank()) {
                prefs[Keys.DEVICE_UUID] = uuid
            }
        }
    }
}
