package com.example.ui.components

import android.Manifest
import android.app.Activity
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Size
import android.view.ViewGroup
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.security.AppPermissionsHelper
import com.example.security.QrLoginCodec
import com.example.security.findActivity
import com.example.ui.theme.DangerCrimson
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.SyncCyan
import com.example.ui.theme.VaultEmerald
import com.example.ui.theme.WarningAmber
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

@Composable
fun LoginQrDisplayDialog(
    qrPayload: String,
    repoLabel: String,
    onSaveToGallery: (onResult: (success: Boolean, message: String) -> Unit) -> Unit,
    onSaveToDocumentUri: (uri: Uri, onResult: (success: Boolean, message: String) -> Unit) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var qrBitmap by remember(qrPayload) { mutableStateOf<Bitmap?>(null) }
    var isSaving by remember { mutableStateOf(false) }
    var saveStatus by remember { mutableStateOf<Pair<String, Boolean>?>(null) }

    LaunchedEffect(qrPayload) {
        qrBitmap = withContext(Dispatchers.Default) {
            runCatching { QrLoginCodec.generateQrBitmap(qrPayload, sizePx = 760) }.getOrNull()
        }
    }

    val fallbackDocLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("image/png")
    ) { uri ->
        if (uri != null) {
            isSaving = true
            onSaveToDocumentUri(uri) { ok, msg ->
                isSaving = false
                saveStatus = msg to !ok
            }
        }
    }

    val legacyWritePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            isSaving = true
            onSaveToGallery { ok, msg ->
                isSaving = false
                saveStatus = msg to !ok
            }
        } else {
            // Gracefully fall back to SAF CreateDocument on Android 7-9 if storage permission denied
            val launched = runCatching {
                fallbackDocLauncher.launch("obsidian-vault-login-qr.png")
                true
            }.getOrDefault(false)
            if (!launched) {
                saveStatus = "Storage permission is required to save PNG. Grant permission in App Settings." to true
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, VaultEmerald.copy(alpha = 0.45f)),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .testTag("login_qr_display_dialog")
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Filled.QrCode2,
                            contentDescription = null,
                            tint = VaultEmerald,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Encrypted Login QR",
                            style = MaterialTheme.typography.titleLarge
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Filled.Close, contentDescription = "Close")
                    }
                }

                Spacer(modifier = Modifier.height(4.dp))
                CryptoStatusPill(
                    label = "AES-256-GCM · MASTER PASSWORD REQUIRED",
                    accent = VaultEmerald
                )
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = repoLabel,
                    style = MaterialTheme.typography.labelMedium,
                    fontFamily = JetBrainsMonoFontFamily,
                    color = SyncCyan
                )

                Spacer(modifier = Modifier.height(16.dp))
                // High-contrast white frame ensures reliable scanning on dark OLED screens
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = Color.White,
                    border = BorderStroke(2.dp, VaultEmerald.copy(alpha = 0.5f)),
                    modifier = Modifier
                        .size(260.dp)
                        .testTag("login_qr_bitmap_container")
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(14.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        val bmp = qrBitmap
                        if (bmp != null && !bmp.isRecycled) {
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = "Encrypted ObsidianVault Login QR Code",
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            CircularProgressIndicator(color = VaultEmerald)
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))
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
                            text = "Scan this QR on a new device and enter your Master Password to log in directly — no Repo, PAT, or GitHub browser sign-in needed. Safe to save or print as a recovery card.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                AnimatedVisibility(visible = saveStatus != null) {
                    val status = saveStatus
                    if (status != null) {
                        Text(
                            text = status.first,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (status.second) DangerCrimson else VaultEmerald,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(top = 10.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            saveStatus = null
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ||
                                AppPermissionsHelper.hasLegacyWriteStoragePermission(context)
                            ) {
                                isSaving = true
                                onSaveToGallery { ok, msg ->
                                    isSaving = false
                                    saveStatus = msg to !ok
                                }
                            } else {
                                runCatching {
                                    legacyWritePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                                }.onFailure {
                                    saveStatus = "Unable to request storage permission. Open App Settings to enable Storage." to true
                                }
                            }
                        },
                        enabled = !isSaving,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("save_login_qr_png_button"),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        if (isSaving) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Save PNG")
                    }
                    Button(
                        onClick = onDismiss,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = VaultEmerald,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("close_login_qr_button"),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Text("Done")
                    }
                }
            }
        }
    }
}

