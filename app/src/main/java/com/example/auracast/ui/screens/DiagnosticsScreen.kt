package com.example.auracast.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.IosShare
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.auracast.data.SystemCapabilities
import com.example.auracast.diagnostics.DiagnosticLogEntry
import com.example.auracast.diagnostics.LogLevel
import com.example.ui.theme.AmberWarning
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun DiagnosticsScreen(
    capabilities: SystemCapabilities?,
    logs: List<DiagnosticLogEntry>,
    onRefreshCapabilities: () -> Unit,
    onExportReport: () -> Unit,
    onClearLogs: () -> Unit,
    modifier: Modifier = Modifier
) {
    val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.US)

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 680.dp)
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Text("System Compatibility & Diagnostics", style = MaterialTheme.typography.headlineSmall)
            }

            item {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text("Device Readiness", style = MaterialTheme.typography.titleMedium)
                        val caps = capabilities
                        if (caps != null) {
                            DiagnosticRow("Model", "${caps.deviceModel} (Android ${caps.androidVersion})")
                            DiagnosticRow("Display", "${caps.displayWidth} x ${caps.displayHeight}")
                            DiagnosticRow("Hardware Encoders", caps.supportedHardwareCodecs.joinToString { it.sdpName })
                            DiagnosticRow("Playback Audio Capture", if (caps.supportsAudioPlaybackCapture) "Supported (API ${caps.apiLevel})" else "Requires Android 10+")
                            DiagnosticRow("Local IPv4", caps.localIpv4Address ?: "Not connected to LAN")
                            DiagnosticRow("Wi-Fi / USB", "Wi-Fi=${caps.isWifiConnected}, USB=${caps.isUsbConnected}")
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilledTonalButton(
                                onClick = onRefreshCapabilities,
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.Refresh, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text("Re-check")
                            }
                            Button(
                                onClick = onExportReport,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("export_diagnostics_button")
                            ) {
                                Icon(Icons.Default.IosShare, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text("Export")
                            }
                        }
                    }
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Structured Event Log (${logs.size})", style = MaterialTheme.typography.titleMedium)
                    OutlinedButton(
                        onClick = onClearLogs,
                        modifier = Modifier.testTag("clear_logs_button")
                    ) {
                        Icon(Icons.Default.DeleteSweep, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Clear")
                    }
                }
            }

            if (logs.isEmpty()) {
                item {
                    Text(
                        text = "No events logged yet. Start a scan or mirroring session to record telemetry.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                items(logs.asReversed()) { entry ->
                    val levelColor = when (entry.level) {
                        LogLevel.ERROR -> MaterialTheme.colorScheme.error
                        LogLevel.WARN -> AmberWarning
                        LogLevel.INFO -> MaterialTheme.colorScheme.primary
                    }
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "[${entry.level}] ${entry.tag}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = levelColor
                                )
                                Text(
                                    text = timeFormat.format(Date(entry.timestampMs)),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = entry.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DiagnosticRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface)
    }
}
