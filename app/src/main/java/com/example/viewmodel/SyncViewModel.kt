package com.example.viewmodel

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.BuildConfig
import com.example.R
import com.example.data.model.SyncLogEntry
import com.example.data.repository.GitHubOAuthRepository
import com.example.data.repository.GitHubSyncRepository
import com.example.data.repository.VaultRepository
import com.example.security.AppPermissionsHelper
import com.example.security.GitHubAuthMethod
import com.example.security.QrLoginCodec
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
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class SyncViewModel(
    private val vaultRepository: VaultRepository,
    private val syncRepository: GitHubSyncRepository,
    private val oauthRepository: GitHubOAuthRepository,
    private val defaultOAuthClientId: String = BuildConfig.GITHUB_OAUTH_CLIENT_ID
) : ViewModel() {

    private val _isTesting = MutableStateFlow(false)
    private val _isSyncing = MutableStateFlow(false)
    private val _progressLabel = MutableStateFlow("")
    private val _connectionStatus = MutableStateFlow<Pair<String?, Boolean>>(null to false)
    private val _oauthAuthState = MutableStateFlow<GitHubDeviceAuthUiState>(GitHubDeviceAuthUiState.Idle)
    private val _loginQrPayload = MutableStateFlow<String?>(null)
    private val _logs = MutableStateFlow<List<SyncLogEntry>>(emptyList())

    private var oauthJob: Job? = null

    private val _snackbarEvents = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val snackbarEvents: SharedFlow<String> = _snackbarEvents.asSharedFlow()

    val uiState: StateFlow<SyncUiState> = combine(
        vaultRepository.preferences.gitHubConfigFlow,
        vaultRepository.pendingSyncCountsFlow,
        _isTesting,
        _isSyncing,
        _progressLabel,
        _connectionStatus,
        _oauthAuthState,
        _loginQrPayload,
        _logs
    ) { values ->
        val config = values[0] as com.example.security.GitHubRepoConfig
        val pending = values[1] as com.example.data.model.PendingSyncCounts
        val testing = values[2] as Boolean
        val syncing = values[3] as Boolean
        val progress = values[4] as String
        @Suppress("UNCHECKED_CAST")
        val connStatus = values[5] as Pair<String?, Boolean>
        val oauthState = values[6] as GitHubDeviceAuthUiState
        val loginQr = values[7] as String?
        @Suppress("UNCHECKED_CAST")
        val logs = values[8] as List<SyncLogEntry>

        SyncUiState(
            config = config,
            pendingCounts = pending,
            isTestingConnection = testing,
            isSyncing = syncing,
            syncProgressLabel = progress,
            connectionMessage = connStatus.first,
            isConnectionError = connStatus.second,
            oauthAuthState = oauthState,
            hasBuiltInOAuthClientId = defaultOAuthClientId.isNotBlank(),
            loginQrPayload = loginQr,
            logs = logs
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = SyncUiState(hasBuiltInOAuthClientId = defaultOAuthClientId.isNotBlank())
    )

    fun generateEncryptedLoginQr() {
        viewModelScope.launch {
            syncRepository.generateEncryptedLoginQrPayload()
                .onSuccess { qrPayload ->
                    _loginQrPayload.value = qrPayload
                    appendLog("QR READY", "Generated AES-256-GCM encrypted Login QR.", isError = false)
                }
                .onFailure { e ->
                    val msg = e.message ?: "Unable to generate Login QR."
                    appendLog("QR ERR", msg, isError = true)
                    _snackbarEvents.tryEmit(msg)
                }
        }
    }

    fun clearLoginQrPayload() {
        _loginQrPayload.value = null
    }

    fun resetSessionUiState() {
        oauthJob?.cancel()
        oauthJob = null
        _oauthAuthState.value = GitHubDeviceAuthUiState.Idle
        _loginQrPayload.value = null
        _connectionStatus.value = null to false
        _logs.value = emptyList()
    }

    fun saveLoginQrCardToGallery(
        context: Context,
        qrPayload: String,
        onResult: (success: Boolean, message: String) -> Unit = { _, _ -> }
    ) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                    val fileName = "ObsidianVault_LoginQR_$timestamp.png"
                    val brandLogo = runCatching {
                        BitmapFactory.decodeResource(context.resources, R.drawable.obsidian_vault_logo)
                    }.getOrNull()
                    val bitmap = try {
                        QrLoginCodec.generateRecoveryCardBitmap(
                            qrContent = qrPayload,
                            brandLogoBitmap = brandLogo
                        )
                    } finally {
                        brandLogo?.recycle()
                    }
                    try {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            val resolver = context.contentResolver
                            val values = ContentValues().apply {
                                put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                                put(
                                    MediaStore.Images.Media.RELATIVE_PATH,
                                    "${Environment.DIRECTORY_PICTURES}/ObsidianVault"
                                )
                                put(MediaStore.Images.Media.IS_PENDING, 1)
                            }
                            val insertedUri = resolver.insert(
                                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                                values
                            ) ?: throw IllegalStateException("Could not create MediaStore entry for PNG.")

                            try {
                                resolver.openOutputStream(insertedUri)?.use { out ->
                                    check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                                        "Failed to encode QR PNG."
                                    }
                                    out.flush()
                                } ?: throw IllegalStateException("Unable to open image output stream.")

                                val doneValues = ContentValues().apply {
                                    put(MediaStore.Images.Media.IS_PENDING, 0)
                                }
                                resolver.update(insertedUri, doneValues, null, null)
                            } catch (e: Exception) {
                                runCatching { resolver.delete(insertedUri, null, null) }
                                throw e
                            }
                            "Saved to Pictures/ObsidianVault/$fileName"
                        } else {
                            check(AppPermissionsHelper.hasLegacyWriteStoragePermission(context)) {
                                "Storage write permission is required to save PNG on Android 9 and below."
                            }
                            @Suppress("DEPRECATION")
                            val picturesDir = Environment.getExternalStoragePublicDirectory(
                                Environment.DIRECTORY_PICTURES
                            )
                            val targetDir = File(picturesDir, "ObsidianVault")
                            if (!targetDir.exists() && !targetDir.mkdirs()) {
                                throw IllegalStateException("Unable to create Pictures/ObsidianVault folder.")
                            }
                            val outFile = File(targetDir, fileName)
                            FileOutputStream(outFile).use { out ->
                                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                                    "Failed to encode QR PNG."
                                }
                                out.flush()
                            }
                            MediaScannerConnection.scanFile(
                                context.applicationContext,
                                arrayOf(outFile.absolutePath),
                                arrayOf("image/png"),
                                null
                            )
                            "Saved to Pictures/ObsidianVault/$fileName"
                        }
                    } finally {
                        bitmap.recycle()
                    }
                }
            }
            result.onSuccess { msg ->
                appendLog("QR SAVED", msg, isError = false)
                _snackbarEvents.tryEmit(msg)
                onResult(true, msg)
            }.onFailure { e ->
                val msg = e.message ?: "Failed to save Login QR PNG."
                appendLog("QR SAVE ERR", msg, isError = true)
                _snackbarEvents.tryEmit(msg)
                onResult(false, msg)
            }
        }
    }

    fun saveLoginQrCardPng(
        context: Context,
        targetUri: Uri,
        qrPayload: String,
        onResult: (success: Boolean, message: String) -> Unit = { _, _ -> }
    ) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val brandLogo = runCatching {
                        BitmapFactory.decodeResource(context.resources, R.drawable.obsidian_vault_logo)
                    }.getOrNull()
                    val bitmap = try {
                        QrLoginCodec.generateRecoveryCardBitmap(
                            qrContent = qrPayload,
                            brandLogoBitmap = brandLogo
                        )
                    } finally {
                        brandLogo?.recycle()
                    }
                    try {
                        context.contentResolver.openOutputStream(targetUri)?.use { out ->
                            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                                "Failed to encode QR PNG."
                            }
                            out.flush()
                        } ?: throw IllegalStateException("Unable to open destination file.")
                    } finally {
                        bitmap.recycle()
                    }
                }
            }
            result.onSuccess {
                val msg = "Encrypted Login QR saved as PNG."
                appendLog("QR SAVED", msg, isError = false)
                _snackbarEvents.tryEmit(msg)
                onResult(true, msg)
            }.onFailure { e ->
                val msg = e.message ?: "Failed to save Login QR image."
                appendLog("QR SAVE ERR", msg, isError = true)
                _snackbarEvents.tryEmit(msg)
                onResult(false, msg)
            }
        }
    }

    fun saveCustomOAuthClientId(clientId: String) {
        viewModelScope.launch {
            vaultRepository.preferences.saveCustomOAuthClientId(clientId)
            val msg = if (clientId.isBlank()) {
                "Cleared custom GitHub OAuth Client ID."
            } else {
                "Saved GitHub OAuth Client ID for Device Flow."
            }
            if (_oauthAuthState.value is GitHubDeviceAuthUiState.Error) {
                _oauthAuthState.value = GitHubDeviceAuthUiState.Idle
            }
            _connectionStatus.value = msg to false
            appendLog("OAUTH CFG", msg, isError = false)
            _snackbarEvents.tryEmit(msg)
        }
    }

    fun startGitHubDeviceConnect(clientIdOverride: String? = null) {
        oauthJob?.cancel()
        _connectionStatus.value = null to false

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
                    val msg = "GitHub OAuth Client ID is not configured. Set GITHUB_OAUTH_CLIENT_ID in .env or enter it under Advanced Settings below."
                    _oauthAuthState.value = GitHubDeviceAuthUiState.Error(msg)
                    appendLog("OAUTH ERR", msg, isError = true)
                    return@launch
                }

                _oauthAuthState.value = GitHubDeviceAuthUiState.RequestingCode
                val challenge = oauthRepository.requestDeviceCode(effectiveClientId).getOrElse { e ->
                    val msg = e.message ?: "Could not request GitHub verification code."
                    _oauthAuthState.value = GitHubDeviceAuthUiState.Error(msg)
                    appendLog("OAUTH ERR", msg, isError = true)
                    return@launch
                }

                _oauthAuthState.value = GitHubDeviceAuthUiState.WaitingForUser(
                    userCode = challenge.userCode,
                    verificationUri = challenge.verificationUri,
                    expiresAtMillis = challenge.expiresAtMillis,
                    intervalSeconds = challenge.intervalSeconds
                )
                appendLog("OAUTH", "Device code ready (${challenge.userCode}). Waiting for GitHub sign-in…", isError = false)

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
                    val msg = e.message ?: "GitHub authorization did not complete."
                    _oauthAuthState.value = GitHubDeviceAuthUiState.Error(msg)
                    appendLog("OAUTH ERR", msg, isError = true)
                    return@launch
                }

                _oauthAuthState.value = GitHubDeviceAuthUiState.ProvisioningRepo
                val provisioned = oauthRepository.provisionAutoVaultRepository(token).getOrElse { e ->
                    val msg = e.message ?: "Failed to set up automatic vault repository."
                    _oauthAuthState.value = GitHubDeviceAuthUiState.Error(msg)
                    appendLog("AUTO-REPO ERR", msg, isError = true)
                    return@launch
                }

                vaultRepository.preferences.saveGitHubConfig(
                    owner = provisioned.owner,
                    repo = provisioned.repo,
                    branch = provisioned.branch,
                    pat = provisioned.accessToken,
                    authMethod = GitHubAuthMethod.OAUTH_AUTO
                )

                val statusMsg = when {
                    provisioned.repoCreatedNow ->
                        "Created private repo @${provisioned.owner}/${provisioned.repo}. Tap Push to back up your vault."

                    provisioned.hasRemoteVault ->
                        "Connected to @${provisioned.owner}/${provisioned.repo} (existing vault found). Tap Pull to sync."

                    else ->
                        "Connected to @${provisioned.owner}/${provisioned.repo}. Tap Push to initialize cloud vault."
                }
                _oauthAuthState.value = GitHubDeviceAuthUiState.Idle
                _connectionStatus.value = statusMsg to false
                appendLog("OAUTH OK", statusMsg, isError = false)
                _snackbarEvents.tryEmit(statusMsg)
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                val msg = e.message ?: "GitHub connection failed."
                _oauthAuthState.value = GitHubDeviceAuthUiState.Error(msg)
                appendLog("OAUTH ERR", msg, isError = true)
            }
        }
    }

    fun cancelGitHubDeviceConnect() {
        oauthJob?.cancel()
        oauthJob = null
        _oauthAuthState.value = GitHubDeviceAuthUiState.Idle
    }

    fun testConnection(owner: String, repo: String, branch: String, patInput: String) {
        viewModelScope.launch {
            _isTesting.value = true
            _connectionStatus.value = null to false

            val effectivePat = patInput.trim().ifBlank {
                vaultRepository.preferences.getDecryptedGitHubPat().orEmpty()
            }

            syncRepository.testConnection(owner, repo, branch, effectivePat)
                .onSuccess { res ->
                    _connectionStatus.value = res.message to false
                    appendLog("TEST OK", res.message, isError = false)
                }
                .onFailure { e ->
                    val msg = e.message ?: "Connection check failed."
                    _connectionStatus.value = msg to true
                    appendLog("TEST FAIL", msg, isError = true)
                }
            _isTesting.value = false
        }
    }

    fun saveConfig(owner: String, repo: String, branch: String, patInput: String) {
        if (owner.isBlank() || repo.isBlank()) {
            _connectionStatus.value = "GitHub owner and repository name are required." to true
            return
        }
        viewModelScope.launch {
            val existingPat = vaultRepository.preferences.getDecryptedGitHubPat()
            if (patInput.isBlank() && existingPat.isNullOrBlank()) {
                _connectionStatus.value = "Enter a GitHub Personal Access Token." to true
                return@launch
            }
            vaultRepository.preferences.saveGitHubConfig(
                owner = owner,
                repo = repo,
                branch = branch.ifBlank { "main" },
                pat = patInput.ifBlank { null },
                authMethod = GitHubAuthMethod.MANUAL_PAT
            )
            val msg = "Saved ${owner.trim()}/${repo.trim()} (${branch.ifBlank { "main" }}). Token sealed in Android Keystore."
            _connectionStatus.value = msg to false
            appendLog("CONFIG", msg, isError = false)
            _snackbarEvents.tryEmit("GitHub repository config saved securely.")
        }
    }

    fun disconnectRepo() {
        oauthJob?.cancel()
        oauthJob = null
        _oauthAuthState.value = GitHubDeviceAuthUiState.Idle
        _loginQrPayload.value = null
        viewModelScope.launch {
            vaultRepository.preferences.clearGitHubConfig()
            _connectionStatus.value = "Disconnected from GitHub repository." to false
            appendLog("DISCONNECT", "Cleared GitHub config and Keystore token.", isError = false)
            _snackbarEvents.tryEmit("GitHub repository disconnected.")
        }
    }

    fun manualPull() {
        if (_isSyncing.value) return
        viewModelScope.launch {
            _isSyncing.value = true
            _progressLabel.value = "Starting manual Pull…"
            syncRepository.pullFromGitHub { step ->
                _progressLabel.value = step
            }.onSuccess { res ->
                appendLog("PULL", res.summary, isError = false)
                res.notes.forEach { appendLog("NOTE", it, isError = false) }
                _snackbarEvents.tryEmit("Pull complete: ${res.summary}")
            }.onFailure { e ->
                val msg = e.message ?: "Pull from GitHub failed."
                appendLog("PULL ERR", msg, isError = true)
                _snackbarEvents.tryEmit(msg)
            }
            _progressLabel.value = ""
            _isSyncing.value = false
        }
    }

    fun manualPush() {
        if (_isSyncing.value) return
        viewModelScope.launch {
            _isSyncing.value = true
            _progressLabel.value = "Starting manual Push…"
            syncRepository.pushToGitHub { step ->
                _progressLabel.value = step
            }.onSuccess { res ->
                appendLog("PUSH", res.summary, isError = false)
                res.notes.forEach { appendLog("NOTE", it, isError = false) }
                _snackbarEvents.tryEmit("Push complete: ${res.summary}")
            }.onFailure { e ->
                val msg = e.message ?: "Push to GitHub failed."
                appendLog("PUSH ERR", msg, isError = true)
                _snackbarEvents.tryEmit(msg)
            }
            _progressLabel.value = ""
            _isSyncing.value = false
        }
    }

    override fun onCleared() {
        super.onCleared()
        oauthJob?.cancel()
    }

    private fun appendLog(action: String, detail: String, isError: Boolean) {
        val entry = SyncLogEntry(action = action, detail = detail, isError = isError)
        _logs.value = (listOf(entry) + _logs.value).take(25)
    }
}

