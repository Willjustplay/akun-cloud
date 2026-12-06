package com.example.ui.screens

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.repository.GitHubOAuthRepository
import com.example.security.Aes256Crypto
import com.example.security.AppPermissionsHelper
import com.example.security.BiometricAvailability
import com.example.ui.components.CryptoStatusPill
import com.example.ui.components.GitHubDeviceBusyPanel
import com.example.ui.components.GitHubDeviceWaitingPanel
import com.example.ui.components.ObsidianCard
import com.example.ui.components.ObsidianShieldEmblem
import com.example.ui.components.PasswordStrengthMeter
import com.example.ui.components.QrCodeScannerDialog
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.SyncCyan
import com.example.ui.theme.VaultEmerald
import com.example.viewmodel.GitHubDeviceAuthUiState
import com.example.viewmodel.VaultUiState

@Composable
fun AuthLockScreen(
    uiState: VaultUiState,
    biometricAvailability: BiometricAvailability,
    onStartGitHubLogin: (clientIdOverride: String?) -> Unit,
    onCancelGitHubLogin: () -> Unit,
    onCompleteOAuthSetup: (password: String, confirm: String, enableBiometric: Boolean) -> Unit,
    onSaveCustomOAuthClientId: (String) -> Unit,
    onValidateScannedQr: (String) -> String?,
    onRestoreFromScannedQr: (password: String, enableBiometric: Boolean) -> Unit,
    onClearScannedQr: () -> Unit,
    onCreateVault: (password: String, confirm: String, enableBiometric: Boolean) -> Unit,
    onRestoreFromGitHub: (owner: String, repo: String, branch: String, pat: String, password: String, enableBiometric: Boolean) -> Unit,
    onUnlockWithPassword: (String) -> Unit,
    onRequestBiometricUnlock: () -> Unit,
    onClearError: () -> Unit,
    onNotice: (String) -> Unit
) {
    val bgColor = MaterialTheme.colorScheme.background
    val emerald = MaterialTheme.colorScheme.primary
    val cyan = MaterialTheme.colorScheme.secondary

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(bgColor)
            .drawBehind {
                if (size.minDimension > 0f) {
                    val primaryRadius = (size.minDimension * 0.72f).coerceAtLeast(1f)
                    val secondaryRadius = (size.minDimension * 0.65f).coerceAtLeast(1f)
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(emerald.copy(alpha = 0.14f), Color.Transparent),
                            center = Offset(size.width * 0.25f, size.height * 0.14f),
                            radius = primaryRadius
                        ),
                        radius = primaryRadius,
                        center = Offset(size.width * 0.25f, size.height * 0.14f)
                    )
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(cyan.copy(alpha = 0.10f), Color.Transparent),
                            center = Offset(size.width * 0.85f, size.height * 0.85f),
                            radius = secondaryRadius
                        ),
                        radius = secondaryRadius,
                        center = Offset(size.width * 0.85f, size.height * 0.85f)
                    )
                }
            }
            .safeDrawingPadding()
            .imePadding(),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 500.dp)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            ObsidianShieldEmblem(size = 104.dp)
            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = stringResource(R.string.app_name),
                style = MaterialTheme.typography.displaySmall,
                color = MaterialTheme.colorScheme.onBackground
            )
            Spacer(modifier = Modifier.height(6.dp))
            CryptoStatusPill(
                label = if (com.example.security.RustCoreBridge.isAvailable) {
                    "RUST CORE · AES-256-GCM · GITHUB SYNC"
                } else {
                    "AES-256-GCM · PBKDF2-SHA256 · GITHUB SYNC"
                }
            )
            Spacer(modifier = Modifier.height(24.dp))

            if (uiState.isInitialized) {
                UnlockVaultCard(
                    uiState = uiState,
                    biometricAvailability = biometricAvailability,
                    onUnlockWithPassword = onUnlockWithPassword,
                    onRequestBiometricUnlock = onRequestBiometricUnlock,
                    onClearError = onClearError
                )
            } else {
                OnboardingVaultCard(
                    uiState = uiState,
                    biometricAvailability = biometricAvailability,
                    onStartGitHubLogin = onStartGitHubLogin,
                    onCancelGitHubLogin = onCancelGitHubLogin,
                    onCompleteOAuthSetup = onCompleteOAuthSetup,
                    onSaveCustomOAuthClientId = onSaveCustomOAuthClientId,
                    onValidateScannedQr = onValidateScannedQr,
                    onRestoreFromScannedQr = onRestoreFromScannedQr,
                    onClearScannedQr = onClearScannedQr,
                    onCreateVault = onCreateVault,
                    onRestoreFromGitHub = onRestoreFromGitHub,
                    onClearError = onClearError,
                    onNotice = onNotice
                )
            }
        }
    }
}

