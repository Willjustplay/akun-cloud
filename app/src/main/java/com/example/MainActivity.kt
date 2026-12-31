package com.example

import android.graphics.Color
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.local.VaultDatabase
import com.example.data.remote.GitHubClientFactory
import com.example.data.repository.GitHubOAuthRepository
import com.example.data.repository.GitHubSyncRepository
import com.example.data.repository.VaultRepository
import com.example.security.BiometricHelper
import com.example.security.KeystoreVaultManager
import com.example.security.VaultPreferences
import com.example.ui.ObsidianVaultApp
import com.example.ui.components.ObsidianCard
import com.example.ui.theme.ObsidianVaultTheme
import com.example.viewmodel.GeneratorViewModel
import com.example.viewmodel.SyncViewModel
import com.example.viewmodel.VaultViewModel

class MainActivity : FragmentActivity() {

    private var vaultViewModel: VaultViewModel? = null
    private var syncViewModel: SyncViewModel? = null
    private var generatorViewModel: GeneratorViewModel? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )

        val initError = runCatching {
            val database = VaultDatabase.getInstance(applicationContext)
            val blobStore = com.example.data.local.EncryptedBlobStore(applicationContext)
            val keystoreManager = KeystoreVaultManager()
            val preferences = VaultPreferences(applicationContext, keystoreManager)
            val vaultRepository = VaultRepository(database.vaultDao(), preferences, keystoreManager, blobStore)
            val gitHubApi = GitHubClientFactory.createApi()
            val gitHubOAuthApi = GitHubClientFactory.createOAuthApi()
            val syncRepository = GitHubSyncRepository(gitHubApi, vaultRepository)
            val oauthRepository = GitHubOAuthRepository(
                api = gitHubApi,
                oauthApi = gitHubOAuthApi,
                parseVaultMeta = vaultRepository::parseVaultMeta
            )

            val factory = object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T = when {
                    modelClass.isAssignableFrom(VaultViewModel::class.java) ->
                        VaultViewModel(vaultRepository, syncRepository, oauthRepository) as T
                    modelClass.isAssignableFrom(SyncViewModel::class.java) ->
                        SyncViewModel(vaultRepository, syncRepository, oauthRepository) as T
                    modelClass.isAssignableFrom(GeneratorViewModel::class.java) ->
                        GeneratorViewModel() as T
                    else -> throw IllegalArgumentException("Unknown ViewModel: ${modelClass.name}")
                }
            }

            vaultViewModel = ViewModelProvider(this, factory)[VaultViewModel::class.java]
            syncViewModel = ViewModelProvider(this, factory)[SyncViewModel::class.java]
            generatorViewModel = ViewModelProvider(this, factory)[GeneratorViewModel::class.java]
        }.exceptionOrNull()

        setContent {
            ObsidianVaultTheme {
                val vmVault = vaultViewModel
                val vmSync = syncViewModel
                val vmGen = generatorViewModel

                if (initError != null || vmVault == null || vmSync == null || vmGen == null) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.background)
                            .safeDrawingPadding()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        ObsidianCard(modifier = Modifier.fillMaxWidth()) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = "Vault Initialization Error",
                                    style = MaterialTheme.typography.headlineSmall,
                                    color = MaterialTheme.colorScheme.error
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = initError?.localizedMessage
                                        ?: "Unable to initialize local vault components.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                    return@ObsidianVaultTheme
                }

                val vaultState by vmVault.uiState.collectAsStateWithLifecycle()
                val biometricAvailability = remember { BiometricHelper.checkAvailability(this) }

                // Apply FLAG_SECURE dynamically according to Security Settings (off by default for emulator preview)
                LaunchedEffect(vaultState.securitySettings.flagSecureEnabled) {
                    if (vaultState.securitySettings.flagSecureEnabled) {
                        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                    } else {
                        window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                    }
                }

                ObsidianVaultApp(
                    vaultViewModel = vmVault,
                    syncViewModel = vmSync,
                    generatorViewModel = vmGen,
                    biometricAvailability = biometricAvailability,
                    onRequestBiometricUnlock = {
                        BiometricHelper.authenticate(
                            activity = this,
                            title = "Unlock ObsidianVault",
                            subtitle = "Authenticate to unwrap your AES-256 vault key",
                            negativeButtonText = "Use Master Password",
                            onSuccess = { vmVault.unlockAfterBiometricSuccess() },
                            onError = { err -> vmVault.notifyMessage(err) }
                        )
                    },
                    onRequestEnableBiometrics = {
                        BiometricHelper.authenticate(
                            activity = this,
                            title = "Enable Biometric Unlock",
                            subtitle = "Verify your identity to seal the AES-256 key in Android Keystore",
                            negativeButtonText = "Cancel",
                            onSuccess = { vmVault.onBiometricToggleEnabledAfterAuth() },
                            onError = { err -> vmVault.notifyMessage(err) }
                        )
                    }
                )
            }
        }
    }

    override fun onStop() {
        super.onStop()
        vaultViewModel?.onAppBackgrounded()
    }

    override fun onResume() {
        super.onResume()
        vaultViewModel?.onAppResumed()
    }
}
