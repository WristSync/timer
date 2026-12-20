package com.dev.wristsynctimer.presentation.theme

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.wear.compose.material3.ColorScheme
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.dynamicColorScheme

// Matches :app's dark Slate/Indigo + Warm Amber palette when dynamic Wear color is unavailable.
private val WristSyncWearColorScheme = ColorScheme(
    primary = Color(0xFFB9C3FF),
    primaryDim = Color(0xFF93A1F7),
    primaryContainer = Color(0xFF28358B),
    onPrimary = Color(0xFF152578),
    onPrimaryContainer = Color(0xFFE0E4FF),
    secondary = Color(0xFFC0C6DC),
    secondaryDim = Color(0xFF9FA7C4),
    secondaryContainer = Color(0xFF3B4358),
    onSecondary = Color(0xFF273045),
    onSecondaryContainer = Color(0xFFDCE2F3),
    tertiary = Color(0xFFFFB870),
    tertiaryDim = Color(0xFFDF984F),
    tertiaryContainer = Color(0xFF7B4000),
    onTertiary = Color(0xFF552A00),
    onTertiaryContainer = Color(0xFFFFE0BE),
    surfaceContainerLow = Color(0xFF171A24),
    surfaceContainer = Color(0xFF1E2330),
    surfaceContainerHigh = Color(0xFF292F40),
    onSurface = Color(0xFFE3E6F0),
    onSurfaceVariant = Color(0xFFC4C9D9),
    outline = Color(0xFF8E93A6),
    outlineVariant = Color(0xFF424756),
    background = Color(0xFF000000),
    onBackground = Color(0xFFE3E6F0),
    error = Color(0xFFFFB4AB),
    errorDim = Color(0xFFEF8E84),
    errorContainer = Color(0xFF93000A),
    onError = Color(0xFF690005),
    onErrorContainer = Color(0xFFFFDAD6),
)

@Composable
fun WristSyncTimerTheme(
    useDynamicColor: Boolean = true,
    content: @Composable () -> Unit,
) {
    val colorScheme = if (useDynamicColor) {
        dynamicColorScheme(LocalContext.current) ?: WristSyncWearColorScheme
    } else {
        WristSyncWearColorScheme
    }

    MaterialTheme(
        colorScheme = colorScheme,
        content = content,
    )
}
