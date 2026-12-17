package com.example.auracast.protocol

import android.net.Uri
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

object AuraCastJson {
    val instance: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        isLenient = true
    }
}

@Serializable
enum class TransportMode {
    WIFI,
    USB
}

@Serializable
enum class QualityPreset(
    val displayName: String,
    val targetWidth: Int,
    val targetHeight: Int,
    val targetFps: Int,
    val targetBitrateKbps: Int
) {
    BATTERY_SAVER("Battery Saver", 1280, 720, 30, 2500),
    BALANCED("Balanced", 1920, 1080, 30, 6000),
    SMOOTH("Smooth", 1920, 1080, 60, 9000),
    QUALITY("Ultra Quality", 2560, 1440, 60, 15000),
    CUSTOM("Custom", 1920, 1080, 60, 8000)
}

@Serializable
enum class VideoCodec(val mimeType: String, val sdpName: String) {
    H264("video/avc", "H264"),
    VP8("video/x-vnd.on2.vp8", "VP8"),
    VP9("video/x-vnd.on2.vp9", "VP9")
}

@Serializable
enum class AudioCaptureState(val label: String) {
    ACTIVE("Streaming Device Audio"),
    MUTED("Muted"),
    PROHIBITED_BY_APP("App Restricts Audio Capture"),
    UNSUPPORTED_OS("Requires Android 10+"),
    PERMISSION_MISSING("Audio Permission Required"),
    IDLE("Inactive")
}

@Serializable
data class StreamConfig(
    val preset: QualityPreset = QualityPreset.BALANCED,
    val maxWidth: Int = 1920,
    val maxHeight: Int = 1080,
    val fps: Int = 30,
    val maxBitrateKbps: Int = 6000,
    val adaptiveBitrate: Boolean = true,
    val preferredCodec: VideoCodec = VideoCodec.H264,
    val audioEnabled: Boolean = true,
    val audioBitrateKbps: Int = 128,
    val audioStereo: Boolean = true,
    val localNetworkOnly: Boolean = true
) {
    companion object {
        fun fromPreset(
            preset: QualityPreset,
            customWidth: Int = 1920,
            customHeight: Int = 1080,
            customFps: Int = 60,
            customBitrateKbps: Int = 8000,
            codec: VideoCodec = VideoCodec.H264,
            audioEnabled: Boolean = true,
            audioBitrateKbps: Int = 128,
            localOnly: Boolean = true
        ): StreamConfig {
            return if (preset == QualityPreset.CUSTOM) {
                StreamConfig(
                    preset = preset,
                    maxWidth = customWidth.coerceIn(640, 3840),
                    maxHeight = customHeight.coerceIn(480, 2160),
                    fps = customFps.coerceIn(15, 120),
                    maxBitrateKbps = customBitrateKbps.coerceIn(1000, 35000),
                    preferredCodec = codec,
                    audioEnabled = audioEnabled,
                    audioBitrateKbps = audioBitrateKbps,
                    localNetworkOnly = localOnly
                )
            } else {
                StreamConfig(
                    preset = preset,
                    maxWidth = preset.targetWidth,
                    maxHeight = preset.targetHeight,
                    fps = preset.targetFps,
                    maxBitrateKbps = preset.targetBitrateKbps,
                    preferredCodec = codec,
                    audioEnabled = audioEnabled,
                    audioBitrateKbps = audioBitrateKbps,
                    localNetworkOnly = localOnly
                )
            }
        }
    }
}

@Serializable
data class PairingPayload(
    val deviceId: String,
    val deviceName: String,
    val host: String,
    val port: Int = 48290,
    val secretBase64: String,
    val pin: String,
    val protocolVersion: Int = 1,
    val certFingerprintSha256: String? = null
) {
    fun toQrUri(): String {
        val builder = Uri.Builder()
            .scheme("auracast")
            .authority("pair")
            .appendQueryParameter("id", deviceId)
            .appendQueryParameter("name", deviceName)
            .appendQueryParameter("host", host)
            .appendQueryParameter("port", port.toString())
            .appendQueryParameter("secret", secretBase64)
            .appendQueryParameter("pin", pin)
            .appendQueryParameter("v", protocolVersion.toString())
        if (!certFingerprintSha256.isNullOrBlank()) {
            builder.appendQueryParameter("fp", certFingerprintSha256)
        }
        return builder.build().toString()
    }

    companion object {
        fun parseQrUri(rawUri: String): PairingPayload? {
            return runCatching {
                val uri = Uri.parse(rawUri.trim())
                if (uri.scheme != "auracast" || uri.host != "pair") return null
                val id = uri.getQueryParameter("id")?.takeIf { it.isNotBlank() } ?: return null
                val name = uri.getQueryParameter("name")?.takeIf { it.isNotBlank() } ?: "Windows PC"
                val host = uri.getQueryParameter("host")?.takeIf { it.isNotBlank() } ?: return null
                val port = uri.getQueryParameter("port")?.toIntOrNull()?.coerceIn(1024, 65535) ?: 48290
                val secret = uri.getQueryParameter("secret")?.takeIf { it.isNotBlank() } ?: return null
                val pin = uri.getQueryParameter("pin")?.takeIf { it.isNotBlank() } ?: ""
                val version = uri.getQueryParameter("v")?.toIntOrNull() ?: 1
                val fp = uri.getQueryParameter("fp")
                PairingPayload(
                    deviceId = id,
                    deviceName = name,
                    host = host,
                    port = port,
                    secretBase64 = secret,
                    pin = pin,
                    protocolVersion = version,
                    certFingerprintSha256 = fp
                )
            }.getOrNull()
        }
    }
}

