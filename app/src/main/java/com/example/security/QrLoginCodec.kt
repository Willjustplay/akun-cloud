package com.example.security

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.util.Base64
import com.example.data.remote.GitHubClientFactory
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.EncodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.GlobalHistogramBinarizer
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.squareup.moshi.JsonClass
import javax.crypto.AEADBadTagException
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec

@JsonClass(generateAdapter = true)
data class QrLoginSecretPayload(
    val owner: String,
    val repo: String,
    val branch: String,
    val token: String,
    val authMethod: String = GitHubAuthMethod.OAUTH_AUTO.name,
    val oauthClientId: String? = null
) {
    // Redact token so it never leaks in logs/crash dumps
    override fun toString(): String =
        "QrLoginSecretPayload(owner=$owner, repo=$repo, branch=$branch, authMethod=$authMethod)"
}

@JsonClass(generateAdapter = true)
data class EncryptedQrLoginEnvelope(
    val app: String = QrLoginCodec.APP_TAG,
    val v: Int = QrLoginCodec.FORMAT_VERSION,
    val s: String,
    val it: Int,
    val iv: String,
    val ct: String
)

object QrLoginCodec {
    const val APP_TAG = "OBSIDIAN_VAULT_QR"
    const val FORMAT_VERSION = 1
    private const val MIN_KDF_ITERATIONS = 10_000
    private const val MAX_DECODE_DIMENSION = 1600

    private val moshi get() = GitHubClientFactory.moshi
    private val secretAdapter by lazy { moshi.adapter(QrLoginSecretPayload::class.java) }
    private val envelopeAdapter by lazy { moshi.adapter(EncryptedQrLoginEnvelope::class.java) }
    private val metaAdapter by lazy { moshi.adapter(VaultMeta::class.java) }

    fun encodeEncryptedQrPayload(
        secret: QrLoginSecretPayload,
        vaultMeta: VaultMeta,
        masterKey: SecretKey
    ): String {
        val rawKey = masterKey.encoded
        if (RustCoreBridge.isAvailable && rawKey != null && rawKey.size == 32) {
            return try {
                RustCoreBridge.rustEncodeEncryptedLoginQr(
                    secret = secret,
                    metaJson = metaAdapter.toJson(vaultMeta),
                    keyBytes = rawKey
                )
            } finally {
                rawKey.fill(0)
            }
        }
        val plaintextJson = secretAdapter.toJson(secret)
        val encrypted = Aes256Crypto.encryptString(plaintextJson, masterKey)
        val envelope = EncryptedQrLoginEnvelope(
            app = APP_TAG,
            v = FORMAT_VERSION,
            s = vaultMeta.saltBase64,
            it = vaultMeta.kdfIterations,
            iv = encrypted.iv,
            ct = encrypted.ct
        )
        return envelopeAdapter.toJson(envelope)
    }

    fun parseEnvelope(rawQrText: String): Result<EncryptedQrLoginEnvelope> = runCatching {
        if (RustCoreBridge.isAvailable) {
            return@runCatching RustCoreBridge.rustParseEncryptedLoginQrEnvelope(rawQrText)
        }
        val trimmed = rawQrText.trim()
        require(trimmed.startsWith("{") && trimmed.endsWith("}")) {
            "This QR code is not an ObsidianVault Login QR."
        }
        val envelope = envelopeAdapter.fromJson(trimmed)
            ?: throw IllegalArgumentException("This QR code is not an ObsidianVault Login QR.")
        require(envelope.app == APP_TAG) {
            "Unrecognized QR code. Scan an ObsidianVault Encrypted Login QR."
        }
        require(envelope.v == FORMAT_VERSION) {
            "Unsupported Login QR version (v${envelope.v}). Update ObsidianVault and try again."
        }
        require(
            envelope.s.isNotBlank() &&
                envelope.iv.isNotBlank() &&
                envelope.ct.isNotBlank() &&
                envelope.it >= MIN_KDF_ITERATIONS
        ) {
            "Corrupted ObsidianVault Login QR payload."
        }
        envelope
    }

