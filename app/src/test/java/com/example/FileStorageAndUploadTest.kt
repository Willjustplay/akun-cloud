package com.example

import android.content.Context
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.EncryptedBlobStore
import com.example.data.local.VaultDatabase
import com.example.data.model.DecryptedVaultItem
import com.example.data.model.SyncStatus
import com.example.data.model.VaultCategory
import com.example.data.repository.VaultRepository
import com.example.security.Aes256Crypto
import com.example.security.KeystoreVaultManager
import com.example.security.VaultFileHelper
import com.example.security.VaultPreferences
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class FileStorageAndUploadTest {

    private lateinit var context: Context
    private lateinit var tempDir: File
    private lateinit var blobStore: EncryptedBlobStore
    private lateinit var database: VaultDatabase

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        tempDir = File(context.cacheDir, "vault_storage_test_${System.nanoTime()}").apply { mkdirs() }
        blobStore = EncryptedBlobStore(File(tempDir, "vault_blobs"))
        database = Room.inMemoryDatabaseBuilder(context, VaultDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        database.close()
        tempDir.deleteRecursively()
    }

    @Test
    fun `blob store keeps small payloads inline and externalizes multi-megabyte payloads`() {
        val smallPayload = "{\"v\":1,\"alg\":\"AES-256-GCM\",\"iv\":\"abc\",\"ct\":\"def\"}"
        val smallStored = blobStore.storePayload("small.enc", smallPayload)
        assertFalse(EncryptedBlobStore.isBlobRef(smallStored))
        assertEquals(smallPayload, blobStore.resolvePayload(smallStored))

        // 3.5 MB encrypted JSON payload (well above Android's 2 MB SQLite CursorWindow limit)
        val largePayload = "{\"v\":1,\"alg\":\"AES-256-GCM\",\"iv\":\"abc\",\"ct\":\"" +
            "A".repeat(3_500_000) + "\"}"
        val largeStored = blobStore.storePayload("large_item.enc", largePayload)
        assertTrue(EncryptedBlobStore.isBlobRef(largeStored))
        assertTrue(largeStored.length < 128)
        assertEquals(largePayload, blobStore.resolvePayload(largeStored))
    }

    @Test(expected = IllegalArgumentException::class)
    fun `blob store rejects path traversal references`() {
        blobStore.resolvePayload("blob://v1/../../etc/passwd")
    }

    @Test
    fun `chunked migration rescues pre-existing oversized sqlite rows without losing data`() = runTest {
        val hugePayload = "{\"v\":1,\"alg\":\"AES-256-GCM\",\"iv\":\"iv123\",\"ct\":\"" +
            "Z".repeat(3_200_000) + "\"}"
        val db = database.openHelper.writableDatabase
        db.execSQL(
            """
            INSERT INTO vault_items
            (id, category, encryptedPayload, remotePath, remoteSha, syncStatus, updatedAt, conflictRemotePayload, conflictRemoteSha)
            VALUES (?, ?, ?, ?, NULL, ?, ?, NULL, NULL)
            """.trimIndent(),
            arrayOf<Any>(
                "legacy-big-file",
                VaultCategory.FILE.name,
                hugePayload,
                "files/legacy-big-file.enc",
                SyncStatus.PENDING_PUSH.name,
                123456789L
            )
        )

        val migrated = blobStore.migrateOversizedSqliteRows(db)
        assertEquals(1, migrated)

        val entity = database.vaultDao().getById("legacy-big-file")
        assertNotNull(entity)
        assertTrue(EncryptedBlobStore.isBlobRef(entity!!.encryptedPayload))
        assertEquals(hugePayload, blobStore.resolvePayload(entity.encryptedPayload))
    }

    @Test
    fun `vault repository encrypts stores decrypts and deletes 3MB binary file via blob store`() = runTest {
        val keystoreManager = KeystoreVaultManager()
        val preferences = VaultPreferences(context, keystoreManager)
        val repo = VaultRepository(database.vaultDao(), preferences, keystoreManager, blobStore)

        val salt = Aes256Crypto.generateSalt()
        val masterKey = Aes256Crypto.deriveKey("StrongTestPass#2026".toCharArray(), salt, iterations = 10_000)
        repo.setSessionKey(masterKey)

        // 3 MB raw binary file -> ~5.3 MB encrypted envelope
        val rawBytes = ByteArray(3 * 1024 * 1024) { idx -> ((idx * 31) and 0xFF).toByte() }
        val savedId = repo.saveFile(
            existingId = null,
            title = "Large Backup Archive",
            fileName = "backup.bin",
            mimeType = "application/octet-stream",
            rawBytes = rawBytes,
            existingBase64Content = null,
            fileSizeBytes = rawBytes.size.toLong(),
            notes = "3 MB test payload",
            tags = listOf("backup"),
            isFavorite = false
        ).getOrThrow()

        // Verify SQLite stores a compact blob ref rather than a 5.3 MB inline column
        val storedEntity = database.vaultDao().getById(savedId)!!
        assertTrue(EncryptedBlobStore.isBlobRef(storedEntity.encryptedPayload))

        // Verify full decrypted roundtrip through decryptedItemsFlow
        val items = repo.decryptedItemsFlow.first()
        val fileItem = items.filterIsInstance<DecryptedVaultItem.FileItem>().firstOrNull { it.id == savedId }
        assertNotNull(fileItem)
        assertEquals("backup.bin", fileItem!!.fileName)
        assertEquals(rawBytes.size.toLong(), fileItem.fileSizeBytes)
        assertArrayEquals(rawBytes, repo.decodeFileBytes(fileItem))

        // Verify metadata/favorite update works cleanly on externalized file
        repo.toggleFavorite(fileItem).getOrThrow()
        val updatedItem = repo.decryptedItemsFlow.first()
            .filterIsInstance<DecryptedVaultItem.FileItem>()
            .first { it.id == savedId }
        assertTrue(updatedItem.isFavorite)

        // Verify hard delete removes both SQLite row and external blob file
        repo.deleteItem(savedId).getOrThrow()
        assertEquals(0, database.vaultDao().getAllOnce().size)
        val blobFile = File(File(tempDir, "vault_blobs"), EncryptedBlobStore.mainBlobFileName(savedId))
        assertFalse(blobFile.exists())
    }

    @Test
    fun `vault repository supports zero-byte file metadata updates`() = runTest {
        val keystoreManager = KeystoreVaultManager()
        val preferences = VaultPreferences(context, keystoreManager)
        val repo = VaultRepository(database.vaultDao(), preferences, keystoreManager, blobStore)

        val salt = Aes256Crypto.generateSalt()
        val masterKey = Aes256Crypto.deriveKey("ZeroByteTest#2026".toCharArray(), salt, iterations = 10_000)
        repo.setSessionKey(masterKey)

        val id = repo.saveFile(
            existingId = null,
            title = "Empty Marker",
            fileName = "empty.txt",
            mimeType = "text/plain",
            rawBytes = ByteArray(0),
            existingBase64Content = null,
            fileSizeBytes = 0L,
            notes = "",
            tags = emptyList(),
            isFavorite = false
        ).getOrThrow()

        val item = repo.decryptedItemsFlow.first()
            .filterIsInstance<DecryptedVaultItem.FileItem>()
            .first { it.id == id }
        assertTrue(repo.toggleFavorite(item).isSuccess)
    }

    @Test
    fun `file helper resolves file uri metadata and enforces bounded read limit`() {
        val sampleFile = File(tempDir, "certificate.pem").apply {
            writeBytes("-----BEGIN CERTIFICATE-----\nTEST\n-----END CERTIFICATE-----\n".toByteArray())
        }
        val uri = Uri.fromFile(sampleFile)

        val meta = VaultFileHelper.resolvePickedFileMetadata(context, uri)
        assertEquals("certificate.pem", meta.displayName)
        assertEquals(sampleFile.length(), meta.sizeBytes)
        assertTrue(meta.mimeType.isNotBlank())

        val bytes = VaultFileHelper.readFileBytesWithLimit(context, uri, maxBytes = 1024L)
        assertArrayEquals(sampleFile.readBytes(), bytes)

        // Stream exceeding maxBytes must fail cleanly before exhausting memory
        val oversized = ByteArray(2048) { 1 }
        val overResult = runCatching {
            VaultFileHelper.readStreamWithLimit(ByteArrayInputStream(oversized), maxBytes = 1024L)
        }
        assertTrue(overResult.isFailure)
        assertTrue(overResult.exceptionOrNull()?.message?.contains("exceeds", ignoreCase = true) == true)

        // Fallback filename extraction handles SAF document IDs cleanly
        val safUri = Uri.parse("content://com.android.externalstorage.documents/document/primary%3ADownload%2Freport.pdf")
        assertEquals("report.pdf", VaultFileHelper.extractFallbackFileName(safUri))
    }
}
