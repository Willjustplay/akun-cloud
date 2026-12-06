package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Password
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.ScreenshotMonitor
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.security.Aes256Crypto
import com.example.security.BiometricAvailability
import com.example.security.SecuritySettings
import com.example.ui.components.CryptoStatusPill
import com.example.ui.components.LogoutAccountConfirmDialog
import com.example.ui.components.ObsidianCard
import com.example.ui.components.PasswordStrengthMeter
import com.example.ui.theme.DangerCrimson
import com.example.ui.theme.JetBrainsMonoFontFamily

@Composable
fun SecurityScreen(
    settings: SecuritySettings,
    isGitHubConfigured: Boolean,
    connectedRepoLabel: String?,
    pendingChangesCount: Int,
    biometricAvailability: BiometricAvailability,
    onRequestEnableBiometrics: () -> Unit,
    onDisableBiometrics: () -> Unit,
    onToggleFlagSecure: (Boolean) -> Unit,
    onSelectAutoLockMinutes: (Int) -> Unit,
    onChangeMasterPassword: (current: String, next: String, confirm: String, onDone: () -> Unit) -> Unit,
    onShowLoginQr: () -> Unit,
    onLockNow: () -> Unit,
    onLogoutAccount: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showChangePasswordDialog by remember { mutableStateOf(false) }
    var showLogoutDialog by remember { mutableStateOf(false) }

    if (showLogoutDialog) {
        LogoutAccountConfirmDialog(
            repoLabel = connectedRepoLabel,
            pendingChangesCount = pendingChangesCount,
            onConfirmLogout = {
                showLogoutDialog = false
                onLogoutAccount()
            },
            onDismiss = { showLogoutDialog = false }
        )
    }

    if (showChangePasswordDialog) {
        ChangeMasterPasswordDialog(
            onDismiss = { showChangePasswordDialog = false },
            onSubmit = { current, next, confirm ->
                onChangeMasterPassword(current, next, confirm) {
                    showChangePasswordDialog = false
                }
            }
        )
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
                        text = stringResource(R.string.security_title),
                        style = MaterialTheme.typography.headlineLarge
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    CryptoStatusPill(label = "HARDWARE KEYSTORE · ZERO-KNOWLEDGE")
                }
            }

            item(key = "unlock_controls") {
                ObsidianCard(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "Access & Protection",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Spacer(modifier = Modifier.height(12.dp))

                    // Biometrics
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Fingerprint,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(text = "Biometric Unlock", style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = when (biometricAvailability) {
                                    BiometricAvailability.AVAILABLE -> "Wrap AES-256 vault key with Android Keystore"
                                    BiometricAvailability.NONE_ENROLLED -> "Enroll fingerprint or face unlock in Android Settings"
                                    BiometricAvailability.UNAVAILABLE -> "Biometric hardware unavailable on this device"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = settings.biometricEnabled,
                            enabled = biometricAvailability == BiometricAvailability.AVAILABLE || settings.biometricEnabled,
                            onCheckedChange = { wantEnabled ->
                                if (wantEnabled) onRequestEnableBiometrics() else onDisableBiometrics()
                            },
                            modifier = Modifier.testTag("security_biometric_switch")
                        )
                    }

                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 12.dp),
                        color = MaterialTheme.colorScheme.outline
                    )

                    // Screenshot Protection
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Filled.ScreenshotMonitor,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(text = "Screen Privacy (FLAG_SECURE)", style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = "Blocks screenshots, screen recording, and streaming preview displays",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = settings.flagSecureEnabled,
                            onCheckedChange = onToggleFlagSecure,
                            modifier = Modifier.testTag("security_flag_secure_switch")
                        )
                    }

                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 12.dp),
                        color = MaterialTheme.colorScheme.outline
                    )

                    // Auto-Lock Timeout
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Filled.Timer,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.tertiary
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text(text = "Auto-Lock Timeout", style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = "Clears AES-256 session key from RAM after backgrounding",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    val options = listOf(
                        0 to "Immediate",
                        1 to "1 min",
                        5 to "5 min",
                        15 to "15 min",
                        -1 to "Manual"
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(options) { (mins, label) ->
                            FilterChip(
                                selected = settings.autoLockMinutes == mins,
                                onClick = { onSelectAutoLockMinutes(mins) },
                                label = { Text(label) },
                                modifier = Modifier.testTag("autolock_$mins")
                            )
                        }
                    }
                }
            }

            item(key = "crypto_specs") {
                ObsidianCard(modifier = Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Filled.Security,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = "Cryptographic Specification",
                            style = MaterialTheme.typography.titleMedium
                        )
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    SpecRow("Crypto Engine", com.example.security.RustCoreBridge.engineShortLabel)
                    SpecRow("Cipher Suite", "AES-256-GCM (NoPadding)")
                    SpecRow("Authentication Tag", "128-bit GMAC Integrity")
                    SpecRow("Nonce / IV", "Unique 96-bit SecureRandom per write")
                    SpecRow("Key Derivation", "PBKDF2WithHmacSHA256 (210,000 iter)")
                    SpecRow("Local Storage", "Encrypted Room Blobs (Zero Plaintext)")
                    SpecRow("Token & Bio Wrap", "Hardware-Backed Android Keystore")
                }
            }

            item(key = "actions") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(
                        onClick = onShowLoginQr,
                        enabled = isGitHubConfigured,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .testTag("security_show_login_qr_button"),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(Icons.Filled.QrCode2, contentDescription = null, modifier = Modifier.size(19.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            if (isGitHubConfigured) "Show Encrypted Login QR"
                            else "Login QR (Connect GitHub in Sync Tab)"
                        )
                    }

                    OutlinedButton(
                        onClick = { showChangePasswordDialog = true },
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .testTag("change_master_password_button"),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(Icons.Filled.Password, contentDescription = null, modifier = Modifier.size(19.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.change_master_password))
                    }

                    Button(
                        onClick = onLockNow,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            contentColor = MaterialTheme.colorScheme.onSurface
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .testTag("security_lock_now_button"),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(Icons.Filled.Lock, contentDescription = null, modifier = Modifier.size(19.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.lock_now))
                    }

                    OutlinedButton(
                        onClick = { showLogoutDialog = true },
                        border = BorderStroke(1.dp, DangerCrimson.copy(alpha = 0.65f)),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = DangerCrimson),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .testTag("security_logout_account_button"),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Logout,
                            contentDescription = null,
                            modifier = Modifier.size(19.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Logout Account & Repository")
                    }
                }
            }
        }
    }
}

