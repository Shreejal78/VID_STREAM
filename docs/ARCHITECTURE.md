# AuraCast Architecture

## 1. Transport-Independent Media Pipeline
AuraCast separates signaling/transport (`SignalingClient` / `LocalWebSocketSignalingServer` on Android; `WifiSignalingServer` / `UsbAdbTunnelManager` on Windows) from the WebRTC media engine (`WebRtcMirrorEngine` on Android; `WebRtcPeerReceiver` on Windows). Switching between Wi-Fi LAN and USB ADB tunnel preserves the same SDP/ICE negotiation, DTLS-SRTP media encryption, and `auracast-control` / `auracast-audio` DataChannels.

## 2. Security & Pairing Model
1. Desktop generates an ephemeral 256-bit pairing secret and 6-digit PIN encoded into `auracast://pair?...`.
2. Android encrypts the stored secret with an **Android Keystore AES-256-GCM** key (`AndroidKeystoreSecretCipher`) before saving to Room (`paired_devices`). Windows protects stored secrets with **DPAPI** (`ProtectedData`).
3. Every WebSocket signaling session performs an **HMAC-SHA256 challenge-response** (`AUTH_CHALLENGE` -> `AUTH_RESPONSE` -> `AUTH_VERIFIED`) before accepting SDP offers, ICE candidates, or issuing a `sessionToken`.
4. Remote input commands (`TAP`, `LONG_PRESS`, `DRAG`, `SCROLL`, `NAV_*`, `TEXT_INPUT`, `CLIPBOARD_SYNC`) require constant-time matching against the active `sessionToken` and explicit Android Accessibility Service activation.

## 3. Audio Capture & Synchronization
Android captures internal playback audio via `AudioPlaybackCaptureConfiguration` (Android 10+) and encodes 20 ms frames with `MediaCodec("audio/opus")` (falling back to PCM if unavailable). Packets carry monotonic microsecond presentation timestamps over a low-latency WebRTC DataChannel to Windows `WindowsAudioRenderer` (Concentus + NAudio WASAPI).
