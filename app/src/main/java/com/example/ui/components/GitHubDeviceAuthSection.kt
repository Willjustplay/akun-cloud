package com.example.ui.components

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.SyncCyan
import com.example.ui.theme.VaultEmerald
import com.example.viewmodel.GitHubDeviceAuthUiState
import kotlinx.coroutines.delay
import java.util.Locale

fun openExternalBrowser(context: Context, url: String): Boolean {
    return runCatching {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        true
    }.getOrDefault(false)
}

@Composable
fun GitHubDeviceBusyPanel(
    title: String,
    subtitle: String,
    onCancel: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(34.dp),
            strokeWidth = 3.dp,
            color = SyncCyan
        )
        Spacer(modifier = Modifier.height(14.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        if (onCancel != null) {
            Spacer(modifier = Modifier.height(14.dp))
            OutlinedButton(
                onClick = onCancel,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.testTag("oauth_cancel_button")
            ) {
                Text("Cancel")
            }
        }
    }
}

@Composable
fun GitHubDeviceWaitingPanel(
    state: GitHubDeviceAuthUiState.WaitingForUser,
    onCancel: () -> Unit,
    onNotice: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var copied by remember(state.userCode) { mutableStateOf(false) }
    var remainingSeconds by remember(state.expiresAtMillis) {
        mutableLongStateOf(((state.expiresAtMillis - System.currentTimeMillis()) / 1000L).coerceAtLeast(0L))
    }

    // Auto-copy one-time code to clipboard so user can paste immediately on github.com/login/device
    LaunchedEffect(state.userCode) {
        runCatching {
            copyToClipboard(context, "GitHub Verification Code", state.userCode, isSensitive = false)
            copied = true
        }
    }

    LaunchedEffect(state.expiresAtMillis) {
        while (true) {
            val left = ((state.expiresAtMillis - System.currentTimeMillis()) / 1000L).coerceAtLeast(0L)
            remainingSeconds = left
            if (left <= 0L) break
            delay(1_000L)
        }
    }

    val mins = remainingSeconds / 60L
    val secs = remainingSeconds % 60L
    val formattedCountdown = String.format(Locale.US, "%02d:%02d", mins, secs)

    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "Authorize with GitHub",
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "Sign in using your GitHub username & password on the official GitHub page, then paste this one-time code:",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(14.dp))

        // Large one-time verification code box
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.background,
            border = BorderStroke(1.5.dp, SyncCyan.copy(alpha = 0.65f)),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("oauth_user_code_box")
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Spacer(modifier = Modifier.width(36.dp))
                Text(
                    text = state.userCode,
                    style = MaterialTheme.typography.headlineMedium,
                    fontFamily = JetBrainsMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 3.sp,
                    color = SyncCyan,
                    modifier = Modifier.testTag("oauth_user_code_text")
                )
                IconButton(
                    onClick = {
                        copyToClipboard(context, "GitHub Verification Code", state.userCode, isSensitive = false)
                        copied = true
                        onNotice?.invoke("Verification code copied.")
                    },
                    modifier = Modifier.testTag("oauth_copy_code_button")
                ) {
                    Icon(
                        imageVector = if (copied) Icons.Filled.Check else Icons.Filled.ContentCopy,
                        contentDescription = "Copy verification code",
                        tint = if (copied) VaultEmerald else SyncCyan
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = if (copied) "Code copied to clipboard · ${state.verificationUri}" else state.verificationUri,
            style = MaterialTheme.typography.labelSmall,
            color = if (copied) VaultEmerald else MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )

        Spacer(modifier = Modifier.height(14.dp))
        Button(
            onClick = {
                copyToClipboard(context, "GitHub Verification Code", state.userCode, isSensitive = false)
                copied = true
                val opened = openExternalBrowser(context, state.verificationUri)
                if (!opened) {
                    onNotice?.invoke("Open ${state.verificationUri} in your browser and enter ${state.userCode}.")
                }
            },
            colors = ButtonDefaults.buttonColors(
                containerColor = SyncCyan,
                contentColor = MaterialTheme.colorScheme.background
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .testTag("oauth_open_github_button"),
            shape = RoundedCornerShape(14.dp)
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                contentDescription = null,
                modifier = Modifier.size(19.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "Copy Code & Open GitHub",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold
            )
        }

        Spacer(modifier = Modifier.height(12.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(15.dp),
                strokeWidth = 2.dp,
                color = VaultEmerald
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = "Waiting for authorization… ($formattedCountdown left)",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Spacer(modifier = Modifier.height(10.dp))
        OutlinedButton(
            onClick = onCancel,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(46.dp)
                .testTag("oauth_cancel_button")
        ) {
            Text("Cancel")
        }
    }
}
