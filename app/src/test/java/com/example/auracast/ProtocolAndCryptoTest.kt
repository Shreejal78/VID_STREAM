package com.example.auracast

import com.example.auracast.control.InputCoordinateMapper
import com.example.auracast.protocol.AuthChallenge
import com.example.auracast.protocol.ControlAction
import com.example.auracast.protocol.ControlCommand
import com.example.auracast.protocol.QualityPreset
import com.example.auracast.protocol.SignalingEnvelope
import com.example.auracast.protocol.SignalingType
import com.example.auracast.protocol.StreamConfig
import com.example.auracast.protocol.VideoCodec
import com.example.auracast.security.PairingCrypto
import com.example.auracast.transport.WebRtcMirrorEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class ProtocolAndCryptoTest {

    @Test
    fun `hmac pairing proof verifies valid secret and rejects tampered fields`() {
        val secret = Base64.getEncoder().encodeToString(ByteArray(32) { (it + 1).toByte() })
        val serverNonce = "c2VydmVyLW5vbmNl"
        val clientNonce = "Y2xpZW50LW5vbmNl"
        val deviceId = "android-test-001"

        val proof = PairingCrypto.computeHmacSha256(secret, serverNonce, clientNonce, deviceId)
        assertTrue(PairingCrypto.verifyHmacProof(secret, serverNonce, clientNonce, deviceId, proof))
        assertFalse(PairingCrypto.verifyHmacProof(secret, serverNonce + "A", clientNonce, deviceId, proof))
        assertFalse(PairingCrypto.verifyHmacProof(secret, serverNonce, clientNonce, "wrong-id", proof))
    }

    @Test
    fun `signaling envelope serializes and deserializes cleanly`() {
        val original = SignalingEnvelope(
            type = SignalingType.AUTH_CHALLENGE,
            authChallenge = AuthChallenge(
                serverId = "win-desktop-1",
                serverName = "Workstation",
                nonce = "nonce123"
            ),
            streamConfig = StreamConfig.fromPreset(QualityPreset.SMOOTH)
        )
        val encoded = original.encode()
        val decoded = SignalingEnvelope.decode(encoded)

        assertNotNull(decoded)
        assertEquals(SignalingType.AUTH_CHALLENGE, decoded?.type)
        assertEquals("Workstation", decoded?.authChallenge?.serverName)
        assertEquals(60, decoded?.streamConfig?.fps)
    }

    @Test
    fun `stream config clamps custom bounds and maps presets accurately`() {
        val battery = StreamConfig.fromPreset(QualityPreset.BATTERY_SAVER)
        assertEquals(720, battery.maxHeight)
        assertEquals(30, battery.fps)

        val custom = StreamConfig.fromPreset(
            preset = QualityPreset.CUSTOM,
            customWidth = 9999,
            customHeight = 100,
            customFps = 240,
            customBitrateKbps = 99999,
            codec = VideoCodec.VP9
        )
        assertEquals(3840, custom.maxWidth)
        assertEquals(480, custom.maxHeight)
        assertEquals(120, custom.fps)
        assertEquals(35000, custom.maxBitrateKbps)
        assertEquals(VideoCodec.VP9, custom.preferredCodec)
    }

    @Test
    fun `input coordinate mapper clamps bounds and checks constant-time session token`() {
        val point = InputCoordinateMapper.toScreenPoint(0.5f, 1.4f, 1080, 2400)
        assertEquals(539.5f, point.x, 0.01f)
        assertEquals(2399f, point.y, 0.01f)

        val cmd = ControlCommand(
            action = ControlAction.TAP,
            sessionToken = "valid-session-token",
            normalizedX = 0.25f,
            normalizedY = 0.75f
        )
        assertTrue(InputCoordinateMapper.isCommandAuthorized(cmd, "valid-session-token"))
        assertFalse(InputCoordinateMapper.isCommandAuthorized(cmd, "tampered-token"))
        assertFalse(InputCoordinateMapper.isCommandAuthorized(cmd, null))
    }

    @Test
    fun `target capture dimensions stay even and preserve aspect ratio`() {
        val (w, h) = WebRtcMirrorEngine.computeTargetDimensions(1440, 3120, 1920)
        assertEquals(0, w % 2)
        assertEquals(0, h % 2)
        assertTrue(h <= 1920)
        assertTrue(w < h)
    }
}
