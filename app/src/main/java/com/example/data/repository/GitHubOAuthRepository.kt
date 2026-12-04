package com.example.data.repository

import android.util.Base64
import com.example.data.remote.GitHubApiService
import com.example.data.remote.GitHubClientFactory
import com.example.data.remote.GitHubCreateRepoRequest
import com.example.data.remote.GitHubOAuthService
import com.example.security.VaultMeta
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

data class DeviceCodeChallenge(
    val deviceCode: String,
    val userCode: String,
    val verificationUri: String,
    val expiresInSeconds: Int,
    val intervalSeconds: Int,
    val expiresAtMillis: Long
) {
    override fun toString(): String =
        "DeviceCodeChallenge(userCode=$userCode, verificationUri=$verificationUri, interval=${intervalSeconds}s)"
}

data class ProvisionedGitHubRepo(
    val owner: String,
    val repo: String,
    val branch: String,
    val accessToken: String,
    val isPrivate: Boolean,
    val repoCreatedNow: Boolean,
    val hasRemoteVault: Boolean,
    val remoteMetaJson: String?,
    val remoteMetaSha: String?
) {
    // Redact accessToken in logs/crash dumps
    override fun toString(): String =
        "ProvisionedGitHubRepo(owner=$owner, repo=$repo, branch=$branch, isPrivate=$isPrivate, repoCreatedNow=$repoCreatedNow, hasRemoteVault=$hasRemoteVault)"
}

