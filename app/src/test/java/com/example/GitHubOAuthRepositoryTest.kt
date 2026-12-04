package com.example

import com.example.data.remote.GitHubApiService
import com.example.data.remote.GitHubBlobResponse
import com.example.data.remote.GitHubBranchResponse
import com.example.data.remote.GitHubClientFactory
import com.example.data.remote.GitHubContentResponse
import com.example.data.remote.GitHubCreateRepoRequest
import com.example.data.remote.GitHubDeleteContentRequest
import com.example.data.remote.GitHubDeviceCodeResponse
import com.example.data.remote.GitHubOAuthService
import com.example.data.remote.GitHubOAuthTokenResponse
import com.example.data.remote.GitHubPutContentRequest
import com.example.data.remote.GitHubPutContentResponse
import com.example.data.remote.GitHubRecursiveTreeResponse
import com.example.data.remote.GitHubRepoResponse
import com.example.data.remote.GitHubUserResponse
import com.example.data.repository.GitHubOAuthRepository
import com.example.security.VaultMeta
import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Response
import java.util.Base64

class GitHubOAuthRepositoryTest {

    private val moshi = GitHubClientFactory.moshi
    private val metaAdapter = moshi.adapter(VaultMeta::class.java)

    @Test
    fun `oauth and auto-repo moshi ksp adapters load cleanly`() {
        val userAdapter = moshi.adapter(GitHubUserResponse::class.java)
        val createRepoAdapter = moshi.adapter(GitHubCreateRepoRequest::class.java)
        val deviceCodeAdapter = moshi.adapter(GitHubDeviceCodeResponse::class.java)
        val tokenAdapter = moshi.adapter(GitHubOAuthTokenResponse::class.java)

        assertNotNull(userAdapter)
        assertNotNull(createRepoAdapter)
        assertNotNull(deviceCodeAdapter)
        assertNotNull(tokenAdapter)

        val deviceJson = """
            {"device_code":"dev_123","user_code":"WDJB-MJHT","verification_uri":"https://github.com/login/device","expires_in":900,"interval":5}
        """.trimIndent()
        val parsed = deviceCodeAdapter.fromJson(deviceJson)
        assertEquals("dev_123", parsed?.deviceCode)
        assertEquals("WDJB-MJHT", parsed?.userCode)
        assertEquals(5, parsed?.interval)

        val createJson = createRepoAdapter.toJson(GitHubCreateRepoRequest(name = "obsidian-vault-db"))
        assertTrue(createJson.contains("\"private\":true"))
        assertTrue(createJson.contains("\"auto_init\":true"))
    }

    @Test
    fun `requestDeviceCode rejects blank client id and parses valid response`() = runTest {
        val fakeOAuth = FakeGitHubOAuthService(
            deviceCodeResponse = Response.success(
                GitHubDeviceCodeResponse(
                    deviceCode = "dc_abc",
                    userCode = "ABCD-1234",
                    verificationUri = "https://github.com/login/device",
                    expiresIn = 900,
                    interval = 5
                )
            )
        )
        val repo = GitHubOAuthRepository(
            api = FakeGitHubApiService(),
            oauthApi = fakeOAuth,
            parseVaultMeta = { metaAdapter.fromJson(it) },
            decodeBase64 = ::jvmDecodeBase64,
            delayMillis = {},
            clockMillis = { 10_000L }
        )

        val blankErr = repo.requestDeviceCode("   ")
        assertTrue(blankErr.isFailure)
        assertTrue(blankErr.exceptionOrNull()?.message.orEmpty().contains("Client ID"))

        val ok = repo.requestDeviceCode("Ov23liTestClientId")
        assertTrue(ok.isSuccess)
        val challenge = ok.getOrThrow()
        assertEquals("ABCD-1234", challenge.userCode)
        assertEquals("https://github.com/login/device", challenge.verificationUri)
        assertEquals(910_000L, challenge.expiresAtMillis)
    }

    @Test
    fun `pollForAccessToken handles pending and slow_down before succeeding`() = runTest {
        var now = 1_000L
        val delays = mutableListOf<Long>()
        val updatedIntervals = mutableListOf<Int>()

        val fakeOAuth = FakeGitHubOAuthService(
            deviceCodeResponse = Response.success(
                GitHubDeviceCodeResponse(
                    deviceCode = "dc_xyz",
                    userCode = "EFGH-5678",
                    verificationUri = "https://github.com/login/device",
                    expiresIn = 600,
                    interval = 5
                )
            ),
            pollResponses = ArrayDeque(
                listOf(
                    Response.success(GitHubOAuthTokenResponse(error = "authorization_pending")),
                    Response.success(GitHubOAuthTokenResponse(error = "slow_down", interval = 10)),
                    Response.success(GitHubOAuthTokenResponse(accessToken = "gho_real_token_123", tokenType = "bearer", scope = "repo"))
                )
            )
        )

        val repo = GitHubOAuthRepository(
            api = FakeGitHubApiService(),
            oauthApi = fakeOAuth,
            parseVaultMeta = { metaAdapter.fromJson(it) },
            decodeBase64 = ::jvmDecodeBase64,
            delayMillis = { ms ->
                delays.add(ms)
                now += ms
            },
            clockMillis = { now }
        )

        val challenge = repo.requestDeviceCode("Ov23liTest").getOrThrow()
        val tokenResult = repo.pollForAccessToken("Ov23liTest", challenge) { updatedIntervals.add(it) }

        assertTrue(tokenResult.isSuccess)
        assertEquals("gho_real_token_123", tokenResult.getOrThrow())
        assertEquals(listOf(5_000L, 5_000L, 10_000L), delays)
        assertEquals(listOf(10), updatedIntervals)
    }

