package dev.webshell.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import dev.webshell.config.MtlsConfig
import dev.webshell.config.MtlsSource
import java.text.DateFormat
import java.util.Date

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MtlsCertSheet(
    host: String?,
    mtlsConfig: MtlsConfig,
    currentSource: MtlsSource,
    pendingArchiveName: String?,
    importError: String?,
    onChooseKeyChain: () -> Unit,
    onPickPkcs12File: () -> Unit,
    onUnlockPkcs12: (password: String) -> Unit,
    onRevoke: () -> Unit,
    onDismiss: () -> Unit
) {
    var password by remember(pendingArchiveName) { mutableStateOf("") }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    Icons.Rounded.Shield,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(28.dp)
                )
                Column {
                    Text("Client Certificate (mTLS)", style = MaterialTheme.typography.titleMedium)
                    if (!host.isNullOrBlank()) {
                        Text(
                            "Requested by $host",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            if (pendingArchiveName != null) {
                Text(
                    "Unlock $pendingArchiveName",
                    style = MaterialTheme.typography.labelLarge
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("Certificate Password") },
                    visualTransformation = PasswordVisualTransformation(),
                    isError = importError != null,
                    supportingText = importError?.let { { Text(it) } },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    onClick = { onUnlockPkcs12(password) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Unlock & Encrypt in Keystore")
                }
                TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                    Text("Cancel")
                }
            } else {
                if (currentSource !is MtlsSource.None) {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text("Active Identity", style = MaterialTheme.typography.labelLarge)
                            when (currentSource) {
                                is MtlsSource.KeyChain -> {
                                    Text("System KeyChain Alias: ${currentSource.alias}", style = MaterialTheme.typography.bodySmall)
                                }
                                is MtlsSource.Pkcs12 -> {
                                    Text(currentSource.displayName, style = MaterialTheme.typography.bodySmall)
                                    currentSource.commonName?.let { Text("CN: $it", style = MaterialTheme.typography.bodySmall) }
                                    currentSource.issuer?.let { Text("Issuer: $it", style = MaterialTheme.typography.bodySmall) }
                                    currentSource.expiresAtEpochMs?.let { exp ->
                                        val formatted = DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(exp))
                                        Text("Expires: $formatted", style = MaterialTheme.typography.bodySmall)
                                    }
                                    currentSource.keyAlgorithm?.let { Text("Algorithm: $it", style = MaterialTheme.typography.bodySmall) }
                                }
                                MtlsSource.None -> Unit
                            }
                            Spacer(Modifier.height(4.dp))
                            TextButton(onClick = onRevoke) {
                                Text("Revoke / Clear", color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }

                if (mtlsConfig.allowKeyChain) {
                    Button(
                        onClick = onChooseKeyChain,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Choose from System KeyChain")
                    }
                }
                if (mtlsConfig.allowPkcs12Import) {
                    OutlinedButton(
                        onClick = onPickPkcs12File,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Import .p12 / .pfx Archive")
                    }
                }
                Text(
                    "Imported archives are encrypted with Google Tink AES-256-GCM backed by Android Keystore.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
