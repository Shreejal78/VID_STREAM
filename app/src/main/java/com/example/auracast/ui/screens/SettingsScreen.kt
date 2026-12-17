package com.example.auracast.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.auracast.data.SystemCapabilities
import com.example.auracast.data.UserPreferences
import com.example.auracast.protocol.QualityPreset
import com.example.auracast.protocol.VideoCodec
import com.example.auracast.ui.components.QualityPresetRow
import com.example.ui.theme.ThemePreference
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    preferences: UserPreferences,
    capabilities: SystemCapabilities?,
    onSelectPreset: (QualityPreset) -> Unit,
    onSetCustomQuality: (width: Int, height: Int, fps: Int, bitrateKbps: Int) -> Unit,
    onSelectCodec: (VideoCodec) -> Unit,
    onToggleAudio: (Boolean) -> Unit,
    onSetAudioBitrate: (Int) -> Unit,
    onToggleAdaptiveBitrate: (Boolean) -> Unit,
    onToggleLocalOnly: (Boolean) -> Unit,
    onToggleAutoReconnect: (Boolean) -> Unit,
    onToggleRemoteControl: (Boolean) -> Unit,
    onToggleClipboardSync: (Boolean) -> Unit,
    onSelectTheme: (ThemePreference) -> Unit,
    onResetApp: () -> Unit,
    modifier: Modifier = Modifier
) {
    var fpsSlider by remember(preferences.customFps) { mutableFloatStateOf(preferences.customFps.toFloat()) }
    var bitrateSlider by remember(preferences.customBitrateKbps) {
        mutableFloatStateOf(preferences.customBitrateKbps.toFloat())
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 680.dp)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text("Streaming & Security Settings", style = MaterialTheme.typography.headlineSmall)

            // Video Quality
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainer,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text("Video Quality Preset", style = MaterialTheme.typography.titleMedium)
                    QualityPresetRow(
                        selectedPreset = preferences.qualityPreset,
                        onSelect = onSelectPreset
                    )

                    if (preferences.qualityPreset == QualityPreset.CUSTOM) {
                        Text(
                            "Custom Target FPS: ${fpsSlider.roundToInt()} fps",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Slider(
                            value = fpsSlider,
                            onValueChange = { fpsSlider = it },
                            valueRange = 15f..120f,
                            onValueChangeFinished = {
                                onSetCustomQuality(
                                    preferences.customWidth,
                                    preferences.customHeight,
                                    fpsSlider.roundToInt(),
                                    bitrateSlider.roundToInt()
                                )
                            }
                        )
                        Text(
                            "Max Video Bitrate: ${bitrateSlider.roundToInt()} kbps",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Slider(
                            value = bitrateSlider,
                            onValueChange = { bitrateSlider = it },
                            valueRange = 1500f..25000f,
                            onValueChangeFinished = {
                                onSetCustomQuality(
                                    preferences.customWidth,
                                    preferences.customHeight,
                                    fpsSlider.roundToInt(),
                                    bitrateSlider.roundToInt()
                                )
                            }
                        )
                    }

                    Text("Hardware Video Codec", style = MaterialTheme.typography.titleSmall)
                    val availableCodecs = capabilities?.supportedHardwareCodecs ?: listOf(VideoCodec.H264, VideoCodec.VP8)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        VideoCodec.entries.forEach { codec ->
                            val supported = availableCodecs.contains(codec)
                            FilterChip(
                                selected = preferences.preferredCodec == codec,
                                onClick = { if (supported) onSelectCodec(codec) },
                                enabled = supported,
                                label = { Text(if (supported) codec.sdpName else "${codec.sdpName} (N/A)") }
                            )
                        }
                    }

                    SettingSwitchRow(
                        title = "Adaptive Bitrate",
                        subtitle = "Dynamically scale bitrate under Wi-Fi congestion",
                        checked = preferences.adaptiveBitrate,
                        onCheckedChange = onToggleAdaptiveBitrate,
                        tag = "switch_adaptive_bitrate"
                    )
                }
            }

            // Audio Streaming
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainer,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("Audio Playback Capture", style = MaterialTheme.typography.titleMedium)
                    SettingSwitchRow(
                        title = "Stream Device Audio",
                        subtitle = if (capabilities?.supportsAudioPlaybackCapture == false) {
                            "Unavailable: requires Android 10 or newer"
                        } else {
                            "Captures media & game audio from apps that allow playback capture"
                        },
                        checked = preferences.audioEnabled,
                        onCheckedChange = onToggleAudio,
                        tag = "switch_audio_enabled"
                    )
                    Text(
                        "Opus Audio Bitrate: ${preferences.audioBitrateKbps} kbps",
                        style = MaterialTheme.typography.bodySmall
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(64, 128, 192, 256).forEach { kbps ->
                            FilterChip(
                                selected = preferences.audioBitrateKbps == kbps,
                                onClick = { onSetAudioBitrate(kbps) },
                                label = { Text("${kbps}k") }
                            )
                        }
                    }
                }
            }

            // Network, Control & Privacy
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainer,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("Privacy, Network & Remote Input", style = MaterialTheme.typography.titleMedium)
                    SettingSwitchRow(
                        title = "Local-Network-Only ICE",
                        subtitle = "Disable external STUN servers; stay strictly on LAN or USB",
                        checked = preferences.localNetworkOnly,
                        onCheckedChange = onToggleLocalOnly,
                        tag = "switch_local_only"
                    )
                    SettingSwitchRow(
                        title = "Automatic Reconnection",
                        subtitle = "Recover stream automatically after brief Wi-Fi drops",
                        checked = preferences.autoReconnect,
                        onCheckedChange = onToggleAutoReconnect,
                        tag = "switch_auto_reconnect"
                    )
                    SettingSwitchRow(
                        title = "Allow Remote Input Control",
                        subtitle = "Accept mouse & keyboard input from authenticated desktop",
                        checked = preferences.remoteControlEnabled,
                        onCheckedChange = onToggleRemoteControl,
                        tag = "switch_remote_control"
                    )
                    SettingSwitchRow(
                        title = "Clipboard Sync Consent",
                        subtitle = "Allow paired PC to paste clipboard text to this phone",
                        checked = preferences.clipboardSyncConsent,
                        onCheckedChange = onToggleClipboardSync,
                        tag = "switch_clipboard_sync"
                    )
                }
            }

            // Appearance & Reset
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainer,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text("Appearance", style = MaterialTheme.typography.titleMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ThemePreference.entries.forEach { theme ->
                            FilterChip(
                                selected = preferences.themePreference == theme,
                                onClick = { onSelectTheme(theme) },
                                label = { Text(theme.name.lowercase().replaceFirstChar { it.uppercase() }) },
                                modifier = Modifier.testTag("theme_chip_${theme.name.lowercase()}")
                            )
                        }
                    }

                    OutlinedButton(
                        onClick = onResetApp,
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.error
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("reset_app_button")
                    ) {
                        Text("Reset All Pairings & Preferences")
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun SettingSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    tag: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(tag)
        )
    }
}
