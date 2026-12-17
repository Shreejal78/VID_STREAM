package com.example.auracast.ui

import android.app.Application
import android.content.Intent
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.auracast.AuraCastApp
import com.example.auracast.data.ConnectionHistoryEntity
import com.example.auracast.data.PairedDevice
import com.example.auracast.data.UserPreferences
import com.example.auracast.diagnostics.DiagnosticLogEntry
import com.example.auracast.protocol.QualityPreset
import com.example.auracast.protocol.TransportMode
import com.example.auracast.protocol.VideoCodec
import com.example.auracast.service.ConnectionPhase
import com.example.auracast.service.MirrorForegroundService
import com.example.auracast.service.MirrorSessionState
import com.example.auracast.transport.DiscoveredDesktop
import com.example.ui.theme.ThemePreference
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class AuraCastViewModel(application: Application) : AndroidViewModel(application) {
    private val app = AuraCastApp.from(application)
    private val controller = app.sessionController
    private val deviceRepo = app.deviceRepository
    private val prefsRepo = app.preferencesRepository

    val sessionState: StateFlow<MirrorSessionState> = controller.uiState

    val preferences: StateFlow<UserPreferences> = prefsRepo.preferences.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = UserPreferences()
    )

    val pairedDevices: StateFlow<List<PairedDevice>> = deviceRepo.pairedDevices.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    val recentHistory: StateFlow<List<ConnectionHistoryEntity>> = deviceRepo.recentHistory.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    val discoveredDesktops: StateFlow<List<DiscoveredDesktop>> = app.nsdDiscovery.discovered
    val isScanningLan: StateFlow<Boolean> = app.nsdDiscovery.isScanning
    val diagnosticLogs: StateFlow<List<DiagnosticLogEntry>> = app.diagnosticLogs.logs

    private val _pairingFeedback = MutableStateFlow<String?>(null)
    val pairingFeedback: StateFlow<String?> = _pairingFeedback.asStateFlow()

    fun refreshCapabilities() = controller.refreshCapabilities()

    fun selectTransport(mode: TransportMode) = controller.selectTransport(mode)

    fun startLanScan() = app.nsdDiscovery.startDiscovery()

    fun stopLanScan() = app.nsdDiscovery.stopDiscovery()

    fun prepareConnection(device: PairedDevice, mode: TransportMode) {
        controller.prepareConnection(device, mode)
    }

    fun selectDiscoveredDesktop(desktop: DiscoveredDesktop) {
        controller.prepareDiscoveredDesktop(desktop)
    }

    fun startUsbHostMode() {
        controller.startUsbTunnelHostMode()
    }

    fun startMirroringWithResult(resultCode: Int, data: Intent) {
        MirrorForegroundService.startWithProjection(getApplication(), resultCode, data)
    }

    fun onProjectionDenied() {
        controller.reportFailure(
            code = "PROJECTION_DENIED",
            title = "Screen capture permission denied",
            hint = "AuraCast requires your explicit screen capture approval before streaming."
        )
    }

    fun stopMirroring() {
        MirrorForegroundService.stop(getApplication())
        controller.stopMirroring()
    }

    fun toggleMute() = controller.toggleMute()

    fun togglePause() = controller.togglePause()

    fun clearError() = controller.clearError()

    fun pairFromQr(rawUri: String, onPaired: (PairedDevice) -> Unit = {}) {
        viewModelScope.launch {
            controller.pairFromQrUri(rawUri)
                .onSuccess { device ->
                    _pairingFeedback.value = "Paired with ${device.deviceName}"
                    onPaired(device)
                }
                .onFailure { err ->
                    _pairingFeedback.value = err.message ?: "Invalid pairing code"
                }
        }
    }

    fun pairManual(
        name: String,
        host: String,
        port: Int,
        pinOrSecret: String,
        transport: TransportMode,
        onPaired: (PairedDevice) -> Unit = {}
    ) {
        viewModelScope.launch {
            controller.pairManualDesktop(name, host, port, pinOrSecret, transport)
                .onSuccess { device ->
                    _pairingFeedback.value = "Saved ${device.deviceName}"
                    onPaired(device)
                }
                .onFailure { err ->
                    _pairingFeedback.value = err.message ?: "Could not save desktop"
                }
        }
    }

    fun clearPairingFeedback() {
        _pairingFeedback.value = null
    }

    fun forgetDevice(deviceId: String) {
        viewModelScope.launch {
            if (sessionState.value.activeDesktop?.deviceId == deviceId &&
                sessionState.value.phase != ConnectionPhase.DISCONNECTED
            ) {
                stopMirroring()
            }
            deviceRepo.forgetDevice(deviceId)
        }
    }

    fun setQualityPreset(preset: QualityPreset) {
        viewModelScope.launch {
            prefsRepo.setQualityPreset(preset)
            if (sessionState.value.phase == ConnectionPhase.STREAMING) {
                controller.applyLiveQualityUpdate(preferences.value.copy(qualityPreset = preset))
            }
        }
    }

    fun setCustomQuality(width: Int, height: Int, fps: Int, bitrateKbps: Int) {
        viewModelScope.launch {
            prefsRepo.setCustomStreamParams(width, height, fps, bitrateKbps)
            if (sessionState.value.phase == ConnectionPhase.STREAMING) {
                controller.applyLiveQualityUpdate(
                    preferences.value.copy(
                        qualityPreset = QualityPreset.CUSTOM,
                        customWidth = width,
                        customHeight = height,
                        customFps = fps,
                        customBitrateKbps = bitrateKbps
                    )
                )
            }
        }
    }

    fun setPreferredCodec(codec: VideoCodec) {
        viewModelScope.launch { prefsRepo.setPreferredCodec(codec) }
    }

    fun setAudioEnabled(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setAudioEnabled(enabled) }
    }

    fun setAudioBitrateKbps(kbps: Int) {
        viewModelScope.launch { prefsRepo.setAudioBitrateKbps(kbps) }
    }

    fun setAdaptiveBitrate(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setAdaptiveBitrate(enabled) }
    }

    fun setLocalNetworkOnly(localOnly: Boolean) {
        viewModelScope.launch { prefsRepo.setLocalNetworkOnly(localOnly) }
    }

    fun setAutoReconnect(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setAutoReconnect(enabled) }
    }

    fun setRemoteControlEnabled(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setRemoteControlEnabled(enabled) }
    }

    fun setClipboardSyncConsent(consented: Boolean) {
        viewModelScope.launch { prefsRepo.setClipboardSyncConsent(consented) }
    }

    fun setThemePreference(theme: ThemePreference) {
        viewModelScope.launch { prefsRepo.setThemePreference(theme) }
    }

    fun clearLogs() = app.diagnosticLogs.clear()

    fun buildDiagnosticReportText(): String {
        val caps = app.capabilitiesMonitor.inspect()
        return app.diagnosticLogs.buildExportReport(
            capabilities = caps,
            activeConfig = preferences.value.toStreamConfig(),
            telemetry = sessionState.value.telemetry
        )
    }

    fun resetAllAppData() {
        viewModelScope.launch {
            stopMirroring()
            deviceRepo.resetAllData()
            prefsRepo.resetDefaults()
            app.diagnosticLogs.clear()
        }
    }
}
