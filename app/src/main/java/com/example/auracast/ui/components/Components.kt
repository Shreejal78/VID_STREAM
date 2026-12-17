package com.example.auracast.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.BatteryStd
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.auracast.protocol.AudioCaptureState
import com.example.auracast.protocol.AudioStatusInfo
import com.example.auracast.protocol.QualityPreset
import com.example.auracast.protocol.TelemetryStats
import com.example.auracast.protocol.TransportMode
import com.example.auracast.service.ConnectionPhase
import com.example.auracast.service.SessionErrorBanner
import com.example.ui.theme.AmberContainerDark
import com.example.ui.theme.AmberWarning
import com.example.ui.theme.EmeraldContainerDark
import com.example.ui.theme.EmeraldSignal

@Composable
fun StatusPillBadge(
    phase: ConnectionPhase,
    transportMode: TransportMode,
    modifier: Modifier = Modifier
) {
    val (label, containerColor, contentColor) = when (phase) {
        ConnectionPhase.STREAMING -> Triple(
            if (transportMode == TransportMode.USB) "USB STREAMING" else "WI-FI STREAMING",
            EmeraldContainerDark,
            EmeraldSignal
        )
        ConnectionPhase.CONNECTING,
        ConnectionPhase.AUTHENTICATED,
        ConnectionPhase.PAIRING -> Triple(
            "CONNECTING",
            MaterialTheme.colorScheme.secondaryContainer,
            MaterialTheme.colorScheme.onSecondaryContainer
        )
        ConnectionPhase.RECONNECTING -> Triple(
            "RECONNECTING",
            AmberContainerDark,
            AmberWarning
        )
        ConnectionPhase.ERROR -> Triple(
            "ACTION NEEDED",
            MaterialTheme.colorScheme.errorContainer,
            MaterialTheme.colorScheme.onErrorContainer
        )
        ConnectionPhase.DISCONNECTED -> Triple(
            "READY",
            MaterialTheme.colorScheme.surfaceContainerHigh,
            MaterialTheme.colorScheme.onSurfaceVariant
        )
    }

    val animatedBg by animateColorAsState(containerColor, label = "pill_bg")
    Surface(
        color = animatedBg,
        shape = CircleShape,
        modifier = modifier.testTag("connection_status_badge")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Surface(
                color = contentColor,
                shape = CircleShape,
                modifier = Modifier.size(8.dp)
            ) {}
            Icon(
                imageVector = if (transportMode == TransportMode.USB) Icons.Default.Usb else Icons.Default.Wifi,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = contentColor
            )
        }
    }
}

@Composable
fun ErrorRecoveryCard(
    error: SessionErrorBanner,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.45f)),
        modifier = modifier
            .fillMaxWidth()
            .testTag("error_recovery_card")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.ErrorOutline,
                    contentDescription = "Error",
                    tint = MaterialTheme.colorScheme.onErrorContainer
                )
                Text(
                    text = error.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onErrorContainer
                )
            }
            Text(
                text = error.recoveryHint,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.9f)
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("error_dismiss_button")
                ) {
                    Text("Dismiss", color = MaterialTheme.colorScheme.onErrorContainer)
                }
                Spacer(modifier = Modifier.width(8.dp))
                Button(
                    onClick = onRetry,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    modifier = Modifier.testTag("error_retry_button")
                ) {
                    Text("Recover")
                }
            }
        }
    }
}

@Composable
fun TelemetryMetricsGrid(
    telemetry: TelemetryStats,
    audioStatus: AudioStatusInfo,
    modifier: Modifier = Modifier
) {
    val resLabel = if (telemetry.width > 0 && telemetry.height > 0) {
        "${telemetry.width}x${telemetry.height}"
    } else {
        "—"
    }
    val fpsLabel = if (telemetry.measuredFps > 0) "${telemetry.measuredFps} FPS" else "— FPS"
    val bitrateLabel = if (telemetry.bitrateKbps > 0) "${telemetry.bitrateKbps} kbps" else "—"
    val rttLabel = if (telemetry.rttMs > 0) "${telemetry.rttMs} ms" else "—"
    val batteryLabel = if (telemetry.batteryPercent >= 0) "${telemetry.batteryPercent}%" else "—"

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            MetricTile(
                icon = Icons.Default.Tv,
                label = "Resolution",
                value = resLabel,
                modifier = Modifier.weight(1f)
            )
            MetricTile(
                icon = Icons.Default.Speed,
                label = "Frame Rate",
                value = fpsLabel,
                modifier = Modifier.weight(1f)
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            MetricTile(
                icon = Icons.Default.NetworkCheck,
                label = "Bitrate / RTT",
                value = "$bitrateLabel · $rttLabel",
                modifier = Modifier.weight(1f)
            )
            MetricTile(
                icon = if (telemetry.isCharging) Icons.Default.BatteryChargingFull else Icons.Default.BatteryStd,
                label = "Battery",
                value = batteryLabel,
                modifier = Modifier.weight(1f)
            )
        }
        val audioTint = when (audioStatus.state) {
            AudioCaptureState.ACTIVE -> EmeraldSignal
            AudioCaptureState.PROHIBITED_BY_APP,
            AudioCaptureState.PERMISSION_MISSING -> AmberWarning
            else -> MaterialTheme.colorScheme.onSurfaceVariant
        }
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainer,
            shape = MaterialTheme.shapes.small,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.GraphicEq,
                    contentDescription = "Audio state",
                    tint = audioTint,
                    modifier = Modifier.size(20.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = audioStatus.state.label,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (audioStatus.detail.isNotBlank()) {
                        Text(
                            text = audioStatus.detail,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MetricTile(
    icon: ImageVector,
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.small,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                text = value,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun QualityPresetRow(
    selectedPreset: QualityPreset,
    onSelect: (QualityPreset) -> Unit,
    modifier: Modifier = Modifier
) {
    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        QualityPreset.entries.forEach { preset ->
            FilterChip(
                selected = preset == selectedPreset,
                onClick = { onSelect(preset) },
                label = {
                    val subtitle = if (preset == QualityPreset.CUSTOM) {
                        preset.displayName
                    } else {
                        "${preset.displayName} (${preset.targetHeight}p/${preset.targetFps})"
                    }
                    Text(subtitle, style = MaterialTheme.typography.bodySmall)
                },
                modifier = Modifier.testTag("preset_chip_${preset.name.lowercase()}")
            )
        }
    }
}
