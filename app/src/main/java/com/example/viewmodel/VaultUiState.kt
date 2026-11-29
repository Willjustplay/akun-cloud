package com.example.viewmodel

import com.example.data.model.DecryptedVaultItem
import com.example.data.model.PendingSyncCounts
import com.example.data.model.SyncLogEntry
import com.example.security.GitHubRepoConfig
import com.example.security.PasswordStrengthResult
import com.example.security.SecuritySettings

enum class VaultFilter(val label: String) {
    ALL("All"),
    ACCOUNTS("Accounts"),
    NOTES("Notes"),
    FILES("Files"),
    FAVORITES("Favorites")
}

enum class MainTab(val route: String, val label: String) {
    VAULT("vault", "Vault"),
    GENERATOR("generator", "Generator"),
    SYNC("sync", "Sync"),
    SECURITY("security", "Security")
}

data class VaultUiState(
    val isInitialized: Boolean = false,
    val isUnlocked: Boolean = false,
    val isAuthBusy: Boolean = false,
    val authError: String? = null,
    val securitySettings: SecuritySettings = SecuritySettings(),
    val allItems: List<DecryptedVaultItem> = emptyList(),
    val filteredItems: List<DecryptedVaultItem> = emptyList(),
    val searchQuery: String = "",
    val selectedFilter: VaultFilter = VaultFilter.ALL,
    val pendingSyncCounts: PendingSyncCounts = PendingSyncCounts(),
    val accountCount: Int = 0,
    val noteCount: Int = 0,
    val fileCount: Int = 0,
    val prefillPasswordForNewAccount: String? = null
)

data class SyncUiState(
    val config: GitHubRepoConfig = GitHubRepoConfig(),
    val pendingCounts: PendingSyncCounts = PendingSyncCounts(),
    val isTestingConnection: Boolean = false,
    val isSyncing: Boolean = false,
    val syncProgressLabel: String = "",
    val connectionMessage: String? = null,
    val isConnectionError: Boolean = false,
    val logs: List<SyncLogEntry> = emptyList()
)

data class GeneratorUiState(
    val generatedPassword: String = "",
    val length: Int = 20,
    val includeUppercase: Boolean = true,
    val includeLowercase: Boolean = true,
    val includeDigits: Boolean = true,
    val includeSymbols: Boolean = true,
    val excludeAmbiguous: Boolean = false,
    val strength: PasswordStrengthResult = PasswordStrengthResult(0.0, 0f, com.example.security.StrengthLevel.STRONG),
    val recentHistory: List<String> = emptyList()
)