@Composable
private fun UnlockVaultCard(
    uiState: VaultUiState,
    biometricAvailability: BiometricAvailability,
    onUnlockWithPassword: (String) -> Unit,
    onRequestBiometricUnlock: () -> Unit,
    onClearError: () -> Unit
) {
    var masterPassword by rememberSaveable { mutableStateOf("") }
    var showPassword by rememberSaveable { mutableStateOf(false) }

    ObsidianCard(modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Filled.Lock,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp)
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = stringResource(R.string.unlock_vault_title),
                style = MaterialTheme.typography.headlineSmall
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = stringResource(R.string.unlock_vault_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        if (uiState.gitHubConfig.isConfigured) {
            Spacer(modifier = Modifier.height(10.dp))
            CryptoStatusPill(
                label = "@${uiState.gitHubConfig.owner}/${uiState.gitHubConfig.repo}",
                accent = SyncCyan
            )
        }

        Spacer(modifier = Modifier.height(18.dp))

        if (uiState.securitySettings.biometricEnabled &&
            biometricAvailability == BiometricAvailability.AVAILABLE
        ) {
            Button(
                onClick = onRequestBiometricUnlock,
                enabled = !uiState.isAuthBusy,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .testTag("unlock_biometric_button"),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                )
            ) {
                Icon(
                    imageVector = Icons.Filled.Fingerprint,
                    contentDescription = null,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = stringResource(R.string.unlock_biometric_button),
                    style = MaterialTheme.typography.labelLarge
                )
            }
            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = "— or enter Master Password —",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(14.dp))
        }

        OutlinedTextField(
            value = masterPassword,
            onValueChange = {
                masterPassword = it
                onClearError()
            },
            label = { Text(stringResource(R.string.master_password_label)) },
            singleLine = true,
            visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = {
                IconButton(
                    onClick = { showPassword = !showPassword },
                    modifier = Modifier.testTag("toggle_unlock_password_visibility")
                ) {
                    Icon(
                        imageVector = if (showPassword) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                        contentDescription = if (showPassword) "Hide password" else "Show password"
                    )
                }
            },
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Password,
                imeAction = ImeAction.Done
            ),
            keyboardActions = KeyboardActions(
                onDone = { onUnlockWithPassword(masterPassword) }
            ),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("unlock_master_password_input"),
            shape = RoundedCornerShape(14.dp)
        )

        AnimatedVisibility(visible = !uiState.authError.isNullOrBlank()) {
            Text(
                text = uiState.authError.orEmpty(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(top = 10.dp)
            )
        }

        Spacer(modifier = Modifier.height(18.dp))
        if (uiState.securitySettings.biometricEnabled &&
            biometricAvailability == BiometricAvailability.AVAILABLE
        ) {
            OutlinedButton(
                onClick = { onUnlockWithPassword(masterPassword) },
                enabled = !uiState.isAuthBusy,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("unlock_password_button"),
                shape = RoundedCornerShape(14.dp)
            ) {
                UnlockButtonLabel(isBusy = uiState.isAuthBusy)
            }
        } else {
            Button(
                onClick = { onUnlockWithPassword(masterPassword) },
                enabled = !uiState.isAuthBusy,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .testTag("unlock_password_button"),
                shape = RoundedCornerShape(14.dp)
            ) {
                UnlockButtonLabel(isBusy = uiState.isAuthBusy)
            }
        }
    }
}

