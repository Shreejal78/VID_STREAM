package com.example.auracast.service

import android.content.Context
import android.media.projection.MediaProjection
import com.example.auracast.audio.PlaybackAudioCaptureController
import com.example.auracast.control.AuraCastAccessibilityService
import com.example.auracast.data.DeviceRepository
import com.example.auracast.data.PairedDevice
import com.example.auracast.data.PreferencesRepository
import com.example.auracast.data.SystemCapabilities
import com.example.auracast.data.SystemCapabilitiesMonitor
import com.example.auracast.data.UserPreferences
import com.example.auracast.diagnostics.DiagnosticLogStore
import com.example.auracast.protocol.AudioCaptureState
import com.example.auracast.protocol.AudioStatusInfo
import com.example.auracast.protocol.ControlCommand
import com.example.auracast.protocol.PairingPayload
import com.example.auracast.protocol.SignalingEnvelope
import com.example.auracast.protocol.SignalingType
import com.example.auracast.protocol.StreamConfig
import com.example.auracast.protocol.TelemetryStats
import com.example.auracast.protocol.TransportMode
import com.example.auracast.security.PairingCrypto
import com.example.auracast.transport.DiscoveredDesktop
import com.example.auracast.transport.LocalWebSocketSignalingServer
import com.example.auracast.transport.NsdDiscoveryManager
import com.example.auracast.transport.SignalingClient
import com.example.auracast.transport.WebRtcMirrorEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.webrtc.PeerConnection

enum class ConnectionPhase {
    DISCONNECTED,
    PAIRING,
    CONNECTING,
    AUTHENTICATED,
    STREAMING,
    RECONNECTING,
    ERROR
}

data class SessionErrorBanner(
    val code: String,
    val title: String,
    val recoveryHint: String
)

data class MirrorSessionState(
    val phase: ConnectionPhase = ConnectionPhase.DISCONNECTED,
    val transportMode: TransportMode = TransportMode.WIFI,
    val activeDesktop: PairedDevice? = null,
    val telemetry: TelemetryStats = TelemetryStats(),
    val audioStatus: AudioStatusInfo = AudioStatusInfo(AudioCaptureState.IDLE),
    val isAudioMuted: Boolean = false,
    val isPaused: Boolean = false,
    val remoteControlReady: Boolean = false,
    val capabilities: SystemCapabilities? = null,
    val activePairingHostQr: PairingPayload? = null,
    val error: SessionErrorBanner? = null,
    val reconnectAttempt: Int = 0
)

/**
 * Central orchestrator for AuraCast Android streaming lifecycle, transport switching (Wi-Fi / USB),
 * cryptographic pairing, WebRTC media pipeline, AudioPlaybackCapture, and remote input dispatch.
 */
