package com.example.ui.screens

import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.security.AppPermissionsHelper
import com.example.ui.components.CryptoStatusPill
import com.example.ui.components.ObsidianCard
import com.example.ui.components.ObsidianShieldEmblem
import com.example.ui.theme.SyncCyan
import com.example.ui.theme.VaultEmerald
import com.example.ui.theme.WarningAmber
import kotlinx.coroutines.delay

@Composable
fun PermissionGateScreen(
    onPermissionsResolved: () -> Unit,
    onContinueAnyway: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var cameraGranted by rememberSaveable {
        mutableStateOf(AppPermissionsHelper.hasCameraPermission(context))
    }
    var mediaGranted by rememberSaveable {
        mutableStateOf(
            AppPermissionsHelper.hasMediaReadPermission(context) &&
                AppPermissionsHelper.hasLegacyWriteStoragePermission(context)
        )
    }
    var hasAutoPrompted by rememberSaveable { mutableStateOf(false) }
    var deniedOnce by rememberSaveable { mutableStateOf(false) }

    fun refreshPermissionStates() {
        cameraGranted = AppPermissionsHelper.hasCameraPermission(context)
        mediaGranted = AppPermissionsHelper.hasMediaReadPermission(context) &&
            AppPermissionsHelper.hasLegacyWriteStoragePermission(context)
        if (AppPermissionsHelper.hasAllStartupPermissions(context)) {
            onPermissionsResolved()
        }
    }

    val multiPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        refreshPermissionStates()
        if (!AppPermissionsHelper.hasAllStartupPermissions(context)) {
            deniedOnce = true
        }
    }

    // Re-check permissions when returning from system Settings
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refreshPermissionStates()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    // Automatically request required permissions once after the first frame is safely attached
    LaunchedEffect(Unit) {
        if (!hasAutoPrompted) {
            hasAutoPrompted = true
            delay(180L)
            val missing = AppPermissionsHelper.missingStartupPermissions(context)
            if (missing.isEmpty()) {
                onPermissionsResolved()
            } else {
                runCatching {
                    multiPermissionLauncher.launch(missing.toTypedArray())
                }
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .safeDrawingPadding(),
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
            ObsidianShieldEmblem(size = 82.dp)
            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = stringResource(R.string.app_name),
                style = MaterialTheme.typography.displaySmall,
                color = MaterialTheme.colorScheme.onBackground
            )
            Spacer(modifier = Modifier.height(6.dp))
            CryptoStatusPill(label = "APP PERMISSIONS SETUP", accent = SyncCyan)
            Spacer(modifier = Modifier.height(22.dp))

            ObsidianCard(modifier = Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Filled.Shield,
                        contentDescription = null,
                        tint = VaultEmerald,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = "Permissions Required",
                        style = MaterialTheme.typography.headlineSmall
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Grant Camera and Photos/Storage permissions before opening ObsidianVault so QR scanning and saving Login QR PNG files work smoothly.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(16.dp))

                PermissionStatusItem(
                    icon = Icons.Filled.CameraAlt,
                    title = "Camera",
                    description = "Scan Encrypted Login QR codes directly to restore your vault.",
                    isGranted = cameraGranted
                )
                Spacer(modifier = Modifier.height(10.dp))
                PermissionStatusItem(
                    icon = Icons.Filled.PhotoLibrary,
                    title = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) "Photos & Media" else "Storage & Gallery",
                    description = "Save Encrypted Login QR PNG recovery cards and import QR images from gallery.",
                    isGranted = mediaGranted
                )

                Spacer(modifier = Modifier.height(18.dp))
                Button(
                    onClick = {
                        val missing = AppPermissionsHelper.missingStartupPermissions(context)
                        if (missing.isEmpty()) {
                            onPermissionsResolved()
                        } else {
                            runCatching {
                                multiPermissionLauncher.launch(missing.toTypedArray())
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = VaultEmerald,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("grant_startup_permissions_button"),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text(
                        text = "Grant Required Permissions",
                        style = MaterialTheme.typography.labelLarge
                    )
                }

                if (deniedOnce) {
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = { AppPermissionsHelper.openAppSettings(context) },
                        border = BorderStroke(1.dp, SyncCyan.copy(alpha = 0.6f)),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = SyncCyan),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("open_app_settings_permissions_button"),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(Icons.Filled.Settings, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Open App Settings")
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
                TextButton(
                    onClick = onContinueAnyway,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("skip_startup_permissions_button")
                ) {
                    Text(
                        text = "Continue without granting now",
                        textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun PermissionStatusItem(
    icon: ImageVector,
    title: String,
    description: String,
    isGranted: Boolean
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(
            1.dp,
            if (isGranted) VaultEmerald.copy(alpha = 0.45f) else MaterialTheme.colorScheme.outline
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (isGranted) VaultEmerald else SyncCyan,
                modifier = Modifier.size(22.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (isGranted) {
                Icon(
                    imageVector = Icons.Filled.CheckCircle,
                    contentDescription = "Granted",
                    tint = VaultEmerald,
                    modifier = Modifier.size(20.dp)
                )
            } else {
                Text(
                    text = "Needed",
                    style = MaterialTheme.typography.labelSmall,
                    color = WarningAmber,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}
