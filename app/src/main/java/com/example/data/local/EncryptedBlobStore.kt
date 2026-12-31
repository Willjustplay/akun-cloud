package com.example.data.local

import android.content.Context
import androidx.sqlite.db.SupportSQLiteDatabase
import java.io.File
import java.io.FileOutputStream

/**
 * Externalizes large AES-256-GCM encrypted JSON envelopes to app-private files under
 * `filesDir/vault_blobs/` so Room/SQLite rows never exceed Android's hard 2 MB CursorWindow cap
 * (`SQLiteBlobTooBigException`) when storing files up to 15 MB.
 *
 * Security: Only already-encrypted AES-256-GCM JSON envelopes are written to disk; zero plaintext
 * ever touches internal storage.
 */
class EncryptedBlobStore(private val blobsDir: File) {

    companion object {
        const val BLOB_REF_PREFIX = "blob://v1/"
        const val INLINE_THRESHOLD_BYTES = 256 * 1024 // 256 KB — safely well below 2 MB CursorWindow limit
        private const val SQLITE_MIGRATION_CHUNK_CHARS = 250_000
        private val SAFE_NAME_REGEX = Regex("^[a-zA-Z0-9._-]{1,160}$")

        fun defaultDir(context: Context): File =
            File(context.applicationContext.filesDir, "vault_blobs")

        fun isBlobRef(value: String?): Boolean =
            value != null && value.startsWith(BLOB_REF_PREFIX)

        fun mainBlobFileName(itemId: String): String = "${sanitizeId(itemId)}.enc"

        fun conflictBlobFileName(itemId: String): String = "${sanitizeId(itemId)}.conflict.enc"

        private fun sanitizeId(raw: String): String =
            raw.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(128).ifBlank { "item" }
    }

    constructor(context: Context) : this(defaultDir(context))

    /**
     * Stores [payload] in an app-private blob file if its UTF-8 size exceeds [INLINE_THRESHOLD_BYTES],
     * returning a `"blob://v1/<fileName>"` reference for SQLite. Otherwise returns [payload] inline
     * and cleans up any stale blob file for [fileName].
     */
    fun storePayload(fileName: String, payload: String): String {
        val safeName = validateFileName(fileName)
        val utf8Bytes = payload.toByteArray(Charsets.UTF_8)
        if (utf8Bytes.size <= INLINE_THRESHOLD_BYTES) {
            deleteFileByName(safeName)
            return payload
        }
        writeBytesAtomically(safeName, utf8Bytes)
        return "$BLOB_REF_PREFIX$safeName"
    }

    /**
     * Resolves a stored `VaultEntity.encryptedPayload` or `conflictRemotePayload` value back into
     * the encrypted JSON envelope string, reading from `vault_blobs/` when stored externally.
     */
    fun resolvePayload(storedValue: String): String {
        if (!isBlobRef(storedValue)) return storedValue
        val fileName = validateFileName(storedValue.removePrefix(BLOB_REF_PREFIX))
        val file = File(blobsDir, fileName)
        if (!file.isFile) {
            throw IllegalStateException("Encrypted local blob '$fileName' is missing.")
        }
        return file.readText(Charsets.UTF_8)
    }

    fun deleteItemBlobs(itemId: String) {
        deleteFileByName(mainBlobFileName(itemId))
        deleteFileByName(conflictBlobFileName(itemId))
    }

    fun deleteConflictBlob(itemId: String) {
        deleteFileByName(conflictBlobFileName(itemId))
    }

    fun clearAll() {
        runCatching {
            if (blobsDir.isDirectory) {
                blobsDir.listFiles()?.forEach { child ->
                    runCatching { child.delete() }
                }
            }
        }
    }

