package com.example.viewmodel

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.model.DecryptedVaultItem
import com.example.data.model.VaultCategory
import com.example.data.repository.GitHubSyncRepository
import com.example.data.repository.VaultRepository
import kotlinx.coroutines.Dispatchers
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
    private val syncRepository: GitHubSyncRepository
) : ViewModel() {

    companion object {
        const val MAX_FILE_BYTES = 15L * 1024L * 1024L // 15 MB GitHub Contents safe cap
    }

    private val _searchQuery = MutableStateFlow("")
    private val _selectedFilter = MutableStateFlow(VaultFilter.ALL)
    private val _isAuthBusy = MutableStateFlow(false)
    private val _authError = MutableStateFlow<String?>(null)
    private val _prefillPassword = MutableStateFlow<String?>(null)

    private val _snackbarEvents = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val snackbarEvents: SharedFlow<String> = _snackbarEvents.asSharedFlow()

    private var backgroundedAtMillis: Long = 0L

    private val authStateFlow = combine(
        vaultRepository.preferences.securitySettingsFlow,
        vaultRepository.isUnlockedFlow,
        _isAuthBusy,
        _authError,
        _prefillPassword
    ) { settings, unlocked, busy, error, prefill ->
        AuthSlice(settings, unlocked, busy, error, prefill)
    }

    val uiState: StateFlow<VaultUiState> = combine(
        authStateFlow,
        vaultRepository.decryptedItemsFlow,
        vaultRepository.pendingSyncCountsFlow,
        _searchQuery,
        _selectedFilter
    ) { auth, items, pending, query, filter ->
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
            allItems = items,
            filteredItems = filtered,
            searchQuery = query,
            selectedFilter = filter,
            pendingSyncCounts = pending,
            accountCount = items.count { it.category == VaultCategory.ACCOUNT },
            noteCount = items.count { it.category == VaultCategory.NOTE },
            fileCount = items.count { it.category == VaultCategory.FILE },
            prefillPasswordForNewAccount = auth.prefill
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = VaultUiState()
    )

    private data class AuthSlice(
        val settings: com.example.security.SecuritySettings,
        val unlocked: Boolean,
        val busy: Boolean,
        val error: String?,
        val prefill: String?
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
                _snackbarEvents.tryEmit("Vault restored: ${result.summary}")
            }.onFailure { e ->
                _authError.value = e.message ?: "Restore failed."
            }
            _isAuthBusy.value = false
        }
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

    fun onAppBackgrounded() {
        if (uiState.value.isUnlocked) {
            backgroundedAtMillis = System.currentTimeMillis()
            if (uiState.value.securitySettings.autoLockMinutes == 0) {
                lockVaultNow()
            }
        }
    }

    fun onAppResumed() {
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
        onDone: () -> Unit
    ) {
        viewModelScope.launch {
            val readResult = withContext(Dispatchers.IO) {
                runCatching {
                    val resolver = context.contentResolver
                    var displayName = "encrypted_file"
                    var size = -1L
                    resolver.query(uri, null, null, null, null)?.use { cursor ->
                        val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                        if (cursor.moveToFirst()) {
                            if (nameIdx >= 0) displayName = cursor.getString(nameIdx) ?: displayName
                            if (sizeIdx >= 0) size = cursor.getLong(sizeIdx)
                        }
                    }
                    if (size > MAX_FILE_BYTES) {
                        throw IllegalArgumentException("File exceeds 15 MB GitHub vault limit.")
                    }
                    val bytes = resolver.openInputStream(uri)?.use { stream ->
                        val data = stream.readBytes()
                        if (data.size.toLong() > MAX_FILE_BYTES) {
                            throw IllegalArgumentException("File exceeds 15 MB GitHub vault limit.")
                        }
                        data
                    } ?: throw IllegalStateException("Could not read selected file.")
                    val mime = resolver.getType(uri) ?: "application/octet-stream"
                    Triple(displayName, mime, bytes)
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
                    _snackbarEvents.tryEmit(e.message ?: "Encryption failed.")
                }
            }.onFailure { e ->
                _snackbarEvents.tryEmit(e.message ?: "Failed to import file.")
            }
        }
    }

    fun updateExistingFileMetadata(
        item: DecryptedVaultItem.FileItem,
        title: String,
        notes: String,
        tagsRaw: String,
        isFavorite: Boolean,
        onDone: () -> Unit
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
                _snackbarEvents.tryEmit(e.message ?: "Failed to update file.")
            }
        }
    }

    fun exportDecryptedFile(context: Context, item: DecryptedVaultItem.FileItem, targetUri: Uri) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val bytes = vaultRepository.decodeFileBytes(item)
                    context.contentResolver.openOutputStream(targetUri)?.use { out ->
                        out.write(bytes)
                        out.flush()
                    } ?: throw IllegalStateException("Unable to open export destination.")
                }
            }
            result.onSuccess {
                _snackbarEvents.tryEmit("Decrypted '${item.fileName}' exported successfully.")
            }.onFailure { e ->
                _snackbarEvents.tryEmit(e.message ?: "Failed to export file.")
            }
        }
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
