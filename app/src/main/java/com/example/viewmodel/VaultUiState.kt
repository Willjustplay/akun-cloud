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

sealed interface GitHubDeviceAuthUiState {
    data object Idle : GitHubDeviceAuthUiState
    data object RequestingCode : GitHubDeviceAuthUiState
    data class WaitingForUser(
        val userCode: String,
        val verificationUri: String,
        val expiresAtMillis: Long,
        val intervalSeconds: Int
    ) : GitHubDeviceAuthUiState

    data object ProvisioningRepo : GitHubDeviceAuthUiState
    data class Ready(
        val owner: String,
        val repo: String,
        val branch: String,
        val isPrivate: Boolean,
        val repoCreatedNow: Boolean,
        val hasRemoteVault: Boolean
    ) : GitHubDeviceAuthUiState

    data class Error(val message: String) : GitHubDeviceAuthUiState
}

data class VaultUiState(
    val isInitialized: Boolean = false,
    val isUnlocked: Boolean = false,
    val isAuthBusy: Boolean = false,
    val authError: String? = null,
    val securitySettings: SecuritySettings = SecuritySettings(),
    val gitHubConfig: GitHubRepoConfig = GitHubRepoConfig(),
    val oauthAuthState: GitHubDeviceAuthUiState = GitHubDeviceAuthUiState.Idle,
    val hasBuiltInOAuthClientId: Boolean = false,
    val hasScannedLoginQr: Boolean = false,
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
    val oauthAuthState: GitHubDeviceAuthUiState = GitHubDeviceAuthUiState.Idle,
    val hasBuiltInOAuthClientId: Boolean = false,
    val loginQrPayload: String? = null,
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
