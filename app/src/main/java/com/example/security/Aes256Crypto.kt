package com.example.security

import android.util.Base64
import com.squareup.moshi.JsonClass
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import kotlin.math.log2

@JsonClass(generateAdapter = true)
data class EncryptedEnvelope(
    val v: Int = 1,
    val alg: String = "AES-256-GCM",
    val iv: String,
    val ct: String
)

@JsonClass(generateAdapter = true)
data class VaultMeta(
    val version: Int = 1,
    val kdfAlgorithm: String = "PBKDF2WithHmacSHA256",
    val kdfIterations: Int = Aes256Crypto.DEFAULT_ITERATIONS,
    val saltBase64: String,
    val verificationCanary: EncryptedEnvelope,
    val updatedAt: Long = System.currentTimeMillis()
)

enum class StrengthLevel(val label: String) {
    WEAK("Weak"),
    FAIR("Fair"),
    STRONG("Strong"),
    FORTRESS("Fortress")
}

data class PasswordStrengthResult(
    val entropyBits: Double,
    val score: Float,
    val level: StrengthLevel
)

object Aes256Crypto {
    private const val CIPHER_TRANSFORMATION = "AES/GCM/NoPadding"
    private const val KDF_ALGORITHM = "PBKDF2WithHmacSHA256"
    private const val KEY_LENGTH_BITS = 256
    private const val IV_LENGTH_BYTES = 12
    private const val GCM_TAG_LENGTH_BITS = 128
    private const val SALT_LENGTH_BYTES = 32
    const val DEFAULT_ITERATIONS = 210_000
    private const val CANARY_PLAINTEXT = "OBSIDIAN_VAULT_KEY_VERIFIED_V1"

    private val secureRandom = SecureRandom()
    private val metaAdapter by lazy {
        com.example.data.remote.GitHubClientFactory.moshi.adapter(VaultMeta::class.java)
    }

    fun generateSalt(): ByteArray {
        if (RustCoreBridge.isAvailable) {
            return RustCoreBridge.rustGenerateSalt()
        }
        return ByteArray(SALT_LENGTH_BYTES).also { secureRandom.nextBytes(it) }
    }

    fun deriveKey(
        password: CharArray,
        salt: ByteArray,
        iterations: Int = DEFAULT_ITERATIONS
    ): SecretKeySpec {
        if (RustCoreBridge.isAvailable) {
            val keyBytes = RustCoreBridge.rustDeriveKeyBytes(password, salt, iterations)
            return try {
                SecretKeySpec(keyBytes, "AES")
            } finally {
                keyBytes.fill(0)
            }
        }
        val spec = PBEKeySpec(password, salt, iterations, KEY_LENGTH_BITS)
        return try {
            val factory = SecretKeyFactory.getInstance(KDF_ALGORITHM)
            val keyBytes = factory.generateSecret(spec).encoded
            SecretKeySpec(keyBytes, "AES")
        } finally {
            spec.clearPassword()
        }
    }

    fun createVaultMeta(masterKey: SecretKey, salt: ByteArray, iterations: Int = DEFAULT_ITERATIONS): VaultMeta {
        val rawKey = masterKey.encoded
        if (RustCoreBridge.isAvailable && rawKey != null && rawKey.size == 32) {
            val json = try {
                RustCoreBridge.rustCreateVaultMetaJson(rawKey, salt, iterations)
            } finally {
                rawKey.fill(0)
            }
            metaAdapter.fromJson(json)?.let { return it }
        }
        val canary = encryptString(CANARY_PLAINTEXT, masterKey)
        return VaultMeta(
            version = 1,
            kdfAlgorithm = KDF_ALGORITHM,
            kdfIterations = iterations,
            saltBase64 = Base64.encodeToString(salt, Base64.NO_WRAP),
            verificationCanary = canary,
            updatedAt = System.currentTimeMillis()
        )
    }

    fun verifyKeyAgainstMeta(masterKey: SecretKey, meta: VaultMeta): Boolean {
        val rawKey = masterKey.encoded
        if (RustCoreBridge.isAvailable && rawKey != null && rawKey.size == 32) {
            return try {
                RustCoreBridge.rustVerifyKeyAgainstMetaJson(rawKey, metaAdapter.toJson(meta))
            } finally {
                rawKey.fill(0)
            }
        }
        return try {
            val decrypted = decryptString(meta.verificationCanary, masterKey)
            decrypted == CANARY_PLAINTEXT
        } catch (_: Exception) {
            false
        }
    }

