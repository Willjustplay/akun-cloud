package com.example

import com.example.data.model.AccountPayload
import com.example.data.model.FilePayload
import com.example.data.model.NotePayload
import com.example.data.remote.GitHubClientFactory
import com.example.security.Aes256Crypto
import com.example.security.EncryptedEnvelope
import com.example.security.StrengthLevel
import com.example.security.VaultMeta
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExampleUnitTest {

    @Test
    fun `ksp moshi adapters load cleanly without reflection`() {
        val moshi = GitHubClientFactory.moshi
        val envAdapter = moshi.adapter(EncryptedEnvelope::class.java)
        val metaAdapter = moshi.adapter(VaultMeta::class.java)
        val accountAdapter = moshi.adapter(AccountPayload::class.java)
        val noteAdapter = moshi.adapter(NotePayload::class.java)
        val fileAdapter = moshi.adapter(FilePayload::class.java)

        assertNotNull(envAdapter)
        assertNotNull(metaAdapter)
        assertNotNull(accountAdapter)
        assertNotNull(noteAdapter)
        assertNotNull(fileAdapter)

        val sample = AccountPayload(
            title = "GitHub",
            username = "dev@obsidian.io",
            password = "secret",
            tags = listOf("devops"),
            isFavorite = true
        )
        val json = accountAdapter.toJson(sample)
        val restored = accountAdapter.fromJson(json)
        assertEquals(sample, restored)
    }

    @Test
    fun `pbkdf2 key derivation produces 256-bit AES key`() {
        val salt = Aes256Crypto.generateSalt()
        assertEquals(32, salt.size)
        val key = Aes256Crypto.deriveKey("Master#Vault!2026".toCharArray(), salt, iterations = 10_000)
        assertEquals("AES", key.algorithm)
        assertEquals(32, key.encoded.size) // 256 bits
    }

    @Test
    fun `password generator and strength estimator work`() {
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
        assertTrue(strength.entropyBits > 100.0)
    }
}
