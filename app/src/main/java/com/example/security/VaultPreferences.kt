package com.example.security

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.vaultDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "obsidian_vault_prefs"
)

enum class GitHubAuthMethod(val label: String) {
    OAUTH_AUTO("GitHub OAuth · Auto-Repo"),
    MANUAL_PAT("Manual PAT");

    companion object {
        fun fromName(value: String?): GitHubAuthMethod =
            entries.firstOrNull { it.name.equals(value, ignoreCase = true) } ?: MANUAL_PAT
    }
}

data class GitHubRepoConfig(
    val owner: String = "",
    val repo: String = "",
    val branch: String = "main",
    val hasToken: Boolean = false,
    val authMethod: GitHubAuthMethod = GitHubAuthMethod.MANUAL_PAT,
    val customOAuthClientId: String = "",
    val lastSyncTimestamp: Long = 0L,
    val lastSyncSummary: String = ""
) {
    val isConfigured: Boolean
        get() = owner.isNotBlank() && repo.isNotBlank() && branch.isNotBlank() && hasToken
}

data class SecuritySettings(
    val isVaultInitialized: Boolean = false,
    val biometricEnabled: Boolean = false,
    val flagSecureEnabled: Boolean = false,
    val autoLockMinutes: Int = 5
)

class VaultPreferences(
    private val context: Context,
    private val keystoreManager: KeystoreVaultManager
) {
    companion object {
        private val KEY_VAULT_INITIALIZED = booleanPreferencesKey("vault_initialized")
        private val KEY_VAULT_META_JSON = stringPreferencesKey("vault_meta_json")
        private val KEY_VAULT_META_SHA = stringPreferencesKey("vault_meta_sha")
        private val KEY_BIOMETRIC_ENABLED = booleanPreferencesKey("biometric_enabled")
        private val KEY_BIO_WRAPPED_IV = stringPreferencesKey("bio_wrapped_iv")
        private val KEY_BIO_WRAPPED_CT = stringPreferencesKey("bio_wrapped_ct")
        private val KEY_FLAG_SECURE = booleanPreferencesKey("flag_secure")
        private val KEY_AUTO_LOCK_MINUTES = intPreferencesKey("auto_lock_minutes")

        private val KEY_GH_OWNER = stringPreferencesKey("gh_owner")
        private val KEY_GH_REPO = stringPreferencesKey("gh_repo")
        private val KEY_GH_BRANCH = stringPreferencesKey("gh_branch")
        private val KEY_GH_PAT_IV = stringPreferencesKey("gh_pat_iv")
        private val KEY_GH_PAT_CT = stringPreferencesKey("gh_pat_ct")
        private val KEY_GH_AUTH_METHOD = stringPreferencesKey("gh_auth_method")
        private val KEY_GH_OAUTH_CLIENT_ID = stringPreferencesKey("gh_oauth_client_id")
        private val KEY_GH_LAST_SYNC = longPreferencesKey("gh_last_sync")
        private val KEY_GH_LAST_SUMMARY = stringPreferencesKey("gh_last_summary")
    }

    val securitySettingsFlow: Flow<SecuritySettings> = context.vaultDataStore.data.map { prefs ->
        SecuritySettings(
            isVaultInitialized = prefs[KEY_VAULT_INITIALIZED] ?: false,
            biometricEnabled = prefs[KEY_BIOMETRIC_ENABLED] ?: false,
            flagSecureEnabled = prefs[KEY_FLAG_SECURE] ?: false,
            autoLockMinutes = prefs[KEY_AUTO_LOCK_MINUTES] ?: 5
        )
    }

    val gitHubConfigFlow: Flow<GitHubRepoConfig> = context.vaultDataStore.data.map { prefs ->
        GitHubRepoConfig(
            owner = prefs[KEY_GH_OWNER].orEmpty(),
            repo = prefs[KEY_GH_REPO].orEmpty(),
            branch = prefs[KEY_GH_BRANCH].orEmpty().ifBlank { "main" },
            hasToken = !prefs[KEY_GH_PAT_CT].isNullOrBlank() && !prefs[KEY_GH_PAT_IV].isNullOrBlank(),
            authMethod = GitHubAuthMethod.fromName(prefs[KEY_GH_AUTH_METHOD]),
            customOAuthClientId = prefs[KEY_GH_OAUTH_CLIENT_ID].orEmpty(),
            lastSyncTimestamp = prefs[KEY_GH_LAST_SYNC] ?: 0L,
            lastSyncSummary = prefs[KEY_GH_LAST_SUMMARY].orEmpty()
        )
    }

    suspend fun getVaultMetaJson(): String? {
        return context.vaultDataStore.data.first()[KEY_VAULT_META_JSON]
    }

    suspend fun getVaultMetaSha(): String? {
        return context.vaultDataStore.data.first()[KEY_VAULT_META_SHA]
    }

    suspend fun saveVaultMeta(metaJson: String, sha: String? = null) {
        context.vaultDataStore.edit { prefs ->
            prefs[KEY_VAULT_INITIALIZED] = true
            prefs[KEY_VAULT_META_JSON] = metaJson
            if (sha != null) {
                prefs[KEY_VAULT_META_SHA] = sha
            }
        }
    }

    suspend fun saveVaultMetaSha(sha: String) {
        context.vaultDataStore.edit { prefs ->
            prefs[KEY_VAULT_META_SHA] = sha
        }
    }

    suspend fun saveBiometricWrappedKey(blob: KeystoreSealedBlob) {
        context.vaultDataStore.edit { prefs ->
            prefs[KEY_BIOMETRIC_ENABLED] = true
            prefs[KEY_BIO_WRAPPED_IV] = blob.ivBase64
            prefs[KEY_BIO_WRAPPED_CT] = blob.ciphertextBase64
        }
    }

    suspend fun getBiometricWrappedKey(): KeystoreSealedBlob? {
        val prefs = context.vaultDataStore.data.first()
        val iv = prefs[KEY_BIO_WRAPPED_IV]
        val ct = prefs[KEY_BIO_WRAPPED_CT]
        return if (!iv.isNullOrBlank() && !ct.isNullOrBlank()) {
            KeystoreSealedBlob(iv, ct)
        } else null
    }

    suspend fun disableBiometricUnlock() {
        keystoreManager.clearBiometricKey()
        context.vaultDataStore.edit { prefs ->
            prefs[KEY_BIOMETRIC_ENABLED] = false
            prefs.remove(KEY_BIO_WRAPPED_IV)
            prefs.remove(KEY_BIO_WRAPPED_CT)
        }
    }

    suspend fun setFlagSecure(enabled: Boolean) {
        context.vaultDataStore.edit { prefs ->
            prefs[KEY_FLAG_SECURE] = enabled
        }
    }

    suspend fun setAutoLockMinutes(minutes: Int) {
        context.vaultDataStore.edit { prefs ->
            prefs[KEY_AUTO_LOCK_MINUTES] = minutes
        }
    }

    suspend fun saveGitHubConfig(
        owner: String,
        repo: String,
        branch: String,
        pat: String?,
        authMethod: GitHubAuthMethod = GitHubAuthMethod.MANUAL_PAT
    ) {
        val sealedPat = if (!pat.isNullOrBlank()) keystoreManager.encryptPat(pat.trim()) else null
        context.vaultDataStore.edit { prefs ->
            prefs[KEY_GH_OWNER] = owner.trim()
            prefs[KEY_GH_REPO] = repo.trim()
            prefs[KEY_GH_BRANCH] = branch.trim().ifBlank { "main" }
            prefs[KEY_GH_AUTH_METHOD] = authMethod.name
            if (sealedPat != null) {
                prefs[KEY_GH_PAT_IV] = sealedPat.ivBase64
                prefs[KEY_GH_PAT_CT] = sealedPat.ciphertextBase64
            }
        }
    }

    suspend fun saveCustomOAuthClientId(clientId: String) {
        val clean = clientId.trim()
        context.vaultDataStore.edit { prefs ->
            if (clean.isEmpty()) {
                prefs.remove(KEY_GH_OAUTH_CLIENT_ID)
            } else {
                prefs[KEY_GH_OAUTH_CLIENT_ID] = clean
            }
        }
    }

    suspend fun getEffectiveOAuthClientId(defaultClientId: String): String {
        val custom = context.vaultDataStore.data.first()[KEY_GH_OAUTH_CLIENT_ID].orEmpty().trim()
        return custom.ifBlank { defaultClientId.trim() }
    }

    suspend fun getDecryptedGitHubPat(): String? {
        val prefs = context.vaultDataStore.data.first()
        val iv = prefs[KEY_GH_PAT_IV]
        val ct = prefs[KEY_GH_PAT_CT]
        if (iv.isNullOrBlank() || ct.isNullOrBlank()) return null
        return try {
            keystoreManager.decryptPat(KeystoreSealedBlob(iv, ct))
        } catch (_: Exception) {
            null
        }
    }

    suspend fun clearGitHubConfig() {
        context.vaultDataStore.edit { prefs ->
            prefs.remove(KEY_GH_OWNER)
            prefs.remove(KEY_GH_REPO)
            prefs.remove(KEY_GH_BRANCH)
            prefs.remove(KEY_GH_PAT_IV)
            prefs.remove(KEY_GH_PAT_CT)
            prefs.remove(KEY_GH_AUTH_METHOD)
            prefs.remove(KEY_GH_LAST_SYNC)
            prefs.remove(KEY_GH_LAST_SUMMARY)
            prefs.remove(KEY_VAULT_META_SHA)
        }
    }

    /**
     * Full account & repository logout: clears vault initialization, metadata, biometric wrapped key,
     * GitHub repository credentials, and Android Keystore keys while keeping device-level settings
     * (custom OAuth Client ID, FLAG_SECURE, auto-lock timeout).
     */
    suspend fun clearAllVaultAccountData() {
        keystoreManager.clearBiometricKey()
        keystoreManager.clearPatKey()
        context.vaultDataStore.edit { prefs ->
            prefs.remove(KEY_VAULT_INITIALIZED)
            prefs.remove(KEY_VAULT_META_JSON)
            prefs.remove(KEY_VAULT_META_SHA)
            prefs.remove(KEY_BIOMETRIC_ENABLED)
            prefs.remove(KEY_BIO_WRAPPED_IV)
            prefs.remove(KEY_BIO_WRAPPED_CT)
            prefs.remove(KEY_GH_OWNER)
            prefs.remove(KEY_GH_REPO)
            prefs.remove(KEY_GH_BRANCH)
            prefs.remove(KEY_GH_PAT_IV)
            prefs.remove(KEY_GH_PAT_CT)
            prefs.remove(KEY_GH_AUTH_METHOD)
            prefs.remove(KEY_GH_LAST_SYNC)
            prefs.remove(KEY_GH_LAST_SUMMARY)
        }
    }

    suspend fun updateLastSync(timestamp: Long, summary: String) {
        context.vaultDataStore.edit { prefs ->
            prefs[KEY_GH_LAST_SYNC] = timestamp
            prefs[KEY_GH_LAST_SUMMARY] = summary
        }
    }
}

