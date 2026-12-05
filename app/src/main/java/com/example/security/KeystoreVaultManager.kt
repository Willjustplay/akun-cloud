package com.example.security

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

data class KeystoreSealedBlob(
    val ivBase64: String,
    val ciphertextBase64: String
)

/**
 * Hardware-backed Android Keystore wrapper for protecting:
 * 1) The GitHub Personal Access Token at rest.
 * 2) The wrapped 256-bit Master Key for Biometric Unlock.
 */
class KeystoreVaultManager {

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val PAT_KEY_ALIAS = "obsidian_vault_pat_key_v1"
        private const val BIOMETRIC_WRAP_KEY_ALIAS = "obsidian_vault_bio_wrap_key_v1"
        private const val CIPHER_TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128
    }

    private fun getOrCreateKey(alias: String): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getKey(alias, null) as? SecretKey
        if (existing != null) return existing

        val keyGenerator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES,
            ANDROID_KEYSTORE
        )
        val spec = KeyGenParameterSpec.Builder(
            alias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }

    fun encryptPat(pat: String): KeystoreSealedBlob {
        return sealBytes(PAT_KEY_ALIAS, pat.toByteArray(Charsets.UTF_8))
    }

    fun decryptPat(blob: KeystoreSealedBlob): String {
        return String(unsealBytes(PAT_KEY_ALIAS, blob), Charsets.UTF_8)
    }

    fun wrapMasterKeyForBiometrics(masterKey: SecretKey): KeystoreSealedBlob {
        return sealBytes(BIOMETRIC_WRAP_KEY_ALIAS, masterKey.encoded)
    }

    fun unwrapMasterKeyForBiometrics(blob: KeystoreSealedBlob): SecretKeySpec {
        val rawBytes = unsealBytes(BIOMETRIC_WRAP_KEY_ALIAS, blob)
        return SecretKeySpec(rawBytes, "AES")
    }

    fun clearBiometricKey() {
        deleteKeyAlias(BIOMETRIC_WRAP_KEY_ALIAS)
    }

    fun clearPatKey() {
        deleteKeyAlias(PAT_KEY_ALIAS)
    }

    private fun deleteKeyAlias(alias: String) {
        try {
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            if (keyStore.containsAlias(alias)) {
                keyStore.deleteEntry(alias)
            }
        } catch (_: Exception) {
            // Safe ignore if alias absent
        }
    }

    private fun sealBytes(alias: String, plaintext: ByteArray): KeystoreSealedBlob {
        val secretKey = getOrCreateKey(alias)
        val cipher = Cipher.getInstance(CIPHER_TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey)
        val ciphertext = cipher.doFinal(plaintext)
        return KeystoreSealedBlob(
            ivBase64 = Base64.encodeToString(cipher.iv, Base64.NO_WRAP),
            ciphertextBase64 = Base64.encodeToString(ciphertext, Base64.NO_WRAP)
        )
    }

    private fun unsealBytes(alias: String, blob: KeystoreSealedBlob): ByteArray {
        val secretKey = getOrCreateKey(alias)
        val iv = Base64.decode(blob.ivBase64, Base64.NO_WRAP)
        val ciphertext = Base64.decode(blob.ciphertextBase64, Base64.NO_WRAP)
        val cipher = Cipher.getInstance(CIPHER_TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(GCM_TAG_BITS, iv))
        return cipher.doFinal(ciphertext)
    }
}
