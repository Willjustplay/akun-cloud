package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Local offline-first encrypted vault cache.
 * Sensitive contents are ALWAYS stored as AES-256-GCM JSON envelopes in [encryptedPayload].
 * No plaintext titles, usernames, passwords, notes, or file bytes are persisted to SQLite.
 */
@Entity(tableName = "vault_items")
data class VaultEntity(
    @PrimaryKey val id: String,
    val category: String,
    val encryptedPayload: String,
    val remotePath: String,
    val remoteSha: String? = null,
    val syncStatus: String,
    val updatedAt: Long,
    val conflictRemotePayload: String? = null,
    val conflictRemoteSha: String? = null
)
