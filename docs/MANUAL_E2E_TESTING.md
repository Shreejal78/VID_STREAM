# Manual End-to-End Testing Checklist

1. **QR Pairing (Wi-Fi)**: Launch AuraCast Desktop -> *Connect Device*. On Android -> *Connect -> Scan Desktop QR Code*. Verify PC appears in *Devices* and connection status switches to *READY*.
2. **Screen Mirroring & Orientation**: Tap *Start Mirroring*, approve MediaProjection. Rotate phone portrait <-> landscape and verify desktop viewer updates aspect ratio without letterboxing or crash.
3. **Playback Audio**: Play a YouTube/local audio clip on Android; verify audio plays on Windows speakers, mute/unmute toggles cleanly, and a DRM/protected app triggers *App Restricts Audio Capture* notice rather than failing silently.
4. **USB Mode**: Connect USB cable with USB Debugging enabled; click *Refresh USB Devices* -> *Connect USB* on Windows; unplug cable and verify clean disconnect banner & recovery upon re-plug.
5. **Remote Control**: Enable AuraCast Accessibility Service on Android; click, drag, scroll, and press Back/Home/Recents in Windows Live Mirroring workspace.
6. **Lock Screen & Foreground Service**: Lock phone during active session; verify `MediaProjection.Callback.onStop()` cleanly releases resources and updates UI without crashing.