class GitHubOAuthRepository(
    private val api: GitHubApiService,
    private val oauthApi: GitHubOAuthService,
    private val parseVaultMeta: (String) -> VaultMeta?,
    private val decodeBase64: (String) -> String = ::defaultDecodeGitHubBase64,
    private val delayMillis: suspend (Long) -> Unit = { delay(it) },
    private val clockMillis: () -> Long = { System.currentTimeMillis() }
) {
    companion object {
        const val DEFAULT_VAULT_REPO = "obsidian-vault-db"
        const val DEFAULT_BRANCH = "main"
        const val OAUTH_SCOPE = "repo"
        private const val DEVICE_GRANT_TYPE = "urn:ietf:params:oauth:grant-type:device_code"

        fun defaultDecodeGitHubBase64(base64: String): String {
            val cleaned = base64.replace("\n", "").replace("\r", "").trim()
            return String(Base64.decode(cleaned, Base64.DEFAULT), Charsets.UTF_8)
        }
    }

    suspend fun requestDeviceCode(clientId: String): Result<DeviceCodeChallenge> =
        withContext(Dispatchers.IO) {
            runCatching {
                val cleanClientId = clientId.trim()
                require(cleanClientId.isNotBlank()) {
                    "GitHub OAuth Client ID is not configured. Set GITHUB_OAUTH_CLIENT_ID in .env or enter it under Advanced Settings."
                }

                val resp = oauthApi.requestDeviceCode(
                    clientId = cleanClientId,
                    scope = OAUTH_SCOPE
                )
                if (!resp.isSuccessful) {
                    throw IllegalStateException(
                        "Failed to start GitHub Sign-In (HTTP ${resp.code()}). Check your OAuth App Client ID and make sure Device Flow is enabled."
                    )
                }

                val body = resp.body()
                    ?: throw IllegalStateException("Empty response from GitHub Device Flow.")

                if (!body.error.isNullOrBlank()) {
                    throw IllegalStateException(
                        formatOAuthError(body.error, body.errorDescription)
                    )
                }

                val deviceCode = body.deviceCode.orEmpty().trim()
                val userCode = body.userCode.orEmpty().trim()
                val verificationUri = body.verificationUri.orEmpty().trim()
                    .ifBlank { "https://github.com/login/device" }

                if (deviceCode.isBlank() || userCode.isBlank()) {
                    throw IllegalStateException(
                        "GitHub did not return a device verification code. Ensure 'Enable Device Flow' is checked in your GitHub OAuth App settings."
                    )
                }

                val expiresIn = body.expiresIn.coerceAtLeast(60)
                val interval = body.interval.coerceAtLeast(5)
                DeviceCodeChallenge(
                    deviceCode = deviceCode,
                    userCode = userCode,
                    verificationUri = verificationUri,
                    expiresInSeconds = expiresIn,
                    intervalSeconds = interval,
                    expiresAtMillis = clockMillis() + (expiresIn * 1000L)
                )
            }
        }

    suspend fun pollForAccessToken(
        clientId: String,
        challenge: DeviceCodeChallenge,
        onIntervalUpdated: (Int) -> Unit = {}
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            val cleanClientId = clientId.trim()
            var intervalSeconds = challenge.intervalSeconds.coerceAtLeast(5)

            while (clockMillis() < challenge.expiresAtMillis) {
                delayMillis(intervalSeconds * 1000L)
                if (clockMillis() >= challenge.expiresAtMillis) {
                    break
                }

                val resp = oauthApi.pollDeviceAccessToken(
                    clientId = cleanClientId,
                    deviceCode = challenge.deviceCode,
                    grantType = DEVICE_GRANT_TYPE
                )
                if (!resp.isSuccessful) {
                    return@withContext Result.failure(
                        IllegalStateException("GitHub authorization polling failed (HTTP ${resp.code()}).")
                    )
                }

                val body = resp.body()
                    ?: return@withContext Result.failure(
                        IllegalStateException("Empty authorization response from GitHub.")
                    )

                val token = body.accessToken.orEmpty().trim()
                if (token.isNotBlank()) {
                    return@withContext Result.success(token)
                }

                when (body.error) {
                    "authorization_pending" -> continue
                    "slow_down" -> {
                        val serverInterval = body.interval ?: 0
                        intervalSeconds = maxOf(intervalSeconds + 5, serverInterval)
                        onIntervalUpdated(intervalSeconds)
                        continue
                    }

                    "expired_token" -> return@withContext Result.failure(
                        IllegalStateException("Verification code expired. Start GitHub Sign-In again.")
                    )

                    "access_denied" -> return@withContext Result.failure(
                        IllegalStateException("GitHub Sign-In was cancelled.")
                    )

                    else -> return@withContext Result.failure(
                        IllegalStateException(formatOAuthError(body.error, body.errorDescription))
                    )
                }
            }

            Result.failure(
                IllegalStateException("Verification code expired before authorization completed. Please try again.")
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun provisionAutoVaultRepository(
        accessToken: String,
        repoName: String = DEFAULT_VAULT_REPO
    ): Result<ProvisionedGitHubRepo> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanToken = accessToken.trim()
            val cleanRepoName = repoName.trim().ifBlank { DEFAULT_VAULT_REPO }
            val auth = GitHubClientFactory.bearerHeader(cleanToken)

            // 1) Resolve authenticated GitHub username automatically
            val userResp = api.getAuthenticatedUser(auth)
            if (!userResp.isSuccessful) {
                throw IllegalStateException(
                    "Unable to fetch GitHub profile (HTTP ${userResp.code()}). Please sign in again."
                )
            }
            val owner = userResp.body()?.login.orEmpty().trim()
            if (owner.isBlank()) {
                throw IllegalStateException("GitHub API returned an empty username.")
            }

            // 2) Check existing vault repository or auto-create a private one
            var repoCreatedNow = false
            val existingResp = api.getRepository(auth, owner, cleanRepoName)
            val repoBody = when {
                existingResp.isSuccessful -> {
                    existingResp.body()
                        ?: throw IllegalStateException("Empty repository metadata from GitHub.")
                }

                existingResp.code() == 404 -> {
                    val createResp = api.createUserRepository(
                        authHeader = auth,
                        request = GitHubCreateRepoRequest(
                            name = cleanRepoName,
                            private = true,
                            autoInit = true
                        )
                    )
                    when {
                        createResp.isSuccessful -> {
                            repoCreatedNow = true
                            createResp.body()
                                ?: throw IllegalStateException("Repository created, but GitHub returned empty details.")
                        }

                        createResp.code() == 422 -> {
                            // Race condition / repo already exists — re-fetch once
                            val retryResp = api.getRepository(auth, owner, cleanRepoName)
                            if (retryResp.isSuccessful && retryResp.body() != null) {
                                retryResp.body()!!
                            } else {
                                throw IllegalStateException(
                                    "Could not create or access '$owner/$cleanRepoName' (HTTP 422)."
                                )
                            }
                        }

                        createResp.code() == 403 -> {
                            throw IllegalStateException(
                                "Permission denied creating private repository '$cleanRepoName'. Ensure the OAuth app requests 'repo' scope."
                            )
                        }

                        else -> {
                            throw IllegalStateException(
                                "Failed to create private repository '$cleanRepoName' (HTTP ${createResp.code()})."
                            )
                        }
                    }
                }

                existingResp.code() == 401 -> {
                    throw IllegalStateException("GitHub token rejected (401). Please sign in again.")
                }

                existingResp.code() == 403 -> {
                    throw IllegalStateException("Access denied checking '$owner/$cleanRepoName' (403).")
                }

                else -> {
                    throw IllegalStateException(
                        "Failed to inspect repository '$owner/$cleanRepoName' (HTTP ${existingResp.code()})."
                    )
                }
            }

            val branch = repoBody.defaultBranch.ifBlank { DEFAULT_BRANCH }

            // 3) Check whether vault_meta.json already exists in the repository
            var hasRemoteVault = false
            var remoteMetaJson: String? = null
            var remoteMetaSha: String? = null

            if (!repoCreatedNow) {
                val metaResp = api.getFileContent(
                    authHeader = auth,
                    owner = owner,
                    repo = cleanRepoName,
                    path = GitHubSyncRepository.VAULT_META_PATH,
                    ref = branch
                )
                when {
                    metaResp.isSuccessful -> {
                        val contentBody = metaResp.body()
                        val decoded = decodeBase64(contentBody?.content.orEmpty())
                        if (parseVaultMeta(decoded) != null) {
                            hasRemoteVault = true
                            remoteMetaJson = decoded
                            remoteMetaSha = contentBody?.sha
                        }
                    }

                    metaResp.code() == 404 || metaResp.code() == 409 -> {
                        // Repo exists but does not contain vault_meta.json yet (or is empty)
                        hasRemoteVault = false
                    }

                    else -> {
                        throw IllegalStateException(
                            "Failed to inspect vault metadata in '$owner/$cleanRepoName' (HTTP ${metaResp.code()})."
                        )
                    }
                }
            }

            ProvisionedGitHubRepo(
                owner = owner,
                repo = cleanRepoName,
                branch = branch,
                accessToken = cleanToken,
                isPrivate = repoBody.private,
                repoCreatedNow = repoCreatedNow,
                hasRemoteVault = hasRemoteVault,
                remoteMetaJson = remoteMetaJson,
                remoteMetaSha = remoteMetaSha
            )
        }
    }

    private fun formatOAuthError(error: String?, description: String?): String {
        val cleanDesc = description?.trim().orEmpty()
        return when (error) {
            "device_flow_disabled" ->
                "Device Flow is disabled on this GitHub OAuth App. Enable 'Device Flow' in GitHub Developer Settings."

            "incorrect_client_credentials" ->
                "Invalid GitHub OAuth Client ID. Verify GITHUB_OAUTH_CLIENT_ID in .env or Advanced Settings."

            "unsupported_grant_type" ->
                "GitHub OAuth Device Flow grant type was rejected by server."

            else -> if (cleanDesc.isNotBlank()) cleanDesc
            else "GitHub OAuth error: ${error ?: "unknown"}"
        }
    }
}