@Composable
fun QrCodeScannerDialog(
    onValidateQr: (String) -> String?,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    var hasCameraPermission by remember {
        mutableStateOf(AppPermissionsHelper.hasCameraPermission(context))
    }
    var scanError by remember { mutableStateOf<String?>(null) }
    var isDecodingGallery by remember { mutableStateOf(false) }
    var showInAppGalleryPicker by remember { mutableStateOf(false) }

    fun handlePickedImageUri(uri: Uri?) {
        if (uri == null) return
        scope.launch {
            isDecodingGallery = true
            scanError = null
            val decoded = decodeQrFromGalleryUri(context, uri)
            isDecodingGallery = false
            if (decoded == null) {
                scanError = "No QR code found in the selected image. Choose a clearer QR photo or recovery PNG."
            } else {
                val validationErr = onValidateQr(decoded)
                if (validationErr == null) {
                    onDismiss()
                } else {
                    scanError = validationErr
                }
            }
        }
    }

    // Refresh camera permission automatically if user returns from Android Settings
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasCameraPermission = AppPermissionsHelper.hasCameraPermission(context)
                if (hasCameraPermission && scanError?.contains("Camera permission", ignoreCase = true) == true) {
                    scanError = null
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
        if (!granted) {
            scanError = "Camera permission denied. Enable Camera in App Settings or pick a saved QR PNG from Gallery."
        } else {
            scanError = null
        }
    }

    // Tier 1: Modern Android Photo Picker (Android 11+ / 13-16 — does not require DocumentsUI)
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        handlePickedImageUri(uri)
    }

    // Tier 2: Direct OEM Gallery ACTION_PICK (MIUI/HyperOS, Samsung, ColorOS, Google Photos)
    val actionPickLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            handlePickedImageUri(result.data?.data)
        }
    }

    // Tier 3: SAF OpenDocument
    val openDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        handlePickedImageUri(uri)
    }

    // Tier 4: Legacy GetContent
    val getContentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        handlePickedImageUri(uri)
    }

    fun launchBestGalleryPicker() {
        scanError = null

        // Tier 1: Android Photo Picker
        if (runCatching { ActivityResultContracts.PickVisualMedia.isPhotoPickerAvailable(context) }.getOrDefault(false)) {
            val launched = runCatching {
                photoPickerLauncher.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                )
                true
            }.getOrDefault(false)
            if (launched) return
        }

        // Tier 2: Direct Gallery ACTION_PICK
        val pickIntent = Intent(Intent.ACTION_PICK, MediaStore.Images.Media.EXTERNAL_CONTENT_URI).apply {
            type = "image/*"
        }
        val pickLaunched = runCatching {
            actionPickLauncher.launch(pickIntent)
            true
        }.getOrDefault(false)
        if (pickLaunched) return

        // Tier 3: SAF OpenDocument
        val openDocLaunched = runCatching {
            openDocumentLauncher.launch(arrayOf("image/*"))
            true
        }.getOrDefault(false)
        if (openDocLaunched) return

        // Tier 4: Legacy GetContent
        val getContentLaunched = runCatching {
            getContentLauncher.launch("image/*")
            true
        }.getOrDefault(false)
        if (getContentLaunched) return

        // Tier 5: Built-in MediaStore Gallery Picker (works even with zero external gallery/file picker apps!)
        showInAppGalleryPicker = true
    }

    if (showInAppGalleryPicker) {
        InAppQrImagePickerDialog(
            onImageSelected = { uri ->
                showInAppGalleryPicker = false
                handlePickedImageUri(uri)
            },
            onDismiss = { showInAppGalleryPicker = false }
        )
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, SyncCyan.copy(alpha = 0.45f)),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .testTag("qr_scanner_dialog")
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Filled.QrCodeScanner,
                            contentDescription = null,
                            tint = SyncCyan,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Scan Login QR",
                            style = MaterialTheme.typography.titleLarge
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Filled.Close, contentDescription = "Close scanner")
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Point your camera at an ObsidianVault Encrypted Login QR, or pick a saved QR PNG from your gallery.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Spacer(modifier = Modifier.height(14.dp))

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f)
                        .clip(RoundedCornerShape(18.dp))
                        .background(MaterialTheme.colorScheme.background),
                    contentAlignment = Alignment.Center
                ) {
                    if (hasCameraPermission) {
                        CameraQrPreviewView(
                            onRawQrDecoded = { raw ->
                                val err = onValidateQr(raw)
                                if (err == null) {
                                    onDismiss()
                                    true
                                } else {
                                    scanError = err
                                    false
                                }
                            },
                            onCameraError = { err ->
                                scanError = err
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                        QrScannerOverlayFrame(modifier = Modifier.fillMaxSize())
                    } else {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(
                                imageVector = Icons.Filled.CameraAlt,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(44.dp)
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            Text(
                                text = "Camera permission is required for live scanning",
                                style = MaterialTheme.typography.titleSmall,
                                textAlign = TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                            Button(
                                onClick = {
                                    runCatching {
                                        permissionLauncher.launch(Manifest.permission.CAMERA)
                                    }.onFailure {
                                        scanError = "Could not open camera permission prompt. Use App Settings below."
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = VaultEmerald,
                                    contentColor = MaterialTheme.colorScheme.onPrimary
                                ),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text("Grant Camera Permission")
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            TextButton(
                                onClick = { AppPermissionsHelper.openAppSettings(context) }
                            ) {
                                Icon(Icons.Filled.Settings, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Open App Settings")
                            }
                        }
                    }

                    if (isDecodingGallery) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black.copy(alpha = 0.65f)),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(color = SyncCyan)
                        }
                    }
                }

                AnimatedVisibility(visible = !scanError.isNullOrBlank()) {
                    Text(
                        text = scanError.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = DangerCrimson,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = 10.dp)
                    )
                }

                Spacer(modifier = Modifier.height(14.dp))
                OutlinedButton(
                    onClick = { launchBestGalleryPicker() },
                    enabled = !isDecodingGallery,
                    border = BorderStroke(1.dp, SyncCyan.copy(alpha = 0.6f)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = SyncCyan),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("qr_pick_from_gallery_button"),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.Filled.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Pick QR Image from Gallery", fontWeight = FontWeight.Medium)
                }

                Spacer(modifier = Modifier.height(4.dp))
                TextButton(
                    onClick = {
                        scanError = null
                        showInAppGalleryPicker = true
                    },
                    enabled = !isDecodingGallery,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("qr_open_builtin_gallery_button")
                ) {
                    Text(
                        text = "Browse Saved QR Photos (Built-in)",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
fun LogoutAccountConfirmDialog(
    repoLabel: String?,
    pendingChangesCount: Int,
    onConfirmLogout: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.Logout,
                contentDescription = null,
                tint = DangerCrimson
            )
        },
        title = { Text("Logout Account & Repository?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!repoLabel.isNullOrBlank()) {
                    Text(
                        text = repoLabel,
                        style = MaterialTheme.typography.labelMedium,
                        fontFamily = JetBrainsMonoFontFamily,
                        color = SyncCyan
                    )
                }
                if (pendingChangesCount > 0) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = WarningAmber.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, WarningAmber.copy(alpha = 0.45f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Warning: You have $pendingChangesCount unsynced local change(s). Push to GitHub first if you want to keep them.",
                            style = MaterialTheme.typography.bodySmall,
                            color = WarningAmber,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }
                Text(
                    text = "This will sign out of GitHub, remove local encrypted vault cache and Keystore keys from this device, and return to the login screen. Your encrypted files on GitHub remain untouched.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirmLogout,
                colors = ButtonDefaults.buttonColors(
                    containerColor = DangerCrimson,
                    contentColor = Color.White
                ),
                modifier = Modifier.testTag("confirm_logout_account_button")
            ) {
                Text("Logout")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
private fun CameraQrPreviewView(
    onRawQrDecoded: (String) -> Boolean,
    onCameraError: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val fallbackLifecycle = LocalLifecycleOwner.current
    val hostLifecycleOwner = remember(context, fallbackLifecycle) {
        (context.findActivity() as? LifecycleOwner) ?: fallbackLifecycle
    }
    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    val acceptedFlag = remember { AtomicBoolean(false) }
    val isDisposed = remember { AtomicBoolean(false) }
    var lastRejectedRaw by remember { mutableStateOf<String?>(null) }
    var boundProvider by remember { mutableStateOf<ProcessCameraProvider?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            isDisposed.set(true)
            runCatching { boundProvider?.unbindAll() }
            runCatching { analysisExecutor.shutdown() }
        }
    }

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            val previewView = PreviewView(ctx).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
                // COMPATIBLE (TextureView) avoids SurfaceView crashes & clipping issues inside Dialogs
                implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                scaleType = PreviewView.ScaleType.FILL_CENTER
            }

            if (!AppPermissionsHelper.hasCameraPermission(ctx)) {
                onCameraError("Camera permission not granted.")
                return@AndroidView previewView
            }

            val providerFuture = ProcessCameraProvider.getInstance(ctx)
            providerFuture.addListener(
                {
                    if (isDisposed.get() || analysisExecutor.isShutdown) return@addListener
                    if (!AppPermissionsHelper.hasCameraPermission(ctx)) return@addListener

                    runCatching {
                        val cameraProvider = providerFuture.get()
                        if (isDisposed.get()) return@runCatching
                        boundProvider = cameraProvider

                        val selector = when {
                            cameraProvider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA) ->
                                CameraSelector.DEFAULT_BACK_CAMERA

                            cameraProvider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA) ->
                                CameraSelector.DEFAULT_FRONT_CAMERA

                            else -> throw IllegalStateException("No camera available on this device.")
                        }

                        val preview = Preview.Builder().build().also {
                            it.surfaceProvider = previewView.surfaceProvider
                        }
                        val analysis = ImageAnalysis.Builder()
                            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                            .build()
                            .also { imageAnalysis ->
                                imageAnalysis.setAnalyzer(analysisExecutor) { imageProxy ->
                                    try {
                                        if (isDisposed.get() || acceptedFlag.get()) return@setAnalyzer
                                        val plane = imageProxy.planes.firstOrNull() ?: return@setAnalyzer
                                        val buffer = plane.buffer
                                        val bytes = ByteArray(buffer.remaining())
                                        buffer.get(bytes)
                                        val decoded = QrLoginCodec.decodeQrFromLumaBytes(
                                            yBytes = bytes,
                                            rowStride = plane.rowStride,
                                            width = imageProxy.width,
                                            height = imageProxy.height
                                        )
                                        if (!decoded.isNullOrBlank() && decoded != lastRejectedRaw) {
                                            mainHandler.post {
                                                if (!isDisposed.get() && !acceptedFlag.get()) {
                                                    val accepted = onRawQrDecoded(decoded)
                                                    if (accepted) {
                                                        acceptedFlag.set(true)
                                                    } else {
                                                        lastRejectedRaw = decoded
                                                    }
                                                }
                                            }
                                        }
                                    } finally {
                                        imageProxy.close()
                                    }
                                }
                            }

                        cameraProvider.unbindAll()
                        cameraProvider.bindToLifecycle(
                            hostLifecycleOwner,
                            selector,
                            preview,
                            analysis
                        )
                    }.onFailure { err ->
                        if (!isDisposed.get()) {
                            onCameraError(
                                err.message ?: "Unable to start camera preview. Try picking a QR image from Gallery."
                            )
                        }
                    }
                },
                ContextCompat.getMainExecutor(context)
            )

            previewView
        }
    )
}

