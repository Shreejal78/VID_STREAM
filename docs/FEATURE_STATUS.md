# AuraCast Feature Status

| Area | Status | Notes |
|---|---|---|
| Shared Protocol v1 & HMAC-SHA256 Auth | **Tested (Android)** | Implemented in Kotlin & C#; Android JVM tests executed |
| Android Keystore AES-256-GCM Secret Vault | **Implemented** | `AndroidKeystoreSecretCipher` + Room `paired_devices` |
| Android MediaProjection + H.264/VP8/VP9 WebRTC | **Implemented** | `AuraCastScreenCapturer` + `WebRtcMirrorEngine` (`stream-webrtc-android`) |
| Android 10+ AudioPlaybackCapture + Opus | **Implemented** | `PlaybackAudioCaptureController` + prohibited-app silence detector |
| Android Wi-Fi mDNS + Manual IP + QR Pairing | **Implemented** | `NsdDiscoveryManager`, `QrScannerDialog` (CameraX + ZXing), manual IP |
| Android USB Tunnel Listener (`:48291`) | **Implemented** | `LocalWebSocketSignalingServer` + QR + `adb forward` compatible |
| Android Accessibility Remote Control | **Implemented** | `AuraCastAccessibilityService` + constant-time session token gate |
| Android Jetpack Compose M3 UI + Adaptive Rail | **Implemented & Compiled** | 5 routes, custom fonts, adaptive icon, Robolectric UI tests |
| Windows WPF Desktop Suite (`windows/`) | **Implemented (Not compiled in Linux container)** | Requires Windows + .NET 10 SDK (`scripts/build-windows.ps1`) |
| Windows Inno Setup Installer (`scripts/auracast-setup.iss`) | **Scripted** | Requires Inno Setup 6 on Windows after `dotnet publish` |
