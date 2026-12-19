package dev.webshell.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.webshell.webengine.WebShellError

@Composable
fun ErrorStateView(
    error: WebShellError,
    showDiagnosticsButton: Boolean,
    onRetry: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            val (icon, tint, title, message, primaryLabel) = when (error) {
                is WebShellError.Offline -> Quintuple(
                    Icons.Rounded.CloudOff,
                    MaterialTheme.colorScheme.onSurfaceVariant,
                    "Unable to connect",
                    "${error.description}\nCheck your connection, VPN, or server status.",
                    "Retry"
                )
                WebShellError.RendererGone -> Quintuple(
                    Icons.Rounded.Refresh,
                    MaterialTheme.colorScheme.primary,
                    "Page needs a reload",
                    "The web engine restarted to keep the app stable. Your session cookies are preserved.",
                    "Reload Page"
                )
                is WebShellError.TlsBlocked -> Quintuple(
                    Icons.Rounded.Security,
                    MaterialTheme.colorScheme.error,
                    "Secure connection blocked",
                    "${error.host}: ${error.detail}\nUnsafe TLS bypass is disabled.",
                    "Retry"
                )
            }

            Icon(
                imageVector = icon,
                contentDescription = title,
                tint = tint,
                modifier = Modifier.size(56.dp)
            )
            Spacer(Modifier.height(16.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(max = 360.dp)
            )
            Spacer(Modifier.height(24.dp))
            Button(
                onClick = onRetry,
                modifier = Modifier.widthIn(max = 260.dp).fillMaxWidth()
            ) {
                Text(primaryLabel)
            }
            if (showDiagnosticsButton) {
                Spacer(Modifier.height(8.dp))
                if (error is WebShellError.TlsBlocked) {
                    OutlinedButton(
                        onClick = onOpenSettings,
                        modifier = Modifier.widthIn(max = 260.dp).fillMaxWidth()
                    ) {
                        Text("Connection Settings")
                    }
                } else {
                    TextButton(onClick = onOpenSettings) {
                        Text("Connection Diagnostics")
                    }
                }
            }
        }
    }
}

private data class Quintuple<A, B, C, D, E>(
    val first: A,
    val second: B,
    val third: C,
    val fourth: D,
    val fifth: E
)