class MirrorSessionController(
    private val context: Context,
    private val deviceRepository: DeviceRepository,
    private val preferencesRepository: PreferencesRepository,
    private val capabilitiesMonitor: SystemCapabilitiesMonitor,
    val nsdDiscovery: NsdDiscoveryManager,
    val logs: DiagnosticLogStore
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val signalingClient = SignalingClient(logs)
    private val localServer = LocalWebSocketSignalingServer(logs)
    private val webRtcEngine = WebRtcMirrorEngine(context, logs)
    private val audioController = PlaybackAudioCaptureController(logs)

    private val _uiState = MutableStateFlow(MirrorSessionState())
    val uiState: StateFlow<MirrorSessionState> = _uiState.asStateFlow()

    private var activeProjection: MediaProjection? = null
    private var serviceStopCallback: (() -> Unit)? = null
    private var pendingTargetHost: String? = null
    private var pendingTargetPort: Int = 48290
    private var pendingSecret: String? = null
    private var pendingDesktop: PairedDevice? = null
    private var activeSessionToken: String? = null
    private var activeHistoryId: Long? = null
    private var reconnectJob: Job? = null
    private var hostedSessionSecret: String? = null

    init {
        refreshCapabilities()
        scope.launch {
            audioController.status.collect { audio ->
                _uiState.update { it.copy(audioStatus = audio) }
                if (signalingClient.isAuthenticated) {
                    signalingClient.send(SignalingEnvelope(type = SignalingType.AUDIO_STATUS, audioStatus = audio))
                }
                localServer.send(SignalingEnvelope(type = SignalingType.AUDIO_STATUS, audioStatus = audio))
            }
        }
        scope.launch {
            AuraCastAccessibilityService.isConnected.collect { ready ->
                _uiState.update { it.copy(remoteControlReady = ready) }
            }
        }
    }

    fun refreshCapabilities() {
        val caps = capabilitiesMonitor.inspect()
        _uiState.update { state ->
            state.copy(
                capabilities = caps,
                telemetry = state.telemetry.copy(
                    batteryPercent = caps.batteryPercent,
                    isCharging = caps.isCharging
                )
            )
        }
    }

    fun selectTransport(mode: TransportMode) {
        _uiState.update { it.copy(transportMode = mode, error = null) }
        logs.info("Session", "Selected transport mode: $mode")
    }

    suspend fun pairFromQrUri(rawUri: String): Result<PairedDevice> {
        val payload = PairingPayload.parseQrUri(rawUri)
            ?: return Result.failure(IllegalArgumentException("Invalid AuraCast pairing QR code"))

        deviceRepository.savePairedDevice(
            deviceId = payload.deviceId,
            deviceName = payload.deviceName,
            host = payload.host,
            port = payload.port,
            transport = TransportMode.WIFI,
            rawSecretBase64 = payload.secretBase64,
            certFingerprintSha256 = payload.certFingerprintSha256
        )
        val saved = deviceRepository.getPairedDevice(payload.deviceId)
            ?: return Result.failure(IllegalStateException("Failed to persist paired device"))

        logs.info("Pairing", "Paired securely with ${saved.deviceName} (${saved.lastHost}:${saved.port})")
        _uiState.update { it.copy(activeDesktop = saved, error = null) }
        return Result.success(saved)
    }

    suspend fun pairManualDesktop(
        name: String,
        host: String,
        port: Int,
        pairingPinOrSecret: String,
        transport: TransportMode
    ): Result<PairedDevice> {
        val cleanHost = host.trim()
        if (cleanHost.isBlank()) {
            return Result.failure(IllegalArgumentException("Enter a valid Windows PC IP address or hostname."))
        }
        if (pairingPinOrSecret.trim().length < 6) {
            return Result.failure(IllegalArgumentException("Enter the 6-digit pairing PIN or pairing secret shown on Windows."))
        }
        val deviceId = "win-${cleanHost.replace(".", "-")}"
        val normalizedSecret = android.util.Base64.encodeToString(
            pairingPinOrSecret.trim().toByteArray(Charsets.UTF_8),
            android.util.Base64.NO_WRAP
        )
        deviceRepository.savePairedDevice(
            deviceId = deviceId,
            deviceName = name.ifBlank { "Windows PC ($cleanHost)" },
            host = cleanHost,
            port = port.coerceIn(1024, 65535),
            transport = transport,
            rawSecretBase64 = normalizedSecret
        )
        val saved = deviceRepository.getPairedDevice(deviceId)
            ?: return Result.failure(IllegalStateException("Could not save desktop pairing."))
        _uiState.update { it.copy(activeDesktop = saved, transportMode = transport, error = null) }
        logs.info("Pairing", "Saved manual desktop '${saved.deviceName}' at $cleanHost:$port ($transport)")
        return Result.success(saved)
    }

    fun startUsbTunnelHostMode() {
        scope.launch {
            val deviceId = preferencesRepository.ensureDeviceId()
            val secret = PairingCrypto.generateSecretBase64()
            val pin = PairingCrypto.generateSixDigitPin()
            hostedSessionSecret = secret
            val caps = capabilitiesMonitor.inspect()
            val hostIp = caps.localIpv4Address ?: "127.0.0.1"

            val started = localServer.start(
                scope = scope,
                port = 48291,
                serverId = deviceId,
                serverName = caps.deviceModel,
                expectedSecretBase64 = secret,
                onClientAuthenticated = { token ->
                    activeSessionToken = token
                    _uiState.update {
                        it.copy(
                            phase = ConnectionPhase.AUTHENTICATED,
                            transportMode = TransportMode.USB,
                            error = null
                        )
                    }
                    startMediaPipelineIfReady(sendViaClient = false)
                },
                onEnvelope = { env -> handleIncomingEnvelope(env, sendViaClient = false) },
                onClientDisconnected = { reason ->
                    if (_uiState.value.phase == ConnectionPhase.STREAMING) {
                        reportFailure(
                            code = "USB_DISCONNECTED",
                            title = "USB connection interrupted",
                            hint = "Reconnect your USB cable and verify `adb forward tcp:48291 tcp:48291` on Windows. ($reason)"
                        )
                    }
                }
            )
            if (started) {
                _uiState.update {
                    it.copy(
                        transportMode = TransportMode.USB,
                        activePairingHostQr = PairingPayload(
                            deviceId = deviceId,
                            deviceName = caps.deviceModel,
                            host = hostIp,
                            port = 48291,
                            secretBase64 = secret,
                            pin = pin
                        ),
                        error = null
                    )
                }
            } else {
                reportFailure(
                    code = "USB_BIND_FAILED",
                    title = "Could not open local USB tunnel port 48291",
                    hint = "Close other mirroring apps using port 48291 and try again."
                )
            }
        }
    }

    fun prepareConnection(desktop: PairedDevice, mode: TransportMode) {
        scope.launch {
            val secret = deviceRepository.decryptSecret(desktop.deviceId)
            if (secret == null) {
                reportFailure(
                    code = "MISSING_CREDENTIAL",
                    title = "Pairing key unavailable",
                    hint = "Forget ${desktop.deviceName} and pair again via QR code."
                )
                return@launch
            }
            pendingDesktop = desktop
            pendingSecret = secret
            pendingTargetHost = if (mode == TransportMode.USB) "127.0.0.1" else desktop.lastHost
            pendingTargetPort = if (mode == TransportMode.USB) 48291 else desktop.port
            _uiState.update {
                it.copy(
                    activeDesktop = desktop,
                    transportMode = mode,
                    phase = ConnectionPhase.CONNECTING,
                    error = null
                )
            }
        }
    }

    fun prepareDiscoveredDesktop(discovered: DiscoveredDesktop) {
        scope.launch {
            val existing = discovered.deviceId?.let { deviceRepository.getPairedDevice(it) }
            if (existing != null) {
                prepareConnection(existing.copy(lastHost = discovered.host, port = discovered.port), TransportMode.WIFI)
            } else {
                _uiState.update {
                    it.copy(
                        error = SessionErrorBanner(
                            code = "PAIRING_REQUIRED",
                            title = "Pair with ${discovered.serviceName}",
                            recoveryHint = "Scan the QR code on ${discovered.serviceName} or enter its 6-digit PIN before streaming."
                        )
                    )
                }
            }
        }
    }

    fun onProjectionGranted(projection: MediaProjection, onStopService: () -> Unit) {
        activeProjection = projection
        serviceStopCallback = onStopService
        val host = pendingTargetHost
        val secret = pendingSecret

        if (host.isNullOrBlank() || secret.isNullOrBlank()) {
            // If user started capture in USB Host mode (waiting for Windows to connect via adb forward)
            if (_uiState.value.phase == ConnectionPhase.AUTHENTICATED && activeSessionToken != null) {
                startMediaPipelineIfReady(sendViaClient = false)
            } else {
                startUsbTunnelHostMode()
                _uiState.update { it.copy(phase = ConnectionPhase.CONNECTING) }
                logs.info("Session", "Capture ready; awaiting desktop signaling connection")
            }
            return
        }
        connectSignalingAndStream(host, pendingTargetPort, secret)
    }

    private fun connectSignalingAndStream(host: String, port: Int, secret: String) {
        scope.launch {
            val deviceId = preferencesRepository.ensureDeviceId()
            val mode = _uiState.value.transportMode
            val url = "ws://$host:$port/ws"
            _uiState.update { it.copy(phase = ConnectionPhase.CONNECTING, error = null) }

            signalingClient.connect(
                scope = scope,
                url = url,
                localDeviceId = deviceId,
                pairingSecretBase64 = secret,
                onAuthenticated = { token ->
                    activeSessionToken = token
                    reconnectJob?.cancel()
                    _uiState.update { it.copy(phase = ConnectionPhase.AUTHENTICATED, reconnectAttempt = 0) }
                    pendingDesktop?.let { desktop ->
                        scope.launch { deviceRepository.markConnected(desktop.deviceId, host, mode) }
                    }
                    startMediaPipelineIfReady(sendViaClient = true)
                },
                onEnvelope = { env -> handleIncomingEnvelope(env, sendViaClient = true) },
                onDisconnected = { reason ->
                    handleUnexpectedDisconnect(reason, host, port, secret)
                }
            )
        }
    }

    private fun startMediaPipelineIfReady(sendViaClient: Boolean) {
        val projection = activeProjection ?: return
        scope.launch {
            val prefs = preferencesRepository.preferences.first()
            val config = prefs.toStreamConfig()
            val caps = capabilitiesMonitor.inspect()
            val densityDpi = context.resources.displayMetrics.densityDpi

            val send: (SignalingEnvelope) -> Unit = { env ->
                if (sendViaClient) signalingClient.send(env) else localServer.send(env)
            }

            send(SignalingEnvelope(type = SignalingType.STREAM_CONFIG, streamConfig = config))

            val desktop = pendingDesktop
            if (desktop != null && activeHistoryId == null) {
                activeHistoryId = deviceRepository.startHistoryEntry(
                    deviceId = desktop.deviceId,
                    deviceName = desktop.deviceName,
                    transport = _uiState.value.transportMode,
                    resolutionLabel = "${config.maxWidth}x${config.maxHeight}@${config.fps}"
                )
            }

            webRtcEngine.startSession(
                scope = scope,
                mediaProjection = projection,
                densityDpi = densityDpi,
                initialWidth = caps.displayWidth,
                initialHeight = caps.displayHeight,
                config = config,
                transportMode = _uiState.value.transportMode,
                onLocalSdpOffer = { sdp -> send(SignalingEnvelope(type = SignalingType.SDP_OFFER, sdp = sdp)) },
                onLocalIceCandidate = { ice -> send(SignalingEnvelope(type = SignalingType.ICE_CANDIDATE, iceCandidate = ice)) },
                onControlCommand = { cmd -> handleRemoteControl(cmd, prefs) },
                onTelemetry = { stats ->
                    val latestCaps = capabilitiesMonitor.queryBattery()
                    val enriched = stats.copy(
                        batteryPercent = latestCaps.first,
                        isCharging = latestCaps.second,
                        transportMode = _uiState.value.transportMode
                    )
                    _uiState.update { it.copy(telemetry = enriched) }
                    send(SignalingEnvelope(type = SignalingType.TELEMETRY, telemetry = enriched))
                },
                onIceStateChanged = { iceState ->
                    when (iceState) {
                        PeerConnection.IceConnectionState.CONNECTED,
                        PeerConnection.IceConnectionState.COMPLETED -> {
                            _uiState.update { it.copy(phase = ConnectionPhase.STREAMING, error = null) }
                        }
                        PeerConnection.IceConnectionState.DISCONNECTED -> {
                            webRtcEngine.restartIce()
                        }
                        PeerConnection.IceConnectionState.FAILED -> {
                            reportFailure(
                                code = "WEBRTC_ICE_FAILED",
                                title = "Direct media path failed",
                                hint = "Ensure both devices are on the same Wi-Fi subnet without AP isolation, or allow AuraCast through Windows Firewall."
                            )
                        }
                        else -> Unit
                    }
                },
                onProjectionStopped = {
                    stopMirroring()
                }
            )

            if (config.audioEnabled) {
                audioController.start(
                    scope = scope,
                    mediaProjection = projection,
                    sampleRateHz = 48_000,
                    stereo = config.audioStereo,
                    bitrateKbps = config.audioBitrateKbps
                ) { ptsUs, isOpus, payload ->
                    webRtcEngine.sendAudioPacket(ptsUs, isOpus, payload)
                }
            }
            _uiState.update { it.copy(phase = ConnectionPhase.STREAMING, error = null) }
        }
    }

    private fun handleIncomingEnvelope(envelope: SignalingEnvelope, sendViaClient: Boolean) {
        when (envelope.type) {
            SignalingType.SDP_ANSWER -> envelope.sdp?.let { webRtcEngine.applyRemoteAnswer(it) }
            SignalingType.ICE_CANDIDATE -> envelope.iceCandidate?.let { webRtcEngine.addRemoteIceCandidate(it) }
            SignalingType.STREAM_CONFIG -> {
                envelope.streamConfig?.let { newCfg ->
                    val (w, h) = capabilitiesMonitor.queryDisplaySize()
                    webRtcEngine.updateStreamConfig(newCfg, w, h)
                }
            }
            SignalingType.PAUSE_RESUME -> {
                val paused = envelope.paused ?: false
                webRtcEngine.setVideoPaused(paused)
                _uiState.update { it.copy(isPaused = paused) }
            }
            SignalingType.ERROR -> {
                envelope.error?.let { err ->
                    reportFailure(err.code, err.message, err.recoveryHint)
                }
            }
            SignalingType.DISCONNECT -> stopMirroring()
            else -> Unit
        }
        if (!sendViaClient && envelope.type == SignalingType.PING) {
            localServer.send(SignalingEnvelope(type = SignalingType.PONG))
        }
    }

    private fun handleRemoteControl(command: ControlCommand, prefs: UserPreferences) {
        if (!prefs.remoteControlEnabled) return
        val ok = AuraCastAccessibilityService.dispatchAuthorized(
            command = command,
            activeSessionToken = activeSessionToken,
            clipboardConsentGranted = prefs.clipboardSyncConsent
        )
        if (!ok && AuraCastAccessibilityService.isConnected.value.not()) {
            logs.warn("Control", "Remote command ${command.action} ignored: Accessibility Service not enabled")
        }
    }

    private fun handleUnexpectedDisconnect(reason: String, host: String, port: Int, secret: String) {
        val phase = _uiState.value.phase
        if (phase == ConnectionPhase.DISCONNECTED) return

        scope.launch {
            val prefs = preferencesRepository.preferences.first()
            if (prefs.autoReconnect && activeProjection != null && _uiState.value.reconnectAttempt < 4) {
                val nextAttempt = _uiState.value.reconnectAttempt + 1
                _uiState.update {
                    it.copy(
                        phase = ConnectionPhase.RECONNECTING,
                        reconnectAttempt = nextAttempt,
                        error = SessionErrorBanner(
                            code = "RECONNECTING",
                            title = "Reconnecting ($nextAttempt/4)...",
                            recoveryHint = reason
                        )
                    )
                }
                reconnectJob?.cancel()
                reconnectJob = scope.launch {
                    delay(1500L * nextAttempt)
                    connectSignalingAndStream(host, port, secret)
                }
            } else {
                reportFailure(
                    code = "SIGNALING_DISCONNECTED",
                    title = "Desktop connection lost",
                    hint = "$reason. Check Wi-Fi/USB cable and Windows Firewall, then tap Reconnect."
                )
            }
        }
    }

    fun toggleMute(): Boolean {
        val next = !_uiState.value.isAudioMuted
        audioController.setMuted(next)
        _uiState.update { it.copy(isAudioMuted = next) }
        return next
    }

    fun togglePause(): Boolean {
        val next = !_uiState.value.isPaused
        webRtcEngine.setVideoPaused(next)
        _uiState.update { it.copy(isPaused = next) }
        return next
    }

    fun applyLiveQualityUpdate(prefs: UserPreferences) {
        val cfg = prefs.toStreamConfig()
        val (w, h) = capabilitiesMonitor.queryDisplaySize()
        webRtcEngine.updateStreamConfig(cfg, w, h)
        if (signalingClient.isAuthenticated) {
            signalingClient.send(SignalingEnvelope(type = SignalingType.STREAM_CONFIG, streamConfig = cfg))
        }
    }

    fun reportFailure(code: String, title: String, hint: String) {
        logs.error("Session", "[$code] $title — $hint")
        _uiState.update {
            it.copy(
                phase = ConnectionPhase.ERROR,
                error = SessionErrorBanner(code, title, hint)
            )
        }
    }

    fun clearError() {
        _uiState.update {
            it.copy(
                error = null,
                phase = if (it.phase == ConnectionPhase.ERROR) ConnectionPhase.DISCONNECTED else it.phase
            )
        }
    }

    fun stopMirroring() {
        reconnectJob?.cancel()
        reconnectJob = null
        val avgFps = _uiState.value.telemetry.measuredFps
        val historyId = activeHistoryId
        activeHistoryId = null
        if (historyId != null) {
            scope.launch {
                deviceRepository.finishHistoryEntry(historyId, avgFps, "Ended cleanly")
            }
        }

        if (signalingClient.isAuthenticated) {
            signalingClient.send(SignalingEnvelope(type = SignalingType.DISCONNECT))
        }
        signalingClient.disconnect()
        localServer.stop()
        audioController.stop()
        webRtcEngine.stopSession()
        runCatching { activeProjection?.stop() }
        activeProjection = null
        activeSessionToken = null
        serviceStopCallback?.invoke()
        serviceStopCallback = null
        _uiState.update {
            it.copy(
                phase = ConnectionPhase.DISCONNECTED,
                isPaused = false,
                activePairingHostQr = null,
                reconnectAttempt = 0
            )
        }
        logs.info("Session", "Mirroring session stopped")
    }

    fun onServiceDestroyed() {
        if (_uiState.value.phase != ConnectionPhase.DISCONNECTED) {
            audioController.stop()
            webRtcEngine.stopSession()
            signalingClient.disconnect()
            localServer.stop()
            _uiState.update { it.copy(phase = ConnectionPhase.DISCONNECTED) }
        }
    }
}