@Serializable
enum class SignalingType {
    AUTH_CHALLENGE,
    AUTH_RESPONSE,
    AUTH_VERIFIED,
    STREAM_CONFIG,
    SDP_OFFER,
    SDP_ANSWER,
    ICE_CANDIDATE,
    AUDIO_STATUS,
    TELEMETRY,
    PAUSE_RESUME,
    PING,
    PONG,
    DISCONNECT,
    ERROR
}

@Serializable
data class SignalingEnvelope(
    val type: SignalingType,
    val timestampMs: Long = System.currentTimeMillis(),
    val authChallenge: AuthChallenge? = null,
    val authResponse: AuthResponse? = null,
    val authVerified: AuthVerified? = null,
    val streamConfig: StreamConfig? = null,
    val sdp: SdpPayload? = null,
    val iceCandidate: IceCandidatePayload? = null,
    val audioStatus: AudioStatusInfo? = null,
    val telemetry: TelemetryStats? = null,
    val paused: Boolean? = null,
    val error: ErrorPayload? = null
) {
    fun encode(): String = AuraCastJson.instance.encodeToString(this)

    companion object {
        fun decode(json: String): SignalingEnvelope? =
            runCatching { AuraCastJson.instance.decodeFromString<SignalingEnvelope>(json) }.getOrNull()
    }
}

@Serializable
data class AuthChallenge(
    val serverId: String,
    val serverName: String,
    val nonce: String,
    val protocolVersion: Int = 1
)

@Serializable
data class AuthResponse(
    val deviceId: String,
    val deviceName: String,
    val clientNonce: String,
    val hmacProof: String
)

@Serializable
data class AuthVerified(
    val accepted: Boolean,
    val sessionToken: String? = null,
    val reason: String? = null
)

@Serializable
data class SdpPayload(
    val type: String,
    val sdp: String
)

@Serializable
data class IceCandidatePayload(
    val sdpMid: String,
    val sdpMLineIndex: Int,
    val candidate: String
)

@Serializable
data class AudioStatusInfo(
    val state: AudioCaptureState,
    val sampleRateHz: Int = 48000,
    val channels: Int = 2,
    val detail: String = ""
)

@Serializable
data class TelemetryStats(
    val measuredFps: Int = 0,
    val width: Int = 0,
    val height: Int = 0,
    val bitrateKbps: Int = 0,
    val rttMs: Int = 0,
    val packetLossPercent: Float = 0f,
    val avSyncOffsetMs: Int = 0,
    val batteryPercent: Int = -1,
    val isCharging: Boolean = false,
    val activeCodec: String = "H264",
    val transportMode: TransportMode = TransportMode.WIFI
)

@Serializable
data class ErrorPayload(
    val code: String,
    val message: String,
    val recoveryHint: String
)

@Serializable
enum class ControlAction {
    @SerialName("TAP") TAP,
    @SerialName("LONG_PRESS") LONG_PRESS,
    @SerialName("DRAG") DRAG,
    @SerialName("SCROLL") SCROLL,
    @SerialName("NAV_BACK") NAV_BACK,
    @SerialName("NAV_HOME") NAV_HOME,
    @SerialName("NAV_RECENTS") NAV_RECENTS,
    @SerialName("TEXT_INPUT") TEXT_INPUT,
    @SerialName("CLIPBOARD_SYNC") CLIPBOARD_SYNC
}

@Serializable
data class ControlCommand(
    val action: ControlAction,
    val sessionToken: String,
    val normalizedX: Float = 0f,
    val normalizedY: Float = 0f,
    val endNormalizedX: Float = 0f,
    val endNormalizedY: Float = 0f,
    val durationMs: Long = 60L,
    val deltaY: Float = 0f,
    val text: String? = null,
    val timestampMs: Long = System.currentTimeMillis()
) {
    fun encode(): String = AuraCastJson.instance.encodeToString(this)

    companion object {
        fun decode(json: String): ControlCommand? =
            runCatching { AuraCastJson.instance.decodeFromString<ControlCommand>(json) }.getOrNull()
    }
}
