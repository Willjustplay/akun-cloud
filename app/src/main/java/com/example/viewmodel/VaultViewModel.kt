package com.example.viewmodel

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.BuildConfig
import com.example.data.model.DecryptedVaultItem
import com.example.data.model.VaultCategory
import com.example.data.repository.GitHubOAuthRepository
import com.example.data.repository.GitHubSyncRepository
import com.example.data.repository.ProvisionedGitHubRepo
import com.example.data.repository.VaultRepository
import com.example.security.GitHubRepoConfig
import com.example.security.QrLoginCodec
import com.example.security.VaultFileHelper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class VaultViewModel(
    private val vaultRepository: VaultRepository,
    private val syncRepository: GitHubSyncRepository,
    private val oauthRepository: GitHubOAuthRepository,
    private val defaultOAuthClientId: String = BuildConfig.GITHUB_OAUTH_CLIENT_ID
) : ViewModel() {

    companion object {
        const val MAX_FILE_BYTES = 15L * 1024L * 1024L // 15 MB GitHub Contents safe cap
    }

    private val _searchQuery = MutableStateFlow("")
    private val _selectedFilter = MutableStateFlow(VaultFilter.ALL)
    private val _isAuthBusy = MutableStateFlow(false)
    private val _authError = MutableStateFlow<String?>(null)
    private val _prefillPassword = MutableStateFlow<String?>(null)
    private val _oauthAuthState = MutableStateFlow<GitHubDeviceAuthUiState>(GitHubDeviceAuthUiState.Idle)
    private val _hasScannedLoginQr = MutableStateFlow(false)

    private var oauthJob: Job? = null
    // Kept private inside ViewModel so raw OAuth tokens / scanned QR payloads stay out of UI snapshots
    private var pendingProvisionedRepo: ProvisionedGitHubRepo? = null
    private var pendingScannedQrRaw: String? = null

    private val _snackbarEvents = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val snackbarEvents: SharedFlow<String> = _snackbarEvents.asSharedFlow()

    private var backgroundedAtMillis: Long = 0L
    @Volatile
    private var suppressNextAutoLock: Boolean = false

    private val authStateFlow = combine(
        vaultRepository.preferences.securitySettingsFlow,
        vaultRepository.isUnlockedFlow,
        _isAuthBusy,
        _authError,
        _prefillPassword
    ) { settings, unlocked, busy, error, prefill ->
        AuthSlice(settings, unlocked, busy, error, prefill)
    }

    private val githubSliceFlow = combine(
        vaultRepository.preferences.gitHubConfigFlow,
        _oauthAuthState,
        _hasScannedLoginQr
    ) { config, oauthState, hasQr ->
        GitHubSlice(config, oauthState, hasQr)
    }

    private val vaultContentFlow = combine(
        vaultRepository.decryptedItemsFlow,
        vaultRepository.pendingSyncCountsFlow,
        _searchQuery,
        _selectedFilter
    ) { items, pending, query, filter ->
        VaultContentSlice(items, pending, query, filter)
    }

    val uiState: StateFlow<VaultUiState> = combine(
        authStateFlow,
        githubSliceFlow,
        vaultContentFlow
    ) { auth, gh, content ->
        val items = content.items
        val query = content.query
        val filter = content.filter
        val filtered = items.filter { item ->
            val matchesFilter = when (filter) {
                VaultFilter.ALL -> true
                VaultFilter.ACCOUNTS -> item.category == VaultCategory.ACCOUNT
                VaultFilter.NOTES -> item.category == VaultCategory.NOTE
                VaultFilter.FILES -> item.category == VaultCategory.FILE
                VaultFilter.FAVORITES -> item.isFavorite
            }
            val q = query.trim()
            val matchesQuery = q.isEmpty() || matchesSearch(item, q)
            matchesFilter && matchesQuery
        }
        VaultUiState(
            isInitialized = auth.settings.isVaultInitialized,
            isUnlocked = auth.unlocked,
            isAuthBusy = auth.busy,
            authError = auth.error,
            securitySettings = auth.settings,
            gitHubConfig = gh.config,
            oauthAuthState = gh.oauthState,
            hasBuiltInOAuthClientId = defaultOAuthClientId.isNotBlank(),
            hasScannedLoginQr = gh.hasScannedQr,
            allItems = items,
            filteredItems = filtered,
            searchQuery = query,
            selectedFilter = filter,
            pendingSyncCounts = content.pending,
            accountCount = items.count { it.category == VaultCategory.ACCOUNT },
            noteCount = items.count { it.category == VaultCategory.NOTE },
            fileCount = items.count { it.category == VaultCategory.FILE },
            prefillPasswordForNewAccount = auth.prefill
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = VaultUiState(hasBuiltInOAuthClientId = defaultOAuthClientId.isNotBlank())
    )

    private data class AuthSlice(
        val settings: com.example.security.SecuritySettings,
        val unlocked: Boolean,
        val busy: Boolean,
        val error: String?,
        val prefill: String?
    )

    private data class GitHubSlice(
        val config: GitHubRepoConfig,
        val oauthState: GitHubDeviceAuthUiState,
        val hasScannedQr: Boolean
    )

    private data class VaultContentSlice(
        val items: List<DecryptedVaultItem>,
        val pending: com.example.data.model.PendingSyncCounts,
        val query: String,
        val filter: VaultFilter
    )

    fun clearAuthError() {
        _authError.value = null
    }

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun selectFilter(filter: VaultFilter) {
        _selectedFilter.value = filter
    }

    fun setPrefillPasswordForNewAccount(password: String?) {
        _prefillPassword.value = password
    }

    fun saveCustomOAuthClientId(clientId: String) {
        viewModelScope.launch {
            vaultRepository.preferences.saveCustomOAuthClientId(clientId)
            if (_oauthAuthState.value is GitHubDeviceAuthUiState.Error) {
                _oauthAuthState.value = GitHubDeviceAuthUiState.Idle
            }
            _snackbarEvents.tryEmit(
                if (clientId.isBlank()) "Cleared custom OAuth Client ID."
                else "Saved GitHub OAuth Client ID."
            )
        }
    }

    fun startGitHubDeviceLogin(clientIdOverride: String? = null) {
        oauthJob?.cancel()
        pendingProvisionedRepo = null
        _authError.value = null

        oauthJob = viewModelScope.launch {
            try {
                val overrideTrimmed = clientIdOverride?.trim().orEmpty()
                if (overrideTrimmed.isNotBlank()) {
                    vaultRepository.preferences.saveCustomOAuthClientId(overrideTrimmed)
                }

                val effectiveClientId = overrideTrimmed.ifBlank {
                    vaultRepository.preferences.getEffectiveOAuthClientId(defaultOAuthClientId)
                }
                if (effectiveClientId.isBlank()) {
                    _oauthAuthState.value = GitHubDeviceAuthUiState.Error(
                        "GitHub OAuth Client ID is not configured yet. Set GITHUB_OAUTH_CLIENT_ID in .env or enter it under Advanced Settings below."
                    )
                    return@launch
                }

                _oauthAuthState.value = GitHubDeviceAuthUiState.RequestingCode
                val challenge = oauthRepository.requestDeviceCode(effectiveClientId).getOrElse { e ->
                    _oauthAuthState.value = GitHubDeviceAuthUiState.Error(
                        e.message ?: "Could not request GitHub verification code."
                    )
                    return@launch
                }

                _oauthAuthState.value = GitHubDeviceAuthUiState.WaitingForUser(
                    userCode = challenge.userCode,
                    verificationUri = challenge.verificationUri,
                    expiresAtMillis = challenge.expiresAtMillis,
                    intervalSeconds = challenge.intervalSeconds
                )

                val token = oauthRepository.pollForAccessToken(
                    clientId = effectiveClientId,
                    challenge = challenge,
                    onIntervalUpdated = { newInterval ->
                        val current = _oauthAuthState.value
                        if (current is GitHubDeviceAuthUiState.WaitingForUser) {
                            _oauthAuthState.value = current.copy(intervalSeconds = newInterval)
                        }
                    }
                ).getOrElse { e ->
                    _oauthAuthState.value = GitHubDeviceAuthUiState.Error(
                        e.message ?: "GitHub authorization did not complete."
                    )
                    return@launch
                }

                _oauthAuthState.value = GitHubDeviceAuthUiState.ProvisioningRepo
                val provisioned = oauthRepository.provisionAutoVaultRepository(token).getOrElse { e ->
                    _oauthAuthState.value = GitHubDeviceAuthUiState.Error(
                        e.message ?: "Failed to set up automatic vault repository."
                    )
                    return@launch
                }

                pendingProvisionedRepo = provisioned
                _oauthAuthState.value = GitHubDeviceAuthUiState.Ready(
                    owner = provisioned.owner,
                    repo = provisioned.repo,
                    branch = provisioned.branch,
                    isPrivate = provisioned.isPrivate,
                    repoCreatedNow = provisioned.repoCreatedNow,
                    hasRemoteVault = provisioned.hasRemoteVault
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                _oauthAuthState.value = GitHubDeviceAuthUiState.Error(
                    e.message ?: "GitHub Sign-In failed."
                )
            }
        }
    }

    fun cancelGitHubDeviceLogin() {
        oauthJob?.cancel()
        oauthJob = null
        pendingProvisionedRepo = null
        _oauthAuthState.value = GitHubDeviceAuthUiState.Idle
        _authError.value = null
    }

    fun completeOAuthVaultSetup(
        masterPassword: String,
        confirmPassword: String,
        enableBiometric: Boolean
    ) {
        val provisioned = pendingProvisionedRepo
        if (provisioned == null) {
            _authError.value = "GitHub session expired. Please sign in with GitHub again."
            _oauthAuthState.value = GitHubDeviceAuthUiState.Idle
            return
        }

        if (provisioned.hasRemoteVault) {
            if (masterPassword.isBlank()) {
                _authError.value = "Enter your Master Password to decrypt your cloud vault."
                return
            }
            viewModelScope.launch {
                _isAuthBusy.value = true
                _authError.value = null
                syncRepository.completeOAuthRestore(
                    provisioned = provisioned,
                    masterPassword = masterPassword,
                    enableBiometric = enableBiometric
                ).onSuccess { result ->
                    pendingProvisionedRepo = null
                    _oauthAuthState.value = GitHubDeviceAuthUiState.Idle
                    _snackbarEvents.tryEmit("Restored @${provisioned.owner}/${provisioned.repo}: ${result.summary}")
                }.onFailure { e ->
                    _authError.value = e.message ?: "Failed to unlock cloud vault."
                }
                _isAuthBusy.value = false
            }
        } else {
            if (masterPassword.length < 8) {
                _authError.value = "Master Password must be at least 8 characters."
                return
            }
            if (masterPassword != confirmPassword) {
                _authError.value = "Master Passwords do not match."
                return
            }
            viewModelScope.launch {
                _isAuthBusy.value = true
                _authError.value = null
                syncRepository.completeOAuthNewVault(
                    provisioned = provisioned,
                    masterPassword = masterPassword,
                    enableBiometric = enableBiometric
                ).onSuccess { message ->
                    pendingProvisionedRepo = null
                    _oauthAuthState.value = GitHubDeviceAuthUiState.Idle
                    _snackbarEvents.tryEmit(message)
                }.onFailure { e ->
                    _authError.value = e.message ?: "Failed to initialize cloud vault."
                }
                _isAuthBusy.value = false
            }
        }
    }

    fun onLoginQrScanned(rawQrText: String): String? {
        val parsed = QrLoginCodec.parseEnvelope(rawQrText)
        return parsed.fold(
            onSuccess = {
                cancelGitHubDeviceLogin()
                pendingScannedQrRaw = rawQrText.trim()
                _hasScannedLoginQr.value = true
                _authError.value = null
                null
            },
            onFailure = { e ->
                e.message ?: "Invalid ObsidianVault Login QR."
            }
        )
    }

    fun clearScannedLoginQr() {
        pendingScannedQrRaw = null
        _hasScannedLoginQr.value = false
        _authError.value = null
    }

    fun restoreFromScannedLoginQr(masterPassword: String, enableBiometric: Boolean) {
        val rawQr = pendingScannedQrRaw
        if (rawQr.isNullOrBlank()) {
            _authError.value = "Scan an Encrypted Login QR first."
            _hasScannedLoginQr.value = false
            return
        }
        if (masterPassword.isBlank()) {
            _authError.value = "Enter your Master Password to decrypt this Login QR."
            return
        }
        viewModelScope.launch {
            _isAuthBusy.value = true
            _authError.value = null
            syncRepository.restoreFromEncryptedLoginQr(
                rawQrText = rawQr,
                masterPassword = masterPassword,
                enableBiometric = enableBiometric
            ).onSuccess { result ->
                pendingScannedQrRaw = null
                _hasScannedLoginQr.value = false
                cancelGitHubDeviceLogin()
                _snackbarEvents.tryEmit("Vault restored via Login QR: ${result.summary}")
            }.onFailure { e ->
                _authError.value = e.message ?: "QR login failed."
            }
            _isAuthBusy.value = false
        }
    }

    fun createVault(masterPassword: String, confirmPassword: String, enableBiometric: Boolean) {
        if (masterPassword.length < 8) {
            _authError.value = "Master Password must be at least 8 characters."
            return
        }
        if (masterPassword != confirmPassword) {
            _authError.value = "Master Passwords do not match."
            return
        }
        viewModelScope.launch {
            _isAuthBusy.value = true
            _authError.value = null
            vaultRepository.initializeNewVault(masterPassword, enableBiometric)
                .onSuccess {
                    cancelGitHubDeviceLogin()
                    clearScannedLoginQr()
                    _snackbarEvents.tryEmit("Vault created with AES-256-GCM encryption.")
                }
                .onFailure { e ->
                    _authError.value = e.message ?: "Failed to create vault."
                }
            _isAuthBusy.value = false
        }
    }

    fun restoreVaultFromGitHub(
        owner: String,
        repo: String,
        branch: String,
        pat: String,
        masterPassword: String,
        enableBiometric: Boolean
    ) {
        viewModelScope.launch {
            _isAuthBusy.value = true
            _authError.value = null
            syncRepository.restoreFromGitHub(
                owner = owner,
                repo = repo,
                branch = branch,
                pat = pat,
                masterPassword = masterPassword,
                enableBiometric = enableBiometric
            ).onSuccess { result ->
                cancelGitHubDeviceLogin()
                clearScannedLoginQr()
                _snackbarEvents.tryEmit("Vault restored: ${result.summary}")
            }.onFailure { e ->
                _authError.value = e.message ?: "Restore failed."
            }
            _isAuthBusy.value = false
        }
    }

    override fun onCleared() {
        super.onCleared()
        oauthJob?.cancel()
        pendingProvisionedRepo = null
        pendingScannedQrRaw = null
    }


    fun unlockWithMasterPassword(password: String) {
        if (password.isBlank()) {
            _authError.value = "Enter your Master Password."
            return
        }
        viewModelScope.launch {
            _isAuthBusy.value = true
            _authError.value = null
            vaultRepository.unlockWithPassword(password)
                .onFailure { e ->
                    _authError.value = e.message ?: "Unlock failed."
                }
            _isAuthBusy.value = false
        }
    }

    fun unlockAfterBiometricSuccess() {
        viewModelScope.launch {
            _isAuthBusy.value = true
            _authError.value = null
            vaultRepository.unlockWithBiometrics()
                .onFailure { e ->
                    _authError.value = e.message ?: "Biometric unlock failed."
                }
            _isAuthBusy.value = false
        }
    }

    fun lockVaultNow() {
        vaultRepository.lockVault()
        _searchQuery.value = ""
        _authError.value = null
    }

    fun logoutAccountAndRepository() {
        cancelGitHubDeviceLogin()
        clearScannedLoginQr()
        _searchQuery.value = ""
        _selectedFilter.value = VaultFilter.ALL
        _prefillPassword.value = null
        _authError.value = null
        viewModelScope.launch {
            vaultRepository.logoutAndResetLocalVault()
            _snackbarEvents.tryEmit("Logged out of account & repository.")
        }
    }

    fun suppressNextBackgroundAutoLock() {
        suppressNextAutoLock = true
    }

    fun onAppBackgrounded() {
        if (suppressNextAutoLock) {
            backgroundedAtMillis = 0L
            return
        }
        if (uiState.value.isUnlocked) {
            backgroundedAtMillis = System.currentTimeMillis()
            if (uiState.value.securitySettings.autoLockMinutes == 0) {
                lockVaultNow()
            }
        }
    }

    fun onAppResumed() {
        if (suppressNextAutoLock) {
            suppressNextAutoLock = false
            backgroundedAtMillis = 0L
            return
        }
        val minutes = uiState.value.securitySettings.autoLockMinutes
        if (uiState.value.isUnlocked && minutes > 0 && backgroundedAtMillis > 0L) {
            val elapsedMs = System.currentTimeMillis() - backgroundedAtMillis
            if (elapsedMs >= minutes * 60_000L) {
                lockVaultNow()
            }
        }
        backgroundedAtMillis = 0L
    }

    fun saveAccount(
        existingId: String?,
        title: String,
        username: String,
        password: String,
        url: String,
        notes: String,
        tagsRaw: String,
        isFavorite: Boolean,
        onDone: () -> Unit
    ) {
        if (title.isBlank()) {
            _snackbarEvents.tryEmit("Account title is required.")
            return
        }
        val tags = tagsRaw.split(",").map { it.trim() }.filter { it.isNotEmpty() }
        viewModelScope.launch {
            vaultRepository.saveAccount(
                existingId = existingId,
                title = title,
                username = username,
                password = password,
                url = url,
                notes = notes,
                tags = tags,
                isFavorite = isFavorite
            ).onSuccess {
                _snackbarEvents.tryEmit(if (existingId == null) "Account encrypted & saved." else "Account updated.")
                onDone()
            }.onFailure { e ->
                _snackbarEvents.tryEmit(e.message ?: "Failed to save account.")
            }
        }
    }

    fun saveNote(
        existingId: String?,
        title: String,
        content: String,
        tagsRaw: String,
        isFavorite: Boolean,
        onDone: () -> Unit
    ) {
        if (title.isBlank()) {
            _snackbarEvents.tryEmit("Note title is required.")
            return
        }
        val tags = tagsRaw.split(",").map { it.trim() }.filter { it.isNotEmpty() }
        viewModelScope.launch {
            vaultRepository.saveNote(
                existingId = existingId,
                title = title,
                content = content,
                tags = tags,
                isFavorite = isFavorite
            ).onSuccess {
                _snackbarEvents.tryEmit(if (existingId == null) "Note encrypted & saved." else "Note updated.")
                onDone()
            }.onFailure { e ->
                _snackbarEvents.tryEmit(e.message ?: "Failed to save note.")
            }
        }
    }

    fun importAndEncryptFile(
        context: Context,
        uri: Uri,
        existingId: String?,
        customTitle: String,
        notes: String,
        tagsRaw: String,
        isFavorite: Boolean,
        onDone: () -> Unit,
        onError: (String) -> Unit = {}
    ) {
        val appContext = context.applicationContext
        viewModelScope.launch {
            val readResult = withContext(Dispatchers.IO) {
                runCatching {
                    val metadata = VaultFileHelper.resolvePickedFileMetadata(appContext, uri)
                    if (metadata.sizeBytes > MAX_FILE_BYTES) {
                        throw IllegalArgumentException("File exceeds 15 MB GitHub vault limit.")
                    }
                    val bytes = VaultFileHelper.readFileBytesWithLimit(appContext, uri, MAX_FILE_BYTES)
                    Triple(metadata.displayName, metadata.mimeType, bytes)
                }
            }

            readResult.onSuccess { (fileName, mime, bytes) ->
                val tags = tagsRaw.split(",").map { it.trim() }.filter { it.isNotEmpty() }
                vaultRepository.saveFile(
                    existingId = existingId,
                    title = customTitle.ifBlank { fileName },
                    fileName = fileName,
                    mimeType = mime,
                    rawBytes = bytes,
                    existingBase64Content = null,
                    fileSizeBytes = bytes.size.toLong(),
                    notes = notes,
                    tags = tags,
                    isFavorite = isFavorite
                ).onSuccess {
                    _snackbarEvents.tryEmit("File '$fileName' encrypted with AES-256-GCM.")
                    onDone()
                }.onFailure { e ->
                    val msg = formatFileError(e, "Encryption failed.")
                    _snackbarEvents.tryEmit(msg)
                    onError(msg)
                }
            }.onFailure { e ->
                val msg = formatFileError(e, "Failed to import file.")
                _snackbarEvents.tryEmit(msg)
                onError(msg)
            }
        }
    }

    fun updateExistingFileMetadata(
        item: DecryptedVaultItem.FileItem,
        title: String,
        notes: String,
        tagsRaw: String,
        isFavorite: Boolean,
        onDone: () -> Unit,
        onError: (String) -> Unit = {}
    ) {
        val tags = tagsRaw.split(",").map { it.trim() }.filter { it.isNotEmpty() }
        viewModelScope.launch {
            vaultRepository.saveFile(
                existingId = item.id,
                title = title,
                fileName = item.fileName,
                mimeType = item.mimeType,
                rawBytes = null,
                existingBase64Content = item.base64Content,
                fileSizeBytes = item.fileSizeBytes,
                notes = notes,
                tags = tags,
                isFavorite = isFavorite
            ).onSuccess {
                _snackbarEvents.tryEmit("File metadata updated.")
                onDone()
            }.onFailure { e ->
                val msg = formatFileError(e, "Failed to update file.")
                _snackbarEvents.tryEmit(msg)
                onError(msg)
            }
        }
    }

    fun exportDecryptedFile(context: Context, item: DecryptedVaultItem.FileItem, targetUri: Uri) {
        val appContext = context.applicationContext
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val bytes = vaultRepository.decodeFileBytes(item)
                    appContext.contentResolver.openOutputStream(targetUri)?.use { out ->
                        out.write(bytes)
                        out.flush()
                    } ?: throw IllegalStateException("Unable to open export destination.")
                }
            }
            result.onSuccess {
                _snackbarEvents.tryEmit("Decrypted '${item.fileName}' exported successfully.")
            }.onFailure { e ->
                _snackbarEvents.tryEmit(formatFileError(e, "Failed to export file."))
            }
        }
    }

    fun exportDecryptedFileToDownloads(context: Context, item: DecryptedVaultItem.FileItem) {
        val appContext = context.applicationContext
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val bytes = vaultRepository.decodeFileBytes(item)
                    VaultFileHelper.saveBytesToDownloadsFolder(
                        context = appContext,
                        fileName = item.fileName,
                        mimeType = item.mimeType,
                        bytes = bytes
                    )
                }
            }
            result.onSuccess { savedPath ->
                _snackbarEvents.tryEmit("Decrypted file saved to $savedPath.")
            }.onFailure { e ->
                _snackbarEvents.tryEmit(formatFileError(e, "Failed to save file to Downloads."))
            }
        }
    }

    private fun formatFileError(error: Throwable, fallback: String): String = when (error) {
        is OutOfMemoryError -> "Not enough memory to process this file right now. Close other apps or choose a smaller file."
        else -> error.message?.takeIf { it.isNotBlank() } ?: fallback
    }

    fun toggleFavorite(item: DecryptedVaultItem) {
        viewModelScope.launch {
            vaultRepository.toggleFavorite(item)
        }
    }

    fun deleteItem(id: String) {
        viewModelScope.launch {
            vaultRepository.deleteItem(id)
                .onSuccess {
                    _snackbarEvents.tryEmit("Item deleted (Push to sync deletion to GitHub).")
                }
        }
    }

    fun resolveConflict(itemId: String, keepLocal: Boolean) {
        viewModelScope.launch {
            syncRepository.resolveConflict(itemId, keepLocal)
                .onSuccess {
                    _snackbarEvents.tryEmit(
                        if (keepLocal) "Kept local version — Push to update GitHub."
                        else "Restored remote GitHub version."
                    )
                }
                .onFailure { e ->
                    _snackbarEvents.tryEmit(e.message ?: "Conflict resolution failed.")
                }
        }
    }

    fun onBiometricToggleEnabledAfterAuth() {
        viewModelScope.launch {
            vaultRepository.enableBiometricsForActiveSession()
                .onSuccess {
                    _snackbarEvents.tryEmit("Biometric unlock enabled via Android Keystore.")
                }
                .onFailure { e ->
                    _snackbarEvents.tryEmit(e.message ?: "Failed to enable biometric unlock.")
                }
        }
    }

    fun disableBiometrics() {
        viewModelScope.launch {
            vaultRepository.disableBiometrics()
            _snackbarEvents.tryEmit("Biometric unlock disabled.")
        }
    }

    fun setFlagSecure(enabled: Boolean) {
        viewModelScope.launch {
            vaultRepository.preferences.setFlagSecure(enabled)
            _snackbarEvents.tryEmit(
                if (enabled) "Screenshot protection enabled." else "Screenshot protection disabled."
            )
        }
    }

    fun setAutoLockMinutes(minutes: Int) {
        viewModelScope.launch {
            vaultRepository.preferences.setAutoLockMinutes(minutes)
        }
    }

    fun changeMasterPassword(
        currentPassword: String,
        newPassword: String,
        confirmNewPassword: String,
        onSuccess: () -> Unit
    ) {
        if (newPassword.length < 8) {
            _snackbarEvents.tryEmit("New Master Password must be at least 8 characters.")
            return
        }
        if (newPassword != confirmNewPassword) {
            _snackbarEvents.tryEmit("New passwords do not match.")
            return
        }
        viewModelScope.launch {
            vaultRepository.changeMasterPassword(currentPassword, newPassword)
                .onSuccess { count ->
                    _snackbarEvents.tryEmit("Re-encrypted $count items. Push to update GitHub.")
                    onSuccess()
                }
                .onFailure { e ->
                    _snackbarEvents.tryEmit(e.message ?: "Password change failed.")
                }
        }
    }

    fun decodeFilePreviewText(item: DecryptedVaultItem.FileItem): String? {
        if (!item.mimeType.startsWith("text/") &&
            !item.fileName.endsWith(".txt", true) &&
            !item.fileName.endsWith(".md", true) &&
            !item.fileName.endsWith(".json", true) &&
            !item.fileName.endsWith(".env", true) &&
            !item.fileName.endsWith(".pem", true)
        ) return null
        if (item.fileSizeBytes > 512_000L) return null
        return runCatching {
            String(vaultRepository.decodeFileBytes(item), Charsets.UTF_8)
        }.getOrNull()
    }

    fun notifyMessage(message: String) {
        _snackbarEvents.tryEmit(message)
    }

    private fun matchesSearch(item: DecryptedVaultItem, query: String): Boolean {
        if (item.title.contains(query, ignoreCase = true)) return true
        if (item.tags.any { it.contains(query, ignoreCase = true) }) return true
        return when (item) {
            is DecryptedVaultItem.AccountItem ->
                item.username.contains(query, ignoreCase = true) ||
                    item.url.contains(query, ignoreCase = true) ||
                    item.notes.contains(query, ignoreCase = true)

            is DecryptedVaultItem.NoteItem ->
                item.content.contains(query, ignoreCase = true)

            is DecryptedVaultItem.FileItem ->
                item.fileName.contains(query, ignoreCase = true) ||
                    item.notes.contains(query, ignoreCase = true)
        }
    }
}
