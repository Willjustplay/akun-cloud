package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.security.Aes256Crypto
import com.example.security.BiometricAvailability
import com.example.ui.components.CryptoStatusPill
import com.example.ui.components.ObsidianCard
import com.example.ui.components.ObsidianShieldEmblem
import com.example.ui.components.PasswordStrengthMeter
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.viewmodel.VaultUiState

@Composable
fun AuthLockScreen(
    uiState: VaultUiState,
    biometricAvailability: BiometricAvailability,
    onCreateVault: (password: String, confirm: String, enableBiometric: Boolean) -> Unit,
    onRestoreFromGitHub: (owner: String, repo: String, branch: String, pat: String, password: String, enableBiometric: Boolean) -> Unit,
    onUnlockWithPassword: (String) -> Unit,
    onRequestBiometricUnlock: () -> Unit,
    onClearError: () -> Unit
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
            ObsidianShieldEmblem(size = 86.dp)
            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = stringResource(R.string.app_name),
                style = MaterialTheme.typography.displaySmall,
                color = MaterialTheme.colorScheme.onBackground
            )
            Spacer(modifier = Modifier.height(6.dp))
            CryptoStatusPill(label = "AES-256-GCM · PBKDF2-SHA256 · GITHUB SYNC")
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
                    onCreateVault = onCreateVault,
                    onRestoreFromGitHub = onRestoreFromGitHub,
                    onClearError = onClearError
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
    onCreateVault: (password: String, confirm: String, enableBiometric: Boolean) -> Unit,
    onRestoreFromGitHub: (owner: String, repo: String, branch: String, pat: String, password: String, enableBiometric: Boolean) -> Unit,
    onClearError: () -> Unit
) {
    var mode by rememberSaveable { mutableIntStateOf(0) } // 0 = Create New, 1 = Restore from GitHub
    var masterPassword by rememberSaveable { mutableStateOf("") }
    var confirmPassword by rememberSaveable { mutableStateOf("") }
    var showPassword by rememberSaveable { mutableStateOf(false) }
    var enableBiometric by rememberSaveable {
        mutableStateOf(biometricAvailability == BiometricAvailability.AVAILABLE)
    }

    // Restore from GitHub inputs
    var ghOwner by rememberSaveable { mutableStateOf("") }
    var ghRepo by rememberSaveable { mutableStateOf("") }
    var ghBranch by rememberSaveable { mutableStateOf("main") }
    var ghPat by rememberSaveable { mutableStateOf("") }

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
            modifier = Modifier.testTag("mode_create_vault")
        ) {
            Text("New Vault")
        }
        SegmentedButton(
            selected = mode == 1,
            onClick = {
                mode = 1
                onClearError()
            },
            shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
            modifier = Modifier.testTag("mode_restore_github")
        ) {
            Text("Restore GitHub")
        }
    }

    ObsidianCard(modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = if (mode == 0) Icons.Filled.Shield else Icons.Filled.CloudDownload,
                contentDescription = null,
                tint = if (mode == 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary,
                modifier = Modifier.size(22.dp)
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = if (mode == 0) stringResource(R.string.create_vault_title) else stringResource(R.string.restore_vault_title),
                style = MaterialTheme.typography.headlineSmall
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = if (mode == 0) stringResource(R.string.create_vault_subtitle) else stringResource(R.string.restore_vault_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(16.dp))

        if (mode == 1) {
            OutlinedTextField(
                value = ghOwner,
                onValueChange = { ghOwner = it; onClearError() },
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
                    value = ghRepo,
                    onValueChange = { ghRepo = it; onClearError() },
                    label = { Text(stringResource(R.string.github_repo_label)) },
                    singleLine = true,
                    modifier = Modifier
                        .weight(1.4f)
                        .testTag("restore_repo_input"),
                    shape = RoundedCornerShape(14.dp)
                )
                OutlinedTextField(
                    value = ghBranch,
                    onValueChange = { ghBranch = it; onClearError() },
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
                value = ghPat,
                onValueChange = { ghPat = it; onClearError() },
                label = { Text(stringResource(R.string.github_pat_label)) },
                placeholder = { Text("github_pat_...", fontFamily = JetBrainsMonoFontFamily) },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("restore_pat_input"),
                shape = RoundedCornerShape(14.dp)
            )
            Spacer(modifier = Modifier.height(12.dp))
        }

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

        if (mode == 0) {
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
        }

        if (biometricAvailability == BiometricAvailability.AVAILABLE) {
            Spacer(modifier = Modifier.height(14.dp))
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
                    checked = enableBiometric,
                    onCheckedChange = { enableBiometric = it },
                    modifier = Modifier.testTag("setup_biometric_switch")
                )
            }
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
                if (mode == 0) {
                    onCreateVault(masterPassword, confirmPassword, enableBiometric)
                } else {
                    onRestoreFromGitHub(ghOwner, ghRepo, ghBranch, ghPat, masterPassword, enableBiometric)
                }
            },
            enabled = !uiState.isAuthBusy,
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .testTag(if (mode == 0) "create_vault_button" else "restore_vault_button"),
            shape = RoundedCornerShape(14.dp)
        ) {
            if (uiState.isAuthBusy) {
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onPrimary
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(if (mode == 0) "Generating AES-256 Vault…" else "Restoring from GitHub…")
            } else {
                Text(
                    text = if (mode == 0) stringResource(R.string.create_vault_button) else stringResource(R.string.restore_pull_button),
                    style = MaterialTheme.typography.labelLarge
                )
            }
        }
    }
}
