package ru.radpro.dosimeter

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val DarkColors = darkColorScheme(
    primary = Color(0xFFFFC857),
    onPrimary = Color(0xFF3A2A00),
    primaryContainer = Color(0xFF584200),
    onPrimaryContainer = Color(0xFFFFE08A),
    secondary = Color(0xFF7FD1AE),
    onSecondary = Color(0xFF00382A),
    background = Color(0xFF0E1013),
    onBackground = Color(0xFFE3E2E6),
    surface = Color(0xFF14171C),
    onSurface = Color(0xFFE3E2E6),
    surfaceVariant = Color(0xFF1E232A),
    onSurfaceVariant = Color(0xFFB4BAC4),
    outline = Color(0xFF5B626E),
    error = Color(0xFFFF6B6B),
    onError = Color(0xFF3A0000),
    errorContainer = Color(0xFF5C1A1A),
    onErrorContainer = Color(0xFFFFDAD6),
)

@Composable
fun DosimeterTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = DarkColors, content = content)
}