    @Test
    fun `provisionAutoVaultRepository auto-creates private repo on 404`() = runTest {
        val fakeApi = FakeGitHubApiService(
            userResponse = Response.success(GitHubUserResponse(id = 42, login = "willjustplay")),
            getRepoResponse = Response.error(404, """{"message":"Not Found"}""".toResponseBody("application/json".toMediaType())),
            createRepoResponse = Response.success(
                201,
                GitHubRepoResponse(
                    id = 99,
                    name = GitHubOAuthRepository.DEFAULT_VAULT_REPO,
                    fullName = "willjustplay/${GitHubOAuthRepository.DEFAULT_VAULT_REPO}",
                    private = true,
                    defaultBranch = "main"
                )
            )
        )

        val repo = GitHubOAuthRepository(
            api = fakeApi,
            oauthApi = FakeGitHubOAuthService(),
            parseVaultMeta = { metaAdapter.fromJson(it) },
            decodeBase64 = ::jvmDecodeBase64
        )

        val result = repo.provisionAutoVaultRepository("gho_secret_token")
        assertTrue(result.isSuccess)
        val provisioned = result.getOrThrow()
        assertEquals("willjustplay", provisioned.owner)
        assertEquals(GitHubOAuthRepository.DEFAULT_VAULT_REPO, provisioned.repo)
        assertEquals("main", provisioned.branch)
        assertTrue(provisioned.isPrivate)
        assertTrue(provisioned.repoCreatedNow)
        assertFalse(provisioned.hasRemoteVault)
        assertEquals(true, fakeApi.lastCreateRepoRequest?.private)
        assertEquals(true, fakeApi.lastCreateRepoRequest?.autoInit)
        assertFalse("toString() must redact access token", provisioned.toString().contains("gho_secret_token"))
    }

    @Test
    fun `provisionAutoVaultRepository detects existing remote vault_meta json`() = runTest {
        val sampleMeta = VaultMeta(
            version = 1,
            kdfAlgorithm = "PBKDF2WithHmacSHA256",
            kdfIterations = 10_000,
            saltBase64 = Base64.getEncoder().encodeToString(ByteArray(32) { 1 }),
            verificationCanary = com.example.security.EncryptedEnvelope(
                v = 1,
                alg = "AES-256-GCM",
                iv = "AAAAAAAAAAAA",
                ct = "BBBBBBBBBBBB"
            )
        )
        val metaJson = metaAdapter.toJson(sampleMeta)
        val encodedMeta = Base64.getEncoder().encodeToString(metaJson.toByteArray(Charsets.UTF_8))

        val fakeApi = FakeGitHubApiService(
            userResponse = Response.success(GitHubUserResponse(id = 42, login = "willjustplay")),
            getRepoResponse = Response.success(
                GitHubRepoResponse(
                    id = 99,
                    name = GitHubOAuthRepository.DEFAULT_VAULT_REPO,
                    fullName = "willjustplay/${GitHubOAuthRepository.DEFAULT_VAULT_REPO}",
                    private = true,
                    defaultBranch = "main"
                )
            ),
            getFileResponse = Response.success(
                GitHubContentResponse(
                    name = "vault_meta.json",
                    path = "vault_meta.json",
                    sha = "sha_meta_123",
                    content = encodedMeta,
                    encoding = "base64"
                )
            )
        )

        val repo = GitHubOAuthRepository(
            api = fakeApi,
            oauthApi = FakeGitHubOAuthService(),
            parseVaultMeta = { metaAdapter.fromJson(it) },
            decodeBase64 = ::jvmDecodeBase64
        )

        val result = repo.provisionAutoVaultRepository("gho_secret_token")
        assertTrue(result.isSuccess)
        val provisioned = result.getOrThrow()
        assertFalse(provisioned.repoCreatedNow)
        assertTrue(provisioned.hasRemoteVault)
        assertEquals("sha_meta_123", provisioned.remoteMetaSha)
        assertEquals(metaJson, provisioned.remoteMetaJson)
    }

