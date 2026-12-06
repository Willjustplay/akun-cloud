package com.example

import com.example.security.Aes256Crypto
import com.example.security.GitHubAuthMethod
import com.example.security.QrLoginCodec
import com.example.security.QrLoginSecretPayload
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class QrLoginCodecTest {

    @Test
    fun `encrypted login qr roundtrip encrypts credentials and rejects wrong password`() {
        val masterPassword = "Obsidian#Master!Qr2026"
        val salt = Aes256Crypto.generateSalt()
        val masterKey = Aes256Crypto.deriveKey(masterPassword.toCharArray(), salt, iterations = 10_000)
        val meta = Aes256Crypto.createVaultMeta(masterKey, salt, iterations = 10_000)

        val secret = QrLoginSecretPayload(
            owner = "willjustplay",
            repo = "obsidian-vault-db",
            branch = "main",
            token = "gho_superSecretTokenValue999",
            authMethod = GitHubAuthMethod.OAUTH_AUTO.name,
            oauthClientId = "Ov23liExampleClientId"
        )

        val qrJson = QrLoginCodec.encodeEncryptedQrPayload(secret, meta, masterKey)

        // Ensure zero plaintext leakage in QR string
        assertFalse(qrJson.contains("gho_superSecretTokenValue999"))
        assertFalse(qrJson.contains("willjustplay"))
        assertFalse(qrJson.contains("obsidian-vault-db"))
        assertFalse("toString() must redact token", secret.toString().contains("gho_superSecretTokenValue999"))

        val envelope = QrLoginCodec.parseEnvelope(qrJson).getOrThrow()
        assertEquals(QrLoginCodec.APP_TAG, envelope.app)
        assertEquals(QrLoginCodec.FORMAT_VERSION, envelope.v)

        // Correct password decrypts everything cleanly
        val (restored, derivedKey) = QrLoginCodec.decryptQrPayload(envelope, masterPassword).getOrThrow()
        assertEquals(secret, restored)
        assertTrue(Aes256Crypto.verifyKeyAgainstMeta(derivedKey, meta))

        // Wrong password must fail cleanly
        val wrongResult = QrLoginCodec.decryptQrPayload(envelope, "WrongPassword#123")
        assertTrue(wrongResult.isFailure)
        assertTrue(wrongResult.exceptionOrNull()?.message.orEmpty().contains("Incorrect Master Password"))
    }

    @Test
    fun `parseEnvelope rejects random non-vault QR payloads`() {
        assertTrue(QrLoginCodec.parseEnvelope("https://github.com/Willjustplay/akun-cloud").isFailure)
        assertTrue(QrLoginCodec.parseEnvelope("""{"app":"OTHER_APP","v":1,"s":"a","it":20000,"iv":"b","ct":"c"}""").isFailure)
        assertTrue(QrLoginCodec.parseEnvelope("""{"app":"OBSIDIAN_VAULT_QR","v":99,"s":"a","it":20000,"iv":"b","ct":"c"}""").isFailure)
    }

    @Test
    fun `zxing qr bitmap and recovery card bitmap decode back to identical payload`() {
        val masterPassword = "QrBitmap#Roundtrip!2026"
        val salt = Aes256Crypto.generateSalt()
        val masterKey = Aes256Crypto.deriveKey(masterPassword.toCharArray(), salt, iterations = 10_000)
        val meta = Aes256Crypto.createVaultMeta(masterKey, salt, iterations = 10_000)

        val secret = QrLoginSecretPayload(
            owner = "willjustplay",
            repo = "obsidian-vault-db",
            branch = "main",
            token = "gho_bitmapTestToken12345"
        )
        val qrJson = QrLoginCodec.encodeEncryptedQrPayload(secret, meta, masterKey)

        // 1) Raw QR bitmap roundtrip
        val qrBitmap = QrLoginCodec.generateQrBitmap(qrJson, sizePx = 640)
        val decodedFromQr = QrLoginCodec.decodeQrFromBitmap(qrBitmap)
        qrBitmap.recycle()
        assertNotNull("QR bitmap must decode cleanly", decodedFromQr)
        assertEquals(qrJson, decodedFromQr)

        // 2) Full Recovery Card PNG bitmap roundtrip (with header & footer text)
        val cardBitmap = QrLoginCodec.generateRecoveryCardBitmap(qrJson, qrSizePx = 640)
        val decodedFromCard = QrLoginCodec.decodeQrFromBitmap(cardBitmap)
        cardBitmap.recycle()
        assertNotNull("Recovery card bitmap must decode cleanly", decodedFromCard)
        assertEquals(qrJson, decodedFromCard)

        // 3) Full Recovery Card PNG with brand logo header roundtrip
        val mockLogo = android.graphics.Bitmap.createBitmap(128, 128, android.graphics.Bitmap.Config.ARGB_8888)
        mockLogo.eraseColor(android.graphics.Color.DKGRAY)
        val brandedCardBitmap = QrLoginCodec.generateRecoveryCardBitmap(
            qrContent = qrJson,
            qrSizePx = 640,
            brandLogoBitmap = mockLogo
        )
        mockLogo.recycle()
        val decodedFromBrandedCard = QrLoginCodec.decodeQrFromBitmap(brandedCardBitmap)
        brandedCardBitmap.recycle()
        assertNotNull("Branded recovery card bitmap must decode cleanly", decodedFromBrandedCard)
        assertEquals(qrJson, decodedFromBrandedCard)

        val envelope = QrLoginCodec.parseEnvelope(decodedFromBrandedCard!!).getOrThrow()
        val (restored, _) = QrLoginCodec.decryptQrPayload(envelope, masterPassword).getOrThrow()
        assertEquals(secret, restored)
    }
}
