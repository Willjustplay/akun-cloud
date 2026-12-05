package com.example.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.Password
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.outlined.CloudSync
import androidx.compose.material.icons.outlined.Password
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.model.DecryptedVaultItem
import com.example.security.AppPermissionsHelper
import com.example.security.BiometricAvailability
import com.example.ui.components.LoginQrDisplayDialog
import com.example.ui.screens.AccountEditorDialog
import com.example.ui.screens.AuthLockScreen
import com.example.ui.screens.FileEditorDialog
import com.example.ui.screens.GeneratorScreen
import com.example.ui.screens.GitHubSyncScreen
import com.example.ui.screens.ItemDetailDialog
import com.example.ui.screens.NoteEditorDialog
import com.example.ui.screens.PermissionGateScreen
import com.example.ui.screens.SecurityScreen
import com.example.ui.screens.VaultDashboardScreen
import com.example.viewmodel.GeneratorViewModel
import com.example.viewmodel.MainTab
import com.example.viewmodel.SyncViewModel
import com.example.viewmodel.VaultViewModel
import kotlinx.coroutines.flow.merge

private sealed interface ActiveModal {
    data object None : ActiveModal
    data class ViewDetail(val itemId: String) : ActiveModal
    data class EditAccount(val existing: DecryptedVaultItem.AccountItem?, val prefillPassword: String? = null) : ActiveModal
    data class EditNote(val existing: DecryptedVaultItem.NoteItem?) : ActiveModal
    data class EditFile(val existing: DecryptedVaultItem.FileItem?) : ActiveModal
}