    /**
     * Rescues any pre-existing oversized (>256 KB, including >2 MB) inline rows in `vault_items`
     * using chunked SQLite `SUBSTR(...)` queries (250 KB per chunk) so Android's 2 MB CursorWindow
     * is NEVER exceeded when opening an existing database that already had a large file saved.
     */
    fun migrateOversizedSqliteRows(db: SupportSQLiteDatabase): Int {
        var migratedColumns = 0
        runCatching {
            val tableExists = db.query(
                "SELECT name FROM sqlite_master WHERE type='table' AND name='vault_items'"
            ).use { it.moveToFirst() }
            if (!tableExists) return 0

            data class OversizedRow(
                val id: String,
                val payloadLen: Int,
                val conflictLen: Int
            )

            val candidates = mutableListOf<OversizedRow>()
            db.query(
                "SELECT id, COALESCE(LENGTH(encryptedPayload), 0), COALESCE(LENGTH(conflictRemotePayload), 0) " +
                    "FROM vault_items " +
                    "WHERE LENGTH(encryptedPayload) > ? OR LENGTH(conflictRemotePayload) > ?",
                arrayOf<Any>(INLINE_THRESHOLD_BYTES, INLINE_THRESHOLD_BYTES)
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    candidates.add(
                        OversizedRow(
                            id = cursor.getString(0),
                            payloadLen = cursor.getInt(1),
                            conflictLen = cursor.getInt(2)
                        )
                    )
                }
            }

            for (row in candidates) {
                if (row.payloadLen > INLINE_THRESHOLD_BYTES) {
                    val fileName = mainBlobFileName(row.id)
                    if (exportColumnChunkedToBlob(db, "encryptedPayload", row.id, row.payloadLen, fileName)) {
                        db.execSQL(
                            "UPDATE vault_items SET encryptedPayload = ? WHERE id = ?",
                            arrayOf<Any>("$BLOB_REF_PREFIX$fileName", row.id)
                        )
                        migratedColumns++
                    }
                }
                if (row.conflictLen > INLINE_THRESHOLD_BYTES) {
                    val fileName = conflictBlobFileName(row.id)
                    if (exportColumnChunkedToBlob(db, "conflictRemotePayload", row.id, row.conflictLen, fileName)) {
                        db.execSQL(
                            "UPDATE vault_items SET conflictRemotePayload = ? WHERE id = ?",
                            arrayOf<Any>("$BLOB_REF_PREFIX$fileName", row.id)
                        )
                        migratedColumns++
                    }
                }
            }
        }
        return migratedColumns
    }

    private fun exportColumnChunkedToBlob(
        db: SupportSQLiteDatabase,
        columnName: String,
        itemId: String,
        totalChars: Int,
        targetFileName: String
    ): Boolean {
        if (columnName != "encryptedPayload" && columnName != "conflictRemotePayload") return false
        val safeName = validateFileName(targetFileName)
        ensureDir()
        val tmpFile = File(blobsDir, "$safeName.tmp")
        val targetFile = File(blobsDir, safeName)
        return try {
            FileOutputStream(tmpFile).use { out ->
                var offset = 1 // SQLite SUBSTR is 1-based
                while (offset <= totalChars) {
                    val chunk = db.query(
                        "SELECT SUBSTR($columnName, ?, ?) FROM vault_items WHERE id = ?",
                        arrayOf<Any>(offset, SQLITE_MIGRATION_CHUNK_CHARS, itemId)
                    ).use { cursor ->
                        if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getString(0) else ""
                    }
                    if (chunk.isEmpty()) break
                    out.write(chunk.toByteArray(Charsets.UTF_8))
                    offset += chunk.length
                }
                out.flush()
            }
            replaceAtomically(tmpFile, targetFile)
            true
        } catch (_: Throwable) {
            runCatching { tmpFile.delete() }
            false
        }
    }

    private fun writeBytesAtomically(safeName: String, bytes: ByteArray) {
        ensureDir()
        val tmpFile = File(blobsDir, "$safeName.tmp")
        val targetFile = File(blobsDir, safeName)
        try {
            FileOutputStream(tmpFile).use { out ->
                out.write(bytes)
                out.flush()
            }
            replaceAtomically(tmpFile, targetFile)
        } catch (e: Throwable) {
            runCatching { tmpFile.delete() }
            throw e
        }
    }

    private fun replaceAtomically(tmpFile: File, targetFile: File) {
        if (tmpFile.renameTo(targetFile)) return
        if (targetFile.exists()) {
            targetFile.delete()
        }
        if (!tmpFile.renameTo(targetFile)) {
            tmpFile.copyTo(targetFile, overwrite = true)
            tmpFile.delete()
        }
    }

    private fun ensureDir() {
        if (!blobsDir.exists()) {
            blobsDir.mkdirs()
        }
    }

    private fun deleteFileByName(safeName: String) {
        runCatching {
            val f = File(blobsDir, safeName)
            if (f.exists()) f.delete()
        }
    }

    private fun validateFileName(name: String): String {
        require(SAFE_NAME_REGEX.matches(name) && !name.contains("..")) {
            "Invalid blob file reference."
        }
        return name
    }
}
