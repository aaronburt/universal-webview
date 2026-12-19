package dev.webshell.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import dev.webshell.config.IdentityConfig

private fun parseHexColor(hex: String, fallback: Color): Color =
    runCatching {
        val clean = hex.removePrefix("#")
        val value = clean.toLong(16)
        when (clean.length) {
            6 -> Color(0xFF000000L or value)
            8 -> Color(value)
            else -> fallback
        }
    }.getOrDefault(fallback)

@Composable
fun ShellTheme(
    identity: IdentityConfig,
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val primary = parseHexColor(identity.primaryColor, Color(0xFF2563EB))
    val surfaceLight = parseHexColor(identity.surfaceLight, Color(0xFFFFFFFF))
    val surfaceDark = parseHexColor(identity.surfaceDark, Color(0xFF0F172A))

    val colorScheme = when {
        identity.enableDynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> darkColorScheme(
            primary = primary,
            background = surfaceDark,
            surface = Color(0xFF1E293B)
        )
        else -> lightColorScheme(
            primary = primary,
            background = surfaceLight,
            surface = Color(0xFFF8FAFC)
        )
    }

    MaterialTheme(
        colorScheme = colorScheme,
        content = content
    )
}