@Composable
fun ObsidianVaultApp(
    vaultViewModel: VaultViewModel,
    syncViewModel: SyncViewModel,
    generatorViewModel: GeneratorViewModel,
    biometricAvailability: BiometricAvailability,
    onRequestBiometricUnlock: () -> Unit,
    onRequestEnableBiometrics: () -> Unit
) {
    val context = LocalContext.current
    val vaultState by vaultViewModel.uiState.collectAsStateWithLifecycle()
    val syncState by syncViewModel.uiState.collectAsStateWithLifecycle()
    val generatorState by generatorViewModel.uiState.collectAsStateWithLifecycle()

    var startupPermissionsSatisfied by rememberSaveable {
        mutableStateOf(AppPermissionsHelper.hasAllStartupPermissions(context))
    }
    var startupPermissionsBypassed by rememberSaveable { mutableStateOf(false) }

    val snackbarHostState = remember { SnackbarHostState() }
    var currentTab by rememberSaveable { mutableStateOf(MainTab.VAULT) }
    var activeModal by remember { mutableStateOf<ActiveModal>(ActiveModal.None) }

    LaunchedEffect(Unit) {
        merge(vaultViewModel.snackbarEvents, syncViewModel.snackbarEvents).collect { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    // Clear active modal & QR dialog if vault locks
    LaunchedEffect(vaultState.isUnlocked) {
        if (!vaultState.isUnlocked) {
            activeModal = ActiveModal.None
            currentTab = MainTab.VAULT
            syncViewModel.clearLoginQrPayload()
        }
    }

    // Request required Camera & Photos/Storage permissions before opening the app
    if (!startupPermissionsSatisfied && !startupPermissionsBypassed) {
        PermissionGateScreen(
            onPermissionsResolved = { startupPermissionsSatisfied = true },
            onContinueAnyway = { startupPermissionsBypassed = true }
        )
        return
    }

    if (!vaultState.isUnlocked) {
        Box(modifier = Modifier.fillMaxSize()) {
            AuthLockScreen(
                uiState = vaultState,
                biometricAvailability = biometricAvailability,
                onStartGitHubLogin = { clientId ->
                    vaultViewModel.startGitHubDeviceLogin(clientId)
                },
                onCancelGitHubLogin = {
                    vaultViewModel.cancelGitHubDeviceLogin()
                },
                onCompleteOAuthSetup = { pwd, confirm, bio ->
                    vaultViewModel.completeOAuthVaultSetup(pwd, confirm, bio)
                },
                onSaveCustomOAuthClientId = { clientId ->
                    vaultViewModel.saveCustomOAuthClientId(clientId)
                },
                onValidateScannedQr = { rawQr ->
                    vaultViewModel.onLoginQrScanned(rawQr)
                },
                onRestoreFromScannedQr = { pwd, bio ->
                    vaultViewModel.restoreFromScannedLoginQr(pwd, bio)
                },
                onClearScannedQr = {
                    vaultViewModel.clearScannedLoginQr()
                },
                onCreateVault = { pwd, confirm, bio ->
                    vaultViewModel.createVault(pwd, confirm, bio)
                },
                onRestoreFromGitHub = { owner, repo, branch, pat, pwd, bio ->
                    vaultViewModel.restoreVaultFromGitHub(owner, repo, branch, pat, pwd, bio)
                },
                onUnlockWithPassword = { pwd ->
                    vaultViewModel.unlockWithMasterPassword(pwd)
                },
                onRequestBiometricUnlock = onRequestBiometricUnlock,
                onClearError = { vaultViewModel.clearAuthError() },
                onNotice = { msg -> vaultViewModel.notifyMessage(msg) }
            )
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier
                    .align(androidx.compose.ui.Alignment.BottomCenter)
                    .padding(bottom = 16.dp)
            )
        }
        return
    }

    // Back button returns from secondary tabs to main Vault tab
    if (currentTab != MainTab.VAULT) {
        BackHandler {
            currentTab = MainTab.VAULT
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 680.dp

        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            bottomBar = {
                if (!useRail) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                        tonalElevation = 4.dp
                    ) {
                        MainTab.entries.forEach { tab ->
                            val selected = currentTab == tab
                            NavigationBarItem(
                                selected = selected,
                                onClick = { currentTab = tab },
                                icon = {
                                    TabIconWithBadge(
                                        tab = tab,
                                        selected = selected,
                                        pendingSyncCount = vaultState.pendingSyncCounts.totalPending
                                    )
                                },
                                label = { Text(tab.label) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.primary,
                                    selectedTextColor = MaterialTheme.colorScheme.primary,
                                    indicatorColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)
                                ),
                                modifier = Modifier.testTag("nav_${tab.route}")
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxHeight()
                    ) {
                        MainTab.entries.forEach { tab ->
                            val selected = currentTab == tab
                            NavigationRailItem(
                                selected = selected,
                                onClick = { currentTab = tab },
                                icon = {
                                    TabIconWithBadge(
                                        tab = tab,
                                        selected = selected,
                                        pendingSyncCount = vaultState.pendingSyncCounts.totalPending
                                    )
                                },
                                label = { Text(tab.label) },
                                modifier = Modifier.testTag("rail_${tab.route}")
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    when (currentTab) {
                        MainTab.VAULT -> VaultDashboardScreen(
                            uiState = vaultState,
                            onSearchChange = vaultViewModel::updateSearchQuery,
                            onSelectFilter = vaultViewModel::selectFilter,
                            onOpenItem = { item -> activeModal = ActiveModal.ViewDetail(item.id) },
                            onToggleFavorite = vaultViewModel::toggleFavorite,
                            onQuickCopySecret = vaultViewModel::notifyMessage,
                            onAddAccount = { activeModal = ActiveModal.EditAccount(null) },
                            onAddNote = { activeModal = ActiveModal.EditNote(null) },
                            onAddFile = { activeModal = ActiveModal.EditFile(null) },
                            onOpenSyncTab = { currentTab = MainTab.SYNC },
                            onLockVault = vaultViewModel::lockVaultNow
                        )

                        MainTab.GENERATOR -> GeneratorScreen(
                            uiState = generatorState,
                            onLengthChange = generatorViewModel::updateLength,
                            onToggleUppercase = generatorViewModel::toggleUppercase,
                            onToggleLowercase = generatorViewModel::toggleLowercase,
                            onToggleDigits = generatorViewModel::toggleDigits,
                            onToggleSymbols = generatorViewModel::toggleSymbols,
                            onToggleExcludeAmbiguous = generatorViewModel::toggleExcludeAmbiguous,
                            onRegenerate = generatorViewModel::regenerate,
                            onSaveAsAccount = { pwd ->
                                currentTab = MainTab.VAULT
                                activeModal = ActiveModal.EditAccount(existing = null, prefillPassword = pwd)
                            },
                            onCopiedNotice = vaultViewModel::notifyMessage
                        )

                        MainTab.SYNC -> GitHubSyncScreen(
                            uiState = syncState,
                            accountCount = vaultState.accountCount,
                            noteCount = vaultState.noteCount,
                            fileCount = vaultState.fileCount,
                            onStartGitHubConnect = syncViewModel::startGitHubDeviceConnect,
                            onCancelGitHubConnect = syncViewModel::cancelGitHubDeviceConnect,
                            onSaveCustomOAuthClientId = syncViewModel::saveCustomOAuthClientId,
                            onTestConnection = syncViewModel::testConnection,
                            onSaveConfig = syncViewModel::saveConfig,
                            onLogoutAccount = {
                                syncViewModel.resetSessionUiState()
                                vaultViewModel.logoutAccountAndRepository()
                            },
                            onManualPull = syncViewModel::manualPull,
                            onManualPush = syncViewModel::manualPush,
                            onShowLoginQr = syncViewModel::generateEncryptedLoginQr,
                            onNotice = vaultViewModel::notifyMessage
                        )

                        MainTab.SECURITY -> SecurityScreen(
                            settings = vaultState.securitySettings,
                            isGitHubConfigured = syncState.config.isConfigured,
                            connectedRepoLabel = if (syncState.config.isConfigured) {
                                "@${syncState.config.owner}/${syncState.config.repo} (${syncState.config.branch})"
                            } else null,
                            pendingChangesCount = vaultState.pendingSyncCounts.totalPending,
                            biometricAvailability = biometricAvailability,
                            onRequestEnableBiometrics = onRequestEnableBiometrics,
                            onDisableBiometrics = vaultViewModel::disableBiometrics,
                            onToggleFlagSecure = vaultViewModel::setFlagSecure,
                            onSelectAutoLockMinutes = vaultViewModel::setAutoLockMinutes,
                            onChangeMasterPassword = vaultViewModel::changeMasterPassword,
                            onShowLoginQr = syncViewModel::generateEncryptedLoginQr,
                            onLockNow = vaultViewModel::lockVaultNow,
                            onLogoutAccount = {
                                syncViewModel.resetSessionUiState()
                                vaultViewModel.logoutAccountAndRepository()
                            }
                        )
                    }
                }
            }
        }
    }

    // Encrypted Login QR Modal
    val qrPayload = syncState.loginQrPayload
    if (!qrPayload.isNullOrBlank()) {
        LoginQrDisplayDialog(
            qrPayload = qrPayload,
            repoLabel = "@${syncState.config.owner}/${syncState.config.repo} (${syncState.config.branch})",
            onSaveToGallery = { onResult ->
                syncViewModel.saveLoginQrCardToGallery(context, qrPayload, onResult)
            },
            onSaveToDocumentUri = { uri, onResult ->
                syncViewModel.saveLoginQrCardPng(context, uri, qrPayload, onResult)
            },
            onDismiss = { syncViewModel.clearLoginQrPayload() }
        )
    }

    // Active Detail & Editor Modals
    when (val modal = activeModal) {
        ActiveModal.None -> Unit

        is ActiveModal.ViewDetail -> {
            val liveItem = vaultState.allItems.firstOrNull { it.id == modal.itemId }
            if (liveItem == null) {
                activeModal = ActiveModal.None
            } else {
                val preview = remember(liveItem) {
                    (liveItem as? DecryptedVaultItem.FileItem)?.let {
                        vaultViewModel.decodeFilePreviewText(it)
                    }
                }
                ItemDetailDialog(
                    item = liveItem,
                    fileTextPreview = preview,
                    onDismiss = { activeModal = ActiveModal.None },
                    onEdit = {
                        activeModal = when (liveItem) {
                            is DecryptedVaultItem.AccountItem -> ActiveModal.EditAccount(liveItem)
                            is DecryptedVaultItem.NoteItem -> ActiveModal.EditNote(liveItem)
                            is DecryptedVaultItem.FileItem -> ActiveModal.EditFile(liveItem)
                        }
                    },
                    onDelete = {
                        vaultViewModel.deleteItem(liveItem.id)
                        activeModal = ActiveModal.None
                    },
                    onToggleFavorite = { vaultViewModel.toggleFavorite(liveItem) },
                    onExportFile = { fileItem, uri ->
                        vaultViewModel.exportDecryptedFile(context, fileItem, uri)
                    },
                    onResolveConflict = { keepLocal ->
                        vaultViewModel.resolveConflict(liveItem.id, keepLocal)
                    },
                    onCopiedNotice = vaultViewModel::notifyMessage
                )
            }
        }

        is ActiveModal.EditAccount -> {
            AccountEditorDialog(
                existing = modal.existing,
                prefillPassword = modal.prefillPassword,
                onDismiss = { activeModal = ActiveModal.None },
                onSave = { id, title, username, password, url, notes, tags, fav ->
                    vaultViewModel.saveAccount(
                        existingId = id,
                        title = title,
                        username = username,
                        password = password,
                        url = url,
                        notes = notes,
                        tagsRaw = tags,
                        isFavorite = fav,
                        onDone = { activeModal = ActiveModal.None }
                    )
                }
            )
        }

        is ActiveModal.EditNote -> {
            NoteEditorDialog(
                existing = modal.existing,
                onDismiss = { activeModal = ActiveModal.None },
                onSave = { id, title, content, tags, fav ->
                    vaultViewModel.saveNote(
                        existingId = id,
                        title = title,
                        content = content,
                        tagsRaw = tags,
                        isFavorite = fav,
                        onDone = { activeModal = ActiveModal.None }
                    )
                }
            )
        }

        is ActiveModal.EditFile -> {
            FileEditorDialog(
                existing = modal.existing,
                onDismiss = { activeModal = ActiveModal.None },
                onImportNewFile = { uri, id, title, notes, tags, fav ->
                    vaultViewModel.importAndEncryptFile(
                        context = context,
                        uri = uri,
                        existingId = id,
                        customTitle = title,
                        notes = notes,
                        tagsRaw = tags,
                        isFavorite = fav,
                        onDone = { activeModal = ActiveModal.None }
                    )
                },
                onUpdateExistingMetadata = { item, title, notes, tags, fav ->
                    vaultViewModel.updateExistingFileMetadata(
                        item = item,
                        title = title,
                        notes = notes,
                        tagsRaw = tags,
                        isFavorite = fav,
                        onDone = { activeModal = ActiveModal.None }
                    )
                }
            )
        }
    }
}

@Composable
private fun TabIconWithBadge(
    tab: MainTab,
    selected: Boolean,
    pendingSyncCount: Int
) {
    val icon: ImageVector = when (tab) {
        MainTab.VAULT -> if (selected) Icons.Filled.Shield else Icons.Outlined.Shield
        MainTab.GENERATOR -> if (selected) Icons.Filled.Password else Icons.Outlined.Password
        MainTab.SYNC -> if (selected) Icons.Filled.CloudSync else Icons.Outlined.CloudSync
        MainTab.SECURITY -> if (selected) Icons.Filled.Security else Icons.Outlined.Security
    }

    if (tab == MainTab.SYNC && pendingSyncCount > 0) {
        BadgedBox(
            badge = {
                Badge(containerColor = MaterialTheme.colorScheme.tertiary) {
                    Text(pendingSyncCount.coerceAtMost(99).toString())
                }
            }
        ) {
            Icon(imageVector = icon, contentDescription = tab.label)
        }
    } else {
        Icon(imageVector = icon, contentDescription = tab.label)
    }
}
