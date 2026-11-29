package com.example.data.model

import com.squareup.moshi.JsonClass

enum class VaultCategory(val folderName: String, val displayLabel: String) {
    ACCOUNT("accounts", "Accounts"),
    NOTE("notes", "Notes"),
    FILE("files", "Files");

    companion object {
        fun fromName(value: String): VaultCategory =
            entries.firstOrNull { it.name.equals(value, ignoreCase = true) } ?: NOTE

        fun fromFolder(folder: String): VaultCategory? =
            entries.firstOrNull { it.folderName.equals(folder, ignoreCase = true) }
    }
}

enum class SyncStatus(val label: String) {
    SYNCED("Synced"),
    PENDING_PUSH("Pending Push"),
    PENDING_DELETE("Pending Delete"),
    CONFLICT("Conflict");

    companion object {
        fun fromName(value: String): SyncStatus =
            entries.firstOrNull { it.name.equals(value, ignoreCase = true) } ?: PENDING_PUSH
    }
}

@JsonClass(generateAdapter = true)
data class AccountPayload(
    val title: String,
    val username: String,
    val password: String,
    val url: String = "",
    val notes: String = "",
    val tags: List<String> = emptyList(),
    val isFavorite: Boolean = false
)

@JsonClass(generateAdapter = true)
data class NotePayload(
    val title: String,
    val content: String,
    val tags: List<String> = emptyList(),
    val isFavorite: Boolean = false
)

@JsonClass(generateAdapter = true)
data class FilePayload(
    val title: String,
    val fileName: String,
    val mimeType: String,
    val fileSizeBytes: Long,
    val base64Content: String,
    val notes: String = "",
    val tags: List<String> = emptyList(),
    val isFavorite: Boolean = false
)

sealed interface DecryptedVaultItem {
    val id: String
    val title: String
    val category: VaultCategory
    val tags: List<String>
    val isFavorite: Boolean
    val remotePath: String
    val remoteSha: String?
    val syncStatus: SyncStatus
    val updatedAt: Long

    data class AccountItem(
        override val id: String,
        override val title: String,
        val username: String,
        val password: String,
        val url: String,
        val notes: String,
        override val tags: List<String>,
        override val isFavorite: Boolean,
        override val remotePath: String,
        override val remoteSha: String?,
        override val syncStatus: SyncStatus,
        override val updatedAt: Long
    ) : DecryptedVaultItem {
        override val category: VaultCategory = VaultCategory.ACCOUNT
    }

    data class NoteItem(
        override val id: String,
        override val title: String,
        val content: String,
        override val tags: List<String>,
        override val isFavorite: Boolean,
        override val remotePath: String,
        override val remoteSha: String?,
        override val syncStatus: SyncStatus,
        override val updatedAt: Long
    ) : DecryptedVaultItem {
        override val category: VaultCategory = VaultCategory.NOTE
    }

    data class FileItem(
        override val id: String,
        override val title: String,
        val fileName: String,
        val mimeType: String,
        val fileSizeBytes: Long,
        val base64Content: String,
        val notes: String,
        override val tags: List<String>,
        override val isFavorite: Boolean,
        override val remotePath: String,
        override val remoteSha: String?,
        override val syncStatus: SyncStatus,
        override val updatedAt: Long
    ) : DecryptedVaultItem {
        override val category: VaultCategory = VaultCategory.FILE
    }
}

data class SyncLogEntry(
    val timestamp: Long = System.currentTimeMillis(),
    val action: String,
    val detail: String,
    val isError: Boolean = false
)

data class PendingSyncCounts(
    val toPush: Int = 0,
    val toDelete: Int = 0,
    val conflicts: Int = 0
) {
    val totalPending: Int get() = toPush + toDelete + conflicts
}
