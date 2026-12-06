package com.example

import com.example.security.Aes256Crypto
import com.example.security.EncryptedEnvelope
import com.example.security.GitHubAuthMethod
import com.example.security.QrLoginCodec
import com.example.security.QrLoginSecretPayload
import com.example.security.RustCoreBridge
import com.example.security.StrengthLevel
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

class RustNativeBridgeTest {

    @Test
    fun `native Rust obsidian-uniffi shared library loads and reports live banner`() {
        assertTrue(
            "Expected native Rust libobsidian_uniffi.so to load in JVM tests (got: ${RustCoreBridge.engineBanner})",
            RustCoreBridge.isAvailable
        )
        assertTrue(RustCoreBridge.engineBanner.contains("Rust obsidian-core"))
        assertTrue(RustCoreBridge.engineBanner.contains("AES-256-GCM"))
    }

    @Test
    fun `Rust native PBKDF2 and AES-256-GCM match Java JCE bit-for-bit`() {
        assertTrue(RustCoreBridge.isAvailable)
        val password = "Obsidian#RustJceInterop!2026"
        val salt = RustCoreBridge.rustGenerateSalt()
        assertEquals(32, salt.size)

        // Derive via Rust UniFFI
        val rustKey = Aes256Crypto.deriveKey(password.toCharArray(), salt, iterations = 10_000)

        // Derive independently via Java JCE
        val spec = PBEKeySpec(password.toCharArray(), salt, 10_000, 256)
        val jceKeyBytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(spec).encoded
        assertArrayEquals("Rust PBKDF2 key must equal Java JCE key", jceKeyBytes, rustKey.encoded)

        // Encrypt in Rust -> decrypt in Java JCE
        val plaintext = "Encrypted inside Rust obsidian-core via UniFFI!".toByteArray(Charsets.UTF_8)
        val rustEnvelope = Aes256Crypto.encrypt(plaintext, rustKey)
        val iv = java.util.Base64.getDecoder().decode(rustEnvelope.iv)
        val ct = java.util.Base64.getDecoder().decode(rustEnvelope.ct)
        val jceCipher = Cipher.getInstance("AES/GCM/NoPadding")
        jceCipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(jceKeyBytes, "AES"), GCMParameterSpec(128, iv))
        val jceDecrypted = jceCipher.doFinal(ct)
        assertArrayEquals("Java JCE must decrypt Rust AES-256-GCM ciphertext", plaintext, jceDecrypted)

        // Encrypt in Java JCE -> decrypt in Rust
        val jceIv = ByteArray(12) { (it * 5 + 1).toByte() }
        val jceEncCipher = Cipher.getInstance("AES/GCM/NoPadding")
        jceEncCipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(jceKeyBytes, "AES"), GCMParameterSpec(128, jceIv))
        val jceCt = jceEncCipher.doFinal("Encrypted by Java JCE".toByteArray(Charsets.UTF_8))
        val jceEnvelope = EncryptedEnvelope(
            v = 1,
            alg = "AES-256-GCM",
            iv = java.util.Base64.getEncoder().encodeToString(jceIv),
            ct = java.util.Base64.getEncoder().encodeToString(jceCt)
        )
        val rustDecrypted = Aes256Crypto.decryptString(jceEnvelope, rustKey)
        assertEquals("Encrypted by Java JCE", rustDecrypted)
    }

    @Test
    fun `Rust password generator and encrypted Login QR execute cleanly across UniFFI`() {
        assertTrue(RustCoreBridge.isAvailable)
        val generated = Aes256Crypto.generatePassword(
            length = 24,
            includeUppercase = true,
            includeLowercase = true,
            includeDigits = true,
            includeSymbols = true,
            excludeAmbiguous = true
        )
        assertEquals(24, generated.length)
        val strength = Aes256Crypto.evaluatePasswordStrength(generated)
        assertEquals(StrengthLevel.FORTRESS, strength.level)

        val salt = Aes256Crypto.generateSalt()
        val key = Aes256Crypto.deriveKey("QrRust#Master2026".toCharArray(), salt, iterations = 10_000)
        val meta = Aes256Crypto.createVaultMeta(key, salt, iterations = 10_000)
        val secret = QrLoginSecretPayload(
            owner = "Willjustplay",
            repo = "obsidian-vault-db",
            branch = "main",
            token = "gho_rustUniFfiSecretToken",
            authMethod = GitHubAuthMethod.OAUTH_AUTO.name
        )
        val qrJson = QrLoginCodec.encodeEncryptedQrPayload(secret, meta, key)
        assertFalse(qrJson.contains("gho_rustUniFfiSecretToken"))

        val env = QrLoginCodec.parseEnvelope(qrJson).getOrThrow()
        val (restored, _) = QrLoginCodec.decryptQrPayload(env, "QrRust#Master2026").getOrThrow()
        assertEquals(secret, restored)
    }
}