@Composable
private fun SpecRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurface,
            fontFamily = JetBrainsMonoFontFamily
        )
    }
}

@Composable
private fun ChangeMasterPasswordDialog(
    onDismiss: () -> Unit,
    onSubmit: (current: String, next: String, confirm: String) -> Unit
) {
    var current by rememberSaveable { mutableStateOf("") }
    var next by rememberSaveable { mutableStateOf("") }
    var confirm by rememberSaveable { mutableStateOf("") }
    val strength = remember(next) { Aes256Crypto.evaluatePasswordStrength(next) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Rotate Master Password") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "All local records will be re-encrypted with a fresh AES-256-GCM key and marked Pending Push for GitHub.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = current,
                    onValueChange = { current = it },
                    label = { Text("Current Master Password") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = next,
                    onValueChange = { next = it },
                    label = { Text("New Master Password (min 8 chars)") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth()
                )
                if (next.isNotEmpty()) {
                    PasswordStrengthMeter(strength = strength)
                }
                OutlinedTextField(
                    value = confirm,
                    onValueChange = { confirm = it },
                    label = { Text("Confirm New Master Password") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSubmit(current, next, confirm) },
                enabled = current.isNotBlank() && next.length >= 8 && confirm.isNotBlank()
            ) {
                Text("Re-Encrypt Vault")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        }
    )
}