@Composable
private fun QrScannerOverlayFrame(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val frameSize = size.minDimension * 0.68f
        val left = (size.width - frameSize) / 2f
        val top = (size.height - frameSize) / 2f
        val right = left + frameSize
        val bottom = top + frameSize
        val corner = frameSize * 0.14f
        val stroke = 4.dp.toPx()

        // Top-left
        drawLine(SyncCyan, Offset(left, top), Offset(left + corner, top), stroke, StrokeCap.Round)
        drawLine(SyncCyan, Offset(left, top), Offset(left, top + corner), stroke, StrokeCap.Round)
        // Top-right
        drawLine(SyncCyan, Offset(right - corner, top), Offset(right, top), stroke, StrokeCap.Round)
        drawLine(SyncCyan, Offset(right, top), Offset(right, top + corner), stroke, StrokeCap.Round)
        // Bottom-left
        drawLine(SyncCyan, Offset(left, bottom - corner), Offset(left, bottom), stroke, StrokeCap.Round)
        drawLine(SyncCyan, Offset(left, bottom), Offset(left + corner, bottom), stroke, StrokeCap.Round)
        // Bottom-right
        drawLine(SyncCyan, Offset(right - corner, bottom), Offset(right, bottom), stroke, StrokeCap.Round)
        drawLine(SyncCyan, Offset(right, bottom - corner), Offset(right, bottom), stroke, StrokeCap.Round)
    }
}

