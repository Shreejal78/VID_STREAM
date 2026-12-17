# Troubleshooting Guide

- **Screen capture permission denied**: Re-tap *Start Mirroring* and approve the Android system screen recording dialog.
- **No audio or "App Restricts Audio Capture"**: Some banking, DRM video, and VoIP apps set `allowAudioPlaybackCapture="false"` or `ALLOW_CAPTURE_BY_NONE`. Android blocks non-system apps from capturing their audio.
- **Windows Firewall blocks Wi-Fi connection**: Allow `AuraCast.exe` on Private networks (TCP port `48290` for signaling and UDP ephemeral ports for WebRTC ICE).
- **Different Wi-Fi subnets / AP isolation**: Guest or corporate Wi-Fi networks often block mDNS (`_auracast._tcp.`) and peer-to-peer traffic. Use **Manual IP** or **USB Cable Mode**.
- **USB Debugging disabled / Unauthorized**: Enable *Developer Options -> USB Debugging*, reconnect the cable, and tap *Allow USB Debugging* on the phone RSA fingerprint dialog.
- **Remote taps do nothing**: Open Android *Settings -> Accessibility -> AuraCast* and enable the service. Protected system overlays (lock screen, permission dialogs) still block synthetic Accessibility gestures on Android by OS design.
