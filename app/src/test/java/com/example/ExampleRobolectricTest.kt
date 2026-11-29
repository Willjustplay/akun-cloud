package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.security.Aes256Crypto
import com.example.security.StrengthLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import javax.crypto.AEADBadTagException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @Test
    fun `read app name from context`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("ObsidianVault", appName)
    }

    @Test
    fun `aes256 gcm roundtrip encrypt decrypt and unique iv`() {
        val salt = Aes256Crypto.generateSalt()
        val key = Aes256Crypto.deriveKey("Obsidian#Master!2026".toCharArray(), salt, iterations = 10_000)
        val secret = "super-secret-api-key-998877"

        val env1 = Aes256Crypto.encryptString(secret, key)
        val env2 = Aes256Crypto.encryptString(secret, key)

        assertNotEquals("Each encryption must use a fresh random IV", env1.iv, env2.iv)
        assertNotEquals("Ciphertext must differ for distinct IVs", env1.ct, env2.ct)
        assertEquals(secret, Aes256Crypto.decryptString(env1, key))
        assertEquals(secret, Aes256Crypto.decryptString(env2, key))
    }

    @Test
    fun `vault meta canary verifies correct key and rejects wrong key`() {
        val salt = Aes256Crypto.generateSalt()
        val correctKey = Aes256Crypto.deriveKey("CorrectHorseBatteryStaple!".toCharArray(), salt, iterations = 10_000)
        val wrongKey = Aes256Crypto.deriveKey("WrongPassword123".toCharArray(), salt, iterations = 10_000)

        val meta = Aes256Crypto.createVaultMeta(correctKey, salt, iterations = 10_000)

        assertTrue(Aes256Crypto.verifyKeyAgainstMeta(correctKey, meta))
        assertFalse(Aes256Crypto.verifyKeyAgainstMeta(wrongKey, meta))
    }

    @Test(expected = AEADBadTagException::class)
    fun `aes256 gcm rejects tampered ciphertext`() {
        val salt = Aes256Crypto.generateSalt()
        val key = Aes256Crypto.deriveKey("TamperTest#2026".toCharArray(), salt, iterations = 10_000)
        val envelope = Aes256Crypto.encryptString("sensitive note payload", key)

        val tamperedCt = envelope.ct.dropLast(2) + if (envelope.ct.endsWith("AA")) "BB" else "AA"
        Aes256Crypto.decryptString(envelope.copy(ct = tamperedCt), key)
    }

    @Test
    fun `password generator honors length and strength scoring`() {
        val pwd = Aes256Crypto.generatePassword(
            length = 24,
            includeUppercase = true,
            includeLowercase = true,
            includeDigits = true,
            includeSymbols = true,
            excludeAmbiguous = true
        )
        assertEquals(24, pwd.length)
        val strength = Aes256Crypto.evaluatePasswordStrength(pwd)
        assertEquals(StrengthLevel.FORTRESS, strength.level)
    }
}