private data class DeviceGalleryImage(
    val uri: Uri,
    val displayName: String,
    val isObsidianQrMatch: Boolean
)

@Composable
private fun InAppQrImagePickerDialog(
    onImageSelected: (Uri) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var hasMediaPermission by remember {
        mutableStateOf(AppPermissionsHelper.hasMediaReadPermission(context))
    }
    var isLoading by remember { mutableStateOf(true) }
    var images by remember { mutableStateOf<List<DeviceGalleryImage>>(emptyList()) }

    val mediaPermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Manifest.permission.READ_MEDIA_IMAGES
    } else {
        Manifest.permission.READ_EXTERNAL_STORAGE
    }

    val mediaPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasMediaPermission = granted
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasMediaPermission = AppPermissionsHelper.hasMediaReadPermission(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(hasMediaPermission) {
        if (hasMediaPermission) {
            isLoading = true
            images = queryRecentGalleryImages(context)
            isLoading = false
        } else {
            isLoading = false
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, SyncCyan.copy(alpha = 0.45f)),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .testTag("in_app_qr_gallery_dialog")
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Filled.PhotoLibrary,
                            contentDescription = null,
                            tint = SyncCyan,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Select QR Photo",
                            style = MaterialTheme.typography.titleLarge
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Filled.Close, contentDescription = "Close gallery")
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Saved ObsidianVault Login QR images are listed first. Tap any image to scan.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(12.dp))

                when {
                    !hasMediaPermission -> {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = "Photos permission is needed to browse images directly inside the app.",
                                style = MaterialTheme.typography.bodyMedium,
                                textAlign = TextAlign.Center,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                            Button(
                                onClick = {
                                    runCatching { mediaPermLauncher.launch(mediaPermission) }
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = VaultEmerald,
                                    contentColor = MaterialTheme.colorScheme.onPrimary
                                ),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text("Grant Photos Permission")
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            TextButton(onClick = { AppPermissionsHelper.openAppSettings(context) }) {
                                Text("Open App Settings")
                            }
                        }
                    }

                    isLoading -> {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(240.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(color = SyncCyan)
                        }
                    }

                    images.isEmpty() -> {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(200.dp)
                                .padding(16.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "No photos found on this device yet. Save an Encrypted Login QR PNG first or scan with the camera.",
                                style = MaterialTheme.typography.bodyMedium,
                                textAlign = TextAlign.Center,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    else -> {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(3),
                            contentPadding = PaddingValues(2.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 180.dp, max = 380.dp)
                        ) {
                            items(images, key = { it.uri.toString() }) { img ->
                                GalleryImageThumbTile(
                                    image = img,
                                    onClick = { onImageSelected(img.uri) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GalleryImageThumbTile(
    image: DeviceGalleryImage,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    var thumb by remember(image.uri) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(image.uri) {
        thumb = loadGalleryThumbnail(context, image.uri)
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.background,
        border = BorderStroke(
            width = if (image.isObsidianQrMatch) 1.5.dp else 1.dp,
            color = if (image.isObsidianQrMatch) VaultEmerald else MaterialTheme.colorScheme.outline
        ),
        modifier = Modifier
            .aspectRatio(1f)
            .clickable(onClick = onClick)
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            val bmp = thumb
            if (bmp != null && !bmp.isRecycled) {
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = image.displayName,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.QrCode2,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(28.dp)
                    )
                }
            }

            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.65f))
                    .padding(horizontal = 4.dp, vertical = 2.dp)
            ) {
                Text(
                    text = if (image.isObsidianQrMatch) "QR · ${image.displayName}" else image.displayName,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (image.isObsidianQrMatch) VaultEmerald else Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

private suspend fun queryRecentGalleryImages(
    context: Context,
    maxItems: Int = 90
): List<DeviceGalleryImage> = withContext(Dispatchers.IO) {
    runCatching {
        val resolver = context.contentResolver
        val projection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            arrayOf(
                MediaStore.Images.Media._ID,
                MediaStore.Images.Media.DISPLAY_NAME,
                MediaStore.Images.Media.RELATIVE_PATH
            )
        } else {
            arrayOf(
                MediaStore.Images.Media._ID,
                MediaStore.Images.Media.DISPLAY_NAME
            )
        }

        val collected = mutableListOf<DeviceGalleryImage>()
        resolver.query(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            projection,
            null,
            null,
            "${MediaStore.Images.Media.DATE_ADDED} DESC"
        )?.use { cursor ->
            val idIdx = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
            val nameIdx = cursor.getColumnIndex(MediaStore.Images.Media.DISPLAY_NAME)
            val pathIdx = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                cursor.getColumnIndex(MediaStore.Images.Media.RELATIVE_PATH)
            } else -1

            while (cursor.moveToNext() && collected.size < maxItems) {
                val id = cursor.getLong(idIdx)
                val name = if (nameIdx >= 0) cursor.getString(nameIdx).orEmpty() else "image_$id"
                val relPath = if (pathIdx >= 0) cursor.getString(pathIdx).orEmpty() else ""
                val uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)
                val isQrMatch = name.contains("ObsidianVault", ignoreCase = true) ||
                    name.contains("LoginQR", ignoreCase = true) ||
                    name.contains("login-qr", ignoreCase = true) ||
                    relPath.contains("ObsidianVault", ignoreCase = true)
                collected.add(DeviceGalleryImage(uri = uri, displayName = name, isObsidianQrMatch = isQrMatch))
            }
        }
        // Surface ObsidianVault QR PNG cards at the top while keeping newest-first order within each group
        collected.sortedByDescending { it.isObsidianQrMatch }
    }.getOrDefault(emptyList())
}

private suspend fun loadGalleryThumbnail(context: Context, uri: Uri): Bitmap? =
    withContext(Dispatchers.IO) {
        runCatching {
            val resolver = context.contentResolver
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                runCatching { resolver.loadThumbnail(uri, Size(240, 240), null) }.getOrNull()
                    ?.let { return@runCatching it }
            }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            val maxDim = maxOf(bounds.outWidth, bounds.outHeight)
            var sample = 1
            while (maxDim / sample > 300) sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
        }.getOrNull()
    }

private suspend fun decodeQrFromGalleryUri(context: Context, uri: Uri): String? =
    withContext(Dispatchers.IO) {
        runCatching {
            val resolver = context.contentResolver
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            val maxDim = maxOf(bounds.outWidth, bounds.outHeight)
            var sampleSize = 1
            while (maxDim > 0 && maxDim / sampleSize > 2000) {
                sampleSize *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            val streamBitmap = resolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, decodeOpts)
            }
            val bitmap = streamBitmap ?: if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val source = ImageDecoder.createSource(resolver, uri)
                ImageDecoder.decodeBitmap(source) { decoder, _, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                }
            } else {
                null
            } ?: return@runCatching null

            try {
                QrLoginCodec.decodeQrFromBitmap(bitmap)
            } finally {
                bitmap.recycle()
            }
        }.getOrNull()
    }
