package com.example.dspwificonnector.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val DspDarkColorScheme = darkColorScheme(
    primary = AccentCyan,
    onPrimary = OnAccentCyan,
    primaryContainer = AccentCyanContainer,
    onPrimaryContainer = AccentCyan,
    secondary = StatusGreen,
    onSecondary = DarkBackground,
    secondaryContainer = StatusGreenContainer,
    onSecondaryContainer = StatusGreen,
    tertiary = StatusAmber,
    onTertiary = DarkBackground,
    tertiaryContainer = StatusAmberContainer,
    onTertiaryContainer = StatusAmber,
    background = DarkBackground,
    onBackground = TextPrimary,
    surface = DarkSurface,
    onSurface = TextPrimary,
    surfaceVariant = DarkSurfaceVariant,
    onSurfaceVariant = TextSecondary,
    outline = DarkOutline,
    outlineVariant = DarkOutline,
    error = StatusRed,
    onError = DarkBackground,
    errorContainer = StatusRedContainer,
    onErrorContainer = StatusRed
)

@Composable
fun DSPWiFiConnectorTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = DspDarkColorScheme,
        typography = Typography,
        content = content
    )
}
