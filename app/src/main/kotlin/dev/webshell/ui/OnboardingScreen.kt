package dev.webshell.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import dev.webshell.R
import dev.webshell.config.AppConfig
import dev.webshell.config.CustomHeaderEntry
import dev.webshell.config.FeaturePolicy
import dev.webshell.config.InstanceProfile
import dev.webshell.config.MtlsSource
import dev.webshell.config.UrlValidator
import dev.webshell.network.ProbeReport
import dev.webshell.network.ProbeStatus
import java.util.UUID

@Composable
fun OnboardingScreen(
    config: AppConfig,
    initialProfile: InstanceProfile? = null,
    selectedMtlsSource: MtlsSource,
    probeReport: ProbeReport?,
    isProbing: Boolean,
    onConfigureMtls: () -> Unit,
    onRunProbe: (url: String, headers: List<CustomHeaderEntry>) -> Unit,
    onSaveAndConnect: (InstanceProfile) -> Unit,
    onCancel: (() -> Unit)? = null
) {
    var label by remember(initialProfile) { mutableStateOf(initialProfile?.label ?: config.identity.appName) }
    var url by remember(initialProfile) { mutableStateOf(initialProfile?.baseUrl ?: config.endpoint.defaultUrl) }
    var urlError by remember { mutableStateOf<String?>(null) }
    var advancedExpanded by remember { mutableStateOf(false) }

    val headers = remember(initialProfile) {
        mutableStateListOf<CustomHeaderEntry>().apply {
            addAll(initialProfile?.customHeaders ?: config.headers.defaults)
        }
    }

    val showHeadersOption = config.headers.policy == FeaturePolicy.USER_EDITABLE
    val showMtlsOption = config.mtls.policy == FeaturePolicy.USER_EDITABLE
    val showAdvanced = showHeadersOption || showMtlsOption

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .systemBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(
                modifier = Modifier.widthIn(max = 520.dp).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                        shape = MaterialTheme.shapes.large,
                        modifier = Modifier.size(64.dp)
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_launcher_foreground),
                            contentDescription = config.identity.appName,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(8.dp)
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = if (initialProfile == null) "Connect to Instance" else "Edit Instance",
                        style = MaterialTheme.typography.headlineSmall
                    )
                    Text(
                        text = "Point ${config.identity.appName} to your server URL",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (config.endpoint.multiInstancePolicy == FeaturePolicy.USER_EDITABLE) {
                    OutlinedTextField(
                        value = label,
                        onValueChange = { label = it },
                        label = { Text("Instance Label") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                OutlinedTextField(
                    value = url,
                    onValueChange = {
                        url = it
                        urlError = null
                    },
                    label = { Text("Server URL") },
                    placeholder = { Text("https://your-instance.domain") },
                    isError = urlError != null,
                    supportingText = {
                        val msg = urlError ?: if (config.distribution.effectiveAllowLanCleartext) {
                            "Supports HTTPS, VPN/Tailscale, or local LAN HTTP."
                        } else {
                            "HTTPS endpoint required."
                        }
                        Text(msg)
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                if (showAdvanced) {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    "Advanced Connection (Optional)",
                                    style = MaterialTheme.typography.titleSmall
                                )
                                IconButton(onClick = { advancedExpanded = !advancedExpanded }) {
                                    Icon(
                                        imageVector = if (advancedExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                        contentDescription = "Toggle advanced options"
                                    )
                                }
                            }

                            if (advancedExpanded) {
                                if (showHeadersOption) {
                                    Spacer(Modifier.height(8.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text("Custom HTTP Headers", style = MaterialTheme.typography.labelLarge)
                                        TextButton(onClick = { headers.add(CustomHeaderEntry("", "")) }) {
                                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.size(4.dp))
                                            Text("Add")
                                        }
                                    }
                                    headers.forEachIndexed { idx, entry ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            OutlinedTextField(
                                                value = entry.name,
                                                onValueChange = { headers[idx] = entry.copy(name = it) },
                                                label = { Text("Header") },
                                                singleLine = true,
                                                modifier = Modifier.weight(1f)
                                            )
                                            OutlinedTextField(
                                                value = entry.value,
                                                onValueChange = { headers[idx] = entry.copy(value = it) },
                                                label = { Text("Value") },
                                                singleLine = true,
                                                modifier = Modifier.weight(1f)
                                            )
                                            IconButton(onClick = { headers.removeAt(idx) }) {
                                                Icon(Icons.Rounded.Delete, contentDescription = "Remove header")
                                            }
                                        }
                                    }
                                }

                                if (showMtlsOption) {
                                    Spacer(Modifier.height(10.dp))
                                    val mtlsLabel = when (selectedMtlsSource) {
                                        MtlsSource.None -> "No client certificate selected"
                                        is MtlsSource.KeyChain -> "KeyChain: ${selectedMtlsSource.alias}"
                                        is MtlsSource.Pkcs12 -> "PKCS#12: ${selectedMtlsSource.displayName}"
                                    }
                                    Text("mTLS Client Certificate", style = MaterialTheme.typography.labelLarge)
                                    Text(
                                        mtlsLabel,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Spacer(Modifier.height(6.dp))
                                    OutlinedButton(
                                        onClick = onConfigureMtls,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(if (selectedMtlsSource is MtlsSource.None) "Select / Import Certificate" else "Change Certificate")
                                    }
                                }
                            }
                        }
                    }
                }

                if (probeReport != null) {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text("Connection Check", style = MaterialTheme.typography.titleSmall)
                            probeReport.steps.forEach { step ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    val (icon, tint) = when (step.status) {
                                        ProbeStatus.PASS -> Icons.Rounded.CheckCircle to MaterialTheme.colorScheme.primary
                                        ProbeStatus.WARN -> Icons.Rounded.Warning to MaterialTheme.colorScheme.tertiary
                                        ProbeStatus.FAIL -> Icons.Rounded.Error to MaterialTheme.colorScheme.error
                                        ProbeStatus.SKIPPED -> Icons.Rounded.RemoveCircleOutline to MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                    Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(step.label, style = MaterialTheme.typography.bodySmall)
                                        Text(
                                            step.detail,
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                fun validateAndBuild(): InstanceProfile? {
                    val result = UrlValidator.isValidEndpoint(url, config.distribution.effectiveAllowLanCleartext)
                    if (result is UrlValidator.ValidationResult.Invalid) {
                        urlError = result.reason
                        return null
                    }
                    val normalized = (result as UrlValidator.ValidationResult.Valid).normalized
                    val origin = UrlValidator.toHttpsOriginRule(normalized)
                    val cleanHeaders = headers
                        .filter { it.name.isNotBlank() }
                        .map { entry ->
                            if (entry.originRules.isEmpty() && origin != null) {
                                entry.copy(originRules = setOf(origin))
                            } else entry
                        }
                    return InstanceProfile(
                        id = initialProfile?.id ?: UUID.randomUUID().toString(),
                        label = label.ifBlank { UrlValidator.extractHost(normalized) },
                        baseUrl = normalized,
                        customHeaders = cleanHeaders,
                        mtlsSource = selectedMtlsSource,
                        customCaVaultId = initialProfile?.customCaVaultId
                    )
                }

                if (config.features.connectionProbe) {
                    OutlinedButton(
                        enabled = !isProbing,
                        onClick = {
                            val built = validateAndBuild() ?: return@OutlinedButton
                            onRunProbe(built.baseUrl, built.customHeaders)
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (isProbing) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.size(8.dp))
                            Text("Testing Connection...")
                        } else {
                            Text("Test Connection")
                        }
                    }
                }

                Button(
                    onClick = {
                        val built = validateAndBuild() ?: return@Button
                        onSaveAndConnect(built)
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (initialProfile == null) "Save & Connect" else "Save Changes")
                }

                if (onCancel != null) {
                    TextButton(
                        onClick = onCancel,
                        modifier = Modifier.align(Alignment.CenterHorizontally)
                    ) {
                        Text("Cancel")
                    }
                }
            }
        }
    }
}
