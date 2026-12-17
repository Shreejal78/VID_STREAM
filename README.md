# AuraCast — Android-to-Windows Screen Mirroring, Audio & Remote Control Suite

AuraCast is a local-network-first Android-to-Windows screen mirroring, playback audio streaming, and authorized remote control suite.

## Components
- **Android App (`/app`)**: Kotlin + Jetpack Compose + MediaProjection + AudioPlaybackCapture + MediaCodec (H.264/VP8/VP9 & Opus) + WebRTC (`stream-webrtc-android`) + AccessibilityService remote input + Room/DataStore/Android Keystore vault.
- **Windows Desktop App (`/windows`)**: C# / .NET 10 WPF MVVM modular solution (`AuraCast.Desktop`, `AuraCast.Core`, `AuraCast.Transport`, `AuraCast.Media`, `AuraCast.Audio`, `AuraCast.Control`, `AuraCast.Models`, `AuraCast.Tests`).
- **Shared Protocol (`/shared/protocol/auracast-protocol-v1.json`)**: Unified signaling, cryptographic pairing, telemetry, and remote control schema.

## Quick Build Commands
- **Android unit/Robolectric tests & debug APK**:
  `./gradlew :app:testDebugUnitTest :app:assembleDebug`
- **Windows build, xUnit tests & self-contained portable publish** (run on Windows 10/11 with .NET 10 SDK):
  `powershell -ExecutionPolicy Bypass -File scripts/build-windows.ps1`

See `/docs/INSTALL.md`, `/docs/ARCHITECTURE.md`, `/docs/FEATURE_STATUS.md`, `/docs/KNOWN_LIMITATIONS.md`, `/docs/TROUBLESHOOTING.md`, and `/docs/MANUAL_E2E_TESTING.md`.
