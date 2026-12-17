package com.example.auracast.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AccessibilityNew
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.auracast.data.PairedDevice
import com.example.auracast.data.UserPreferences
import com.example.auracast.protocol.QualityPreset
import com.example.auracast.protocol.TransportMode
import com.example.auracast.service.ConnectionPhase
import com.example.auracast.service.MirrorSessionState
import com.example.auracast.ui.components.ErrorRecoveryCard
import com.example.auracast.ui.components.QualityPresetRow
import com.example.auracast.ui.components.StatusPillBadge
import com.example.auracast.ui.components.TelemetryMetricsGrid

@Composable
fun HomeScreen(
    sessionState: MirrorSessionState,
    preferences: UserPreferences,
    pairedDevices: List<PairedDevice>,
    onSelectTransport: (TransportMode) -> Unit,
    onStartStreaming: () -> Unit,
    onStopStreaming: () -> Unit,
    onToggleMute: () -> Unit,
    onTogglePause: () -> Unit,
    onSelectPreset: (QualityPreset) -> Unit,
    onNavigateConnect: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onDismissError: () -> Unit,
    onQuickConnectDevice: (PairedDevice) -> Unit,
    modifier: Modifier = Modifier
) {
    val isActive = sessionState.phase == ConnectionPhase.STREAMING ||
        sessionState.phase == ConnectionPhase.CONNECTING ||
        sessionState.phase == ConnectionPhase.AUTHENTICATED ||
        sessionState.phase == ConnectionPhase.RECONNECTING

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
            // Hero Banner Card
            Surface(
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceContainer,
                tonalElevation = 2.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(156.dp)
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.img_auracast_hero_1797513284901),
                            contentDescription = "AuraCast wireless phone to laptop screen projection",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(MaterialTheme.shapes.large)
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.verticalGradient(
                                        listOf(
                                            Color.Transparent,
                                            MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.92f)
                                        )
                                    )
                                )
                        )
                        StatusPillBadge(
                            phase = sessionState.phase,
                            transportMode = sessionState.transportMode,
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(12.dp)
                        )
                        Column(
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(16.dp)
                        ) {
                            Text(
                                text = "AuraCast",
                                style = MaterialTheme.typography.headlineMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = sessionState.activeDesktop?.let {
                                    "Target: ${it.deviceName} (${it.lastHost})"
                                } ?: "Pair a Windows PC to stream screen & playback audio",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        // Transport Switcher
                        SingleChoiceSegmentedButtonRow(
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            TransportMode.entries.forEachIndexed { idx, mode ->
                                SegmentedButton(
                                    selected = sessionState.transportMode == mode,
                                    onClick = { onSelectTransport(mode) },
                                    shape = SegmentedButtonDefaults.itemShape(idx, TransportMode.entries.size),
                                    icon = {
                                        Icon(
                                            imageVector = if (mode == TransportMode.WIFI) Icons.Default.Wifi else Icons.Default.Usb,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    },
                                    modifier = Modifier.testTag("transport_${mode.name.lowercase()}")
                                ) {
                                    Text(if (mode == TransportMode.WIFI) "Wi-Fi LAN" else "USB Cable")
                                }
                            }
                        }

                        if (!isActive) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Button(
                                    onClick = {
                                        if (sessionState.activeDesktop != null || sessionState.transportMode == TransportMode.USB) {
                                            onStartStreaming()
                                        } else {
                                            onNavigateConnect()
                                        }
                                    },
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("start_mirroring_button")
                                ) {
                                    Icon(Icons.Default.Cast, contentDescription = null)
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        if (sessionState.activeDesktop != null || sessionState.transportMode == TransportMode.USB) {
                                            "Start Mirroring"
                                        } else {
                                            "Pair & Connect"
                                        }
                                    )
                                }

                                FilledTonalButton(
                                    onClick = onNavigateConnect,
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("open_pairing_button")
                                ) {
                                    Icon(Icons.Default.QrCode2, contentDescription = "Pair PC")
                                    Spacer(Modifier.width(6.dp))
                                    Text("Pair")
                                }
                            }
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                FilledTonalButton(
                                    onClick = onToggleMute,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("toggle_mute_button")
                                ) {
                                    Icon(
                                        imageVector = if (sessionState.isAudioMuted) {
                                            Icons.AutoMirrored.Filled.VolumeOff
                                        } else {
                                            Icons.AutoMirrored.Filled.VolumeUp
                                        },
                                        contentDescription = null
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(if (sessionState.isAudioMuted) "Unmute" else "Mute")
                                }
                                FilledTonalButton(
                                    onClick = onTogglePause,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("toggle_pause_button")
                                ) {
                                    Icon(
                                        imageVector = if (sessionState.isPaused) Icons.Default.PlayArrow else Icons.Default.Pause,
                                        contentDescription = null
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(if (sessionState.isPaused) "Resume" else "Pause")
                                }
                                Button(
                                    onClick = onStopStreaming,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.error,
                                        contentColor = MaterialTheme.colorScheme.onError
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("stop_mirroring_button")
                                ) {
                                    Icon(Icons.Default.Stop, contentDescription = null)
                                    Spacer(Modifier.width(6.dp))
                                    Text("Stop")
                                }
                            }
                        }
                    }
                }
            }

            // Error Recovery Banner (when active)
            sessionState.error?.let { error ->
                ErrorRecoveryCard(
                    error = error,
                    onRetry = onStartStreaming,
                    onDismiss = onDismissError
                )
            }

            // Remote Control Authorization Card
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainer,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.AccessibilityNew,
                        contentDescription = null,
                        tint = if (sessionState.remoteControlReady) {
                            MaterialTheme.colorScheme.tertiary
                        } else {
                            MaterialTheme.colorScheme.primary
                        }
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (sessionState.remoteControlReady) {
                                "Remote Control Authorized"
                            } else {
                                "Enable Remote Control Access"
                            },
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text(
                            text = if (sessionState.remoteControlReady) {
                                "Authenticated Windows mouse, keyboard, and navigation gestures are active."
                            } else {
                                "Android requires explicit Accessibility consent to dispatch touches from Windows."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (!sessionState.remoteControlReady) {
                        OutlinedButton(
                            onClick = onOpenAccessibilitySettings,
                            modifier = Modifier.testTag("enable_accessibility_button")
                        ) {
                            Text("Enable")
                        }
                    }
                }
            }

            // Live Stream Telemetry
            Text(
                text = "Live Session Telemetry",
                style = MaterialTheme.typography.titleMedium
            )
            TelemetryMetricsGrid(
                telemetry = sessionState.telemetry,
                audioStatus = sessionState.audioStatus
            )

            // Quick Quality Presets
            Text(
                text = "Stream Quality Preset",
                style = MaterialTheme.typography.titleMedium
            )
            QualityPresetRow(
                selectedPreset = preferences.qualityPreset,
                onSelect = onSelectPreset
            )

            // Quick Connect Paired PCs
            if (pairedDevices.isNotEmpty()) {
                Text(
                    text = "Paired Windows Computers",
                    style = MaterialTheme.typography.titleMedium
                )
                pairedDevices.take(3).forEach { pc ->
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Computer,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(pc.deviceName, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "${pc.lastHost}:${pc.port} · ${pc.preferredTransport.name}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (sessionState.activeDesktop?.deviceId == pc.deviceId && isActive) {
                                OutlinedButton(onClick = onStopStreaming) {
                                    Icon(Icons.Default.LinkOff, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("End")
                                }
                            } else {
                                FilledTonalButton(
                                    onClick = { onQuickConnectDevice(pc) },
                                    modifier = Modifier.testTag("quick_connect_${pc.deviceId}")
                                ) {
                                    Text("Connect")
                                }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
        }
    }
}
