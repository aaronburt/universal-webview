package dev.webshell.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import dev.webshell.R
import dev.webshell.config.AppConfig
import dev.webshell.config.FeaturePolicy
import dev.webshell.config.InstanceProfile
import dev.webshell.config.MtlsSource

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsSheet(
    config: AppConfig,
    instances: List<InstanceProfile>,
    activeInstance: InstanceProfile?,
    biometricEnabled: Boolean,
    onSelectInstance: (String) -> Unit,
    onEditInstance: (InstanceProfile) -> Unit,
    onAddInstance: () -> Unit,
    onDeleteInstance: (String) -> Unit,
    onConfigureMtls: () -> Unit,
    onImportCustomCa: () -> Unit,
    onToggleBiometric: (Boolean) -> Unit,
    onRunDiagnostics: () -> Unit,
    onClearCache: () -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp)
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Baked Brand Identity Card
            Card(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.size(44.dp)
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_launcher_foreground),
                            contentDescription = config.identity.appName,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(6.dp)
                        )
                    }
                    Column {
                        Text(config.identity.appName, style = MaterialTheme.typography.titleMedium)
                        Text(
                            "v${config.identity.versionName} (${config.identity.versionCode}) · ${config.distribution.profile}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Endpoint & Multi-Instance Switcher
            when (config.endpoint.policy) {
                FeaturePolicy.DISABLED, FeaturePolicy.LOCKED_HIDDEN -> {
                    if (config.endpoint.policy == FeaturePolicy.LOCKED_HIDDEN) {
                        InfoCard(
                            title = "Managed Configuration",
                            body = "Connection settings are baked into this build by the developer.",
                            locked = true
                        )
                    }
                }
                FeaturePolicy.READ_ONLY -> {
                    InfoCard(
                        title = "Instance URL (Read-Only)",
                        body = activeInstance?.baseUrl ?: config.endpoint.defaultUrl,
                        locked = true,
                        monospace = true
                    )
                }
                FeaturePolicy.USER_EDITABLE -> {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Instances", style = MaterialTheme.typography.titleSmall)
                                if (config.endpoint.multiInstancePolicy == FeaturePolicy.USER_EDITABLE) {
                                    TextButton(onClick = onAddInstance) {
                                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.size(4.dp))
                                        Text("Add")
                                    }
                                }
                            }
                            instances.forEach { inst ->
                                val isActive = inst.id == activeInstance?.id
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    IconButton(onClick = { onSelectInstance(inst.id) }) {
                                        Icon(
                                            Icons.Rounded.Check,
                                            contentDescription = "Select",
                                            tint = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                                        )
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(inst.label, style = MaterialTheme.typography.bodyMedium)
                                        Text(
                                            inst.baseUrl,
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    IconButton(onClick = { onEditInstance(inst) }) {
                                        Icon(Icons.Rounded.Edit, contentDescription = "Edit")
                                    }
                                    if (instances.size > 1) {
                                        IconButton(onClick = { onDeleteInstance(inst.id) }) {
                                            Icon(Icons.Rounded.Delete, contentDescription = "Delete")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Custom Headers summary
            if (config.headers.policy == FeaturePolicy.READ_ONLY) {
                val count = activeInstance?.customHeaders?.size ?: config.headers.defaults.size
                InfoCard(
                    title = "Custom HTTP Headers (Read-Only)",
                    body = "$count origin-scoped header(s) active via Profile.addCustomHeader.",
                    locked = true
                )
            }

            // mTLS section
            if (config.mtls.policy == FeaturePolicy.READ_ONLY || config.mtls.policy == FeaturePolicy.USER_EDITABLE) {
                val mtlsSource = activeInstance?.mtlsSource ?: MtlsSource.None
                val desc = when (mtlsSource) {
                    MtlsSource.None -> "No client certificate configured"
                    is MtlsSource.KeyChain -> "KeyChain: ${mtlsSource.alias}"
                    is MtlsSource.Pkcs12 -> "PKCS#12: ${mtlsSource.displayName}"
                }
                if (config.mtls.policy == FeaturePolicy.READ_ONLY) {
                    InfoCard(title = "mTLS Identity (Read-Only)", body = desc, locked = true)
                } else {
                    OutlinedButton(onClick = onConfigureMtls, modifier = Modifier.fillMaxWidth()) {
                        Text("mTLS Certificate — $desc")
                    }
                }
            }

            // Optional user CA import (only when enabled in distribution config)
            if (config.distribution.allowUserCaImport && config.endpoint.policy == FeaturePolicy.USER_EDITABLE) {
                OutlinedButton(onClick = onImportCustomCa, modifier = Modifier.fillMaxWidth()) {
                    val caStatus = if (activeInstance?.customCaVaultId != null) "CA Pinned (Replace)" else "Import Private Root CA (.pem/.crt)"
                    Text(caStatus)
                }
            }

            // Optional Biometric Lock toggle
            if (config.features.biometricLockPolicy == FeaturePolicy.USER_EDITABLE) {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Biometric App Lock", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "Require unlock when opening app",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(checked = biometricEnabled, onCheckedChange = onToggleBiometric)
                    }
                }
            }

            // Diagnostics & Cache
            if (config.features.diagnosticsPolicy == FeaturePolicy.USER_EDITABLE && config.features.connectionProbe) {
                Button(onClick = onRunDiagnostics, modifier = Modifier.fillMaxWidth()) {
                    Text("Run Connection Diagnostics")
                }
            }

            OutlinedButton(onClick = onClearCache, modifier = Modifier.fillMaxWidth()) {
                Text("Clear WebView Cache")
            }

            Spacer(Modifier.height(4.dp))
        }
    }
}

@Composable
private fun InfoCard(
    title: String,
    body: String,
    locked: Boolean = false,
    monospace: Boolean = false
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(title, style = MaterialTheme.typography.labelLarge)
                if (locked) {
                    Icon(
                        Icons.Rounded.Lock,
                        contentDescription = "Locked",
                        modifier = Modifier.size(14.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Text(
                body,
                style = if (monospace) {
                    MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
                } else {
                    MaterialTheme.typography.bodySmall
                },
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