    fun decryptQrPayload(
        envelope: EncryptedQrLoginEnvelope,
        masterPassword: String
    ): Result<Pair<QrLoginSecretPayload, SecretKeySpec>> = runCatching {
        if (RustCoreBridge.isAvailable) {
            val rawJson = envelopeAdapter.toJson(envelope)
            val decrypted = try {
                RustCoreBridge.rustDecryptEncryptedLoginQr(rawJson, masterPassword)
            } catch (e: AEADBadTagException) {
                throw IllegalArgumentException(
                    e.message?.takeIf { it.isNotBlank() }
                        ?: "Incorrect Master Password for this Login QR."
                )
            }
            val keySpec = try {
                SecretKeySpec(decrypted.derivedKeyBytes, "AES")
            } finally {
                decrypted.derivedKeyBytes.fill(0)
            }
            val payload = QrLoginSecretPayload(
                owner = decrypted.owner,
                repo = decrypted.repo,
                branch = decrypted.branch,
                token = decrypted.token,
                authMethod = decrypted.authMethod,
                oauthClientId = decrypted.oauthClientId
            )
            return@runCatching payload to keySpec
        }
        require(masterPassword.isNotBlank()) { "Enter your Master Password to decrypt this Login QR." }

        val salt = Base64.decode(envelope.s, Base64.NO_WRAP)
        val derivedKey = Aes256Crypto.deriveKey(
            password = masterPassword.toCharArray(),
            salt = salt,
            iterations = envelope.it
        )

        val plaintextJson = try {
            Aes256Crypto.decryptString(
                envelope = EncryptedEnvelope(
                    v = 1,
                    alg = "AES-256-GCM",
                    iv = envelope.iv,
                    ct = envelope.ct
                ),
                key = derivedKey
            )
        } catch (_: AEADBadTagException) {
            throw IllegalArgumentException("Incorrect Master Password for this Login QR.")
        } catch (_: Exception) {
            throw IllegalArgumentException("Incorrect Master Password or corrupted Login QR.")
        }

        val payload = secretAdapter.fromJson(plaintextJson)
            ?: throw IllegalStateException("Decrypted Login QR payload is invalid.")
        require(payload.owner.isNotBlank() && payload.repo.isNotBlank() && payload.token.isNotBlank()) {
            "Login QR is missing required GitHub credentials."
        }
        payload to derivedKey
    }

