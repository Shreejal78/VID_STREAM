package com.example.auracast

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.MainActivity
import com.example.R
import com.example.auracast.data.AuraCastDatabase
import com.example.auracast.data.DeviceRepository
import com.example.auracast.data.PreferencesRepository
import com.example.auracast.protocol.PairingPayload
import com.example.auracast.protocol.QualityPreset
import com.example.auracast.protocol.TransportMode
import com.example.auracast.security.EncryptedPayload
import com.example.auracast.security.SecretCipher
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Base64

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AuraCastRobolectricTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun `app name matches AuraCast`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals("AuraCast", context.getString(R.string.app_name))
    }

    @Test
    fun `pairing qr uri encodes and parses cleanly`() {
        val payload = PairingPayload(
            deviceId = "pc-studio-01",
            deviceName = "Studio Laptop",
            host = "192.168.1.44",
            port = 48290,
            secretBase64 = "c2VjcmV0LWtleQ==",
            pin = "482910"
        )
        val parsed = PairingPayload.parseQrUri(payload.toQrUri())
        assertNotNull(parsed)
        assertEquals("pc-studio-01", parsed?.deviceId)
        assertEquals("192.168.1.44", parsed?.host)
        assertEquals("482910", parsed?.pin)
    }

    @Test
    fun `device repository encrypts stored secret and supports forgetDevice`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AuraCastDatabase::class.java)
            .allowMainThreadQueries()
            .build()

        val testCipher = object : SecretCipher {
            override fun encrypt(plaintext: String): EncryptedPayload = EncryptedPayload(
                ciphertextBase64 = Base64.getEncoder().encodeToString(plaintext.reversed().toByteArray()),
                ivBase64 = "test-iv"
            )

            override fun decrypt(payload: EncryptedPayload): String =
                String(Base64.getDecoder().decode(payload.ciphertextBase64)).reversed()
        }

        val repo = DeviceRepository(db.pairedDeviceDao(), db.connectionHistoryDao(), testCipher)
        repo.savePairedDevice(
            deviceId = "win-1",
            deviceName = "Workstation",
            host = "192.168.1.10",
            port = 48290,
            transport = TransportMode.WIFI,
            rawSecretBase64 = "super-secret-token"
        )

        val rawEntity = db.pairedDeviceDao().getById("win-1")
        assertNotNull(rawEntity)
        assertNotEquals("super-secret-token", rawEntity?.encryptedSecretBase64)
        assertEquals("super-secret-token", repo.decryptSecret("win-1"))

        repo.forgetDevice("win-1")
        assertNull(repo.getPairedDevice("win-1"))
        db.close()
    }

    @Test
    fun `preferences repository persists preset and transport preferences`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefsRepo = PreferencesRepository(context)
        prefsRepo.setQualityPreset(QualityPreset.SMOOTH)
        prefsRepo.setLocalNetworkOnly(true)
        prefsRepo.setClipboardSyncConsent(true)

        val snapshot = prefsRepo.preferences.first()
        assertEquals(QualityPreset.SMOOTH, snapshot.qualityPreset)
        assertEquals(true, snapshot.localNetworkOnly)
        assertEquals(true, snapshot.clipboardSyncConsent)
    }

    @Test
    fun `home screen switches transport and navigates to connect and settings`() {
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("connection_status_badge").assertIsDisplayed()
        composeRule.onNodeWithTag("transport_usb").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("nav_connect").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("scan_qr_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("nav_settings").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("switch_local_only").performScrollTo().assertIsDisplayed()
    }
}