    @Test
    fun `requestDeviceCode surfaces clear message when device flow is disabled`() = runTest {
        val fakeOAuth = FakeGitHubOAuthService(
            deviceCodeResponse = Response.success(
                GitHubDeviceCodeResponse(
                    error = "device_flow_disabled",
                    errorDescription = "Device flow is not enabled"
                )
            )
        )
        val repo = GitHubOAuthRepository(
            api = FakeGitHubApiService(),
            oauthApi = fakeOAuth,
            parseVaultMeta = { metaAdapter.fromJson(it) },
            decodeBase64 = ::jvmDecodeBase64
        )

        val result = repo.requestDeviceCode("Ov23liDisabled")
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("Device Flow is disabled"))
    }

    @Test
    fun `pollForAccessToken stops cleanly on access_denied and expired_token`() = runTest {
        val deniedOAuth = FakeGitHubOAuthService(
            deviceCodeResponse = Response.success(
                GitHubDeviceCodeResponse(
                    deviceCode = "dc_1",
                    userCode = "1111-2222",
                    verificationUri = "https://github.com/login/device",
                    expiresIn = 600,
                    interval = 5
                )
            ),
            pollResponses = ArrayDeque(
                listOf(Response.success(GitHubOAuthTokenResponse(error = "access_denied")))
            )
        )
        val repo = GitHubOAuthRepository(
            api = FakeGitHubApiService(),
            oauthApi = deniedOAuth,
            parseVaultMeta = { metaAdapter.fromJson(it) },
            decodeBase64 = ::jvmDecodeBase64,
            delayMillis = {},
            clockMillis = { 1_000L }
        )

        val challenge = repo.requestDeviceCode("Ov23liTest").getOrThrow()
        val denied = repo.pollForAccessToken("Ov23liTest", challenge)
        assertTrue(denied.isFailure)
        assertTrue(denied.exceptionOrNull()?.message.orEmpty().contains("cancelled", ignoreCase = true))

        val expired = repo.pollForAccessToken("Ov23liTest", challenge)
        assertTrue(expired.isFailure)
        assertTrue(expired.exceptionOrNull()?.message.orEmpty().contains("expired", ignoreCase = true))
    }

    private fun jvmDecodeBase64(input: String): String {
        val cleaned = input.replace("\n", "").replace("\r", "").trim()
        return String(Base64.getDecoder().decode(cleaned), Charsets.UTF_8)
    }

    private class FakeGitHubOAuthService(
        private val deviceCodeResponse: Response<GitHubDeviceCodeResponse> = Response.success(GitHubDeviceCodeResponse()),
        private val pollResponses: ArrayDeque<Response<GitHubOAuthTokenResponse>> = ArrayDeque()
    ) : GitHubOAuthService {
        override suspend fun requestDeviceCode(clientId: String, scope: String): Response<GitHubDeviceCodeResponse> =
            deviceCodeResponse

        override suspend fun pollDeviceAccessToken(
            clientId: String,
            deviceCode: String,
            grantType: String
        ): Response<GitHubOAuthTokenResponse> =
            pollResponses.removeFirstOrNull()
                ?: Response.success(GitHubOAuthTokenResponse(error = "expired_token"))
    }

    private class FakeGitHubApiService(
        private val userResponse: Response<GitHubUserResponse> = Response.success(GitHubUserResponse(login = "tester")),
        private val getRepoResponse: Response<GitHubRepoResponse> = Response.success(GitHubRepoResponse()),
        private val createRepoResponse: Response<GitHubRepoResponse> = Response.success(GitHubRepoResponse()),
        private val getFileResponse: Response<GitHubContentResponse> = Response.error(
            404,
            """{"message":"Not Found"}""".toResponseBody("application/json".toMediaType())
        )
    ) : GitHubApiService {
        var lastCreateRepoRequest: GitHubCreateRepoRequest? = null

        override suspend fun getAuthenticatedUser(authHeader: String): Response<GitHubUserResponse> = userResponse

        override suspend fun createUserRepository(
            authHeader: String,
            request: GitHubCreateRepoRequest
        ): Response<GitHubRepoResponse> {
            lastCreateRepoRequest = request
            return createRepoResponse
        }

        override suspend fun getRepository(authHeader: String, owner: String, repo: String): Response<GitHubRepoResponse> =
            getRepoResponse

        override suspend fun getBranch(authHeader: String, owner: String, repo: String, branch: String): Response<GitHubBranchResponse> =
            throw UnsupportedOperationException()

        override suspend fun getRecursiveTree(
            authHeader: String,
            owner: String,
            repo: String,
            treeSha: String,
            recursive: Int
        ): Response<GitHubRecursiveTreeResponse> = throw UnsupportedOperationException()

        override suspend fun getFileContent(
            authHeader: String,
            owner: String,
            repo: String,
            path: String,
            ref: String
        ): Response<GitHubContentResponse> = getFileResponse

        override suspend fun getGitBlob(authHeader: String, owner: String, repo: String, blobSha: String): Response<GitHubBlobResponse> =
            throw UnsupportedOperationException()

        override suspend fun putFileContent(
            authHeader: String,
            owner: String,
            repo: String,
            path: String,
            request: GitHubPutContentRequest
        ): Response<GitHubPutContentResponse> = throw UnsupportedOperationException()

        override suspend fun deleteFileContent(
            authHeader: String,
            owner: String,
            repo: String,
            path: String,
            request: GitHubDeleteContentRequest
        ): Response<Unit> = throw UnsupportedOperationException()
    }
}