    fun generateQrBitmap(content: String, sizePx: Int = 720): Bitmap {
        val hints = mapOf(
            EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
            EncodeHintType.CHARACTER_SET to "UTF-8",
            EncodeHintType.MARGIN to 2
        )
        val bitMatrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx, hints)
        val width = bitMatrix.width
        val height = bitMatrix.height
        val pixels = IntArray(width * height)
        for (y in 0 until height) {
            val rowOffset = y * width
            for (x in 0 until width) {
                pixels[rowOffset + x] = if (bitMatrix[x, y]) Color.BLACK else Color.WHITE
            }
        }
        return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
            setPixels(pixels, 0, width, 0, 0, width, height)
        }
    }

    fun generateRecoveryCardBitmap(
        qrContent: String,
        qrSizePx: Int = 760,
        brandLogoBitmap: Bitmap? = null
    ): Bitmap {
        val qrBitmap = generateQrBitmap(qrContent, qrSizePx)
        val padding = 64
        val validLogo = brandLogoBitmap?.takeIf {
            !it.isRecycled && it.width > 0 && it.height > 0
        }
        val logoSize = if (validLogo != null) 108 else 0
        val headerHeight = if (validLogo != null) 232 else 124
        val footerHeight = 92
        val totalWidth = qrSizePx + (padding * 2)
        val totalHeight = qrSizePx + headerHeight + footerHeight + padding

        val card = Bitmap.createBitmap(totalWidth, totalHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(card)
        canvas.drawColor(Color.WHITE)

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0B0E14")
            textSize = 40f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val subtitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#475569")
            textSize = 24f
            textAlign = Paint.Align.CENTER
        }

        val cx = totalWidth / 2f
        val titleY: Float
        val subtitleY: Float
        if (validLogo != null) {
            val left = ((totalWidth - logoSize) / 2f).toInt()
            val top = 28
            val destRect = android.graphics.Rect(left, top, left + logoSize, top + logoSize)
            val logoPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            canvas.drawBitmap(validLogo, null, destRect, logoPaint)
            titleY = 176f
            subtitleY = 212f
        } else {
            titleY = 64f
            subtitleY = 104f
        }
        canvas.drawText("ObsidianVault · Encrypted Login QR", cx, titleY, titlePaint)
        canvas.drawText("AES-256-GCM Protected · Master Password Required", cx, subtitleY, subtitlePaint)
        canvas.drawBitmap(qrBitmap, padding.toFloat(), headerHeight.toFloat(), null)
        canvas.drawText(
            "Scan in ObsidianVault on a new device to restore your cloud vault",
            cx,
            (headerHeight + qrSizePx + 54).toFloat(),
            subtitlePaint
        )
        qrBitmap.recycle()
        return card
    }

    fun decodeQrFromBitmap(bitmap: Bitmap): String? = runCatching {
        if (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) return@runCatching null
        val scaled = scaleDownIfNeeded(bitmap)
        try {
            val width = scaled.width
            val height = scaled.height
            val pixels = IntArray(width * height)
            scaled.getPixels(pixels, 0, width, 0, 0, width, height)
            val source = RGBLuminanceSource(width, height, pixels)
            decodeFromLuminanceSource(source)
        } finally {
            if (scaled !== bitmap) {
                scaled.recycle()
            }
        }
    }.getOrNull()

    fun decodeQrFromLumaBytes(
        yBytes: ByteArray,
        rowStride: Int,
        width: Int,
        height: Int
    ): String? = runCatching {
        if (width <= 0 || height <= 0 || rowStride < width || yBytes.isEmpty()) return@runCatching null
        val contiguous = if (rowStride == width && yBytes.size >= width * height) {
            yBytes
        } else {
            ByteArray(width * height).also { dst ->
                for (row in 0 until height) {
                    val srcOffset = row * rowStride
                    if (srcOffset >= yBytes.size) break
                    val copyLen = minOf(width, yBytes.size - srcOffset)
                    if (copyLen > 0) {
                        System.arraycopy(yBytes, srcOffset, dst, row * width, copyLen)
                    }
                }
            }
        }
        val source = PlanarYUVLuminanceSource(
            contiguous,
            width,
            height,
            0,
            0,
            width,
            height,
            false
        )
        decodeFromLuminanceSource(source)
    }.getOrNull()

    private fun decodeFromLuminanceSource(source: com.google.zxing.LuminanceSource): String? {
        val hints = mapOf(
            DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
            DecodeHintType.TRY_HARDER to true,
            DecodeHintType.CHARACTER_SET to "UTF-8"
        )
        val reader = MultiFormatReader().apply { setHints(hints) }

        val hybridResult = runCatching {
            reader.decodeWithState(BinaryBitmap(HybridBinarizer(source)))
        }.getOrNull()
        if (hybridResult != null && hybridResult.text.isNotBlank()) {
            return hybridResult.text
        }

        reader.reset()
        return runCatching {
            reader.decodeWithState(BinaryBitmap(GlobalHistogramBinarizer(source)))
        }.getOrNull()?.text?.takeIf { it.isNotBlank() }
    }

    private fun scaleDownIfNeeded(bitmap: Bitmap): Bitmap {
        val maxDim = maxOf(bitmap.width, bitmap.height)
        if (maxDim <= MAX_DECODE_DIMENSION) return bitmap
        val ratio = MAX_DECODE_DIMENSION.toFloat() / maxDim.toFloat()
        val targetW = (bitmap.width * ratio).toInt().coerceAtLeast(1)
        val targetH = (bitmap.height * ratio).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, targetW, targetH, true)
    }
}
