package com.example.ui.screens

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Casino
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.data.model.DecryptedVaultItem
import com.example.data.model.SyncStatus
import com.example.security.Aes256Crypto
import com.example.security.AppPermissionsHelper
import com.example.security.DeviceStorageFile
import com.example.security.VaultFileHelper
import com.example.ui.components.ObsidianCard
import com.example.ui.components.PasswordStrengthMeter
import com.example.ui.components.SyncStatusBadge
import com.example.ui.components.categoryColor
import com.example.ui.components.categoryIcon
import com.example.ui.components.copyToClipboard
import com.example.ui.components.formatFileSize
import com.example.ui.components.formatTimestamp
import com.example.ui.theme.DangerCrimson
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.SyncCyan
import com.example.ui.theme.VaultEmerald
import com.example.ui.theme.WarningAmber
import com.example.viewmodel.VaultViewModel

@Composable
fun AccountEditorDialog(
    existing: DecryptedVaultItem.AccountItem? = null,
    prefillPassword: String? = null,
    onDismiss: () -> Unit,
    onSave: (
        existingId: String?,
        title: String,
        username: String,
        password: String,
        url: String,
        notes: String,
        tagsRaw: String,
        isFavorite: Boolean
    ) -> Unit
) {
    var title by rememberSaveable { mutableStateOf(existing?.title.orEmpty()) }
    var username by rememberSaveable { mutableStateOf(existing?.username.orEmpty()) }
    var password by rememberSaveable { mutableStateOf(existing?.password ?: prefillPassword.orEmpty()) }
    var url by rememberSaveable { mutableStateOf(existing?.url.orEmpty()) }
    var notes by rememberSaveable { mutableStateOf(existing?.notes.orEmpty()) }
    var tagsRaw by rememberSaveable { mutableStateOf(existing?.tags?.joinToString(", ").orEmpty()) }
    var isFavorite by rememberSaveable { mutableStateOf(existing?.isFavorite ?: false) }
    var showPassword by rememberSaveable { mutableStateOf(existing == null) }

    val strength = remember(password) { Aes256Crypto.evaluatePasswordStrength(password) }

    FullWidthObsidianDialog(
        title = if (existing == null) "New Encrypted Account" else "Edit Account",
        isFavorite = isFavorite,
        onToggleFavorite = { isFavorite = !isFavorite },
        onDismiss = onDismiss
    ) {
        OutlinedTextField(
            value = title,
            onValueChange = { title = it },
            label = { Text("Account Title *") },
            placeholder = { Text("e.g., GitHub Production, AWS Root") },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("account_title_input")
        )
        Spacer(modifier = Modifier.height(10.dp))
        OutlinedTextField(
            value = username,
            onValueChange = { username = it },
            label = { Text("Username or Email") },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("account_username_input")
        )
        Spacer(modifier = Modifier.height(10.dp))
        OutlinedTextField(
            value = password,
            onValueChange = { password = it },
            label = { Text("Password") },
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = JetBrainsMonoFontFamily),
            visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = {
                Row {
                    IconButton(
                        onClick = {
                            password = Aes256Crypto.generatePassword(
                                length = 20,
                                includeUppercase = true,
                                includeLowercase = true,
                                includeDigits = true,
                                includeSymbols = true,
                                excludeAmbiguous = false
                            )
                            showPassword = true
                        },
                        modifier = Modifier.testTag("account_generate_password_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Casino,
                            contentDescription = "Generate strong password",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                    IconButton(onClick = { showPassword = !showPassword }) {
                        Icon(
                            imageVector = if (showPassword) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                            contentDescription = if (showPassword) "Hide password" else "Show password"
                        )
                    }
                }
            },
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("account_password_input")
        )
        if (password.isNotEmpty()) {
            Spacer(modifier = Modifier.height(8.dp))
            PasswordStrengthMeter(strength = strength)
        }
        Spacer(modifier = Modifier.height(10.dp))
        OutlinedTextField(
            value = url,
            onValueChange = { url = it },
            label = { Text("Website URL (optional)") },
            placeholder = { Text("https://...") },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("account_url_input")
        )
        Spacer(modifier = Modifier.height(10.dp))
        OutlinedTextField(
            value = tagsRaw,
            onValueChange = { tagsRaw = it },
            label = { Text("Tags (comma separated)") },
            placeholder = { Text("work, finance, devops") },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(10.dp))
        OutlinedTextField(
            value = notes,
            onValueChange = { notes = it },
            label = { Text("Security Notes / Recovery Codes") },
            minLines = 3,
            maxLines = 6,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("account_notes_input")
        )
        Spacer(modifier = Modifier.height(18.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedButton(
                onClick = onDismiss,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp),
                shape = RoundedCornerShape(14.dp)
            ) {
                Text(stringResource(R.string.cancel))
            }
            Button(
                onClick = {
                    onSave(existing?.id, title, username, password, url, notes, tagsRaw, isFavorite)
                },
                enabled = title.isNotBlank(),
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("save_account_button"),
                shape = RoundedCornerShape(14.dp)
            ) {
                Text("Encrypt & Save")
            }
        }
    }
}

@Composable
fun NoteEditorDialog(
    existing: DecryptedVaultItem.NoteItem? = null,
    onDismiss: () -> Unit,
    onSave: (
        existingId: String?,
        title: String,
        content: String,
        tagsRaw: String,
        isFavorite: Boolean
    ) -> Unit
) {
    var title by rememberSaveable { mutableStateOf(existing?.title.orEmpty()) }
    var content by rememberSaveable { mutableStateOf(existing?.content.orEmpty()) }
    var tagsRaw by rememberSaveable { mutableStateOf(existing?.tags?.joinToString(", ").orEmpty()) }
    var isFavorite by rememberSaveable { mutableStateOf(existing?.isFavorite ?: false) }

    FullWidthObsidianDialog(
        title = if (existing == null) "New Encrypted Note" else "Edit Secure Note",
        isFavorite = isFavorite,
        onToggleFavorite = { isFavorite = !isFavorite },
        onDismiss = onDismiss
    ) {
        OutlinedTextField(
            value = title,
            onValueChange = { title = it },
            label = { Text("Note Title *") },
            placeholder = { Text("e.g., SSH Recovery Seed, Server Checklist") },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("note_title_input")
        )
        Spacer(modifier = Modifier.height(10.dp))
        OutlinedTextField(
            value = content,
            onValueChange = { content = it },
            label = { Text("Encrypted Content") },
            minLines = 6,
            maxLines = 14,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("note_content_input")
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = "${content.length} chars · ${content.split(Regex("\\s+")).count { it.isNotBlank() }} words · AES-256-GCM",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(10.dp))
        OutlinedTextField(
            value = tagsRaw,
            onValueChange = { tagsRaw = it },
            label = { Text("Tags (comma separated)") },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(18.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedButton(
                onClick = onDismiss,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp),
                shape = RoundedCornerShape(14.dp)
            ) {
                Text(stringResource(R.string.cancel))
            }
            Button(
                onClick = { onSave(existing?.id, title, content, tagsRaw, isFavorite) },
                enabled = title.isNotBlank(),
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("save_note_button"),
                shape = RoundedCornerShape(14.dp)
            ) {
                Text("Encrypt & Save")
            }
        }
    }
}

@Composable
fun FileEditorDialog(
    existing: DecryptedVaultItem.FileItem? = null,
    onBeforeLaunchExternalPicker: () -> Unit = {},
    onDismiss: () -> Unit,
    onImportNewFile: (
        uri: Uri,
        existingId: String?,
        title: String,
        notes: String,
        tagsRaw: String,
        isFavorite: Boolean,
        onError: (String) -> Unit
    ) -> Unit,
    onUpdateExistingMetadata: (
        item: DecryptedVaultItem.FileItem,
        title: String,
        notes: String,
        tagsRaw: String,
        isFavorite: Boolean,
        onError: (String) -> Unit
    ) -> Unit
) {
    val context = LocalContext.current
    var selectedUriString by rememberSaveable { mutableStateOf<String?>(null) }
    val selectedUri = remember(selectedUriString) {
        selectedUriString?.let { runCatching { Uri.parse(it) }.getOrNull() }
    }
    var selectedFileName by rememberSaveable { mutableStateOf(existing?.fileName.orEmpty()) }
    var selectedFileSize by rememberSaveable { mutableStateOf(existing?.fileSizeBytes ?: 0L) }
    var title by rememberSaveable { mutableStateOf(existing?.title.orEmpty()) }
    var notes by rememberSaveable { mutableStateOf(existing?.notes.orEmpty()) }
    var tagsRaw by rememberSaveable { mutableStateOf(existing?.tags?.joinToString(", ").orEmpty()) }
    var isFavorite by rememberSaveable { mutableStateOf(existing?.isFavorite ?: false) }
    var pickerError by rememberSaveable { mutableStateOf<String?>(null) }
    var isSaving by remember { mutableStateOf(false) }
    var showInAppStoragePicker by remember { mutableStateOf(false) }

    fun handlePickedUri(uri: Uri?) {
        if (uri == null) return
        pickerError = null
        val metadata = runCatching {
            VaultFileHelper.resolvePickedFileMetadata(context, uri)
        }.getOrElse { err ->
            pickerError = err.message ?: "Could not inspect selected file. Try choosing another file."
            return
        }
        selectedUriString = uri.toString()
        selectedFileName = metadata.displayName
        selectedFileSize = metadata.sizeBytes
        if (title.isBlank()) {
            title = metadata.displayName
        }
        if (metadata.sizeBytes > VaultViewModel.MAX_FILE_BYTES) {
            pickerError = "Selected file (${formatFileSize(metadata.sizeBytes)}) exceeds the 15 MB GitHub vault limit. Please pick a smaller file."
        }
    }

    // Tier 1: SAF OpenDocument
    val openDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        handlePickedUri(uri)
    }

    // Tier 2: Legacy GetContent (works on OEM ROMs where DocumentsUI is disabled)
    val getContentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        handlePickedUri(uri)
    }

    // Tier 3: Generic chooser / OEM file manager / ACTION_PICK fallback
    val fallbackActivityLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            handlePickedUri(result.data?.data)
        }
    }

    // Tier 4: Modern Android Photo Picker (images & videos without requiring DocumentsUI)
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        handlePickedUri(uri)
    }

    fun launchBestFilePicker() {
        pickerError = null
        onBeforeLaunchExternalPicker()

        // Tier 1: SAF OpenDocument
        val openDocLaunched = runCatching {
            openDocumentLauncher.launch(arrayOf("*/*"))
            true
        }.getOrDefault(false)
        if (openDocLaunched) return

        // Tier 2: GetContent
        val getContentLaunched = runCatching {
            getContentLauncher.launch("*/*")
            true
        }.getOrDefault(false)
        if (getContentLaunched) return

        // Tier 3: Chooser wrapping ACTION_GET_CONTENT
        val chooserLaunched = runCatching {
            val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
                type = "*/*"
                addCategory(Intent.CATEGORY_OPENABLE)
            }
            fallbackActivityLauncher.launch(Intent.createChooser(intent, "Select file to encrypt"))
            true
        }.getOrDefault(false)
        if (chooserLaunched) return

        // Tier 4: Modern Android Photo Picker (Android 11+ / 13–16)
        if (runCatching { ActivityResultContracts.PickVisualMedia.isPhotoPickerAvailable(context) }.getOrDefault(false)) {
            val mediaLaunched = runCatching {
                photoPickerLauncher.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                )
                true
            }.getOrDefault(false)
            if (mediaLaunched) return
        }

        // Tier 5: Built-in Device Storage Browser (works even with zero external file picker apps!)
        showInAppStoragePicker = true
    }

    fun launchMediaPicker() {
        pickerError = null
        onBeforeLaunchExternalPicker()

        if (runCatching { ActivityResultContracts.PickVisualMedia.isPhotoPickerAvailable(context) }.getOrDefault(false)) {
            val launched = runCatching {
                photoPickerLauncher.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                )
                true
            }.getOrDefault(false)
            if (launched) return
        }

        val pickIntent = Intent(Intent.ACTION_PICK, MediaStore.Images.Media.EXTERNAL_CONTENT_URI).apply {
            type = "image/*"
        }
        val pickLaunched = runCatching {
            fallbackActivityLauncher.launch(pickIntent)
            true
        }.getOrDefault(false)
        if (pickLaunched) return

        showInAppStoragePicker = true
    }

    if (showInAppStoragePicker) {
        InAppDeviceFilePickerDialog(
            onFileSelected = { uri ->
                showInAppStoragePicker = false
                handlePickedUri(uri)
            },
            onDismiss = { showInAppStoragePicker = false }
        )
    }

    val isOversized = selectedFileSize > VaultViewModel.MAX_FILE_BYTES

    FullWidthObsidianDialog(
        title = if (existing == null) "Encrypt File into Vault" else "Edit Encrypted File",
        isFavorite = isFavorite,
        onToggleFavorite = { isFavorite = !isFavorite },
        onDismiss = { if (!isSaving) onDismiss() }
    ) {
        Surface(
            onClick = { if (!isSaving) launchBestFilePicker() },
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            border = BorderStroke(
                1.dp,
                if (isOversized) DangerCrimson.copy(alpha = 0.7f)
                else MaterialTheme.colorScheme.secondary.copy(alpha = 0.5f)
            ),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("pick_file_button")
        ) {
            Row(
                modifier = Modifier.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Filled.AttachFile,
                    contentDescription = "Choose file",
                    tint = if (isOversized) DangerCrimson else MaterialTheme.colorScheme.secondary
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = selectedFileName.ifBlank { "Tap to select a file (up to 15 MB)" },
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        fontFamily = if (selectedFileName.isNotBlank()) JetBrainsMonoFontFamily else MaterialTheme.typography.titleSmall.fontFamily
                    )
                    Text(
                        text = when {
                            isOversized -> "${formatFileSize(selectedFileSize)} · Exceeds 15 MB limit"
                            selectedFileSize > 0L -> "${formatFileSize(selectedFileSize)} · Ready for AES-256-GCM encryption"
                            selectedUri != null -> "File selected · Ready for AES-256-GCM encryption"
                            else -> "PDF, certificates, keys, images, documents"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (isOversized) DangerCrimson else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = { showInAppStoragePicker = true },
                enabled = !isSaving,
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                modifier = Modifier
                    .weight(1f)
                    .testTag("browse_builtin_storage_button")
            ) {
                Icon(
                    imageVector = Icons.Filled.FolderOpen,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Browse Storage",
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            OutlinedButton(
                onClick = { launchMediaPicker() },
                enabled = !isSaving,
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                modifier = Modifier
                    .weight(1f)
                    .testTag("pick_media_file_button")
            ) {
                Icon(
                    imageVector = Icons.Filled.PhotoLibrary,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Photos & Media",
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        AnimatedVisibility(visible = !pickerError.isNullOrBlank()) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f),
                border = BorderStroke(1.dp, DangerCrimson.copy(alpha = 0.55f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp)
            ) {
                Text(
                    text = pickerError.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.padding(10.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))
        OutlinedTextField(
            value = title,
            onValueChange = { title = it },
            enabled = !isSaving,
            label = { Text("Vault Label *") },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("file_title_input")
        )
        Spacer(modifier = Modifier.height(10.dp))
        OutlinedTextField(
            value = tagsRaw,
            onValueChange = { tagsRaw = it },
            enabled = !isSaving,
            label = { Text("Tags (comma separated)") },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(10.dp))
        OutlinedTextField(
            value = notes,
            onValueChange = { notes = it },
            enabled = !isSaving,
            label = { Text("Notes (optional)") },
            minLines = 2,
            maxLines = 5,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(18.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedButton(
                onClick = onDismiss,
                enabled = !isSaving,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp),
                shape = RoundedCornerShape(14.dp)
            ) {
                Text(stringResource(R.string.cancel))
            }
            Button(
                onClick = {
                    val uri = selectedUri
                    pickerError = null
                    if (uri != null) {
                        isSaving = true
                        onImportNewFile(uri, existing?.id, title, notes, tagsRaw, isFavorite) { err ->
                            isSaving = false
                            pickerError = err
                        }
                    } else if (existing != null) {
                        isSaving = true
                        onUpdateExistingMetadata(existing, title, notes, tagsRaw, isFavorite) { err ->
                            isSaving = false
                            pickerError = err
                        }
                    }
                },
                enabled = !isSaving && !isOversized && (selectedUri != null || existing != null) && title.isNotBlank(),
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("save_file_button"),
                shape = RoundedCornerShape(14.dp)
            ) {
                if (isSaving) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Encrypting…")
                } else {
                    Text("Encrypt & Store")
                }
            }
        }
    }
}

@Composable
fun ItemDetailDialog(
    item: DecryptedVaultItem,
    fileTextPreview: String?,
    onBeforeLaunchExternalPicker: () -> Unit = {},
    onDismiss: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onToggleFavorite: () -> Unit,
    onExportFile: (DecryptedVaultItem.FileItem, Uri) -> Unit,
    onExportFileFallbackDownloads: (DecryptedVaultItem.FileItem) -> Unit = {},
    onResolveConflict: (keepLocal: Boolean) -> Unit,
    onCopiedNotice: (String) -> Unit
) {
    val context = LocalContext.current
    var showPassword by rememberSaveable(item.id) { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument(
            (item as? DecryptedVaultItem.FileItem)?.mimeType ?: "*/*"
        )
    ) { uri ->
        if (uri != null && item is DecryptedVaultItem.FileItem) {
            onExportFile(item, uri)
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete Encrypted Record?") },
            text = {
                Text("This removes '${item.title}' locally and schedules '${item.remotePath}' for removal on your next GitHub Push.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        confirmDelete = false
                        onDelete()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.testTag("confirm_delete_button")
                ) {
                    Text(stringResource(R.string.delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    FullWidthObsidianDialog(
        title = item.title,
        isFavorite = item.isFavorite,
        onToggleFavorite = onToggleFavorite,
        onDismiss = onDismiss
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = categoryIcon(item.category),
                contentDescription = null,
                tint = categoryColor(item.category),
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = item.remotePath,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontFamily = JetBrainsMonoFontFamily
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SyncStatusBadge(status = item.syncStatus)
            item.remoteSha?.let { sha ->
                Text(
                    text = "sha:${sha.take(7)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        if (item.syncStatus == SyncStatus.CONFLICT) {
            Spacer(modifier = Modifier.height(12.dp))
            ObsidianCard(
                containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f),
                borderColor = MaterialTheme.colorScheme.error
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Filled.Warning,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "GitHub Sync Conflict",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Both local and GitHub versions changed. Choose which encrypted version to keep:",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer
                )
                Spacer(modifier = Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { onResolveConflict(true) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("conflict_keep_local")
                    ) {
                        Text("Keep Local")
                    }
                    OutlinedButton(
                        onClick = { onResolveConflict(false) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("conflict_use_remote")
                    ) {
                        Text("Use GitHub")
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))
        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
        Spacer(modifier = Modifier.height(14.dp))

        when (item) {
            is DecryptedVaultItem.AccountItem -> {
                if (item.username.isNotBlank()) {
                    DetailCopyRow(
                        label = "Username / Email",
                        value = item.username,
                        mono = false,
                        onCopy = {
                            copyToClipboard(context, "Username", item.username, isSensitive = false)
                            onCopiedNotice("Username copied.")
                        }
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                }
                DetailSecretRow(
                    label = "Password (AES-256-GCM)",
                    secret = item.password,
                    revealed = showPassword,
                    onToggleReveal = { showPassword = !showPassword },
                    onCopy = {
                        copyToClipboard(context, "Password", item.password, isSensitive = true)
                        onCopiedNotice("Password copied securely.")
                    }
                )
                if (item.url.isNotBlank()) {
                    Spacer(modifier = Modifier.height(12.dp))
                    DetailCopyRow(
                        label = "Website URL",
                        value = item.url,
                        mono = true,
                        onCopy = {
                            copyToClipboard(context, "URL", item.url, isSensitive = false)
                            onCopiedNotice("URL copied.")
                        }
                    )
                }
                if (item.notes.isNotBlank()) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "Notes",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = item.notes,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }

            is DecryptedVaultItem.NoteItem -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .padding(14.dp)
                ) {
                    Text(
                        text = item.content.ifBlank { "(Empty note)" },
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedButton(
                    onClick = {
                        copyToClipboard(context, "Note", item.content, isSensitive = true)
                        onCopiedNotice("Note copied securely.")
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("copy_note_content_button"),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Copy Note Securely")
                }
            }

            is DecryptedVaultItem.FileItem -> {
                DetailCopyRow(
                    label = "Original Filename",
                    value = item.fileName,
                    mono = true,
                    onCopy = {
                        copyToClipboard(context, "Filename", item.fileName, isSensitive = false)
                        onCopiedNotice("Filename copied.")
                    }
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Size: ${formatFileSize(item.fileSizeBytes)} · Type: ${item.mimeType}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (!fileTextPreview.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "In-Memory Decrypted Preview",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 180.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.background)
                            .verticalScroll(rememberScrollState())
                            .padding(12.dp)
                    ) {
                        Text(
                            text = fileTextPreview.take(4000),
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = JetBrainsMonoFontFamily
                        )
                    }
                }
                if (item.notes.isNotBlank()) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = item.notes,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(modifier = Modifier.height(14.dp))
                Button(
                    onClick = {
                        onBeforeLaunchExternalPicker()
                        val launched = runCatching {
                            exportLauncher.launch(item.fileName)
                            true
                        }.getOrDefault(false)
                        if (!launched) {
                            onExportFileFallbackDownloads(item)
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("export_decrypted_file_button"),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Decrypt & Save File to Device")
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))
        Text(
            text = "Updated ${formatTimestamp(item.updatedAt)}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(16.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedButton(
                onClick = { confirmDelete = true },
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f)),
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("detail_delete_button"),
                shape = RoundedCornerShape(14.dp)
            ) {
                Icon(Icons.Filled.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(stringResource(R.string.delete))
            }
            Button(
                onClick = onEdit,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("detail_edit_button"),
                shape = RoundedCornerShape(14.dp)
            ) {
                Icon(Icons.Filled.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(stringResource(R.string.edit))
            }
        }
    }
}

@Composable
private fun DetailCopyRow(
    label: String,
    value: String,
    mono: Boolean,
    onCopy: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = value,
                style = if (mono) {
                    MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMonoFontFamily)
                } else {
                    MaterialTheme.typography.bodyLarge
                }
            )
        }
        IconButton(onClick = onCopy) {
            Icon(
                imageVector = Icons.Filled.ContentCopy,
                contentDescription = "Copy $label",
                tint = MaterialTheme.colorScheme.primary
            )
        }
    }
}

@Composable
private fun DetailSecretRow(
    label: String,
    secret: String,
    revealed: Boolean,
    onToggleReveal: () -> Unit,
    onCopy: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = if (revealed) secret else "•".repeat(secret.length.coerceIn(8, 20)),
                style = MaterialTheme.typography.bodyLarge,
                fontFamily = JetBrainsMonoFontFamily,
                fontWeight = FontWeight.Medium
            )
        }
        IconButton(
            onClick = onToggleReveal,
            modifier = Modifier.testTag("detail_toggle_password")
        ) {
            Icon(
                imageVector = if (revealed) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                contentDescription = if (revealed) "Hide password" else "Reveal password"
            )
        }
        IconButton(
            onClick = onCopy,
            modifier = Modifier.testTag("detail_copy_password")
        ) {
            Icon(
                imageVector = Icons.Filled.ContentCopy,
                contentDescription = "Copy password",
                tint = MaterialTheme.colorScheme.primary
            )
        }
    }
}

@Composable
private fun FullWidthObsidianDialog(
    title: String,
    isFavorite: Boolean,
    onToggleFavorite: () -> Unit,
    onDismiss: () -> Unit,
    content: @Composable () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 24.dp),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            tonalElevation = 6.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.headlineSmall,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = onToggleFavorite) {
                        Icon(
                            imageVector = if (isFavorite) Icons.Filled.Star else Icons.Outlined.StarBorder,
                            contentDescription = "Toggle favorite",
                            tint = if (isFavorite) WarningAmber else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Filled.Close, contentDescription = "Close dialog")
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
                content()
            }
        }
    }
}

private enum class StorageBrowserFilter(val label: String) {
    ALL("All"),
    DOCUMENTS("Documents"),
    IMAGES("Images"),
    DOWNLOADS("Downloads")
}

@Composable
private fun InAppDeviceFilePickerDialog(
    onFileSelected: (Uri) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var hasMediaPermission by remember {
        mutableStateOf(AppPermissionsHelper.hasMediaReadPermission(context))
    }
    var isLoading by remember { mutableStateOf(true) }
    var allFiles by remember { mutableStateOf<List<DeviceStorageFile>>(emptyList()) }
    var query by rememberSaveable { mutableStateOf("") }
    var selectedFilter by rememberSaveable { mutableStateOf(StorageBrowserFilter.ALL) }
    var reloadNonce by remember { mutableStateOf(0) }

    val storagePermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Manifest.permission.READ_MEDIA_IMAGES
    } else {
        Manifest.permission.READ_EXTERNAL_STORAGE
    }

    val permLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasMediaPermission = granted || AppPermissionsHelper.hasMediaReadPermission(context)
        reloadNonce++
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val nowGranted = AppPermissionsHelper.hasMediaReadPermission(context)
                if (nowGranted != hasMediaPermission) {
                    hasMediaPermission = nowGranted
                    reloadNonce++
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(hasMediaPermission, reloadNonce) {
        isLoading = true
        allFiles = VaultFileHelper.queryDeviceStorageFiles(context)
        isLoading = false
    }

    val filteredFiles = remember(allFiles, query, selectedFilter) {
        val q = query.trim()
        allFiles.filter { file ->
            val matchesFilter = when (selectedFilter) {
                StorageBrowserFilter.ALL -> true
                StorageBrowserFilter.IMAGES -> file.mimeType.startsWith("image/", ignoreCase = true)
                StorageBrowserFilter.DOWNLOADS -> file.folderLabel.contains("download", ignoreCase = true)
                StorageBrowserFilter.DOCUMENTS -> !file.mimeType.startsWith("image/", ignoreCase = true) &&
                    !file.mimeType.startsWith("video/", ignoreCase = true) &&
                    !file.mimeType.startsWith("audio/", ignoreCase = true)
            }
            val matchesQuery = q.isEmpty() ||
                file.displayName.contains(q, ignoreCase = true) ||
                file.folderLabel.contains(q, ignoreCase = true)
            matchesFilter && matchesQuery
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
                .padding(horizontal = 16.dp, vertical = 24.dp)
                .testTag("in_app_storage_picker_dialog")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Filled.FolderOpen,
                            contentDescription = null,
                            tint = SyncCyan,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Browse Device Storage",
                            style = MaterialTheme.typography.titleLarge
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Filled.Close, contentDescription = "Close storage browser")
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Select any file up to 15 MB directly from device storage without needing an external file manager.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (!hasMediaPermission) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = BorderStroke(1.dp, WarningAmber.copy(alpha = 0.45f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Grant Storage/Photos access to list more files.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            TextButton(
                                onClick = {
                                    runCatching { permLauncher.launch(storagePermission) }
                                        .onFailure { AppPermissionsHelper.openAppSettings(context) }
                                }
                            ) {
                                Text("Grant", color = VaultEmerald)
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Search filename or folder…") },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            IconButton(onClick = { query = "" }) {
                                Icon(Icons.Filled.Close, contentDescription = "Clear search")
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(modifier = Modifier.height(8.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(StorageBrowserFilter.entries) { filter ->
                        FilterChip(
                            selected = selectedFilter == filter,
                            onClick = { selectedFilter = filter },
                            label = { Text(filter.label) }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                when {
                    isLoading -> {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(220.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(color = SyncCyan)
                        }
                    }

                    filteredFiles.isEmpty() -> {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 28.dp, horizontal = 12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = if (allFiles.isEmpty()) {
                                    "No accessible files found in Downloads, Documents, or Pictures yet."
                                } else {
                                    "No files match this filter."
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                            if (!hasMediaPermission) {
                                Spacer(modifier = Modifier.height(12.dp))
                                OutlinedButton(
                                    onClick = { AppPermissionsHelper.openAppSettings(context) },
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Icon(Icons.Filled.Settings, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Open App Settings")
                                }
                            }
                        }
                    }

                    else -> {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 160.dp, max = 380.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(filteredFiles, key = { it.uri.toString() }) { file ->
                                val oversized = file.sizeBytes > VaultViewModel.MAX_FILE_BYTES
                                val icon = when {
                                    file.mimeType.startsWith("image/", ignoreCase = true) -> Icons.Filled.Image
                                    file.mimeType.startsWith("text/", ignoreCase = true) ||
                                        file.mimeType.contains("pdf", ignoreCase = true) -> Icons.Filled.Description
                                    else -> Icons.AutoMirrored.Filled.InsertDriveFile
                                }
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    border = BorderStroke(
                                        1.dp,
                                        if (oversized) DangerCrimson.copy(alpha = 0.4f)
                                        else MaterialTheme.colorScheme.outline
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable(enabled = !oversized) { onFileSelected(file.uri) }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = icon,
                                            contentDescription = null,
                                            tint = if (oversized) DangerCrimson else SyncCyan,
                                            modifier = Modifier.size(22.dp)
                                        )
                                        Spacer(modifier = Modifier.width(10.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = file.displayName,
                                                style = MaterialTheme.typography.titleSmall,
                                                fontFamily = JetBrainsMonoFontFamily,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = if (oversized) {
                                                    "${file.folderLabel} · ${formatFileSize(file.sizeBytes)} · Exceeds 15 MB"
                                                } else {
                                                    "${file.folderLabel} · ${formatFileSize(file.sizeBytes)}"
                                                },
                                                style = MaterialTheme.typography.bodySmall,
                                                color = if (oversized) DangerCrimson else MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