@Composable
private fun UnlockButtonLabel(isBusy: Boolean) {
    if (isBusy) {
        CircularProgressIndicator(
            modifier = Modifier.size(20.dp),
            strokeWidth = 2.dp
        )
        Spacer(modifier = Modifier.width(10.dp))
        Text("Deriving AES-256 Key…")
    } else {
        Icon(imageVector = Icons.Filled.LockOpen, contentDescription = null, modifier = Modifier.size(20.dp))
        Spacer(modifier = Modifier.width(8.dp))
        Text(stringResource(R.string.unlock_button))
    }
}

@Composable
private fun OnboardingVaultCard(
    uiState: VaultUiState,
    biometricAvailability: BiometricAvailability,
    onStartGitHubLogin: (clientIdOverride: String?) -> Unit,
    onCancelGitHubLogin: () -> Unit,
    onCompleteOAuthSetup: (password: String, confirm: String, enableBiometric: Boolean) -> Unit,
    onSaveCustomOAuthClientId: (String) -> Unit,
    onValidateScannedQr: (String) -> String?,
    onRestoreFromScannedQr: (password: String, enableBiometric: Boolean) -> Unit,
    onClearScannedQr: () -> Unit,
    onCreateVault: (password: String, confirm: String, enableBiometric: Boolean) -> Unit,
    onRestoreFromGitHub: (owner: String, repo: String, branch: String, pat: String, password: String, enableBiometric: Boolean) -> Unit,
    onClearError: () -> Unit,
    onNotice: (String) -> Unit
) {
    val context = LocalContext.current
    var mode by rememberSaveable { mutableIntStateOf(0) } // 0 = GitHub Sign-In / QR, 1 = Offline Vault
    var masterPassword by rememberSaveable { mutableStateOf("") }
    var confirmPassword by rememberSaveable { mutableStateOf("") }
    var showPassword by rememberSaveable { mutableStateOf(false) }
    var enableBiometric by rememberSaveable {
        mutableStateOf(biometricAvailability == BiometricAvailability.AVAILABLE)
    }
    var showQrScanner by remember { mutableStateOf(false) }

    val qrCameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        // Open scanner cleanly after permission flow completes (live camera if granted, or Gallery fallback if denied)
        showQrScanner = true
    }

    // Advanced Settings (collapsed by default)
    var showAdvanced by rememberSaveable { mutableStateOf(false) }
    var customClientId by rememberSaveable { mutableStateOf(uiState.gitHubConfig.customOAuthClientId) }
    var manualOwner by rememberSaveable { mutableStateOf("") }
    var manualRepo by rememberSaveable { mutableStateOf("") }
    var manualBranch by rememberSaveable { mutableStateOf("main") }
    var manualPat by rememberSaveable { mutableStateOf("") }
    var manualMasterPassword by rememberSaveable { mutableStateOf("") }

    if (showQrScanner) {
        QrCodeScannerDialog(
            onValidateQr = onValidateScannedQr,
            onDismiss = { showQrScanner = false }
        )
    }

    LaunchedEffect(uiState.gitHubConfig.customOAuthClientId) {
        if (customClientId.isBlank() && uiState.gitHubConfig.customOAuthClientId.isNotBlank()) {
            customClientId = uiState.gitHubConfig.customOAuthClientId
        }
    }

    val strength = remember(masterPassword) {
        Aes256Crypto.evaluatePasswordStrength(masterPassword)
    }

    SingleChoiceSegmentedButtonRow(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 16.dp)
    ) {
        SegmentedButton(
            selected = mode == 0,
            onClick = {
                mode = 0
                onClearError()
            },
            shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
            modifier = Modifier.testTag("mode_github_signin")
        ) {
            Text("GitHub / QR")
        }
        SegmentedButton(
            selected = mode == 1,
            onClick = {
                mode = 1
                onClearError()
            },
            shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
            modifier = Modifier.testTag("mode_create_vault")
        ) {
            Text("Offline Vault")
        }
    }

    if (mode == 0) {
        // Mode 0: Encrypted Login QR OR GitHub OAuth Device Flow + Auto-Repo (No manual Repo or PAT needed)
        ObsidianCard(
            borderColor = if (uiState.hasScannedLoginQr || uiState.oauthAuthState is GitHubDeviceAuthUiState.Ready) {
                VaultEmerald.copy(alpha = 0.55f)
            } else {
                MaterialTheme.colorScheme.outline
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            if (uiState.hasScannedLoginQr) {
                // Encrypted Login QR scanned -> Ask ONLY for Master Password
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = VaultEmerald.copy(alpha = 0.12f),
                    border = BorderStroke(1.dp, VaultEmerald.copy(alpha = 0.4f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Filled.CheckCircle,
                            contentDescription = null,
                            tint = VaultEmerald,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Encrypted Login QR Ready",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = VaultEmerald
                            )
                            Text(
                                text = "AES-256-GCM encrypted account credentials detected",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = "Unlock with Master Password",
                    style = MaterialTheme.typography.headlineSmall
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Enter your Master Password to decrypt the Login QR and restore your vault directly from GitHub.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(16.dp))

                OutlinedTextField(
                    value = masterPassword,
                    onValueChange = { masterPassword = it; onClearError() },
                    label = { Text(stringResource(R.string.master_password_label)) },
                    singleLine = true,
                    visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { showPassword = !showPassword }) {
                            Icon(
                                imageVector = if (showPassword) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                contentDescription = if (showPassword) "Hide password" else "Show password"
                            )
                        }
                    },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        imeAction = ImeAction.Done
                    ),
                    keyboardActions = KeyboardActions(
                        onDone = { onRestoreFromScannedQr(masterPassword, enableBiometric) }
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("qr_login_master_password_input"),
                    shape = RoundedCornerShape(14.dp)
                )

                if (biometricAvailability == BiometricAvailability.AVAILABLE) {
                    Spacer(modifier = Modifier.height(14.dp))
                    BiometricSetupToggleRow(
                        checked = enableBiometric,
                        onCheckedChange = { enableBiometric = it }
                    )
                }

                AnimatedVisibility(visible = !uiState.authError.isNullOrBlank()) {
                    Text(
                        text = uiState.authError.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(top = 12.dp)
                    )
                }

                Spacer(modifier = Modifier.height(18.dp))
                Button(
                    onClick = { onRestoreFromScannedQr(masterPassword, enableBiometric) },
                    enabled = !uiState.isAuthBusy,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = VaultEmerald,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .testTag("qr_login_submit_button"),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    if (uiState.isAuthBusy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text("Decrypting QR & Restoring…")
                    } else {
                        Icon(Icons.Filled.LockOpen, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Unlock & Restore via QR", style = MaterialTheme.typography.labelLarge)
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
                TextButton(
                    onClick = {
                        masterPassword = ""
                        onClearScannedQr()
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Back / Scan a different QR")
                }
            } else {
                when (val oauthState = uiState.oauthAuthState) {
                    is GitHubDeviceAuthUiState.Idle,
                    is GitHubDeviceAuthUiState.Error -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Filled.Cloud,
                                contentDescription = null,
                                tint = SyncCyan,
                                modifier = Modifier.size(24.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = stringResource(R.string.github_signin_title),
                                style = MaterialTheme.typography.headlineSmall
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = stringResource(R.string.github_signin_subtitle),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        CryptoStatusPill(
                            label = "AUTO PRIVATE REPO (${GitHubOAuthRepository.DEFAULT_VAULT_REPO}) · NO PAT",
                            accent = SyncCyan
                        )

                        if (oauthState is GitHubDeviceAuthUiState.Error) {
                            Spacer(modifier = Modifier.height(12.dp))
                            Text(
                                text = oauthState.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                            if (oauthState.message.contains("Client ID", ignoreCase = true) && !showAdvanced) {
                                TextButton(
                                    onClick = { showAdvanced = true },
                                    modifier = Modifier.padding(top = 4.dp)
                                ) {
                                    Text("Open Advanced Settings to set Client ID")
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(18.dp))
                        Button(
                            onClick = { onStartGitHubLogin(null) },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = VaultEmerald,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(54.dp)
                                .testTag("oauth_sign_in_button"),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Cloud,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.github_signin_button),
                                style = MaterialTheme.typography.labelLarge
                            )
                        }

                        Spacer(modifier = Modifier.height(10.dp))
                        OutlinedButton(
                            onClick = {
                                onClearError()
                                if (AppPermissionsHelper.hasCameraPermission(context)) {
                                    showQrScanner = true
                                } else {
                                    runCatching {
                                        qrCameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                                    }.onFailure {
                                        showQrScanner = true
                                    }
                                }
                            },
                            border = BorderStroke(1.dp, SyncCyan.copy(alpha = 0.65f)),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = SyncCyan),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp)
                                .testTag("scan_login_qr_button"),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.QrCodeScanner,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Scan Encrypted Login QR",
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }

                    is GitHubDeviceAuthUiState.RequestingCode -> {
                        GitHubDeviceBusyPanel(
                            title = "Connecting to GitHub…",
                            subtitle = "Requesting a one-time Device Flow verification code.",
                            onCancel = onCancelGitHubLogin
                        )
                    }

                    is GitHubDeviceAuthUiState.WaitingForUser -> {
                        GitHubDeviceWaitingPanel(
                            state = oauthState,
                            onCancel = onCancelGitHubLogin,
                            onNotice = onNotice
                        )
                    }

                    is GitHubDeviceAuthUiState.ProvisioningRepo -> {
                        GitHubDeviceBusyPanel(
                            title = "Preparing Private Repository…",
                            subtitle = "Detecting your GitHub account and setting up '${GitHubOAuthRepository.DEFAULT_VAULT_REPO}' automatically."
                        )
                    }

                    is GitHubDeviceAuthUiState.Ready -> {
                        // Verified GitHub identity + auto-repo banner
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = VaultEmerald.copy(alpha = 0.12f),
                            border = BorderStroke(1.dp, VaultEmerald.copy(alpha = 0.4f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.CheckCircle,
                                    contentDescription = null,
                                    tint = VaultEmerald,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "@${oauthState.owner}/${oauthState.repo}",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontFamily = JetBrainsMonoFontFamily,
                                        fontWeight = FontWeight.SemiBold,
                                        color = VaultEmerald
                                    )
                                    Text(
                                        text = when {
                                            oauthState.hasRemoteVault -> "Existing encrypted vault found · branch: ${oauthState.branch}"
                                            oauthState.repoCreatedNow -> "New private repository created · branch: ${oauthState.branch}"
                                            else -> "Private repository ready · branch: ${oauthState.branch}"
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(16.dp))
                        Text(
                            text = if (oauthState.hasRemoteVault) "Unlock Cloud Vault" else "Create Master Password",
                            style = MaterialTheme.typography.headlineSmall
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = if (oauthState.hasRemoteVault) {
                                "Enter your Master Password to decrypt and sync your items from GitHub."
                            } else {
                                "Create a Master Password to encrypt your vault locally with AES-256-GCM before syncing."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(16.dp))

                        OutlinedTextField(
                            value = masterPassword,
                            onValueChange = { masterPassword = it; onClearError() },
                            label = { Text(stringResource(R.string.master_password_label)) },
                            singleLine = true,
                            visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                IconButton(onClick = { showPassword = !showPassword }) {
                                    Icon(
                                        imageVector = if (showPassword) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                        contentDescription = if (showPassword) "Hide password" else "Show password"
                                    )
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("oauth_master_password_input"),
                            shape = RoundedCornerShape(14.dp)
                        )

                        if (!oauthState.hasRemoteVault) {
                            Spacer(modifier = Modifier.height(10.dp))
                            PasswordStrengthMeter(strength = strength)
                            Spacer(modifier = Modifier.height(12.dp))
                            OutlinedTextField(
                                value = confirmPassword,
                                onValueChange = { confirmPassword = it; onClearError() },
                                label = { Text(stringResource(R.string.confirm_password_label)) },
                                singleLine = true,
                                visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("oauth_confirm_password_input"),
                                shape = RoundedCornerShape(14.dp)
                            )
                        }

                        if (biometricAvailability == BiometricAvailability.AVAILABLE) {
                            Spacer(modifier = Modifier.height(14.dp))
                            BiometricSetupToggleRow(
                                checked = enableBiometric,
                                onCheckedChange = { enableBiometric = it }
                            )
                        }

                        AnimatedVisibility(visible = !uiState.authError.isNullOrBlank()) {
                            Text(
                                text = uiState.authError.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.padding(top = 12.dp)
                            )
                        }

                        Spacer(modifier = Modifier.height(18.dp))
                        Button(
                            onClick = {
                                onCompleteOAuthSetup(masterPassword, confirmPassword, enableBiometric)
                            },
                            enabled = !uiState.isAuthBusy,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(54.dp)
                                .testTag("oauth_complete_button"),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            if (uiState.isAuthBusy) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(if (oauthState.hasRemoteVault) "Decrypting & Syncing…" else "Initializing Cloud Vault…")
                            } else {
                                Text(
                                    text = if (oauthState.hasRemoteVault) "Unlock & Restore Vault" else "Create & Sync Vault",
                                    style = MaterialTheme.typography.labelLarge
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(8.dp))
                        TextButton(
                            onClick = {
                                masterPassword = ""
                                confirmPassword = ""
                                onCancelGitHubLogin()
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Switch GitHub account")
                        }
                    }
                }
            }
        }

        // Collapsible Advanced Settings (Manual Repo & PAT + OAuth Client ID Override)
        if (!uiState.hasScannedLoginQr &&
            (uiState.oauthAuthState is GitHubDeviceAuthUiState.Idle ||
                uiState.oauthAuthState is GitHubDeviceAuthUiState.Error)
        ) {
            Spacer(modifier = Modifier.height(12.dp))
            ObsidianCard(modifier = Modifier.fillMaxWidth()) {
                Surface(
                    onClick = { showAdvanced = !showAdvanced },
                    color = Color.Transparent,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("onboarding_advanced_toggle")
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Filled.Tune,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column {
                                Text(
                                    text = stringResource(R.string.advanced_manual_settings),
                                    style = MaterialTheme.typography.titleSmall
                                )
                                Text(
                                    text = "Custom OAuth Client ID or Manual Repo + PAT Restore",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Icon(
                            imageVector = if (showAdvanced) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                            contentDescription = if (showAdvanced) "Collapse advanced settings" else "Expand advanced settings",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                AnimatedVisibility(visible = showAdvanced) {
                    Column(modifier = Modifier.padding(top = 14.dp)) {
                        Text(
                            text = "OAuth App Client ID (Device Flow)",
                            style = MaterialTheme.typography.labelLarge,
                            color = SyncCyan
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = if (uiState.hasBuiltInOAuthClientId && uiState.gitHubConfig.customOAuthClientId.isBlank()) {
                                "Built-in Client ID is configured. Enter a value below only to override it."
                            } else {
                                "Create a GitHub OAuth App with Device Flow enabled and paste its Client ID here (or set GITHUB_OAUTH_CLIENT_ID in .env)."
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
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("onboarding_oauth_client_id_input"),
                                shape = RoundedCornerShape(12.dp)
                            )
                            OutlinedButton(
                                onClick = { onSaveCustomOAuthClientId(customClientId) },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .height(54.dp)
                                    .testTag("onboarding_save_client_id_button")
                            ) {
                                Text("Save")
                            }
                        }

                        HorizontalDivider(
                            modifier = Modifier.padding(vertical = 16.dp),
                            color = MaterialTheme.colorScheme.outline
                        )

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Filled.CloudDownload,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Manual Restore (Custom Repo & PAT)",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.secondary
                            )
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        OutlinedTextField(
                            value = manualOwner,
                            onValueChange = { manualOwner = it; onClearError() },
                            label = { Text(stringResource(R.string.github_owner_label)) },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("restore_owner_input"),
                            shape = RoundedCornerShape(14.dp)
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedTextField(
                                value = manualRepo,
                                onValueChange = { manualRepo = it; onClearError() },
                                label = { Text(stringResource(R.string.github_repo_label)) },
                                singleLine = true,
                                modifier = Modifier
                                    .weight(1.4f)
                                    .testTag("restore_repo_input"),
                                shape = RoundedCornerShape(14.dp)
                            )
                            OutlinedTextField(
                                value = manualBranch,
                                onValueChange = { manualBranch = it; onClearError() },
                                label = { Text(stringResource(R.string.github_branch_label)) },
                                singleLine = true,
                                modifier = Modifier
                                    .weight(0.8f)
                                    .testTag("restore_branch_input"),
                                shape = RoundedCornerShape(14.dp)
                            )
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        OutlinedTextField(
                            value = manualPat,
                            onValueChange = { manualPat = it; onClearError() },
                            label = { Text(stringResource(R.string.github_pat_label)) },
                            placeholder = { Text("github_pat_...", fontFamily = JetBrainsMonoFontFamily) },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("restore_pat_input"),
                            shape = RoundedCornerShape(14.dp)
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        OutlinedTextField(
                            value = manualMasterPassword,
                            onValueChange = { manualMasterPassword = it; onClearError() },
                            label = { Text(stringResource(R.string.master_password_label)) },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("manual_restore_password_input"),
                            shape = RoundedCornerShape(14.dp)
                        )

                        AnimatedVisibility(visible = !uiState.authError.isNullOrBlank()) {
                            Text(
                                text = uiState.authError.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.padding(top = 10.dp)
                            )
                        }

                        Spacer(modifier = Modifier.height(14.dp))
                        OutlinedButton(
                            onClick = {
                                onRestoreFromGitHub(
                                    manualOwner,
                                    manualRepo,
                                    manualBranch,
                                    manualPat,
                                    manualMasterPassword,
                                    enableBiometric
                                )
                            },
                            enabled = !uiState.isAuthBusy,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                                .testTag("restore_vault_button"),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            if (uiState.isAuthBusy) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Restoring from GitHub…")
                            } else {
                                Text(stringResource(R.string.restore_pull_button))
                            }
                        }
                    }
                }
            }
        }
    } else {
        // Mode 1: Local Offline Vault (can connect GitHub later in Sync tab)
        ObsidianCard(modifier = Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Filled.Shield,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = stringResource(R.string.create_vault_title),
                    style = MaterialTheme.typography.headlineSmall
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.create_vault_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(16.dp))

            OutlinedTextField(
                value = masterPassword,
                onValueChange = { masterPassword = it; onClearError() },
                label = { Text(stringResource(R.string.master_password_label)) },
                singleLine = true,
                visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    IconButton(onClick = { showPassword = !showPassword }) {
                        Icon(
                            imageVector = if (showPassword) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                            contentDescription = if (showPassword) "Hide password" else "Show password"
                        )
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("setup_master_password_input"),
                shape = RoundedCornerShape(14.dp)
            )
            Spacer(modifier = Modifier.height(10.dp))
            PasswordStrengthMeter(strength = strength)
            Spacer(modifier = Modifier.height(12.dp))
            OutlinedTextField(
                value = confirmPassword,
                onValueChange = { confirmPassword = it; onClearError() },
                label = { Text(stringResource(R.string.confirm_password_label)) },
                singleLine = true,
                visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("setup_confirm_password_input"),
                shape = RoundedCornerShape(14.dp)
            )

            if (biometricAvailability == BiometricAvailability.AVAILABLE) {
                Spacer(modifier = Modifier.height(14.dp))
                BiometricSetupToggleRow(
                    checked = enableBiometric,
                    onCheckedChange = { enableBiometric = it }
                )
            }

            AnimatedVisibility(visible = !uiState.authError.isNullOrBlank()) {
                Text(
                    text = uiState.authError.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(top = 12.dp)
                )
            }

            Spacer(modifier = Modifier.height(18.dp))
            Button(
                onClick = { onCreateVault(masterPassword, confirmPassword, enableBiometric) },
                enabled = !uiState.isAuthBusy,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .testTag("create_vault_button"),
                shape = RoundedCornerShape(14.dp)
            ) {
                if (uiState.isAuthBusy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text("Generating AES-256 Vault…")
                } else {
                    Text(
                        text = stringResource(R.string.create_vault_button),
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        }
    }
}

@Composable
private fun BiometricSetupToggleRow(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.weight(1f)
        ) {
            Icon(
                imageVector = Icons.Filled.Fingerprint,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
            Spacer(modifier = Modifier.width(10.dp))
            Column {
                Text(
                    text = stringResource(R.string.enable_biometric_setup),
                    style = MaterialTheme.typography.titleSmall
                )
                Text(
                    text = "Key sealed in Android Keystore",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag("setup_biometric_switch")
        )
    }
}
