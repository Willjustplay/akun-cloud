package com.example.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.model.SyncLogEntry
import com.example.data.repository.GitHubSyncRepository
import com.example.data.repository.VaultRepository
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SyncViewModel(
    private val vaultRepository: VaultRepository,
    private val syncRepository: GitHubSyncRepository
) : ViewModel() {

    private val _isTesting = MutableStateFlow(false)
    private val _isSyncing = MutableStateFlow(false)
    private val _progressLabel = MutableStateFlow("")
    private val _connectionStatus = MutableStateFlow<Pair<String?, Boolean>>(null to false)
    private val _logs = MutableStateFlow<List<SyncLogEntry>>(emptyList())

    private val _snackbarEvents = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val snackbarEvents: SharedFlow<String> = _snackbarEvents.asSharedFlow()

    val uiState: StateFlow<SyncUiState> = combine(
        vaultRepository.preferences.gitHubConfigFlow,
        vaultRepository.pendingSyncCountsFlow,
        _isTesting,
        _isSyncing,
        _progressLabel,
        _connectionStatus,
        _logs
    ) { values ->
        val config = values[0] as com.example.security.GitHubRepoConfig
        val pending = values[1] as com.example.data.model.PendingSyncCounts
        val testing = values[2] as Boolean
        val syncing = values[3] as Boolean
        val progress = values[4] as String
        @Suppress("UNCHECKED_CAST")
        val connStatus = values[5] as Pair<String?, Boolean>
        @Suppress("UNCHECKED_CAST")
        val logs = values[6] as List<SyncLogEntry>

        SyncUiState(
            config = config,
            pendingCounts = pending,
            isTestingConnection = testing,
            isSyncing = syncing,
            syncProgressLabel = progress,
            connectionMessage = connStatus.first,
            isConnectionError = connStatus.second,
            logs = logs
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = SyncUiState()
    )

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
                pat = patInput.ifBlank { null }
            )
            val msg = "Saved ${owner.trim()}/${repo.trim()} (${branch.ifBlank { "main" }}). Token sealed in Android Keystore."
            _connectionStatus.value = msg to false
            appendLog("CONFIG", msg, isError = false)
            _snackbarEvents.tryEmit("GitHub repository config saved securely.")
        }
    }

    fun disconnectRepo() {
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

    private fun appendLog(action: String, detail: String, isError: Boolean) {
        val entry = SyncLogEntry(action = action, detail = detail, isError = isError)
        _logs.value = (listOf(entry) + _logs.value).take(25)
    }
}
