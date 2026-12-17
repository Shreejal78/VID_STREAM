package com.example.auracast.ui.screens

import androidx.compose.foundation.Image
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material.icons.filled.WifiFind
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.auracast.protocol.PairingPayload
import com.example.auracast.protocol.TransportMode
import com.example.auracast.security.QrCodeGenerator
import com.example.auracast.service.MirrorSessionState
import com.example.auracast.transport.DiscoveredDesktop
import com.example.auracast.ui.components.QrScannerDialog

@Composable
fun ConnectScreen(
    sessionState: MirrorSessionState,
    discoveredDesktops: List<DiscoveredDesktop>,
    isScanningLan: Boolean,
    pairingFeedback: String?,
    onStartLanScan: () -> Unit,
    onSelectDiscovered: (DiscoveredDesktop) -> Unit,
    onPairFromQr: (String) -> Unit,
    onPairManual: (name: String, host: String, port: Int, pin: String, transport: TransportMode) -> Unit,
    onStartUsbHostMode: () -> Unit,
    onClearFeedback: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showQrScanner by remember { mutableStateOf(false) }
    var pcName by remember { mutableStateOf("") }
    var manualHost by remember { mutableStateOf("") }
    var manualPort by remember { mutableStateOf("48290") }
    var pairingPin by remember { mutableStateOf("") }

    if (showQrScanner) {
        QrScannerDialog(
            onDismiss = { showQrScanner = false },
            onQrDetected = { uri ->
                showQrScanner = false
                onPairFromQr(uri)
            }
        )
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
            Text(
                text = "Pair & Connect Windows PC",
                style = MaterialTheme.typography.headlineSmall
            )

            if (!pairingFeedback.isNullOrBlank()) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = pairingFeedback,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedButton(onClick = onClearFeedback) {
                            Text("OK")
                        }
                    }
                }
            }

            // QR Code Pairing Card
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainer,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("QR Code Instant Pairing", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "Open AuraCast on Windows -> Connect Device, then scan the QR code to exchange the encrypted pairing secret.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(
                        onClick = { showQrScanner = true },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("scan_qr_button")
                    ) {
                        Icon(Icons.Default.QrCodeScanner, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Scan Desktop QR Code")
                    }
                }
            }

            // Local LAN mDNS Discovery Card
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainer,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Default.WifiFind, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text("Local Wi-Fi Discovery", style = MaterialTheme.typography.titleMedium)
                        }
                        FilledTonalButton(
                            onClick = onStartLanScan,
                            modifier = Modifier.testTag("scan_lan_button")
                        ) {
                            if (isScanningLan) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            } else {
                                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                            }
                            Spacer(Modifier.width(6.dp))
                            Text(if (isScanningLan) "Scanning" else "Scan")
                        }
                    }

                    if (discoveredDesktops.isEmpty()) {
                        Text(
                            text = "No Windows desktops discovered via mDNS yet. Some corporate or guest Wi-Fi networks block multicast discovery — use QR pairing or Manual IP below.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        discoveredDesktops.forEach { desktop ->
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                shape = MaterialTheme.shapes.small,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(Icons.Default.Computer, contentDescription = null)
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(desktop.serviceName, style = MaterialTheme.typography.titleSmall)
                                        Text(
                                            "${desktop.host}:${desktop.port}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    OutlinedButton(onClick = { onSelectDiscovered(desktop) }) {
                                        Text("Select")
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Manual IP Fallback Card
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainer,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("Manual IP Connection (Fallback)", style = MaterialTheme.typography.titleMedium)
                    OutlinedTextField(
                        value = pcName,
                        onValueChange = { pcName = it },
                        label = { Text("Desktop Name (optional)") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("manual_pc_name_input")
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = manualHost,
                            onValueChange = { manualHost = it },
                            label = { Text("Windows IP Address") },
                            placeholder = { Text("192.168.1.42") },
                            singleLine = true,
                            modifier = Modifier
                                .weight(2f)
                                .testTag("manual_ip_input")
                        )
                        OutlinedTextField(
                            value = manualPort,
                            onValueChange = { manualPort = it.filter { ch -> ch.isDigit() } },
                            label = { Text("Port") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("manual_port_input")
                        )
                    }
                    OutlinedTextField(
                        value = pairingPin,
                        onValueChange = { pairingPin = it },
                        label = { Text("6-Digit Pairing PIN / Secret") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("manual_pin_input")
                    )
                    Button(
                        onClick = {
                            onPairManual(
                                pcName,
                                manualHost,
                                manualPort.toIntOrNull() ?: 48290,
                                pairingPin,
                                TransportMode.WIFI
                            )
                        },
                        enabled = manualHost.isNotBlank() && pairingPin.length >= 6,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("manual_pair_save_button")
                    ) {
                        Text("Save & Authenticate Desktop")
                    }
                }
            }

            // USB Cable ADB Tunnel Setup Card
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainer,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Default.Usb, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text("Wired USB Mode (ADB Tunnel)", style = MaterialTheme.typography.titleMedium)
                    }
                    val usbStatus = if (sessionState.capabilities?.isUsbConnected == true) {
                        "USB cable detected. Enable Developer Options -> USB Debugging on Android, accept the RSA fingerprint prompt, and select USB in AuraCast Desktop."
                    } else {
                        "Connect a USB data cable to your Windows PC. Enable USB Debugging if using ADB port forwarding (`adb forward tcp:48291 tcp:48291`)."
                    }
                    Text(
                        text = usbStatus,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FilledTonalButton(
                        onClick = onStartUsbHostMode,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("usb_host_tunnel_button")
                    ) {
                        Text("Prepare USB Tunnel Listener (:48291)")
                    }

                    sessionState.activePairingHostQr?.let { qrPayload ->
                        UsbHostQrPreview(qrPayload)
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun UsbHostQrPreview(payload: PairingPayload) {
    val qrBitmap = remember(payload) {
        QrCodeGenerator.generate(payload.toQrUri(), 420)
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (qrBitmap != null) {
            Surface(
                color = androidx.compose.ui.graphics.Color.White,
                shape = MaterialTheme.shapes.medium
            ) {
                Image(
                    bitmap = qrBitmap.asImageBitmap(),
                    contentDescription = "Android pairing QR code for Windows desktop",
                    modifier = Modifier
                        .size(180.dp)
                        .padding(10.dp)
                )
            }
        }
        Text(
            text = "Pairing PIN: ${payload.pin} · Port ${payload.port}",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary
        )
    }
}
