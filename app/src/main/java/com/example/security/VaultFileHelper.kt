package com.example.security

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.util.Locale

data class PickedFileInfo(
    val displayName: String,
    val sizeBytes: Long,
    val mimeType: String
)

data class DeviceStorageFile(
    val uri: Uri,
    val displayName: String,
    val folderLabel: String,
    val sizeBytes: Long,
    val mimeType: String,
    val modifiedEpochSeconds: Long
)

/**
 * Defensive Android storage helpers for picking, reading, browsing, and exporting vault files
 * safely across OEM ROMs (MIUI/HyperOS, ColorOS, OneUI, Pixel, AOSP) and API 24–36.
 */
object VaultFileHelper {

    private const val READ_BUFFER_SIZE = 64 * 1024

    /**
     * Resolves display name, size, and MIME type from any `content://` or `file://` URI without
     * throwing on non-standard ContentProviders or missing OpenableColumns.
     */
    fun resolvePickedFileMetadata(context: Context, uri: Uri): PickedFileInfo {
        val resolver = context.contentResolver
        var displayName = ""
        var sizeBytes = -1L

        if (uri.scheme.equals("file", ignoreCase = true)) {
            val file = uri.path?.let(::File)
            if (file != null) {
                displayName = file.name
                if (file.isFile) {
                    sizeBytes = file.length()
                }
            }
        } else {
            runCatching {
                resolver.query(
                    uri,
                    arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                    null,
                    null,
                    null
                )?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                        if (nameIdx >= 0 && !cursor.isNull(nameIdx)) {
                            displayName = cursor.getString(nameIdx).orEmpty().trim()
                        }
                        if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                            sizeBytes = cursor.getLong(sizeIdx)
                        }
                    }
                }
            }

            if (sizeBytes < 0L) {
                runCatching {
                    resolver.openAssetFileDescriptor(uri, "r")?.use { afd ->
                        if (afd.length >= 0L) {
                            sizeBytes = afd.length
                        }
                    }
                }
            }
        }

        if (displayName.isBlank()) {
            displayName = extractFallbackFileName(uri)
        }

        val mimeType = resolveMimeType(context, uri, displayName)
        return PickedFileInfo(
            displayName = displayName,
            sizeBytes = sizeBytes.coerceAtLeast(0L),
            mimeType = mimeType
        )
    }

    /**
     * Reads up to [maxBytes] from [uri] in bounded 64 KB chunks so oversized files never trigger
     * an `OutOfMemoryError` when `OpenableColumns.SIZE` is unknown or omitted by the provider.
     */
    fun readFileBytesWithLimit(context: Context, uri: Uri, maxBytes: Long): ByteArray {
        val stream = openUriInputStream(context, uri)
            ?: throw IllegalStateException("Could not open selected file. Try choosing it from device storage or granting storage access.")
        return stream.use { input ->
            readStreamWithLimit(input, maxBytes)
        }
    }

    internal fun readStreamWithLimit(input: InputStream, maxBytes: Long): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(READ_BUFFER_SIZE)
        var total = 0L
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            if (read == 0) continue
            total += read
            if (total > maxBytes) {
                val limitMb = (maxBytes / (1024L * 1024L)).coerceAtLeast(1L)
                throw IllegalArgumentException("File exceeds $limitMb MB GitHub vault limit.")
            }
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    private fun openUriInputStream(context: Context, uri: Uri): InputStream? {
        if (uri.scheme.equals("file", ignoreCase = true)) {
            val path = uri.path
            if (!path.isNullOrBlank()) {
                val file = File(path)
                if (file.isFile && file.canRead()) {
                    return FileInputStream(file)
                }
            }
        }
        return try {
            context.contentResolver.openInputStream(uri)
        } catch (se: SecurityException) {
            throw IllegalStateException(
                "Storage permission denied for this file. Pick the file again or grant Storage access in App Settings.",
                se
            )
        }
    }

    /**
     * Saves decrypted bytes directly to `Downloads/ObsidianVault/<fileName>` when SAF
     * `ACTION_CREATE_DOCUMENT` is missing or disabled on the device.
     */
    fun saveBytesToDownloadsFolder(
        context: Context,
        fileName: String,
        mimeType: String,
        bytes: ByteArray
    ): String {
        val safeName = sanitizeFileName(fileName)
        val effectiveMime = mimeType.ifBlank { "application/octet-stream" }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, safeName)
                put(MediaStore.Downloads.MIME_TYPE, effectiveMime)
                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/ObsidianVault")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val insertedUri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("Could not create Downloads entry for '$safeName'.")
            try {
                resolver.openOutputStream(insertedUri)?.use { out ->
                    out.write(bytes)
                    out.flush()
                } ?: throw IllegalStateException("Unable to write to Downloads destination.")
                val doneValues = ContentValues().apply {
                    put(MediaStore.Downloads.IS_PENDING, 0)
                }
                resolver.update(insertedUri, doneValues, null, null)
            } catch (e: Throwable) {
                runCatching { resolver.delete(insertedUri, null, null) }
                throw e
            }
            return "Downloads/ObsidianVault/$safeName"
        }

        check(AppPermissionsHelper.hasLegacyWriteStoragePermission(context)) {
            "Storage write permission is required to save files on Android 9 and below."
        }
        @Suppress("DEPRECATION")
        val downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        val targetDir = File(downloadsDir, "ObsidianVault")
        if (!targetDir.exists() && !targetDir.mkdirs()) {
            throw IllegalStateException("Unable to create Downloads/ObsidianVault folder.")
        }
        val outFile = uniqueTargetFile(targetDir, safeName)
        FileOutputStream(outFile).use { out ->
            out.write(bytes)
            out.flush()
        }
        MediaScannerConnection.scanFile(
            context.applicationContext,
            arrayOf(outFile.absolutePath),
            arrayOf(effectiveMime),
            null
        )
        return "Downloads/ObsidianVault/${outFile.name}"
    }

    /**
     * Queries accessible files from device storage (MediaStore Downloads, MediaStore Files,
     * MediaStore Images, plus readable public folders) for the built-in zero-dependency file browser.
     */
    suspend fun queryDeviceStorageFiles(
        context: Context,
        maxItems: Int = 250
    ): List<DeviceStorageFile> = withContext(Dispatchers.IO) {
        val collected = LinkedHashMap<String, DeviceStorageFile>()

        fun addEntry(entry: DeviceStorageFile) {
            if (collected.size >= maxItems) return
            val dedupKey = "${entry.folderLabel.lowercase(Locale.US)}/${entry.displayName.lowercase(Locale.US)}:${entry.sizeBytes}"
            if (!collected.containsKey(dedupKey)) {
                collected[dedupKey] = entry
            }
        }

        // 1) MediaStore Downloads (Android 10+ — works for app-accessible downloads even without legacy storage perms)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            queryMediaStoreCollection(
                context = context,
                collectionUri = MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                defaultFolder = "Downloads",
                maxToRead = maxItems,
                onEntry = ::addEntry
            )
        }

        // 2) MediaStore Files (documents, PDFs, archives, text, media visible to this app)
        queryMediaStoreCollection(
            context = context,
            collectionUri = MediaStore.Files.getContentUri("external"),
            defaultFolder = "Storage",
            maxToRead = maxItems,
            onEntry = ::addEntry
        )

        // 3) MediaStore Images (photos, screenshots, QR cards)
        queryMediaStoreCollection(
            context = context,
            collectionUri = MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            defaultFolder = "Pictures",
            maxToRead = maxItems,
            onEntry = ::addEntry
        )

        // 4) Direct readable public folders fallback (Android 7–12 or ROMs with permissive storage)
        if (collected.size < maxItems) {
            scanReadablePublicDirectories(maxToRead = maxItems - collected.size, onEntry = ::addEntry)
        }

        collected.values
            .sortedByDescending { it.modifiedEpochSeconds }
            .take(maxItems)
    }

    private fun queryMediaStoreCollection(
        context: Context,
        collectionUri: Uri,
        defaultFolder: String,
        maxToRead: Int,
        onEntry: (DeviceStorageFile) -> Unit
    ) {
        runCatching {
            val projection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                arrayOf(
                    MediaStore.MediaColumns._ID,
                    MediaStore.MediaColumns.DISPLAY_NAME,
                    MediaStore.MediaColumns.SIZE,
                    MediaStore.MediaColumns.MIME_TYPE,
                    MediaStore.MediaColumns.DATE_MODIFIED,
                    MediaStore.MediaColumns.RELATIVE_PATH
                )
            } else {
                arrayOf(
                    MediaStore.MediaColumns._ID,
                    MediaStore.MediaColumns.DISPLAY_NAME,
                    MediaStore.MediaColumns.SIZE,
                    MediaStore.MediaColumns.MIME_TYPE,
                    MediaStore.MediaColumns.DATE_MODIFIED
                )
            }

            context.contentResolver.query(
                collectionUri,
                projection,
                "${MediaStore.MediaColumns.SIZE} > 0",
                null,
                "${MediaStore.MediaColumns.DATE_MODIFIED} DESC"
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndex(MediaStore.MediaColumns._ID)
                val nameIdx = cursor.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
                val sizeIdx = cursor.getColumnIndex(MediaStore.MediaColumns.SIZE)
                val mimeIdx = cursor.getColumnIndex(MediaStore.MediaColumns.MIME_TYPE)
                val modIdx = cursor.getColumnIndex(MediaStore.MediaColumns.DATE_MODIFIED)
                val pathIdx = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    cursor.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH)
                } else -1

                var count = 0
                while (cursor.moveToNext() && count < maxToRead) {
                    if (idIdx < 0 || cursor.isNull(idIdx)) continue
                    val id = cursor.getLong(idIdx)
                    val name = if (nameIdx >= 0 && !cursor.isNull(nameIdx)) {
                        cursor.getString(nameIdx).orEmpty().trim()
                    } else ""
                    if (name.isBlank() || name.startsWith(".")) continue
                    val size = if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) cursor.getLong(sizeIdx) else 0L
                    if (size <= 0L) continue
                    val mime = if (mimeIdx >= 0 && !cursor.isNull(mimeIdx)) {
                        cursor.getString(mimeIdx).orEmpty()
                    } else ""
                    val effectiveMime = mime.ifBlank { mimeTypeFromFileName(name) }
                    val modified = if (modIdx >= 0 && !cursor.isNull(modIdx)) cursor.getLong(modIdx) else 0L
                    val relPath = if (pathIdx >= 0 && !cursor.isNull(pathIdx)) {
                        cursor.getString(pathIdx).orEmpty().trim().trimEnd('/')
                    } else ""

                    val itemUri = ContentUris.withAppendedId(collectionUri, id)
                    onEntry(
                        DeviceStorageFile(
                            uri = itemUri,
                            displayName = name,
                            folderLabel = relPath.ifBlank { defaultFolder },
                            sizeBytes = size,
                            mimeType = effectiveMime,
                            modifiedEpochSeconds = modified
                        )
                    )
                    count++
                }
            }
        }
    }

    private fun scanReadablePublicDirectories(
        maxToRead: Int,
        onEntry: (DeviceStorageFile) -> Unit
    ) {
        if (maxToRead <= 0) return
        runCatching {
            @Suppress("DEPRECATION")
            val dirs = listOf(
                "Downloads" to Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                "Documents" to Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS),
                "Pictures" to Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
                "DCIM" to Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM)
            )

            var count = 0
            for ((label, root) in dirs) {
                if (count >= maxToRead) break
                if (root == null || !root.isDirectory || !root.canRead()) continue
                val children = root.listFiles() ?: continue
                for (child in children) {
                    if (count >= maxToRead) break
                    if (child.isFile && child.canRead() && !child.name.startsWith(".") && child.length() > 0L) {
                        onEntry(
                            DeviceStorageFile(
                                uri = Uri.fromFile(child),
                                displayName = child.name,
                                folderLabel = label,
                                sizeBytes = child.length(),
                                mimeType = mimeTypeFromFileName(child.name),
                                modifiedEpochSeconds = child.lastModified() / 1000L
                            )
                        )
                        count++
                    } else if (child.isDirectory && child.canRead() && !child.name.startsWith(".")) {
                        val subFiles = child.listFiles() ?: continue
                        for (sub in subFiles) {
                            if (count >= maxToRead) break
                            if (sub.isFile && sub.canRead() && !sub.name.startsWith(".") && sub.length() > 0L) {
                                onEntry(
                                    DeviceStorageFile(
                                        uri = Uri.fromFile(sub),
                                        displayName = sub.name,
                                        folderLabel = "$label/${child.name}",
                                        sizeBytes = sub.length(),
                                        mimeType = mimeTypeFromFileName(sub.name),
                                        modifiedEpochSeconds = sub.lastModified() / 1000L
                                    )
                                )
                                count++
                            }
                        }
                    }
                }
            }
        }
    }

    internal fun extractFallbackFileName(uri: Uri): String {
        val rawSegment = uri.lastPathSegment.orEmpty()
        val afterColon = rawSegment.substringAfterLast(':')
        val afterSlash = afterColon.substringAfterLast('/')
        return afterSlash.trim().ifBlank { "encrypted_file" }
    }

    internal fun resolveMimeType(context: Context, uri: Uri, displayName: String): String {
        val fromResolver = runCatching { context.contentResolver.getType(uri) }.getOrNull()
        if (!fromResolver.isNullOrBlank() && fromResolver != "*/*") {
            return fromResolver
        }
        return mimeTypeFromFileName(displayName)
    }

    internal fun mimeTypeFromFileName(fileName: String): String {
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.US)
        if (ext.isBlank()) return "application/octet-stream"
        val mapped = runCatching {
            MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
        }.getOrNull()
        if (!mapped.isNullOrBlank()) return mapped
        return when (ext) {
            "txt", "log", "env", "ini", "cfg" -> "text/plain"
            "md" -> "text/markdown"
            "json" -> "application/json"
            "pdf" -> "application/pdf"
            "png" -> "image/png"
            "jpg", "jpeg" -> "image/jpeg"
            "webp" -> "image/webp"
            "zip" -> "application/zip"
            "pem", "crt", "cer", "key" -> "application/x-pem-file"
            else -> "application/octet-stream"
        }
    }

    private fun sanitizeFileName(raw: String): String {
        val cleaned = raw.trim()
            .replace(Regex("[\\\\/:*?\"<>|]"), "_")
            .trim('.')
        return cleaned.ifBlank { "decrypted_vault_file" }
    }

    private fun uniqueTargetFile(dir: File, fileName: String): File {
        val base = File(dir, fileName)
        if (!base.exists()) return base
        val dot = fileName.lastIndexOf('.')
        val stem = if (dot > 0) fileName.substring(0, dot) else fileName
        val ext = if (dot > 0) fileName.substring(dot) else ""
        var counter = 1
        while (counter < 1000) {
            val candidate = File(dir, "${stem}_$counter$ext")
            if (!candidate.exists()) return candidate
            counter++
        }
        return File(dir, "${stem}_${System.currentTimeMillis()}$ext")
    }
}
