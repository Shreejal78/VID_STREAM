using System.Text.Json;
using System.Text.Json.Serialization;

namespace AuraCast.Models;

public enum TransportMode { WIFI, USB }
public enum QualityPreset { BATTERY_SAVER, BALANCED, SMOOTH, QUALITY, CUSTOM }
public enum VideoCodec { H264, VP8, VP9 }

public enum AudioCaptureState
{
    ACTIVE,
    MUTED,
    PROHIBITED_BY_APP,
    UNSUPPORTED_OS,
    PERMISSION_MISSING,
    IDLE
}

public enum SignalingType
{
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

public enum ControlAction
{
    TAP,
    LONG_PRESS,
    DRAG,
    SCROLL,
    NAV_BACK,
    NAV_HOME,
    NAV_RECENTS,
    TEXT_INPUT,
    CLIPBOARD_SYNC
}

public sealed record StreamConfig(
    QualityPreset Preset = QualityPreset.BALANCED,
    int MaxWidth = 1920,
    int MaxHeight = 1080,
    int Fps = 30,
    int MaxBitrateKbps = 6000,
    bool AdaptiveBitrate = true,
    VideoCodec PreferredCodec = VideoCodec.H264,
    bool AudioEnabled = true,
    int AudioBitrateKbps = 128,
    bool AudioStereo = true,
    bool LocalNetworkOnly = true
);

public sealed record AuthChallenge(string ServerId, string ServerName, string Nonce, int ProtocolVersion = 1);
public sealed record AuthResponse(string DeviceId, string DeviceName, string ClientNonce, string HmacProof);
public sealed record AuthVerified(bool Accepted, string? SessionToken = null, string? Reason = null);
public sealed record SdpPayload(string Type, string Sdp);
public sealed record IceCandidatePayload(string SdpMid, int SdpMLineIndex, string Candidate);
public sealed record AudioStatusInfo(AudioCaptureState State, int SampleRateHz = 48000, int Channels = 2, string Detail = "");

public sealed record TelemetryStats(
    int MeasuredFps = 0,
    int Width = 0,
    int Height = 0,
    int BitrateKbps = 0,
    int RttMs = 0,
    float PacketLossPercent = 0f,
    int AvSyncOffsetMs = 0,
    int BatteryPercent = -1,
    bool IsCharging = false,
    string ActiveCodec = "H264",
    TransportMode TransportMode = TransportMode.WIFI
);

public sealed record ErrorPayload(string Code, string Message, string RecoveryHint);

public sealed record SignalingEnvelope(
    SignalingType Type,
    long TimestampMs = 0,
    AuthChallenge? AuthChallenge = null,
    AuthResponse? AuthResponse = null,
    AuthVerified? AuthVerified = null,
    StreamConfig? StreamConfig = null,
    SdpPayload? Sdp = null,
    IceCandidatePayload? IceCandidate = null,
    AudioStatusInfo? AudioStatus = null,
    TelemetryStats? Telemetry = null,
    bool? Paused = null,
    ErrorPayload? Error = null
)
{
    public static readonly JsonSerializerOptions JsonOptions = new()
    {
        PropertyNamingPolicy = JsonNamingPolicy.CamelCase,
        DefaultIgnoreCondition = JsonIgnoreCondition.WhenWritingNull,
        Converters = { new JsonStringEnumConverter() }
    };

    public string Encode() => JsonSerializer.Serialize(this, JsonOptions);
    public static SignalingEnvelope? Decode(string json) =>
        JsonSerializer.Deserialize<SignalingEnvelope>(json, JsonOptions);
}

public sealed record ControlCommand(
    ControlAction Action,
    string SessionToken,
    float NormalizedX = 0f,
    float NormalizedY = 0f,
    float EndNormalizedX = 0f,
    float EndNormalizedY = 0f,
    long DurationMs = 60L,
    float DeltaY = 0f,
    string? Text = null,
    long TimestampMs = 0
)
{
    public string Encode() => JsonSerializer.Serialize(this, SignalingEnvelope.JsonOptions);
    public static ControlCommand? Decode(string json) =>
        JsonSerializer.Deserialize<ControlCommand>(json, SignalingEnvelope.JsonOptions);
}

public sealed record PairedPhoneRecord(
    string DeviceId,
    string DeviceName,
    string LastIp,
    TransportMode PreferredTransport,
    string EncryptedSecretBase64,
    DateTimeOffset PairedAt,
    DateTimeOffset LastSeen
);

public sealed record RecordingEntry(
    string FileName,
    string FullPath,
    string Kind,
    long SizeBytes,
    DateTimeOffset CreatedAt
);

public sealed record AdbDeviceInfo(string Serial, string State, string Model);
