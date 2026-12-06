package com.example.security

import uniffi.obsidian_uniffi.NativeDecryptedQr
import uniffi.obsidian_uniffi.NativeEncryptedEnvelope
import uniffi.obsidian_uniffi.NativePasswordStrength
import uniffi.obsidian_uniffi.NativeQrEnvelope
import uniffi.obsidian_uniffi.NativeVaultException
import uniffi.obsidian_uniffi.createVaultMetaJson
import uniffi.obsidian_uniffi.decryptEncryptedLoginQr
import uniffi.obsidian_uniffi.decryptEnvelopeToBytes
import uniffi.obsidian_uniffi.deriveKeyBytes
import uniffi.obsidian_uniffi.encodeEncryptedLoginQr
import uniffi.obsidian_uniffi.encryptBytesToEnvelope
import uniffi.obsidian_uniffi.evaluatePasswordStrength
import uniffi.obsidian_uniffi.generatePassword
import uniffi.obsidian_uniffi.generateSalt
import uniffi.obsidian_uniffi.parseEncryptedLoginQrEnvelope
import uniffi.obsidian_uniffi.rustEngineVersion
import uniffi.obsidian_uniffi.verifyKeyAgainstMetaJson
import javax.crypto.AEADBadTagException

/**
 * Runtime bridge into the native Rust `obsidian-core` shared library (`libobsidian_uniffi.so`)
 * via Mozilla UniFFI. Provides zeroizing AES-256-GCM, PBKDF2-HMAC-SHA256, password generation,
 * and wire-compatible Encrypted Login QR encryption/decryption shared with Windows ObsidianVault.
 */
object RustCoreBridge {

    private val probeResult: Result<String> by lazy {
        runCatching { rustEngineVersion() }
    }

    /** True when native Rust `libobsidian_uniffi.so` loaded cleanly into the process. */
    val isAvailable: Boolean
        get() = probeResult.isSuccess

    /** Live banner returned directly from Rust `obsidian-core`, or JVM fallback note. */
    val engineBanner: String
        get() = probeResult.getOrElse { err ->
            "Android JCE Fallback (${err::class.simpleName}: ${err.message})"
        }

    /** Concise single-line label for UI specification rows. */
    val engineShortLabel: String
        get() = if (isAvailable) {
            probeResult.getOrDefault("Rust obsidian-core")
        } else {
            "Android JCE (Fallback)"
        }

    fun rustGenerateSalt(): ByteArray = generateSalt()

    fun rustDeriveKeyBytes(password: CharArray, salt: ByteArray, iterations: Int): ByteArray {
        val pwdString = String(password)
        return try {
            deriveKeyBytes(pwdString, salt, iterations.toUInt())
        } catch (e: NativeVaultException) {
            throw mapNativeException(e)
        }
    }

    fun rustCreateVaultMetaJson(masterKeyBytes: ByteArray, salt: ByteArray, iterations: Int): String =
        try {
            createVaultMetaJson(masterKeyBytes, salt, iterations.toUInt())
        } catch (e: NativeVaultException) {
            throw mapNativeException(e)
        }

    fun rustVerifyKeyAgainstMetaJson(masterKeyBytes: ByteArray, metaJson: String): Boolean =
        verifyKeyAgainstMetaJson(masterKeyBytes, metaJson)

    fun rustEncrypt(plaintext: ByteArray, keyBytes: ByteArray): EncryptedEnvelope =
        try {
            val native = encryptBytesToEnvelope(plaintext, keyBytes)
            EncryptedEnvelope(
                v = native.v.toInt(),
                alg = native.alg,
                iv = native.iv,
                ct = native.ct
            )
        } catch (e: NativeVaultException) {
            throw mapNativeException(e)
        }

    fun rustDecrypt(envelope: EncryptedEnvelope, keyBytes: ByteArray): ByteArray =
        try {
            decryptEnvelopeToBytes(
                envelope = NativeEncryptedEnvelope(
                    v = envelope.v.toUInt(),
                    alg = envelope.alg,
                    iv = envelope.iv,
                    ct = envelope.ct
                ),
                keyBytes = keyBytes
            )
        } catch (e: NativeVaultException) {
            throw mapNativeException(e)
        }

    fun rustEvaluatePasswordStrength(password: String): PasswordStrengthResult {
        val native: NativePasswordStrength = evaluatePasswordStrength(password)
        val level = when (native.level.uppercase()) {
            "FORTRESS" -> StrengthLevel.FORTRESS
            "STRONG" -> StrengthLevel.STRONG
            "FAIR" -> StrengthLevel.FAIR
            else -> StrengthLevel.WEAK
        }
        return PasswordStrengthResult(
            entropyBits = native.entropyBits,
            score = native.score,
            level = level
        )
    }

    fun rustGeneratePassword(
        length: Int,
        includeUppercase: Boolean,
        includeLowercase: Boolean,
        includeDigits: Boolean,
        includeSymbols: Boolean,
        excludeAmbiguous: Boolean
    ): String = generatePassword(
        length = length.coerceAtLeast(1).toUInt(),
        includeUppercase = includeUppercase,
        includeLowercase = includeLowercase,
        includeDigits = includeDigits,
        includeSymbols = includeSymbols,
        excludeAmbiguous = excludeAmbiguous
    )

    fun rustEncodeEncryptedLoginQr(
        secret: QrLoginSecretPayload,
        metaJson: String,
        keyBytes: ByteArray
    ): String = try {
        encodeEncryptedLoginQr(
            owner = secret.owner,
            repo = secret.repo,
            branch = secret.branch,
            token = secret.token,
            authMethod = secret.authMethod,
            oauthClientId = secret.oauthClientId,
            metaJson = metaJson,
            keyBytes = keyBytes
        )
    } catch (e: NativeVaultException) {
        throw mapNativeException(e)
    }

    fun rustParseEncryptedLoginQrEnvelope(rawQrText: String): EncryptedQrLoginEnvelope =
        try {
            val native: NativeQrEnvelope = parseEncryptedLoginQrEnvelope(rawQrText)
            EncryptedQrLoginEnvelope(
                app = native.app,
                v = native.v.toInt(),
                s = native.s,
                it = native.it.toInt(),
                iv = native.iv,
                ct = native.ct
            )
        } catch (e: NativeVaultException) {
            throw mapNativeException(e)
        }

    fun rustDecryptEncryptedLoginQr(
        rawQrText: String,
        masterPassword: String
    ): NativeDecryptedQr = try {
        decryptEncryptedLoginQr(rawQrText, masterPassword)
    } catch (e: NativeVaultException) {
        throw mapNativeException(e)
    }

    private fun mapNativeException(e: NativeVaultException): Exception = when (e) {
        is NativeVaultException.InvalidInput -> IllegalArgumentException(e.reason, e)
        is NativeVaultException.Qr -> IllegalArgumentException(e.reason, e)
        is NativeVaultException.AuthFailed -> AEADBadTagException(e.reason)
        is NativeVaultException.Crypto -> IllegalStateException(e.reason, e)
    }
}
