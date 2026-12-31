package com.example.data.repository

import android.util.Base64
import com.example.data.local.EncryptedBlobStore
import com.example.data.local.VaultDao
import com.example.data.local.VaultEntity
import com.example.data.model.AccountPayload
import com.example.data.model.DecryptedVaultItem
import com.example.data.model.FilePayload
import com.example.data.model.NotePayload
import com.example.data.model.PendingSyncCounts
import com.example.data.model.SyncStatus
import com.example.data.model.VaultCategory
import com.example.data.remote.GitHubClientFactory
import com.example.security.Aes256Crypto
import com.example.security.EncryptedEnvelope
import com.example.security.KeystoreVaultManager
import com.example.security.VaultMeta
import com.example.security.VaultPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.SecretKey

class VaultRepository(
    val vaultDao: VaultDao,
    val preferences: VaultPreferences,
    private val keystoreManager: KeystoreVaultManager,
    private val blobStore: EncryptedBlobStore? = null
) {
    private val moshi = GitHubClientFactory.moshi
    private val envelopeAdapter = moshi.adapter(EncryptedEnvelope::class.java)
    private val metaAdapter = moshi.adapter(VaultMeta::class.java)
    private val accountAdapter = moshi.adapter(AccountPayload::class.java)
    private val noteAdapter = moshi.adapter(NotePayload::class.java)
    private val fileAdapter = moshi.adapter(FilePayload::class.java)

    private val _activeMasterKey = MutableStateFlow<SecretKey?>(null)
    val activeMasterKey: StateFlow<SecretKey?> = _activeMasterKey.asStateFlow()

    private data class DecryptedCacheEntry(
        val keyIdentity: Int,
        val updatedAt: Long,
        val storedPayloadRef: String,
        val syncStatus: String,
        val remoteSha: String?,
        val item: DecryptedVaultItem
    )

    private val decryptedCache = ConcurrentHashMap<String, DecryptedCacheEntry>()

    val isUnlockedFlow: Flow<Boolean> = _activeMasterKey.map { it != null }

    val pendingSyncCountsFlow: Flow<PendingSyncCounts> = vaultDao.observeSyncStatuses()
        .map { statuses ->
            var toPush = 0
            var toDelete = 0
            var conflicts = 0
            for (statusName in statuses) {
                when (SyncStatus.fromName(statusName)) {
                    SyncStatus.PENDING_PUSH -> toPush++
                    SyncStatus.PENDING_DELETE -> toDelete++
                    SyncStatus.CONFLICT -> conflicts++
                    SyncStatus.SYNCED -> Unit
                }
            }
            PendingSyncCounts(toPush = toPush, toDelete = toDelete, conflicts = conflicts)
        }
        .catch { emit(PendingSyncCounts()) }

    val decryptedItemsFlow: Flow<List<DecryptedVaultItem>> = combine(
        vaultDao.observeAll().catch { emit(emptyList()) },
        _activeMasterKey
    ) { entities, key ->
        if (key == null) {
            decryptedCache.clear()
            return@combine emptyList()
        }
        val keyId = System.identityHashCode(key)
        val activeIds = HashSet<String>(entities.size)
        val decrypted = entities
            .filter { SyncStatus.fromName(it.syncStatus) != SyncStatus.PENDING_DELETE }
            .mapNotNull { entity ->
                activeIds.add(entity.id)
                val cached = decryptedCache[entity.id]
                if (cached != null &&
                    cached.keyIdentity == keyId &&
                    cached.updatedAt == entity.updatedAt &&
                    cached.storedPayloadRef == entity.encryptedPayload &&
                    cached.syncStatus == entity.syncStatus &&
                    cached.remoteSha == entity.remoteSha
                ) {
                    cached.item
                } else {
                    decryptEntitySafely(entity, key)?.also { item ->
                        decryptedCache[entity.id] = DecryptedCacheEntry(
                            keyIdentity = keyId,
                            updatedAt = entity.updatedAt,
                            storedPayloadRef = entity.encryptedPayload,
                            syncStatus = entity.syncStatus,
                            remoteSha = entity.remoteSha,
                            item = item
                        )
                    }
                }
            }
        decryptedCache.keys.retainAll(activeIds)
        decrypted
    }.flowOn(Dispatchers.Default)

    fun currentKeyOrNull(): SecretKey? = _activeMasterKey.value

    fun setSessionKey(key: SecretKey) {
        decryptedCache.clear()
        _activeMasterKey.value = key
    }

    fun lockVault() {
        decryptedCache.clear()
        _activeMasterKey.value = null
    }

    fun storeEncryptedPayload(itemId: String, envelopeJson: String): String =
        blobStore?.storePayload(EncryptedBlobStore.mainBlobFileName(itemId), envelopeJson)
            ?: envelopeJson

    fun storeConflictPayload(itemId: String, envelopeJson: String): String =
        blobStore?.storePayload(EncryptedBlobStore.conflictBlobFileName(itemId), envelopeJson)
            ?: envelopeJson

    fun readEncryptedPayload(entity: VaultEntity): String =
        blobStore?.resolvePayload(entity.encryptedPayload) ?: entity.encryptedPayload

    fun readConflictPayload(entity: VaultEntity): String? =
        entity.conflictRemotePayload?.let { stored ->
            blobStore?.resolvePayload(stored) ?: stored
        }

    fun deleteConflictBlob(itemId: String) {
        blobStore?.deleteConflictBlob(itemId)
    }

    suspend fun hardDeleteLocalItem(itemId: String) {
        decryptedCache.remove(itemId)
        vaultDao.hardDeleteById(itemId)
        blobStore?.deleteItemBlobs(itemId)
    }

    suspend fun clearLocalItems() {
        decryptedCache.clear()
        vaultDao.clearAll()
        blobStore?.clearAll()
    }

    suspend fun logoutAndResetLocalVault() = withContext(Dispatchers.IO) {
        decryptedCache.clear()
        _activeMasterKey.value = null
        vaultDao.clearAll()
        blobStore?.clearAll()
        preferences.clearAllVaultAccountData()
    }

    suspend fun initializeNewVault(
        masterPassword: String,
        enableBiometric: Boolean
    ): Result<Unit> = withContext(Dispatchers.Default) {
        runCatching {
            require(masterPassword.length >= 8) { "Master Password must be at least 8 characters." }
            val salt = Aes256Crypto.generateSalt()
            val masterKey = Aes256Crypto.deriveKey(masterPassword.toCharArray(), salt)
            val meta = Aes256Crypto.createVaultMeta(masterKey, salt)
            val metaJson = metaAdapter.toJson(meta)

            clearLocalItems()
            preferences.saveVaultMeta(metaJson, sha = null)
            _activeMasterKey.value = masterKey

            if (enableBiometric) {
                val wrapped = keystoreManager.wrapMasterKeyForBiometrics(masterKey)
                preferences.saveBiometricWrappedKey(wrapped)
            } else {
                preferences.disableBiometricUnlock()
            }
        }
    }

    suspend fun unlockWithPassword(masterPassword: String): Result<Unit> =
        withContext(Dispatchers.Default) {
            runCatching {
                val metaJson = preferences.getVaultMetaJson()
                    ?: throw IllegalStateException("Vault is not initialized.")
                val meta = metaAdapter.fromJson(metaJson)
                    ?: throw IllegalStateException("Corrupted vault metadata.")
                val salt = Aes256Crypto.decodeSalt(meta)
                val derivedKey = Aes256Crypto.deriveKey(
                    password = masterPassword.toCharArray(),
                    salt = salt,
                    iterations = meta.kdfIterations
                )
                if (!Aes256Crypto.verifyKeyAgainstMeta(derivedKey, meta)) {
                    throw IllegalArgumentException("Incorrect Master Password. Decryption failed.")
                }
                _activeMasterKey.value = derivedKey
            }
        }

    suspend fun unlockWithBiometrics(): Result<Unit> = withContext(Dispatchers.Default) {
        runCatching {
            val wrapped = preferences.getBiometricWrappedKey()
                ?: throw IllegalStateException("Biometric key is not enrolled. Use Master Password.")
            val metaJson = preferences.getVaultMetaJson()
                ?: throw IllegalStateException("Vault is not initialized.")
            val meta = metaAdapter.fromJson(metaJson)
                ?: throw IllegalStateException("Corrupted vault metadata.")

            val unwrappedKey = try {
                keystoreManager.unwrapMasterKeyForBiometrics(wrapped)
            } catch (e: Exception) {
                preferences.disableBiometricUnlock()
                throw IllegalStateException("Biometric key expired or invalidated. Please unlock with Master Password.")
            }

            if (!Aes256Crypto.verifyKeyAgainstMeta(unwrappedKey, meta)) {
                preferences.disableBiometricUnlock()
                throw IllegalStateException("Biometric key mismatch. Please unlock with Master Password.")
            }
            _activeMasterKey.value = unwrappedKey
        }
    }

    suspend fun enableBiometricsForActiveSession(): Result<Unit> = withContext(Dispatchers.Default) {
        runCatching {
            val key = _activeMasterKey.value
                ?: throw IllegalStateException("Unlock the vault first to enable biometrics.")
            val wrapped = keystoreManager.wrapMasterKeyForBiometrics(key)
            preferences.saveBiometricWrappedKey(wrapped)
        }
    }

    suspend fun disableBiometrics() {
        preferences.disableBiometricUnlock()
    }

    suspend fun saveAccount(
        existingId: String?,
        title: String,
        username: String,
        password: String,
        url: String,
        notes: String,
        tags: List<String>,
        isFavorite: Boolean
    ): Result<String> = withContext(Dispatchers.Default) {
        runCatching {
            val key = _activeMasterKey.value ?: throw IllegalStateException("Vault is locked.")
            val payload = AccountPayload(
                title = title.trim(),
                username = username.trim(),
                password = password,
                url = url.trim(),
                notes = notes.trim(),
                tags = tags.filter { it.isNotBlank() },
                isFavorite = isFavorite
            )
            saveEncryptedRecord(
                existingId = existingId,
                category = VaultCategory.ACCOUNT,
                plaintextJson = accountAdapter.toJson(payload),
                key = key
            )
        }
    }

    suspend fun saveNote(
        existingId: String?,
        title: String,
        content: String,
        tags: List<String>,
        isFavorite: Boolean
    ): Result<String> = withContext(Dispatchers.Default) {
        runCatching {
            val key = _activeMasterKey.value ?: throw IllegalStateException("Vault is locked.")
            val payload = NotePayload(
                title = title.trim(),
                content = content,
                tags = tags.filter { it.isNotBlank() },
                isFavorite = isFavorite
            )
            saveEncryptedRecord(
                existingId = existingId,
                category = VaultCategory.NOTE,
                plaintextJson = noteAdapter.toJson(payload),
                key = key
            )
        }
    }

    suspend fun saveFile(
        existingId: String?,
        title: String,
        fileName: String,
        mimeType: String,
        rawBytes: ByteArray?,
        existingBase64Content: String?,
        fileSizeBytes: Long,
        notes: String,
        tags: List<String>,
        isFavorite: Boolean
    ): Result<String> = withContext(Dispatchers.Default) {
        runCatching {
            val key = _activeMasterKey.value ?: throw IllegalStateException("Vault is locked.")
            val base64 = when {
                rawBytes != null -> Base64.encodeToString(rawBytes, Base64.NO_WRAP)
                existingBase64Content != null -> existingBase64Content
                else -> throw IllegalArgumentException("No file content selected.")
            }
            val payload = FilePayload(
                title = title.trim().ifBlank { fileName },
                fileName = fileName,
                mimeType = mimeType.ifBlank { "application/octet-stream" },
                fileSizeBytes = rawBytes?.size?.toLong() ?: fileSizeBytes,
                base64Content = base64,
                notes = notes.trim(),
                tags = tags.filter { it.isNotBlank() },
                isFavorite = isFavorite
            )
            saveEncryptedRecord(
                existingId = existingId,
                category = VaultCategory.FILE,
                plaintextJson = fileAdapter.toJson(payload),
                key = key
            )
        }
    }

    suspend fun toggleFavorite(item: DecryptedVaultItem): Result<Unit> {
        return when (item) {
            is DecryptedVaultItem.AccountItem -> saveAccount(
                existingId = item.id,
                title = item.title,
                username = item.username,
                password = item.password,
                url = item.url,
                notes = item.notes,
                tags = item.tags,
                isFavorite = !item.isFavorite
            ).map { }

            is DecryptedVaultItem.NoteItem -> saveNote(
                existingId = item.id,
                title = item.title,
                content = item.content,
                tags = item.tags,
                isFavorite = !item.isFavorite
            ).map { }

            is DecryptedVaultItem.FileItem -> saveFile(
                existingId = item.id,
                title = item.title,
                fileName = item.fileName,
                mimeType = item.mimeType,
                rawBytes = null,
                existingBase64Content = item.base64Content,
                fileSizeBytes = item.fileSizeBytes,
                notes = item.notes,
                tags = item.tags,
                isFavorite = !item.isFavorite
            ).map { }
        }
    }

    suspend fun deleteItem(id: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val existing = vaultDao.getById(id) ?: return@runCatching
            if (existing.remoteSha.isNullOrBlank()) {
                hardDeleteLocalItem(id)
            } else {
                decryptedCache.remove(id)
                vaultDao.upsert(
                    existing.copy(
                        syncStatus = SyncStatus.PENDING_DELETE.name,
                        updatedAt = System.currentTimeMillis()
                    )
                )
            }
        }
    }

    suspend fun changeMasterPassword(
        currentPassword: String,
        newPassword: String
    ): Result<Int> = withContext(Dispatchers.Default) {
        runCatching {
            require(newPassword.length >= 8) { "New Master Password must be at least 8 characters." }
            val metaJson = preferences.getVaultMetaJson()
                ?: throw IllegalStateException("Vault metadata missing.")
            val oldMeta = metaAdapter.fromJson(metaJson)
                ?: throw IllegalStateException("Corrupted vault metadata.")
            val oldKey = Aes256Crypto.deriveKey(
                password = currentPassword.toCharArray(),
                salt = Aes256Crypto.decodeSalt(oldMeta),
                iterations = oldMeta.kdfIterations
            )
            if (!Aes256Crypto.verifyKeyAgainstMeta(oldKey, oldMeta)) {
                throw IllegalArgumentException("Current Master Password is incorrect.")
            }

            val newSalt = Aes256Crypto.generateSalt()
            val newKey = Aes256Crypto.deriveKey(newPassword.toCharArray(), newSalt)
            val newMeta = Aes256Crypto.createVaultMeta(newKey, newSalt)
            val newMetaJson = metaAdapter.toJson(newMeta)

            val allEntities = vaultDao.getAllOnce()
            val reEncrypted = mutableListOf<VaultEntity>()
            var reEncryptedCount = 0

            for (entity in allEntities) {
                if (SyncStatus.fromName(entity.syncStatus) == SyncStatus.PENDING_DELETE) {
                    reEncrypted.add(entity)
                    continue
                }
                val rawEnvelopeJson = readEncryptedPayload(entity)
                val oldEnvelope = envelopeAdapter.fromJson(rawEnvelopeJson)
                    ?: throw IllegalStateException("Failed to read envelope for ${entity.id}")
                val plaintext = Aes256Crypto.decrypt(oldEnvelope, oldKey)
                val newEnvelope = Aes256Crypto.encrypt(plaintext, newKey)
                val storedPayload = storeEncryptedPayload(entity.id, envelopeAdapter.toJson(newEnvelope))
                deleteConflictBlob(entity.id)
                reEncrypted.add(
                    entity.copy(
                        encryptedPayload = storedPayload,
                        syncStatus = SyncStatus.PENDING_PUSH.name,
                        updatedAt = System.currentTimeMillis(),
                        conflictRemotePayload = null,
                        conflictRemoteSha = null
                    )
                )
                reEncryptedCount++
            }

            decryptedCache.clear()
            vaultDao.upsertAll(reEncrypted)
            preferences.saveVaultMeta(newMetaJson, sha = preferences.getVaultMetaSha())
            _activeMasterKey.value = newKey

            if (preferences.getBiometricWrappedKey() != null) {
                val wrapped = keystoreManager.wrapMasterKeyForBiometrics(newKey)
                preferences.saveBiometricWrappedKey(wrapped)
            }
            reEncryptedCount
        }
    }

    fun decodeFileBytes(item: DecryptedVaultItem.FileItem): ByteArray {
        return Base64.decode(item.base64Content, Base64.DEFAULT)
    }

    fun parseVaultMeta(json: String): VaultMeta? = runCatching { metaAdapter.fromJson(json) }.getOrNull()

    fun serializeVaultMeta(meta: VaultMeta): String = metaAdapter.toJson(meta)

    fun isValidEnvelopeJson(json: String): Boolean =
        runCatching { envelopeAdapter.fromJson(json) != null }.getOrDefault(false)

    private suspend fun saveEncryptedRecord(
        existingId: String?,
        category: VaultCategory,
        plaintextJson: String,
        key: SecretKey
    ): String {
        val id = existingId ?: UUID.randomUUID().toString()
        val existing = existingId?.let { vaultDao.getById(it) }
        val envelope = Aes256Crypto.encryptString(plaintextJson, key)
        val envelopeJson = envelopeAdapter.toJson(envelope)
        val storedPayload = storeEncryptedPayload(id, envelopeJson)
        val remotePath = existing?.remotePath ?: "${category.folderName}/$id.enc"

        val entity = VaultEntity(
            id = id,
            category = category.name,
            encryptedPayload = storedPayload,
            remotePath = remotePath,
            remoteSha = existing?.remoteSha,
            syncStatus = SyncStatus.PENDING_PUSH.name,
            updatedAt = System.currentTimeMillis(),
            conflictRemotePayload = existing?.conflictRemotePayload,
            conflictRemoteSha = existing?.conflictRemoteSha
        )
        decryptedCache.remove(id)
        vaultDao.upsert(entity)
        return id
    }

    private fun decryptEntitySafely(entity: VaultEntity, key: SecretKey): DecryptedVaultItem? {
        return try {
            val rawEnvelopeJson = readEncryptedPayload(entity)
            val envelope = envelopeAdapter.fromJson(rawEnvelopeJson) ?: return null
            val json = Aes256Crypto.decryptString(envelope, key)
            val status = SyncStatus.fromName(entity.syncStatus)
            when (VaultCategory.fromName(entity.category)) {
                VaultCategory.ACCOUNT -> {
                    val dto = accountAdapter.fromJson(json) ?: return null
                    DecryptedVaultItem.AccountItem(
                        id = entity.id,
                        title = dto.title,
                        username = dto.username,
                        password = dto.password,
                        url = dto.url,
                        notes = dto.notes,
                        tags = dto.tags,
                        isFavorite = dto.isFavorite,
                        remotePath = entity.remotePath,
                        remoteSha = entity.remoteSha,
                        syncStatus = status,
                        updatedAt = entity.updatedAt
                    )
                }

                VaultCategory.NOTE -> {
                    val dto = noteAdapter.fromJson(json) ?: return null
                    DecryptedVaultItem.NoteItem(
                        id = entity.id,
                        title = dto.title,
                        content = dto.content,
                        tags = dto.tags,
                        isFavorite = dto.isFavorite,
                        remotePath = entity.remotePath,
                        remoteSha = entity.remoteSha,
                        syncStatus = status,
                        updatedAt = entity.updatedAt
                    )
                }

                VaultCategory.FILE -> {
                    val dto = fileAdapter.fromJson(json) ?: return null
                    DecryptedVaultItem.FileItem(
                        id = entity.id,
                        title = dto.title,
                        fileName = dto.fileName,
                        mimeType = dto.mimeType,
                        fileSizeBytes = dto.fileSizeBytes,
                        base64Content = dto.base64Content,
                        notes = dto.notes,
                        tags = dto.tags,
                        isFavorite = dto.isFavorite,
                        remotePath = entity.remotePath,
                        remoteSha = entity.remoteSha,
                        syncStatus = status,
                        updatedAt = entity.updatedAt
                    )
                }
            }
        } catch (_: Throwable) {
            null
        }
    }
}
