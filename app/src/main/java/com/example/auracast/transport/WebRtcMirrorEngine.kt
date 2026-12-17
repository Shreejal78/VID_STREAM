package com.example.auracast.transport

import android.content.Context
import android.media.projection.MediaProjection
import com.example.auracast.capture.AuraCastScreenCapturer
import com.example.auracast.diagnostics.DiagnosticLogStore
import com.example.auracast.protocol.ControlCommand
import com.example.auracast.protocol.IceCandidatePayload
import com.example.auracast.protocol.SdpPayload
import com.example.auracast.protocol.StreamConfig
import com.example.auracast.protocol.TelemetryStats
import com.example.auracast.protocol.TransportMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.webrtc.DataChannel
import org.webrtc.DefaultVideoDecoderFactory
import org.webrtc.EglBase
import org.webrtc.HardwareVideoEncoderFactory
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpReceiver
import org.webrtc.RtpSender
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.SurfaceTextureHelper
import org.webrtc.VideoSource
import org.webrtc.VideoTrack
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets

/**
 * Manages the WebRTC PeerConnection lifecycle, hardware H.264/VP8/VP9 video pipeline,
 * DTLS-encrypted control & audio DataChannels, adaptive bitrate tuning, and real RTCStats polling.
 */
class WebRtcMirrorEngine(
    private val context: Context,
    private val logs: DiagnosticLogStore
) {
    private var eglBase: EglBase? = null
    private var factory: PeerConnectionFactory? = null
    private var peerConnection: PeerConnection? = null
    private var surfaceTextureHelper: SurfaceTextureHelper? = null
    private var screenCapturer: AuraCastScreenCapturer? = null
    private var videoSource: VideoSource? = null
    private var videoTrack: VideoTrack? = null
    private var videoSender: RtpSender? = null
    private var controlChannel: DataChannel? = null
    private var audioChannel: DataChannel? = null
    private var statsJob: Job? = null

    private var lastBytesSent: Long = 0L
    private var lastStatsTimeMs: Long = 0L

    fun startSession(
        scope: CoroutineScope,
        mediaProjection: MediaProjection,
        densityDpi: Int,
        initialWidth: Int,
        initialHeight: Int,
        config: StreamConfig,
        transportMode: TransportMode,
        onLocalSdpOffer: (SdpPayload) -> Unit,
        onLocalIceCandidate: (IceCandidatePayload) -> Unit,
        onControlCommand: (ControlCommand) -> Unit,
        onTelemetry: (TelemetryStats) -> Unit,
        onIceStateChanged: (PeerConnection.IceConnectionState) -> Unit,
        onProjectionStopped: () -> Unit
    ) {
        stopSession()
        ensureFactoryInitialized()

        val egl = eglBase ?: return
        val pcFactory = factory ?: return

        val iceServers = if (config.localNetworkOnly || transportMode == TransportMode.USB) {
            emptyList()
        } else {
            listOf(PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer())
        }

        val rtcConfig = PeerConnection.RTCConfiguration(iceServers).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
            bundlePolicy = PeerConnection.BundlePolicy.MAXBUNDLE
            rtcpMuxPolicy = PeerConnection.RtcpMuxPolicy.REQUIRE
        }

        val pc = pcFactory.createPeerConnection(rtcConfig, object : PeerConnection.Observer {
            override fun onSignalingChange(state: PeerConnection.SignalingState?) = Unit

            override fun onIceConnectionChange(newState: PeerConnection.IceConnectionState?) {
                if (newState != null) {
                    logs.info("WebRTC", "ICE connection state -> $newState")
                    onIceStateChanged(newState)
                }
            }

            override fun onIceConnectionReceivingChange(receiving: Boolean) = Unit
            override fun onIceGatheringChange(state: PeerConnection.IceGatheringState?) = Unit

            override fun onIceCandidate(candidate: IceCandidate?) {
                candidate ?: return
                onLocalIceCandidate(
                    IceCandidatePayload(
                        sdpMid = candidate.sdpMid ?: "0",
                        sdpMLineIndex = candidate.sdpMLineIndex,
                        candidate = candidate.sdp
                    )
                )
            }

            override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>?) = Unit
            override fun onAddStream(stream: MediaStream?) = Unit
            override fun onRemoveStream(stream: MediaStream?) = Unit

            override fun onDataChannel(dc: DataChannel?) {
                if (dc?.label() == "auracast-control") {
                    attachControlObserver(dc, onControlCommand)
                }
            }

            override fun onRenegotiationNeeded() = Unit
            override fun onAddTrack(receiver: RtpReceiver?, mediaStreams: Array<out MediaStream>?) = Unit
        }) ?: run {
            logs.error("WebRTC", "PeerConnectionFactory failed to create PeerConnection")
            return
        }

        peerConnection = pc

        val texHelper = SurfaceTextureHelper.create("AuraCastCaptureThread", egl.eglBaseContext)
        surfaceTextureHelper = texHelper

        val (targetW, targetH) = computeTargetDimensions(
            sourceWidth = initialWidth,
            sourceHeight = initialHeight,
            maxLongEdge = maxOf(config.maxWidth, config.maxHeight)
        )

        val capturer = AuraCastScreenCapturer(
            mediaProjection = mediaProjection,
            densityDpi = densityDpi,
            logs = logs,
            onProjectionStopped = onProjectionStopped,
            onDimensionsChanged = { w, h ->
                val (scaledW, scaledH) = computeTargetDimensions(
                    w, h, maxOf(config.maxWidth, config.maxHeight)
                )
                videoSource?.adaptOutputFormat(scaledW, scaledH, config.fps)
            }
        )
        screenCapturer = capturer

        val vSource = pcFactory.createVideoSource(true)
        videoSource = vSource
        capturer.initialize(texHelper, context.applicationContext, vSource.capturerObserver)
        capturer.startCapture(targetW, targetH, config.fps)

        val vTrack = pcFactory.createVideoTrack("auracast-video", vSource).apply {
            setEnabled(true)
        }
        videoTrack = vTrack

        val sender = pc.addTrack(vTrack, listOf("auracast-stream"))
        videoSender = sender
        applyBitrateAndFpsCaps(sender, config.maxBitrateKbps, config.fps)

        val ctrlDc = pc.createDataChannel("auracast-control", DataChannel.Init().apply {
            ordered = true
        })
        controlChannel = ctrlDc
        attachControlObserver(ctrlDc, onControlCommand)

        val audioDc = pc.createDataChannel("auracast-audio", DataChannel.Init().apply {
            ordered = false
            maxRetransmits = 0
        })
        audioChannel = audioDc

        createAndSendOffer(pc, onLocalSdpOffer)
        startStatsPolling(scope, pc, config, transportMode, onTelemetry)
    }

    private fun attachControlObserver(
        dc: DataChannel,
        onControlCommand: (ControlCommand) -> Unit
    ) {
        dc.registerObserver(object : DataChannel.Observer {
            override fun onBufferedAmountChange(previousAmount: Long) = Unit

            override fun onStateChange() {
                logs.info("WebRTC", "DataChannel[${dc.label()}] state -> ${dc.state()}")
            }

            override fun onMessage(buffer: DataChannel.Buffer?) {
                val buf = buffer ?: return
                if (buf.binary) return
                val bytes = ByteArray(buf.data.remaining())
                buf.data.get(bytes)
                val text = String(bytes, StandardCharsets.UTF_8)
                ControlCommand.decode(text)?.let(onControlCommand)
            }
        })
    }

    fun sendAudioPacket(timestampUs: Long, isOpus: Boolean, payload: ByteArray) {
        val dc = audioChannel ?: return
        if (dc.state() != DataChannel.State.OPEN) return
        // Header: [8B timestampUs][1B isOpus (1/0)][payload]
        val frame = ByteBuffer.allocate(9 + payload.size).order(ByteOrder.LITTLE_ENDIAN)
        frame.putLong(timestampUs)
        frame.put(if (isOpus) 1.toByte() else 0.toByte())
        frame.put(payload)
        frame.flip()
        dc.send(DataChannel.Buffer(frame, true))
    }

    fun applyRemoteAnswer(sdp: SdpPayload) {
        val pc = peerConnection ?: return
        val desc = SessionDescription(SessionDescription.Type.ANSWER, sdp.sdp)
        pc.setRemoteDescription(object : SdpObserver {
            override fun onCreateSuccess(p0: SessionDescription?) = Unit
            override fun onSetSuccess() {
                logs.info("WebRTC", "Remote SDP answer applied")
            }

            override fun onCreateFailure(err: String?) = Unit
            override fun onSetFailure(err: String?) {
                logs.error("WebRTC", "Failed to apply remote SDP answer: $err")
            }
        }, desc)
    }

    fun addRemoteIceCandidate(ice: IceCandidatePayload) {
        peerConnection?.addIceCandidate(
            IceCandidate(ice.sdpMid, ice.sdpMLineIndex, ice.candidate)
        )
    }

    fun updateStreamConfig(config: StreamConfig, sourceWidth: Int, sourceHeight: Int) {
        val (w, h) = computeTargetDimensions(
            sourceWidth = sourceWidth,
            sourceHeight = sourceHeight,
            maxLongEdge = maxOf(config.maxWidth, config.maxHeight)
        )
        screenCapturer?.changeCaptureFormat(w, h, config.fps)
        videoSource?.adaptOutputFormat(w, h, config.fps)
        videoSender?.let { applyBitrateAndFpsCaps(it, config.maxBitrateKbps, config.fps) }
    }

    fun setVideoPaused(paused: Boolean) {
        screenCapturer?.setPaused(paused)
    }

    fun restartIce() {
        peerConnection?.restartIce()
        logs.info("WebRTC", "Requested ICE restart after network change")
    }

    private fun createAndSendOffer(pc: PeerConnection, onOffer: (SdpPayload) -> Unit) {
        val constraints = MediaConstraints()
        pc.createOffer(object : SdpObserver {
            override fun onCreateSuccess(desc: SessionDescription?) {
                desc ?: return
                pc.setLocalDescription(object : SdpObserver {
                    override fun onCreateSuccess(p0: SessionDescription?) = Unit
                    override fun onSetSuccess() {
                        logs.info("WebRTC", "Local SDP offer created & set")
                        onOffer(SdpPayload(type = "offer", sdp = desc.description))
                    }
                    override fun onCreateFailure(err: String?) = Unit
                    override fun onSetFailure(err: String?) {
                        logs.error("WebRTC", "setLocalDescription failed: $err")
                    }
                }, desc)
            }

            override fun onSetSuccess() = Unit
            override fun onCreateFailure(err: String?) {
                logs.error("WebRTC", "createOffer failed: $err")
            }
            override fun onSetFailure(err: String?) = Unit
        }, constraints)
    }

    private fun applyBitrateAndFpsCaps(sender: RtpSender, maxBitrateKbps: Int, maxFps: Int) {
        runCatching {
            val params = sender.parameters
            params.encodings.forEach { enc ->
                enc.maxBitrateBps = maxBitrateKbps * 1000
                enc.minBitrateBps = (maxBitrateKbps * 250).coerceAtLeast(300_000)
                enc.maxFramerate = maxFps
            }
            sender.parameters = params
        }
    }

    private fun startStatsPolling(
        scope: CoroutineScope,
        pc: PeerConnection,
        config: StreamConfig,
        transportMode: TransportMode,
        onTelemetry: (TelemetryStats) -> Unit
    ) {
        lastBytesSent = 0L
        lastStatsTimeMs = System.currentTimeMillis()
        statsJob = scope.launch(Dispatchers.IO) {
            while (isActive) {
                delay(1_000)
                pc.getStats { report ->
                    var fps = 0
                    var width = 0
                    var height = 0
                    var bytesSent = 0L
                    var rttMs = 0

                    report.statsMap.values.forEach { stat ->
                        when (stat.type) {
                            "outbound-rtp" -> {
                                if (stat.members["kind"] == "video") {
                                    fps = (stat.members["framesPerSecond"] as? Number)?.toInt() ?: fps
                                    width = (stat.members["frameWidth"] as? Number)?.toInt() ?: width
                                    height = (stat.members["frameHeight"] as? Number)?.toInt() ?: height
                                    bytesSent = (stat.members["bytesSent"] as? Number)?.toLong() ?: bytesSent
                                }
                            }
                            "candidate-pair" -> {
                                if (stat.members["state"] == "succeeded") {
                                    val rttSec = (stat.members["currentRoundTripTime"] as? Number)?.toDouble() ?: 0.0
                                    rttMs = (rttSec * 1000.0).toInt()
                                }
                            }
                        }
                    }

                    val now = System.currentTimeMillis()
                    val dtMs = (now - lastStatsTimeMs).coerceAtLeast(1L)
                    val deltaBytes = (bytesSent - lastBytesSent).coerceAtLeast(0L)
                    val measuredKbps = ((deltaBytes * 8L) / dtMs).toInt()
                    lastBytesSent = bytesSent
                    lastStatsTimeMs = now

                    onTelemetry(
                        TelemetryStats(
                            measuredFps = fps,
                            width = width,
                            height = height,
                            bitrateKbps = measuredKbps,
                            rttMs = rttMs,
                            activeCodec = config.preferredCodec.sdpName,
                            transportMode = transportMode
                        )
                    )
                }
            }
        }
    }

    private fun ensureFactoryInitialized() {
        if (factory != null) return
        PeerConnectionFactory.initialize(
            PeerConnectionFactory.InitializationOptions.builder(context.applicationContext)
                .setEnableInternalTracer(false)
                .createInitializationOptions()
        )
        val egl = EglBase.create()
        eglBase = egl
        val encoderFactory = HardwareVideoEncoderFactory(egl.eglBaseContext, true, true)
        val decoderFactory = DefaultVideoDecoderFactory(egl.eglBaseContext)
        factory = PeerConnectionFactory.builder()
            .setVideoEncoderFactory(encoderFactory)
            .setVideoDecoderFactory(decoderFactory)
            .createPeerConnectionFactory()
    }

    fun stopSession() {
        statsJob?.cancel()
        statsJob = null
        runCatching { controlChannel?.close() }
        controlChannel = null
        runCatching { audioChannel?.close() }
        audioChannel = null
        runCatching { screenCapturer?.dispose() }
        screenCapturer = null
        runCatching { videoTrack?.dispose() }
        videoTrack = null
        runCatching { videoSource?.dispose() }
        videoSource = null
        runCatching { surfaceTextureHelper?.dispose() }
        surfaceTextureHelper = null
        runCatching { peerConnection?.close() }
        peerConnection = null
        videoSender = null
    }

    companion object {
        fun computeTargetDimensions(
            sourceWidth: Int,
            sourceHeight: Int,
            maxLongEdge: Int
        ): Pair<Int, Int> {
            val w = sourceWidth.coerceAtLeast(320)
            val h = sourceHeight.coerceAtLeast(320)
            val longEdge = maxOf(w, h)
            if (longEdge <= maxLongEdge) {
                return (w and 1.inv()) to (h and 1.inv())
            }
            val scale = maxLongEdge.toFloat() / longEdge.toFloat()
            val scaledW = ((w * scale).toInt().coerceAtLeast(320)) and 1.inv()
            val scaledH = ((h * scale).toInt().coerceAtLeast(320)) and 1.inv()
            return scaledW to scaledH
        }
    }
}
