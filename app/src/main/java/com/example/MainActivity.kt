package com.example

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.Cast
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.auracast.protocol.TransportMode
import com.example.auracast.ui.AuraCastRoute
import com.example.auracast.ui.AuraCastViewModel
import com.example.auracast.ui.NavDestinationItem
import com.example.auracast.ui.screens.ConnectScreen
import com.example.auracast.ui.screens.DevicesScreen
import com.example.auracast.ui.screens.DiagnosticsScreen
import com.example.auracast.ui.screens.HomeScreen
import com.example.auracast.ui.screens.SettingsScreen
import com.example.ui.theme.AuraCastTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val vm: AuraCastViewModel = viewModel()
            val preferences by vm.preferences.collectAsStateWithLifecycle()

            AuraCastTheme(themePreference = preferences.themePreference) {
                AuraCastRootScreen(viewModel = vm)
            }
        }
    }
}

@Composable
fun AuraCastRootScreen(viewModel: AuraCastViewModel) {
    val context = LocalContext.current
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination

    val sessionState by viewModel.sessionState.collectAsStateWithLifecycle()
    val preferences by viewModel.preferences.collectAsStateWithLifecycle()
    val pairedDevices by viewModel.pairedDevices.collectAsStateWithLifecycle()
    val recentHistory by viewModel.recentHistory.collectAsStateWithLifecycle()
    val discoveredDesktops by viewModel.discoveredDesktops.collectAsStateWithLifecycle()
    val isScanningLan by viewModel.isScanningLan.collectAsStateWithLifecycle()
    val pairingFeedback by viewModel.pairingFeedback.collectAsStateWithLifecycle()
    val diagnosticLogs by viewModel.diagnosticLogs.collectAsStateWithLifecycle()

    var pendingStartCapture by remember { mutableStateOf(false) }

    val mediaProjectionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            viewModel.startMirroringWithResult(result.resultCode, result.data!!)
        } else {
            viewModel.onProjectionDenied()
        }
    }

    val launchMediaProjectionPrompt: () -> Unit = {
        val mgr = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            mgr.createScreenCaptureIntent(MediaProjectionConfig.createConfigForUserChoice())
        } else {
            mgr.createScreenCaptureIntent()
        }
        mediaProjectionLauncher.launch(intent)
    }

    val runtimePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        if (pendingStartCapture) {
            pendingStartCapture = false
            launchMediaProjectionPrompt()
        }
    }

    val requestCapturePermissionsAndStart: () -> Unit = {
        val needed = buildList {
            if (preferences.audioEnabled &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                add(Manifest.permission.RECORD_AUDIO)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        if (needed.isEmpty()) {
            launchMediaProjectionPrompt()
        } else {
            pendingStartCapture = true
            runtimePermissionLauncher.launch(needed.toTypedArray())
        }
    }

    val destinations = remember {
        listOf(
            NavDestinationItem(
                route = AuraCastRoute.Home,
                label = "Home",
                selectedIcon = Icons.Filled.Cast,
                unselectedIcon = Icons.Outlined.Cast,
                testTag = "nav_home"
            ),
            NavDestinationItem(
                route = AuraCastRoute.Connect,
                label = "Connect",
                selectedIcon = Icons.Filled.Link,
                unselectedIcon = Icons.Outlined.Link,
                testTag = "nav_connect"
            ),
            NavDestinationItem(
                route = AuraCastRoute.Devices,
                label = "Devices",
                selectedIcon = Icons.Filled.Devices,
                unselectedIcon = Icons.Outlined.Devices,
                testTag = "nav_devices"
            ),
            NavDestinationItem(
                route = AuraCastRoute.Settings,
                label = "Settings",
                selectedIcon = Icons.Filled.Settings,
                unselectedIcon = Icons.Outlined.Settings,
                testTag = "nav_settings"
            ),
            NavDestinationItem(
                route = AuraCastRoute.Diagnostics,
                label = "Logs",
                selectedIcon = Icons.Filled.BugReport,
                unselectedIcon = Icons.Outlined.BugReport,
                testTag = "nav_diagnostics"
            )
        )
    }

    val navigateTopLevel: (AuraCastRoute) -> Unit = { route ->
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavRail = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            bottomBar = {
                if (!useNavRail) {
                    NavigationBar(windowInsets = WindowInsets.navigationBars) {
                        destinations.forEach { item ->
                            val selected = currentDestination?.hasRoute(item.route::class) == true
                            NavigationBarItem(
                                selected = selected,
                                onClick = { navigateTopLevel(item.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                        contentDescription = item.label
                                    )
                                },
                                label = { Text(item.label) },
                                modifier = Modifier.testTag(item.testTag)
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useNavRail) {
                    NavigationRail {
                        destinations.forEach { item ->
                            val selected = currentDestination?.hasRoute(item.route::class) == true
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateTopLevel(item.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                        contentDescription = item.label
                                    )
                                },
                                label = { Text(item.label) },
                                modifier = Modifier.testTag(item.testTag)
                            )
                        }
                    }
                }

                NavHost(
                    navController = navController,
                    startDestination = AuraCastRoute.Home,
                    modifier = Modifier.fillMaxSize()
                ) {
                    composable<AuraCastRoute.Home> {
                        HomeScreen(
                            sessionState = sessionState,
                            preferences = preferences,
                            pairedDevices = pairedDevices,
                            onSelectTransport = viewModel::selectTransport,
                            onStartStreaming = requestCapturePermissionsAndStart,
                            onStopStreaming = viewModel::stopMirroring,
                            onToggleMute = { viewModel.toggleMute() },
                            onTogglePause = { viewModel.togglePause() },
                            onSelectPreset = viewModel::setQualityPreset,
                            onNavigateConnect = { navigateTopLevel(AuraCastRoute.Connect) },
                            onOpenAccessibilitySettings = {
                                context.startActivity(
                                    Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                )
                            },
                            onDismissError = viewModel::clearError,
                            onQuickConnectDevice = { pc ->
                                viewModel.prepareConnection(pc, sessionState.transportMode)
                                requestCapturePermissionsAndStart()
                            }
                        )
                    }

                    composable<AuraCastRoute.Connect> {
                        ConnectScreen(
                            sessionState = sessionState,
                            discoveredDesktops = discoveredDesktops,
                            isScanningLan = isScanningLan,
                            pairingFeedback = pairingFeedback,
                            onStartLanScan = viewModel::startLanScan,
                            onSelectDiscovered = { desktop ->
                                viewModel.selectDiscoveredDesktop(desktop)
                            },
                            onPairFromQr = { uri ->
                                viewModel.pairFromQr(uri) { device ->
                                    viewModel.prepareConnection(device, TransportMode.WIFI)
                                    navigateTopLevel(AuraCastRoute.Home)
                                }
                            },
                            onPairManual = { name, host, port, pin, mode ->
                                viewModel.pairManual(name, host, port, pin, mode) { device ->
                                    viewModel.prepareConnection(device, mode)
                                    navigateTopLevel(AuraCastRoute.Home)
                                }
                            },
                            onStartUsbHostMode = viewModel::startUsbHostMode,
                            onClearFeedback = viewModel::clearPairingFeedback
                        )
                    }

                    composable<AuraCastRoute.Devices> {
                        DevicesScreen(
                            pairedDevices = pairedDevices,
                            recentHistory = recentHistory,
                            onConnectWifi = { device ->
                                viewModel.prepareConnection(device, TransportMode.WIFI)
                                navigateTopLevel(AuraCastRoute.Home)
                            },
                            onConnectUsb = { device ->
                                viewModel.prepareConnection(device, TransportMode.USB)
                                navigateTopLevel(AuraCastRoute.Home)
                            },
                            onForgetDevice = viewModel::forgetDevice
                        )
                    }

                    composable<AuraCastRoute.Settings> {
                        SettingsScreen(
                            preferences = preferences,
                            capabilities = sessionState.capabilities,
                            onSelectPreset = viewModel::setQualityPreset,
                            onSetCustomQuality = viewModel::setCustomQuality,
                            onSelectCodec = viewModel::setPreferredCodec,
                            onToggleAudio = viewModel::setAudioEnabled,
                            onSetAudioBitrate = viewModel::setAudioBitrateKbps,
                            onToggleAdaptiveBitrate = viewModel::setAdaptiveBitrate,
                            onToggleLocalOnly = viewModel::setLocalNetworkOnly,
                            onToggleAutoReconnect = viewModel::setAutoReconnect,
                            onToggleRemoteControl = viewModel::setRemoteControlEnabled,
                            onToggleClipboardSync = viewModel::setClipboardSyncConsent,
                            onSelectTheme = viewModel::setThemePreference,
                            onResetApp = viewModel::resetAllAppData
                        )
                    }

                    composable<AuraCastRoute.Diagnostics> {
                        DiagnosticsScreen(
                            capabilities = sessionState.capabilities,
                            logs = diagnosticLogs,
                            onRefreshCapabilities = viewModel::refreshCapabilities,
                            onExportReport = {
                                val report = viewModel.buildDiagnosticReportText()
                                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_SUBJECT, "AuraCast Diagnostic Report")
                                    putExtra(Intent.EXTRA_TEXT, report)
                                }
                                context.startActivity(Intent.createChooser(shareIntent, "Export AuraCast Report"))
                            },
                            onClearLogs = viewModel::clearLogs
                        )
                    }
                }
            }
        }
    }
}