    fun encrypt(plaintext: ByteArray, key: SecretKey): EncryptedEnvelope {
        val rawKey = key.encoded
        if (RustCoreBridge.isAvailable && rawKey != null && rawKey.size == 32) {
            return try {
                RustCoreBridge.rustEncrypt(plaintext, rawKey)
            } finally {
                rawKey.fill(0)
            }
        }
        val iv = ByteArray(IV_LENGTH_BYTES).also { secureRandom.nextBytes(it) }
        val cipher = Cipher.getInstance(CIPHER_TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv))
        val ciphertext = cipher.doFinal(plaintext)
        return EncryptedEnvelope(
            v = 1,
            alg = "AES-256-GCM",
            iv = Base64.encodeToString(iv, Base64.NO_WRAP),
            ct = Base64.encodeToString(ciphertext, Base64.NO_WRAP)
        )
    }

    fun decrypt(envelope: EncryptedEnvelope, key: SecretKey): ByteArray {
        val rawKey = key.encoded
        if (RustCoreBridge.isAvailable && rawKey != null && rawKey.size == 32) {
            return try {
                RustCoreBridge.rustDecrypt(envelope, rawKey)
            } finally {
                rawKey.fill(0)
            }
        }
        val iv = Base64.decode(envelope.iv, Base64.NO_WRAP)
        val ciphertext = Base64.decode(envelope.ct, Base64.NO_WRAP)
        val cipher = Cipher.getInstance(CIPHER_TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv))
        return cipher.doFinal(ciphertext)
    }

    fun encryptString(plaintext: String, key: SecretKey): EncryptedEnvelope =
        encrypt(plaintext.toByteArray(Charsets.UTF_8), key)

    fun decryptString(envelope: EncryptedEnvelope, key: SecretKey): String =
        String(decrypt(envelope, key), Charsets.UTF_8)

    fun decodeSalt(meta: VaultMeta): ByteArray =
        Base64.decode(meta.saltBase64, Base64.NO_WRAP)

    fun evaluatePasswordStrength(password: String): PasswordStrengthResult {
        if (RustCoreBridge.isAvailable) {
            return RustCoreBridge.rustEvaluatePasswordStrength(password)
        }
        if (password.isEmpty()) {
            return PasswordStrengthResult(0.0, 0f, StrengthLevel.WEAK)
        }
        var poolSize = 0
        if (password.any { it.isLowerCase() }) poolSize += 26
        if (password.any { it.isUpperCase() }) poolSize += 26
        if (password.any { it.isDigit() }) poolSize += 10
        if (password.any { !it.isLetterOrDigit() }) poolSize += 32
        if (poolSize == 0) poolSize = 26

        val entropy = password.length * log2(poolSize.toDouble())
        val score = (entropy / 100.0).toFloat().coerceIn(0.05f, 1f)
        val level = when {
            entropy < 40.0 -> StrengthLevel.WEAK
            entropy < 60.0 -> StrengthLevel.FAIR
            entropy < 85.0 -> StrengthLevel.STRONG
            else -> StrengthLevel.FORTRESS
        }
        return PasswordStrengthResult(entropy, score, level)
    }

    fun generatePassword(
        length: Int,
        includeUppercase: Boolean,
        includeLowercase: Boolean,
        includeDigits: Boolean,
        includeSymbols: Boolean,
        excludeAmbiguous: Boolean
    ): String {
        if (RustCoreBridge.isAvailable) {
            return RustCoreBridge.rustGeneratePassword(
                length = length,
                includeUppercase = includeUppercase,
                includeLowercase = includeLowercase,
                includeDigits = includeDigits,
                includeSymbols = includeSymbols,
                excludeAmbiguous = excludeAmbiguous
            )
        }
        val upper = if (excludeAmbiguous) "ABCDEFGHJKLMNPQRSTUVWXYZ" else "ABCDEFGHIJKLMNOPQRSTUVWXYZ"
        val lower = if (excludeAmbiguous) "abcdefghijkmnopqrstuvwxyz" else "abcdefghijklmnopqrstuvwxyz"
        val digits = if (excludeAmbiguous) "23456789" else "0123456789"
        val symbols = "!@#\$%^&*()-_=+[]{}<>?"

        val pools = mutableListOf<String>()
        if (includeUppercase) pools.add(upper)
        if (includeLowercase) pools.add(lower)
        if (includeDigits) pools.add(digits)
        if (includeSymbols) pools.add(symbols)
        if (pools.isEmpty()) pools.add(lower)

        val combined = pools.joinToString("")
        val safeLength = length.coerceIn(6, 64)
        val chars = mutableListOf<Char>()

        // Ensure at least one character from each selected pool
        for (pool in pools) {
            if (chars.size < safeLength) {
                chars.add(pool[secureRandom.nextInt(pool.length)])
            }
        }
        while (chars.size < safeLength) {
            chars.add(combined[secureRandom.nextInt(combined.length)])
        }

        // Fisher-Yates shuffle with SecureRandom
        for (i in chars.lastIndex downTo 1) {
            val j = secureRandom.nextInt(i + 1)
            val tmp = chars[i]
            chars[i] = chars[j]
            chars[j] = tmp
        }
        return chars.joinToString("")
    }
}
