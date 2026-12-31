package com.example.data.repository

import android.util.Base64
import com.example.data.local.VaultEntity
import com.example.data.model.SyncStatus
import com.example.data.model.VaultCategory
import com.example.data.remote.GitHubApiService
import com.example.data.remote.GitHubClientFactory
import com.example.data.remote.GitHubDeleteContentRequest
import com.example.data.remote.GitHubPutContentRequest
import com.example.security.Aes256Crypto
import com.example.security.GitHubAuthMethod
import com.example.security.GitHubRepoConfig
import com.example.security.QrLoginCodec
import com.example.security.QrLoginSecretPayload
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

data class ConnectionCheckResult(
    val fullName: String,
    val isPrivate: Boolean,
    val branchExists: Boolean,
    val message: String
)

data class SyncOperationResult(
    val summary: String,
    val pulledOrPushedCount: Int,
    val deletedCount: Int = 0,
    val conflictCount: Int = 0,
    val notes: List<String> = emptyList()
)

class GitHubSyncRepository(
    private val api: GitHubApiService,
    private val vaultRepository: VaultRepository
) {
    companion object {
        const val VAULT_META_PATH = "vault_meta.json"
    }

    private val vaultDao get() = vaultRepository.vaultDao
    private val preferences get() = vaultRepository.preferences

    suspend fun testConnection(
        owner: String,
        repo: String,
        branch: String,
        pat: String
    ): Result<ConnectionCheckResult> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanOwner = owner.trim()
            val cleanRepo = repo.trim()
            val cleanBranch = branch.trim().ifBlank { "main" }
            val cleanPat = pat.trim()

            require(cleanOwner.isNotBlank() && cleanRepo.isNotBlank() && cleanPat.isNotBlank()) {
                "Owner, Repository Name, and Personal Access Token are required."
            }

            val auth = GitHubClientFactory.bearerHeader(cleanPat)
            val repoResp = api.getRepository(auth, cleanOwner, cleanRepo)
            if (!repoResp.isSuccessful) {
                throw IllegalStateException(formatHttpError(repoResp.code(), "Repository check"))
            }
            val body = repoResp.body()
                ?: throw IllegalStateException("Empty response from GitHub API.")

            if (body.permissions != null && !body.permissions.push) {
                throw IllegalStateException("Token lacks write access. Grant 'Contents: Read and write' permission.")
            }

            val branchResp = api.getBranch(auth, cleanOwner, cleanRepo, cleanBranch)
            val branchExists = branchResp.isSuccessful
            val privacyNote = if (body.private) "Private repo" else "Public repo (Private recommended!)"
            val message = if (branchExists) {
                "Connected to ${body.fullName} ($privacyNote) on branch '$cleanBranch'."
            } else {
                "Connected to ${body.fullName} ($privacyNote). Branch '$cleanBranch' is empty and will be initialized on first Push."
            }

            ConnectionCheckResult(
                fullName = body.fullName,
                isPrivate = body.private,
                branchExists = branchExists,
                message = message
            )
        }
    }

    suspend fun generateEncryptedLoginQrPayload(): Result<String> = withContext(Dispatchers.Default) {
        runCatching {
            val masterKey = vaultRepository.currentKeyOrNull()
                ?: throw IllegalStateException("Unlock the vault before generating a Login QR.")
            val config = requireConfiguredRepo()
            val token = preferences.getDecryptedGitHubPat()
                ?: throw IllegalStateException("GitHub token is missing. Reconnect GitHub in Sync settings.")
            val metaJson = preferences.getVaultMetaJson()
                ?: throw IllegalStateException("Vault metadata missing. Re-initialize vault first.")
            val meta = vaultRepository.parseVaultMeta(metaJson)
                ?: throw IllegalStateException("Corrupted local vault metadata.")

            val secret = QrLoginSecretPayload(
                owner = config.owner,
                repo = config.repo,
                branch = config.branch,
                token = token,
                authMethod = config.authMethod.name,
                oauthClientId = config.customOAuthClientId.ifBlank { null }
            )
            QrLoginCodec.encodeEncryptedQrPayload(secret, meta, masterKey)
        }
    }

    suspend fun restoreFromEncryptedLoginQr(
        rawQrText: String,
        masterPassword: String,
        enableBiometric: Boolean
    ): Result<SyncOperationResult> = withContext(Dispatchers.IO) {
        runCatching {
            val envelope = QrLoginCodec.parseEnvelope(rawQrText).getOrThrow()
            val (payload, qrDerivedKey) = QrLoginCodec.decryptQrPayload(envelope, masterPassword).getOrThrow()

            val cleanOwner = payload.owner.trim()
            val cleanRepo = payload.repo.trim()
            val cleanBranch = payload.branch.trim().ifBlank { "main" }
            val cleanToken = payload.token.trim()
            val authMethod = GitHubAuthMethod.fromName(payload.authMethod)

            val auth = GitHubClientFactory.bearerHeader(cleanToken)
            val metaResp = api.getFileContent(auth, cleanOwner, cleanRepo, VAULT_META_PATH, cleanBranch)
            if (!metaResp.isSuccessful) {
                when (metaResp.code()) {
                    401 -> throw IllegalStateException(
                        "The GitHub token inside this Login QR has expired or was revoked. Sign in with GitHub instead."
                    )

                    404 -> throw IllegalStateException(
                        "Connected to @$cleanOwner/$cleanRepo, but no 'vault_meta.json' exists on branch '$cleanBranch'. Push from your original device first."
                    )

                    else -> throw IllegalStateException(formatHttpError(metaResp.code(), "Fetch vault_meta.json"))
                }
            }

            val metaBody = metaResp.body()
                ?: throw IllegalStateException("Empty vault_meta.json response.")
            val metaJson = decodeGitHubBase64ToString(metaBody.content.orEmpty())
            val remoteMeta = vaultRepository.parseVaultMeta(metaJson)
                ?: throw IllegalStateException("Invalid vault_meta.json format.")

            val activeKey = if (Aes256Crypto.verifyKeyAgainstMeta(qrDerivedKey, remoteMeta)) {
                qrDerivedKey
            } else if (remoteMeta.saltBase64 != envelope.s) {
                val reDerived = Aes256Crypto.deriveKey(
                    password = masterPassword.toCharArray(),
                    salt = Aes256Crypto.decodeSalt(remoteMeta),
                    iterations = remoteMeta.kdfIterations
                )
                if (Aes256Crypto.verifyKeyAgainstMeta(reDerived, remoteMeta)) {
                    reDerived
                } else {
                    throw IllegalArgumentException(
                        "Master Password on GitHub was changed after this QR was created. Generate a fresh Login QR from your active device."
                    )
                }
            } else {
                throw IllegalArgumentException(
                    "This Login QR does not match the current vault key on GitHub. Generate a fresh Login QR from your active device."
                )
            }

            vaultRepository.clearLocalItems()
            preferences.saveVaultMeta(metaJson, sha = metaBody.sha)
            preferences.saveGitHubConfig(
                owner = cleanOwner,
                repo = cleanRepo,
                branch = cleanBranch,
                pat = cleanToken,
                authMethod = authMethod
            )
            if (!payload.oauthClientId.isNullOrBlank()) {
                preferences.saveCustomOAuthClientId(payload.oauthClientId)
            }
            vaultRepository.setSessionKey(activeKey)

            if (enableBiometric) {
                vaultRepository.enableBiometricsForActiveSession()
            } else {
                vaultRepository.disableBiometrics()
            }

            pullFromGitHub { }.getOrThrow()
        }
    }

    suspend fun completeOAuthRestore(
        provisioned: ProvisionedGitHubRepo,
        masterPassword: String,
        enableBiometric: Boolean
    ): Result<SyncOperationResult> = withContext(Dispatchers.IO) {
        runCatching {
            require(masterPassword.isNotBlank()) { "Enter your Master Password to decrypt your cloud vault." }

            val auth = GitHubClientFactory.bearerHeader(provisioned.accessToken)
            val (metaJson, metaSha) = if (!provisioned.remoteMetaJson.isNullOrBlank()) {
                provisioned.remoteMetaJson to provisioned.remoteMetaSha
            } else {
                val metaResp = api.getFileContent(
                    authHeader = auth,
                    owner = provisioned.owner,
                    repo = provisioned.repo,
                    path = VAULT_META_PATH,
                    ref = provisioned.branch
                )
                if (!metaResp.isSuccessful) {
                    throw IllegalStateException(formatHttpError(metaResp.code(), "Fetch vault_meta.json"))
                }
                val metaBody = metaResp.body()
                    ?: throw IllegalStateException("Empty vault_meta.json response.")
                decodeGitHubBase64ToString(metaBody.content.orEmpty()) to metaBody.sha
            }

            val meta = vaultRepository.parseVaultMeta(metaJson)
                ?: throw IllegalStateException("Invalid vault_meta.json format.")

            val derivedKey = Aes256Crypto.deriveKey(
                password = masterPassword.toCharArray(),
                salt = Aes256Crypto.decodeSalt(meta),
                iterations = meta.kdfIterations
            )
            if (!Aes256Crypto.verifyKeyAgainstMeta(derivedKey, meta)) {
                throw IllegalArgumentException("Incorrect Master Password for @${provisioned.owner}/${provisioned.repo}.")
            }

            vaultRepository.clearLocalItems()
            preferences.saveVaultMeta(metaJson, sha = metaSha)
            preferences.saveGitHubConfig(
                owner = provisioned.owner,
                repo = provisioned.repo,
                branch = provisioned.branch,
                pat = provisioned.accessToken,
                authMethod = GitHubAuthMethod.OAUTH_AUTO
            )
            vaultRepository.setSessionKey(derivedKey)

            if (enableBiometric) {
                vaultRepository.enableBiometricsForActiveSession()
            } else {
                vaultRepository.disableBiometrics()
            }

            pullFromGitHub { }.getOrThrow()
        }
    }

    suspend fun completeOAuthNewVault(
        provisioned: ProvisionedGitHubRepo,
        masterPassword: String,
        enableBiometric: Boolean
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            vaultRepository.initializeNewVault(masterPassword, enableBiometric).getOrThrow()
            preferences.saveGitHubConfig(
                owner = provisioned.owner,
                repo = provisioned.repo,
                branch = provisioned.branch,
                pat = provisioned.accessToken,
                authMethod = GitHubAuthMethod.OAUTH_AUTO
            )

            // Initialize vault_meta.json on GitHub immediately (with 1 brief retry if auto_init just finished)
            var pushResult = pushToGitHub { }
            if (pushResult.isFailure && provisioned.repoCreatedNow) {
                delay(900L)
                pushResult = pushToGitHub { }
            }

            if (pushResult.isSuccess) {
                "Vault created & synced to @${provisioned.owner}/${provisioned.repo}."
            } else {
                "Vault created & connected to @${provisioned.owner}/${provisioned.repo}. Tap Push in Sync tab to finish initial upload."
            }
        }
    }

    suspend fun restoreFromGitHub(
        owner: String,
        repo: String,
        branch: String,
        pat: String,
        masterPassword: String,
        enableBiometric: Boolean
    ): Result<SyncOperationResult> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanOwner = owner.trim()
            val cleanRepo = repo.trim()
            val cleanBranch = branch.trim().ifBlank { "main" }
            val cleanPat = pat.trim()

            require(cleanOwner.isNotBlank() && cleanRepo.isNotBlank() && cleanPat.isNotBlank()) {
                "Fill in GitHub owner, repository, and Personal Access Token."
            }
            require(masterPassword.isNotBlank()) { "Enter your Master Password to decrypt the remote vault." }

            val auth = GitHubClientFactory.bearerHeader(cleanPat)
            val metaResp = api.getFileContent(auth, cleanOwner, cleanRepo, VAULT_META_PATH, cleanBranch)
            if (!metaResp.isSuccessful) {
                if (metaResp.code() == 404) {
                    throw IllegalStateException("No 'vault_meta.json' found in $cleanOwner/$cleanRepo ($cleanBranch). Create a new vault instead.")
                }
                throw IllegalStateException(formatHttpError(metaResp.code(), "Fetch vault_meta.json"))
            }

            val metaBody = metaResp.body()
                ?: throw IllegalStateException("Empty vault_meta.json response.")
            val metaJson = decodeGitHubBase64ToString(metaBody.content.orEmpty())
            val meta = vaultRepository.parseVaultMeta(metaJson)
                ?: throw IllegalStateException("Invalid vault_meta.json format.")

            val derivedKey = Aes256Crypto.deriveKey(
                password = masterPassword.toCharArray(),
                salt = Aes256Crypto.decodeSalt(meta),
                iterations = meta.kdfIterations
            )
            if (!Aes256Crypto.verifyKeyAgainstMeta(derivedKey, meta)) {
                throw IllegalArgumentException("Incorrect Master Password for this GitHub vault.")
            }

            vaultRepository.clearLocalItems()
            preferences.saveVaultMeta(metaJson, sha = metaBody.sha)
            preferences.saveGitHubConfig(
                owner = cleanOwner,
                repo = cleanRepo,
                branch = cleanBranch,
                pat = cleanPat,
                authMethod = GitHubAuthMethod.MANUAL_PAT
            )
            vaultRepository.setSessionKey(derivedKey)

            if (enableBiometric) {
                vaultRepository.enableBiometricsForActiveSession()
            } else {
                vaultRepository.disableBiometrics()
            }

            pullFromGitHub { }.getOrThrow()
        }
    }


    suspend fun pullFromGitHub(
        onProgress: (String) -> Unit
    ): Result<SyncOperationResult> = withContext(Dispatchers.IO) {
        runCatching {
            val config = requireConfiguredRepo()
            val pat = preferences.getDecryptedGitHubPat()
                ?: throw IllegalStateException("GitHub token missing. Re-enter PAT in Sync settings.")
            val masterKey = vaultRepository.currentKeyOrNull()
                ?: throw IllegalStateException("Vault must be unlocked before pulling.")
            val auth = GitHubClientFactory.bearerHeader(pat)

            onProgress("Checking branch '${config.branch}'…")
            val branchResp = api.getBranch(auth, config.owner, config.repo, config.branch)
            if (branchResp.code() == 404 || branchResp.code() == 409) {
                return@runCatching SyncOperationResult(
                    summary = "Remote repository branch '${config.branch}' is empty. Use Push to initialize folders.",
                    pulledOrPushedCount = 0
                )
            }
            if (!branchResp.isSuccessful) {
                throw IllegalStateException(formatHttpError(branchResp.code(), "Fetch branch"))
            }

            val treeSha = branchResp.body()?.commit?.commit?.tree?.sha
                ?: throw IllegalStateException("Could not resolve Git tree SHA.")

            onProgress("Listing encrypted folders (accounts/, notes/, files/)…")
            val treeResp = api.getRecursiveTree(auth, config.owner, config.repo, treeSha)
            if (!treeResp.isSuccessful) {
                throw IllegalStateException(formatHttpError(treeResp.code(), "Fetch repository tree"))
            }

            val treeEntries = treeResp.body()?.tree.orEmpty().filter { it.type == "blob" }

            // Check vault_meta.json compatibility if present remotely
            val remoteMetaEntry = treeEntries.firstOrNull { it.path == VAULT_META_PATH }
            if (remoteMetaEntry != null) {
                val localMetaSha = preferences.getVaultMetaSha()
                if (localMetaSha != remoteMetaEntry.sha) {
                    val blobResp = api.getGitBlob(auth, config.owner, config.repo, remoteMetaEntry.sha)
                    if (blobResp.isSuccessful) {
                        val remoteMetaJson = decodeGitHubBase64ToString(blobResp.body()?.content.orEmpty())
                        val remoteMeta = vaultRepository.parseVaultMeta(remoteMetaJson)
                        if (remoteMeta != null) {
                            if (!Aes256Crypto.verifyKeyAgainstMeta(masterKey, remoteMeta)) {
                                throw IllegalStateException(
                                    "Remote vault_meta.json uses a different Master Password. Re-sync or restore with matching Master Password."
                                )
                            }
                            preferences.saveVaultMeta(remoteMetaJson, sha = remoteMetaEntry.sha)
                        }
                    }
                }
            }

            val remoteVaultBlobs = treeEntries.mapNotNull { entry ->
                val parts = entry.path.split("/")
                if (parts.size == 2 && parts[1].endsWith(".enc")) {
                    val category = VaultCategory.fromFolder(parts[0]) ?: return@mapNotNull null
                    val id = parts[1].removeSuffix(".enc")
                    if (!id.matches(Regex("^[a-zA-Z0-9_-]{1,128}$"))) return@mapNotNull null
                    Triple(id, category, entry)
                } else null
            }

            val localEntities = vaultDao.getAllOnce().associateBy { it.id }
            val remotePathsSeen = mutableSetOf<String>()

            var pulledCount = 0
            var conflictCount = 0
            var deletedCount = 0
            val notes = mutableListOf<String>()

            for ((index, triple) in remoteVaultBlobs.withIndex()) {
                val (id, category, entry) = triple
                remotePathsSeen.add(entry.path)
                val existing = localEntities[id]

                if (existing != null && existing.remoteSha == entry.sha &&
                    SyncStatus.fromName(existing.syncStatus) == SyncStatus.SYNCED
                ) {
                    continue
                }

                onProgress("Downloading ${entry.path} (${index + 1}/${remoteVaultBlobs.size})…")
                val blobResp = api.getGitBlob(auth, config.owner, config.repo, entry.sha)
                if (!blobResp.isSuccessful) {
                    notes.add("Skipped ${entry.path}: HTTP ${blobResp.code()}")
                    continue
                }
                val envelopeJson = decodeGitHubBase64ToString(blobResp.body()?.content.orEmpty())
                if (!vaultRepository.isValidEnvelopeJson(envelopeJson)) {
                    notes.add("Skipped malformed file ${entry.path}")
                    continue
                }

                if (existing == null) {
                    val storedPayload = vaultRepository.storeEncryptedPayload(id, envelopeJson)
                    vaultDao.upsert(
                        VaultEntity(
                            id = id,
                            category = category.name,
                            encryptedPayload = storedPayload,
                            remotePath = entry.path,
                            remoteSha = entry.sha,
                            syncStatus = SyncStatus.SYNCED.name,
                            updatedAt = System.currentTimeMillis()
                        )
                    )
                    pulledCount++
                } else {
                    val localStatus = SyncStatus.fromName(existing.syncStatus)
                    if (localStatus == SyncStatus.SYNCED) {
                        val storedPayload = vaultRepository.storeEncryptedPayload(id, envelopeJson)
                        vaultRepository.deleteConflictBlob(id)
                        vaultDao.upsert(
                            existing.copy(
                                encryptedPayload = storedPayload,
                                remoteSha = entry.sha,
                                syncStatus = SyncStatus.SYNCED.name,
                                updatedAt = System.currentTimeMillis(),
                                conflictRemotePayload = null,
                                conflictRemoteSha = null
                            )
                        )
                        pulledCount++
                    } else if (existing.remoteSha != entry.sha) {
                        // Local pending edit/delete conflicts with remote update
                        val storedConflict = vaultRepository.storeConflictPayload(id, envelopeJson)
                        vaultDao.upsert(
                            existing.copy(
                                syncStatus = SyncStatus.CONFLICT.name,
                                conflictRemotePayload = storedConflict,
                                conflictRemoteSha = entry.sha
                            )
                        )
                        conflictCount++
                        notes.add("Conflict detected on ${entry.path}")
                    }
                }
            }

            // Remove locally synced items that were deleted remotely
            for (local in localEntities.values) {
                if (SyncStatus.fromName(local.syncStatus) == SyncStatus.SYNCED &&
                    local.remotePath !in remotePathsSeen
                ) {
                    vaultRepository.hardDeleteLocalItem(local.id)
                    deletedCount++
                }
            }

            val summary = buildString {
                append("Pulled $pulledCount updated")
                if (deletedCount > 0) append(", removed $deletedCount deleted")
                if (conflictCount > 0) append(", $conflictCount conflict(s)")
            }
            preferences.updateLastSync(System.currentTimeMillis(), summary)

            SyncOperationResult(
                summary = summary,
                pulledOrPushedCount = pulledCount,
                deletedCount = deletedCount,
                conflictCount = conflictCount,
                notes = notes
            )
        }
    }

    suspend fun pushToGitHub(
        onProgress: (String) -> Unit
    ): Result<SyncOperationResult> = withContext(Dispatchers.IO) {
        runCatching {
            val config = requireConfiguredRepo()
            val pat = preferences.getDecryptedGitHubPat()
                ?: throw IllegalStateException("GitHub token missing. Re-enter PAT in Sync settings.")
            val auth = GitHubClientFactory.bearerHeader(pat)

            // 1) Ensure vault_meta.json is synced to repo root
            val localMetaJson = preferences.getVaultMetaJson()
                ?: throw IllegalStateException("Local vault_meta.json missing.")
            onProgress("Verifying vault_meta.json on GitHub…")
            var remoteMetaSha = preferences.getVaultMetaSha()
            val remoteMetaCheck = api.getFileContent(auth, config.owner, config.repo, VAULT_META_PATH, config.branch)
            if (remoteMetaCheck.isSuccessful) {
                remoteMetaSha = remoteMetaCheck.body()?.sha
            }
            val metaPutResp = api.putFileContent(
                authHeader = auth,
                owner = config.owner,
                repo = config.repo,
                path = VAULT_META_PATH,
                request = GitHubPutContentRequest(
                    message = "vault(meta): update AES-256 KDF metadata",
                    content = encodeStringToGitHubBase64(localMetaJson),
                    branch = config.branch,
                    sha = remoteMetaSha
                )
            )
            if (!metaPutResp.isSuccessful) {
                val detail = extractGitHubErrorDetail(metaPutResp.errorBody()?.string())
                throw IllegalStateException(formatHttpError(metaPutResp.code(), "Push vault_meta.json", detail))
            }
            metaPutResp.body()?.content?.sha?.let { preferences.saveVaultMetaSha(it) }

            val entities = vaultDao.getAllOnce()
            val pendingPush = entities.filter { SyncStatus.fromName(it.syncStatus) == SyncStatus.PENDING_PUSH }
            val pendingDelete = entities.filter { SyncStatus.fromName(it.syncStatus) == SyncStatus.PENDING_DELETE }
            val existingConflicts = entities.count { SyncStatus.fromName(it.syncStatus) == SyncStatus.CONFLICT }

            var pushedCount = 0
            var deletedCount = 0
            var newConflicts = 0
            val notes = mutableListOf<String>()

            // 2) Push new/updated encrypted records into accounts/, notes/, files/
            for ((index, entity) in pendingPush.withIndex()) {
                val category = VaultCategory.fromName(entity.category)
                onProgress("Pushing ${entity.remotePath} (${index + 1}/${pendingPush.size})…")

                val rawEnvelopeJson = vaultRepository.readEncryptedPayload(entity)
                val putResp = api.putFileContent(
                    authHeader = auth,
                    owner = config.owner,
                    repo = config.repo,
                    path = entity.remotePath,
                    request = GitHubPutContentRequest(
                        message = "vault(${category.folderName}): sync encrypted item ${entity.id.take(8)}",
                        content = encodeStringToGitHubBase64(rawEnvelopeJson),
                        branch = config.branch,
                        sha = entity.remoteSha
                    )
                )

                when {
                    putResp.isSuccessful -> {
                        val newSha = putResp.body()?.content?.sha ?: entity.remoteSha
                        vaultRepository.deleteConflictBlob(entity.id)
                        vaultDao.upsert(
                            entity.copy(
                                remoteSha = newSha,
                                syncStatus = SyncStatus.SYNCED.name,
                                conflictRemotePayload = null,
                                conflictRemoteSha = null
                            )
                        )
                        pushedCount++
                    }

                    putResp.code() == 409 -> {
                        vaultDao.upsert(entity.copy(syncStatus = SyncStatus.CONFLICT.name))
                        newConflicts++
                        notes.add("SHA mismatch on ${entity.remotePath} — Pull to resolve conflict.")
                    }

                    putResp.code() == 422 -> {
                        val detail = extractGitHubErrorDetail(putResp.errorBody()?.string())
                        val isShaMismatch = detail?.contains("sha", ignoreCase = true) == true ||
                            !entity.remoteSha.isNullOrBlank()
                        if (isShaMismatch) {
                            vaultDao.upsert(entity.copy(syncStatus = SyncStatus.CONFLICT.name))
                            newConflicts++
                            notes.add("SHA mismatch on ${entity.remotePath} — Pull to resolve conflict.")
                        } else {
                            throw IllegalStateException(
                                formatHttpError(422, "Push ${entity.remotePath}", detail)
                            )
                        }
                    }

                    else -> {
                        val detail = extractGitHubErrorDetail(putResp.errorBody()?.string())
                        throw IllegalStateException(formatHttpError(putResp.code(), "Push ${entity.remotePath}", detail))
                    }
                }
            }

            // 3) Delete remotely removed items
            for ((index, entity) in pendingDelete.withIndex()) {
                val category = VaultCategory.fromName(entity.category)
                val sha = entity.remoteSha
                if (sha.isNullOrBlank()) {
                    vaultRepository.hardDeleteLocalItem(entity.id)
                    deletedCount++
                    continue
                }
                onProgress("Deleting ${entity.remotePath} (${index + 1}/${pendingDelete.size})…")
                val delResp = api.deleteFileContent(
                    authHeader = auth,
                    owner = config.owner,
                    repo = config.repo,
                    path = entity.remotePath,
                    request = GitHubDeleteContentRequest(
                        message = "vault(${category.folderName}): delete item ${entity.id.take(8)}",
                        sha = sha,
                        branch = config.branch
                    )
                )
                if (delResp.isSuccessful || delResp.code() == 404) {
                    vaultRepository.hardDeleteLocalItem(entity.id)
                    deletedCount++
                } else if (delResp.code() == 409) {
                    vaultDao.upsert(entity.copy(syncStatus = SyncStatus.CONFLICT.name))
                    newConflicts++
                    notes.add("Delete conflict on ${entity.remotePath} — Pull first.")
                } else {
                    val detail = extractGitHubErrorDetail(delResp.errorBody()?.string())
                    throw IllegalStateException(formatHttpError(delResp.code(), "Delete ${entity.remotePath}", detail))
                }
            }

            val totalConflicts = existingConflicts + newConflicts
            val summary = buildString {
                append("Pushed $pushedCount encrypted")
                if (deletedCount > 0) append(", deleted $deletedCount remote")
                if (totalConflicts > 0) append(", $totalConflicts conflict(s)")
            }
            preferences.updateLastSync(System.currentTimeMillis(), summary)

            SyncOperationResult(
                summary = summary,
                pulledOrPushedCount = pushedCount,
                deletedCount = deletedCount,
                conflictCount = totalConflicts,
                notes = notes
            )
        }
    }

    suspend fun resolveConflict(itemId: String, keepLocal: Boolean): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val entity = vaultDao.getById(itemId)
                    ?: throw IllegalStateException("Conflict item not found.")

                if (keepLocal) {
                    vaultRepository.deleteConflictBlob(itemId)
                    vaultDao.upsert(
                        entity.copy(
                            remoteSha = entity.conflictRemoteSha ?: entity.remoteSha,
                            syncStatus = SyncStatus.PENDING_PUSH.name,
                            conflictRemotePayload = null,
                            conflictRemoteSha = null,
                            updatedAt = System.currentTimeMillis()
                        )
                    )
                } else {
                    val remotePayload = vaultRepository.readConflictPayload(entity)
                        ?: throw IllegalStateException("Remote payload missing. Pull from GitHub first.")
                    val storedMain = vaultRepository.storeEncryptedPayload(itemId, remotePayload)
                    vaultRepository.deleteConflictBlob(itemId)
                    vaultDao.upsert(
                        entity.copy(
                            encryptedPayload = storedMain,
                            remoteSha = entity.conflictRemoteSha ?: entity.remoteSha,
                            syncStatus = SyncStatus.SYNCED.name,
                            conflictRemotePayload = null,
                            conflictRemoteSha = null,
                            updatedAt = System.currentTimeMillis()
                        )
                    )
                }
            }
        }

    private suspend fun requireConfiguredRepo(): GitHubRepoConfig {
        val config = preferences.gitHubConfigFlow.first()
        if (!config.isConfigured) {
            throw IllegalStateException("Configure your GitHub repository & PAT before syncing.")
        }
        return config
    }

    private fun encodeStringToGitHubBase64(text: String): String =
        Base64.encodeToString(text.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)

    private fun decodeGitHubBase64ToString(base64: String): String {
        val cleaned = base64.replace("\n", "").replace("\r", "").trim()
        return String(Base64.decode(cleaned, Base64.DEFAULT), Charsets.UTF_8)
    }

    private fun extractGitHubErrorDetail(rawBody: String?): String? {
        if (rawBody.isNullOrBlank()) return null
        val match = Regex("\"message\"\\s*:\\s*\"([^\"]+)\"").find(rawBody)
        return match?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotEmpty() }
    }

    private fun formatHttpError(code: Int, action: String, detail: String? = null): String {
        val suffix = if (!detail.isNullOrBlank()) " ($detail)" else ""
        return when (code) {
            401 -> "$action failed (401): Invalid or expired Personal Access Token.$suffix"
            403 -> "$action failed (403): Missing 'Contents: Read and write' permission or rate limit exceeded.$suffix"
            404 -> "$action failed (404): Repository, branch, or file not found. Check owner/repo spelling and PAT access.$suffix"
            409 -> "$action failed (409): Remote branch or file SHA conflict. Pull latest changes first.$suffix"
            422 -> "$action failed (422): Invalid file payload or SHA mismatch.$suffix"
            else -> "$action failed with GitHub HTTP $code.$suffix"
        }
    }
}
