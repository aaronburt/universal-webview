package dev.webshell.ui

import android.webkit.WebView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import dev.webshell.R
import dev.webshell.config.AppConfig
import dev.webshell.config.FeaturePolicy
import dev.webshell.config.MtlsSource
import dev.webshell.config.UrlValidator
import dev.webshell.webengine.WebShellError

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WebShellScreen(
    config: AppConfig,
    webView: WebView,
    activeUrl: String,
    progress: Int,
    canGoBack: Boolean,
    mtlsSource: MtlsSource,
    error: WebShellError?,
    onGoBack: () -> Unit,
    onHome: () -> Unit,
    onReload: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenMtls: () -> Unit
) {
    val configuration = LocalConfiguration.current
    val isLargeScreen = configuration.smallestScreenWidthDp >= 600
    val chrome = config.chrome

    // Predictive Back synced with WebView navigation history
    BackHandler(enabled = canGoBack) {
        onGoBack()
    }

    val host = UrlValidator.extractHost(activeUrl)
    val showMtlsIcon = chrome.showMtlsBadge &&
        config.mtls.policy != FeaturePolicy.DISABLED &&
        mtlsSource !is MtlsSource.None

    val isRefreshing = progress in 1..99

    val contentBlock: @Composable (Modifier) -> Unit = { mod ->
        Box(modifier = mod.fillMaxSize()) {
            if (error != null) {
                ErrorStateView(
                    error = error,
                    showDiagnosticsButton = config.features.diagnosticsPolicy == FeaturePolicy.USER_EDITABLE ||
                        config.endpoint.policy == FeaturePolicy.USER_EDITABLE,
                    onRetry = onReload,
                    onOpenSettings = onOpenSettings
                )
            } else {
                val webViewContent: @Composable () -> Unit = {
                    AndroidView(
                        factory = { webView },
                        modifier = Modifier.fillMaxSize()
                    )
                }

                if (chrome.pullToRefresh) {
                    PullToRefreshBox(
                        isRefreshing = isRefreshing,
                        onRefresh = onReload,
                        modifier = Modifier.fillMaxSize()
                    ) {
                        webViewContent()
                    }
                } else {
                    webViewContent()
                }
            }

            if (chrome.showProgressBar && progress in 1..99 && error == null) {
                LinearProgressIndicator(
                    progress = { progress / 100f },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.5.dp)
                        .align(Alignment.TopCenter),
                    color = MaterialTheme.colorScheme.primary
                )
            }

            if (!chrome.enabled && chrome.showFloatingGearWhenHidden) {
                Surface(
                    onClick = onOpenSettings,
                    shape = MaterialTheme.shapes.extraLarge,
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
                    shadowElevation = 3.dp,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 12.dp, end = 12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Settings,
                        contentDescription = "Settings",
                        modifier = Modifier.padding(8.dp).size(18.dp)
                    )
                }
            }
        }
    }

    Surface(
        color = MaterialTheme.colorScheme.background,
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
    ) {
        if (!chrome.enabled) {
            contentBlock(Modifier.fillMaxSize())
        } else if (isLargeScreen) {
            Row(modifier = Modifier.fillMaxSize()) {
                NavigationRail(
                    modifier = Modifier.fillMaxHeight(),
                    header = {
                        if (chrome.showLogo) {
                            Surface(
                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                                shape = MaterialTheme.shapes.medium,
                                modifier = Modifier.size(40.dp)
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_launcher_foreground),
                                    contentDescription = config.identity.appName,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(6.dp)
                                )
                            }
                        }
                    }
                ) {
                    NavigationRailItem(
                        selected = true,
                        onClick = onHome,
                        icon = { Icon(Icons.Rounded.Home, contentDescription = "Home") }
                    )
                    if (chrome.showReloadButton) {
                        NavigationRailItem(
                            selected = false,
                            onClick = onReload,
                            icon = { Icon(Icons.Rounded.Refresh, contentDescription = "Reload") }
                        )
                    }
                    if (chrome.showSettingsButton) {
                        NavigationRailItem(
                            selected = false,
                            onClick = onOpenSettings,
                            icon = { Icon(Icons.Rounded.Settings, contentDescription = "Settings") }
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    if (showMtlsIcon) {
                        IconButton(onClick = onOpenMtls) {
                            Icon(
                                Icons.Rounded.Shield,
                                contentDescription = "mTLS Active",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
                contentBlock(Modifier.weight(1f))
            }
        } else {
            Column(modifier = Modifier.fillMaxSize()) {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    ),
                    title = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            if (chrome.showLogo) {
                                Surface(
                                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                                    shape = MaterialTheme.shapes.extraLarge,
                                    modifier = Modifier.size(34.dp)
                                ) {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_launcher_foreground),
                                        contentDescription = config.identity.appName,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.padding(5.dp)
                                    )
                                }
                            }
                            Column {
                                if (chrome.showAppName) {
                                    Text(
                                        text = config.identity.appName,
                                        style = MaterialTheme.typography.titleMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (showMtlsIcon || chrome.showHost) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        if (showMtlsIcon) {
                                            Icon(
                                                Icons.Rounded.Shield,
                                                contentDescription = "mTLS",
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(12.dp)
                                            )
                                            Text(
                                                "mTLS",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                        if (showMtlsIcon && chrome.showHost) {
                                            Text("·", style = MaterialTheme.typography.labelSmall)
                                        }
                                        if (chrome.showHost) {
                                            Text(
                                                text = host,
                                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    },
                    actions = {
                        if (chrome.showReloadButton) {
                            IconButton(onClick = onReload) {
                                Icon(Icons.Rounded.Refresh, contentDescription = "Reload")
                            }
                        }
                        if (chrome.showSettingsButton) {
                            IconButton(onClick = onOpenSettings) {
                                Icon(Icons.Rounded.Settings, contentDescription = "Settings")
                            }
                        }
                    }
                )
                contentBlock(Modifier.weight(1f))
            }
        }
    }
}
