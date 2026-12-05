package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.repository.GitHubOAuthRepository
import com.example.ui.components.CryptoStatusPill
import com.example.ui.components.GitHubDeviceBusyPanel
import com.example.ui.components.GitHubDeviceWaitingPanel
import com.example.ui.components.LogoutAccountConfirmDialog
import com.example.ui.components.ObsidianCard
import com.example.ui.components.formatTimestamp
import com.example.ui.theme.DangerCrimson
import com.example.ui.theme.FileBlue
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.NoteViolet
import com.example.ui.theme.SyncCyan
import com.example.ui.theme.VaultEmerald
import com.example.ui.theme.WarningAmber
import com.example.viewmodel.GitHubDeviceAuthUiState
import com.example.viewmodel.SyncUiState

@Composable
fun GitHubSyncScreen(
    uiState: SyncUiState,
    accountCount: Int,
    noteCount: Int,
    fileCount: Int,
    onStartGitHubConnect: (clientIdOverride: String?) -> Unit,
    onCancelGitHubConnect: () -> Unit,
    onSaveCustomOAuthClientId: (String) -> Unit,
    onTestConnection: (owner: String, repo: String, branch: String, pat: String) -> Unit,
    onSaveConfig: (owner: String, repo: String, branch: String, pat: String) -> Unit,
    onLogoutAccount: () -> Unit,
    onManualPull: () -> Unit,
    onManualPush: () -> Unit,
    onShowLoginQr: () -> Unit,
    onNotice: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var owner by rememberSaveable { mutableStateOf(uiState.config.owner) }
    var repo by rememberSaveable { mutableStateOf(uiState.config.repo) }
    var branch by rememberSaveable { mutableStateOf(uiState.config.branch) }
    var pat by rememberSaveable { mutableStateOf("") }
    var showPat by rememberSaveable { mutableStateOf(false) }
    var customClientId by rememberSaveable { mutableStateOf(uiState.config.customOAuthClientId) }
    var showAdvancedSettings by rememberSaveable { mutableStateOf(false) }
    var showLogoutDialog by remember { mutableStateOf(false) }

    if (showLogoutDialog) {
        LogoutAccountConfirmDialog(
            repoLabel = if (uiState.config.isConfigured) {
                "@${uiState.config.owner}/${uiState.config.repo} (${uiState.config.branch})"
            } else null,
            pendingChangesCount = uiState.pendingCounts.totalPending,
            onConfirmLogout = {
                showLogoutDialog = false
                owner = ""
                repo = ""
                branch = "main"
                pat = ""
                onLogoutAccount()
            },
            onDismiss = { showLogoutDialog = false }
        )
    }

    LaunchedEffect(
        uiState.config.owner,
        uiState.config.repo,
        uiState.config.branch,
        uiState.config.customOAuthClientId
    ) {
        if (owner.isBlank() && uiState.config.owner.isNotBlank()) owner = uiState.config.owner
        if (repo.isBlank() && uiState.config.repo.isNotBlank()) repo = uiState.config.repo
        if (uiState.config.branch.isNotBlank()) branch = uiState.config.branch
        if (customClientId.isBlank() && uiState.config.customOAuthClientId.isNotBlank()) {
            customClientId = uiState.config.customOAuthClientId
        }
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 720.dp)
                .fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 36.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item(key = "header") {
                Column {
                    Text(
                        text = stringResource(R.string.sync_title),
                        style = MaterialTheme.typography.headlineLarge
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    CryptoStatusPill(
                        label = "AUTO-REPO · ZERO-KNOWLEDGE BLOBS",
                        accent = SyncCyan
                    )
                }
            }

            // Primary Card: Active Sync Controls OR Zero-Config GitHub OAuth Sign-In
            item(key = "sync_actions") {
                ObsidianCard(
                    borderColor = if (uiState.config.isConfigured) SyncCyan.copy(alpha = 0.45f)
                    else MaterialTheme.colorScheme.outline,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (uiState.config.isConfigured) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.CheckCircle,
                                    contentDescription = null,
                                    tint = VaultEmerald,
                                    modifier = Modifier.size(22.dp)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Column {
                                    Text(
                                        text = "@${uiState.config.owner}/${uiState.config.repo}",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontFamily = JetBrainsMonoFontFamily
                                    )
                                    Text(
                                        text = "${uiState.config.authMethod.label} · branch: ${uiState.config.branch}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = "Last sync: ${formatTimestamp(uiState.config.lastSyncTimestamp)}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            TextButton(
                                onClick = { showLogoutDialog = true },
                                colors = ButtonDefaults.textButtonColors(contentColor = DangerCrimson),
                                modifier = Modifier.testTag("sync_logout_button")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.Logout,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Logout")
                            }
                        }

                        if (uiState.config.lastSyncSummary.isNotBlank()) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = uiState.config.lastSyncSummary,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.secondary
                            )
                        }

                        Spacer(modifier = Modifier.height(14.dp))

                        // Pending changes strip
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.background)
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceAround
                        ) {
                            PendingMetric("To Push", uiState.pendingCounts.toPush, WarningAmber)
                            PendingMetric("To Delete", uiState.pendingCounts.toDelete, DangerCrimson)
                            PendingMetric("Conflicts", uiState.pendingCounts.conflicts, DangerCrimson)
                        }

                        AnimatedVisibility(visible = uiState.isSyncing) {
                            Column(modifier = Modifier.padding(top = 14.dp)) {
                                LinearProgressIndicator(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(999.dp)),
                                    color = SyncCyan
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = uiState.syncProgressLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = SyncCyan
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(16.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedButton(
                                onClick = onManualPull,
                                enabled = !uiState.isSyncing,
                                border = BorderStroke(1.dp, SyncCyan.copy(alpha = 0.65f)),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = SyncCyan),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(52.dp)
                                    .testTag("manual_pull_button"),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Icon(Icons.Filled.CloudDownload, contentDescription = null, modifier = Modifier.size(19.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Pull", style = MaterialTheme.typography.labelLarge)
                            }

                            Button(
                                onClick = onManualPush,
                                enabled = !uiState.isSyncing,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = VaultEmerald,
                                    contentColor = MaterialTheme.colorScheme.onPrimary
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(52.dp)
                                    .testTag("manual_push_button"),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Icon(Icons.Filled.CloudUpload, contentDescription = null, modifier = Modifier.size(19.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Push", style = MaterialTheme.typography.labelLarge)
                            }
                        }

                        Spacer(modifier = Modifier.height(10.dp))
                        OutlinedButton(
                            onClick = onShowLoginQr,
                            enabled = !uiState.isSyncing,
                            border = BorderStroke(1.dp, VaultEmerald.copy(alpha = 0.55f)),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = VaultEmerald),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("show_login_qr_button"),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(Icons.Filled.QrCode2, contentDescription = null, modifier = Modifier.size(19.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Show Encrypted Login QR", style = MaterialTheme.typography.labelLarge)
                        }
                    } else {
                        // Not yet connected -> Primary OAuth Device Flow + Auto-Repo card
                        when (val oauthState = uiState.oauthAuthState) {
                            is GitHubDeviceAuthUiState.Idle,
                            is GitHubDeviceAuthUiState.Error,
                            is GitHubDeviceAuthUiState.Ready -> {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = Icons.Filled.Storage,
                                        contentDescription = null,
                                        tint = SyncCyan,
                                        modifier = Modifier.size(22.dp)
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Column {
                                        Text(
                                            text = "Connect GitHub Cloud Vault",
                                            style = MaterialTheme.typography.titleMedium
                                        )
                                        Text(
                                            text = "Sign in with your GitHub username & password — private repo '${GitHubOAuthRepository.DEFAULT_VAULT_REPO}' is created automatically.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }

                                if (oauthState is GitHubDeviceAuthUiState.Error) {
                                    Spacer(modifier = Modifier.height(10.dp))
                                    Text(
                                        text = oauthState.message,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = DangerCrimson
                                    )
                                    if (oauthState.message.contains("Client ID", ignoreCase = true) && !showAdvancedSettings) {
                                        TextButton(onClick = { showAdvancedSettings = true }) {
                                            Text("Open Advanced Settings to set Client ID")
                                        }
                                    }
                                }

                                Spacer(modifier = Modifier.height(16.dp))
                                Button(
                                    onClick = { onStartGitHubConnect(null) },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = VaultEmerald,
                                        contentColor = MaterialTheme.colorScheme.onPrimary
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(52.dp)
                                        .testTag("sync_oauth_connect_button"),
                                    shape = RoundedCornerShape(14.dp)
                                ) {
                                    Icon(Icons.Filled.Cloud, contentDescription = null, modifier = Modifier.size(20.dp))
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = stringResource(R.string.github_signin_button),
                                        style = MaterialTheme.typography.labelLarge
                                    )
                                }
                            }

                            is GitHubDeviceAuthUiState.RequestingCode -> {
                                GitHubDeviceBusyPanel(
                                    title = "Connecting to GitHub…",
                                    subtitle = "Requesting Device Flow verification code.",
                                    onCancel = onCancelGitHubConnect
                                )
                            }

                            is GitHubDeviceAuthUiState.WaitingForUser -> {
                                GitHubDeviceWaitingPanel(
                                    state = oauthState,
                                    onCancel = onCancelGitHubConnect,
                                    onNotice = onNotice
                                )
                            }

                            is GitHubDeviceAuthUiState.ProvisioningRepo -> {
                                GitHubDeviceBusyPanel(
                                    title = "Setting up Auto-Repo…",
                                    subtitle = "Fetching your GitHub username and preparing private repository '${GitHubOAuthRepository.DEFAULT_VAULT_REPO}'."
                                )
                            }
                        }
                    }
                }
            }

            // Categorized Folder Structure Card
            item(key = "folder_tree") {
                ObsidianCard(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "GitHub Database Layout",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Every record is encrypted with AES-256-GCM before leaving your device and organized into category folders:",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.background)
                            .padding(14.dp)
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            RepoTreeRow("vault_meta.json", "KDF salt & encrypted canary", SyncCyan)
                            RepoTreeRow("accounts/", "$accountCount encrypted .enc file(s)", VaultEmerald)
                            RepoTreeRow("notes/", "$noteCount encrypted .enc file(s)", NoteViolet)
                            RepoTreeRow("files/", "$fileCount encrypted .enc file(s)", FileBlue)
                        }
                    }
                }
            }

            // Collapsible Advanced Settings Card (Manual Repo & PAT + OAuth Client ID)
            item(key = "advanced_settings") {
                ObsidianCard(modifier = Modifier.fillMaxWidth()) {
                    Surface(
                        onClick = { showAdvancedSettings = !showAdvancedSettings },
                        color = Color.Transparent,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("toggle_github_config_editor")
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Tune,
                                    contentDescription = null,
                                    tint = SyncCyan,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Column {
                                    Text(
                                        text = stringResource(R.string.advanced_manual_settings),
                                        style = MaterialTheme.typography.titleMedium
                                    )
                                    Text(
                                        text = "Configure OAuth Client ID or custom Repository & PAT",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Icon(
                                imageVector = if (showAdvancedSettings) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                                contentDescription = if (showAdvancedSettings) "Collapse advanced settings" else "Expand advanced settings",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    AnimatedVisibility(visible = showAdvancedSettings) {
                        Column(modifier = Modifier.padding(top = 14.dp)) {
                            // 1) OAuth Client ID Override
                            Text(
                                text = "GitHub OAuth Device Flow Client ID",
                                style = MaterialTheme.typography.labelLarge,
                                color = SyncCyan
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = when {
                                    uiState.config.customOAuthClientId.isNotBlank() ->
                                        "Using custom Client ID saved on this device."

                                    uiState.hasBuiltInOAuthClientId ->
                                        "Using built-in GITHUB_OAUTH_CLIENT_ID from build configuration. Enter a value below to override."

                                    else ->
                                        "Not set in .env yet. Create a GitHub OAuth App (Device Flow enabled) and paste its Client ID below."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedTextField(
                                    value = customClientId,
                                    onValueChange = { customClientId = it },
                                    label = { Text(stringResource(R.string.oauth_client_id_label)) },
                                    placeholder = { Text("Ov23li...", fontFamily = JetBrainsMonoFontFamily) },
                                    singleLine = true,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("sync_oauth_client_id_input")
                                )
                                OutlinedButton(
                                    onClick = { onSaveCustomOAuthClientId(customClientId) },
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .height(54.dp)
                                        .testTag("save_oauth_client_id_button")
                                ) {
                                    Text("Save")
                                }
                            }

                            HorizontalDivider(
                                modifier = Modifier.padding(vertical = 16.dp),
                                color = MaterialTheme.colorScheme.outline
                            )

                            // 2) Manual Repository & PAT Configuration (preserved for power users)
                            Text(
                                text = "Manual Repository & PAT Configuration",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.secondary
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.Top
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.VerifiedUser,
                                        contentDescription = null,
                                        tint = VaultEmerald,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = "Optional power-user mode: connect a custom private repository with a Fine-Grained PAT ('Contents: Read and write'). Your token is sealed in Android Keystore.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(12.dp))
                            OutlinedTextField(
                                value = owner,
                                onValueChange = { owner = it },
                                label = { Text(stringResource(R.string.github_owner_label)) },
                                placeholder = { Text("octocat") },
                                singleLine = true,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("sync_owner_input")
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                OutlinedTextField(
                                    value = repo,
                                    onValueChange = { repo = it },
                                    label = { Text(stringResource(R.string.github_repo_label)) },
                                    placeholder = { Text(GitHubOAuthRepository.DEFAULT_VAULT_REPO) },
                                    singleLine = true,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .weight(1.4f)
                                        .testTag("sync_repo_input")
                                )
                                OutlinedTextField(
                                    value = branch,
                                    onValueChange = { branch = it },
                                    label = { Text(stringResource(R.string.github_branch_label)) },
                                    singleLine = true,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .weight(0.8f)
                                        .testTag("sync_branch_input")
                                )
                            }
                            Spacer(modifier = Modifier.height(10.dp))
                            OutlinedTextField(
                                value = pat,
                                onValueChange = { pat = it },
                                label = {
                                    Text(
                                        if (uiState.config.hasToken) "Personal Access Token (Saved — enter to replace)"
                                        else stringResource(R.string.github_pat_label)
                                    )
                                },
                                placeholder = { Text("github_pat_...", fontFamily = JetBrainsMonoFontFamily) },
                                singleLine = true,
                                visualTransformation = if (showPat) VisualTransformation.None else PasswordVisualTransformation(),
                                trailingIcon = {
                                    IconButton(onClick = { showPat = !showPat }) {
                                        Icon(
                                            imageVector = if (showPat) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                            contentDescription = if (showPat) "Hide token" else "Show token"
                                        )
                                    }
                                },
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("sync_pat_input")
                            )

                            AnimatedVisibility(visible = !uiState.connectionMessage.isNullOrBlank()) {
                                Text(
                                    text = uiState.connectionMessage.orEmpty(),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (uiState.isConnectionError) DangerCrimson else VaultEmerald,
                                    modifier = Modifier.padding(top = 10.dp)
                                )
                            }

                            Spacer(modifier = Modifier.height(14.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                OutlinedButton(
                                    onClick = { onTestConnection(owner, repo, branch, pat) },
                                    enabled = !uiState.isTestingConnection,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("test_github_connection_button"),
                                    shape = RoundedCornerShape(14.dp)
                                ) {
                                    if (uiState.isTestingConnection) {
                                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                    } else {
                                        Text(stringResource(R.string.test_connection))
                                    }
                                }
                                Button(
                                    onClick = {
                                        onSaveConfig(owner, repo, branch, pat)
                                        pat = ""
                                    },
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("save_github_config_button"),
                                    shape = RoundedCornerShape(14.dp)
                                ) {
                                    Text(stringResource(R.string.save_config))
                                }
                            }
                        }
                    }
                }
            }

            // Activity Log
            if (uiState.logs.isNotEmpty()) {
                item(key = "logs_header") {
                    Text(
                        text = "Sync Activity Log",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                items(uiState.logs) { log ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = log.action,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (log.isError) DangerCrimson else SyncCyan,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = formatTimestamp(log.timestamp),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = log.detail,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PendingMetric(label: String, count: Int, accent: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = count.toString(),
            style = MaterialTheme.typography.titleLarge,
            fontFamily = JetBrainsMonoFontFamily,
            color = if (count > 0) accent else MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun RepoTreeRow(path: String, description: String, accent: Color) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Filled.Folder,
            contentDescription = null,
            tint = accent,
            modifier = Modifier.size(16.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = path,
            style = MaterialTheme.typography.bodySmall,
            fontFamily = JetBrainsMonoFontFamily,
            color = accent,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.width(136.dp)
        )
        Text(
            text = description,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
