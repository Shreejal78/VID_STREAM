package com.example.auracast.security

import android.graphics.Bitmap
import android.graphics.Color
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64 as AndroidBase64
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

@OptIn(ExperimentalEncodingApi::class)
object PairingCrypto {
    private val secureRandom = SecureRandom()

    fun generateSecretBase64(numBytes: Int = 32): String {
        val bytes = ByteArray(numBytes)
        secureRandom.nextBytes(bytes)
        return Base64.encode(bytes)
    }

    fun generateNonceBase64(numBytes: Int = 24): String = generateSecretBase64(numBytes)

    fun generateSixDigitPin(): String {
        val code = secureRandom.nextInt(900_000) + 100_000
        return code.toString()
    }

    fun computeHmacSha256(
        secretBase64: String,
        serverNonce: String,
        clientNonce: String,
        deviceId: String
    ): String {
        val secretBytes = Base64.decode(secretBase64.trim())
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(secretBytes, "HmacSHA256"))
        val payload = "$serverNonce|$clientNonce|$deviceId".toByteArray(StandardCharsets.UTF_8)
        val digest = mac.doFinal(payload)
        return Base64.encode(digest)
    }

    fun verifyHmacProof(
        secretBase64: String,
        serverNonce: String,
        clientNonce: String,
        deviceId: String,
        providedProofBase64: String
    ): Boolean {
        return runCatching {
            val expected = Base64.decode(
                computeHmacSha256(secretBase64, serverNonce, clientNonce, deviceId)
            )
            val actual = Base64.decode(providedProofBase64.trim())
            MessageDigest.isEqual(expected, actual)
        }.getOrDefault(false)
    }
}

interface SecretCipher {
    fun encrypt(plaintext: String): EncryptedPayload
    fun decrypt(payload: EncryptedPayload): String
}

data class EncryptedPayload(
    val ciphertextBase64: String,
    val ivBase64: String
)

class AndroidKeystoreSecretCipher(
    private val keyAlias: String = "auracast_pairing_master_key"
) : SecretCipher {

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = keyStore.getKey(keyAlias, null) as? SecretKey
        if (existing != null) return existing

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        val spec = KeyGenParameterSpec.Builder(
            keyAlias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    override fun encrypt(plaintext: String): EncryptedPayload {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val encrypted = cipher.doFinal(plaintext.toByteArray(StandardCharsets.UTF_8))
        return EncryptedPayload(
            ciphertextBase64 = AndroidBase64.encodeToString(encrypted, AndroidBase64.NO_WRAP),
            ivBase64 = AndroidBase64.encodeToString(cipher.iv, AndroidBase64.NO_WRAP)
        )
    }

    override fun decrypt(payload: EncryptedPayload): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        val iv = AndroidBase64.decode(payload.ivBase64, AndroidBase64.NO_WRAP)
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
        val ciphertext = AndroidBase64.decode(payload.ciphertextBase64, AndroidBase64.NO_WRAP)
        return String(cipher.doFinal(ciphertext), StandardCharsets.UTF_8)
    }
}

object QrCodeGenerator {
    fun generate(content: String, sizePx: Int = 512): Bitmap? {
        return runCatching {
            val hints = mapOf(
                EncodeHintType.MARGIN to 1,
                EncodeHintType.CHARACTER_SET to "UTF-8"
            )
            val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx, hints)
            val pixels = IntArray(sizePx * sizePx)
            for (y in 0 until sizePx) {
                val offset = y * sizePx
                for (x in 0 until sizePx) {
                    pixels[offset + x] = if (matrix.get(x, y)) Color.BLACK else Color.WHITE
                }
            }
            Bitmap.createBitmap(pixels, sizePx, sizePx, Bitmap.Config.ARGB_8888)
        }.getOrNull()
    }
}
