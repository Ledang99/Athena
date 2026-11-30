package com.projectathena.app

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

enum class ThemeMode(val label: String, val icon: String) {
    DAY("Day", "☀️"),
    DARK("Dark", "🌙"),
    EINK("E-Ink", "📖");

    fun next(): ThemeMode = when (this) {
        DAY -> DARK
        DARK -> EINK
        EINK -> DAY
    }

    companion object {
        fun fromStorage(value: String?, legacyDarkMode: Boolean = false): ThemeMode {
            if (value != null) {
                return entries.firstOrNull { it.name.equals(value, ignoreCase = true) } ?: DAY
            }
            return if (legacyDarkMode) DARK else DAY
        }
    }
}

val LocalThemeMode = staticCompositionLocalOf { ThemeMode.DAY }

private val AthenaColors = lightColorScheme(
    primary = Color(0xFF173A32),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDDF4E7),
    onPrimaryContainer = Color(0xFF0B2A23),
    secondary = Color(0xFF60713A),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE6F4B7),
    onSecondaryContainer = Color(0xFF293500),
    background = Color(0xFFF7F7F2),
    onBackground = Color(0xFF18201D),
    surface = Color(0xFFFFFEFA),
    onSurface = Color(0xFF18201D),
    surfaceVariant = Color(0xFFE8ECE8),
    onSurfaceVariant = Color(0xFF434A46),
    outline = Color(0xFF737A75),
    error = Color(0xFFBA1A1A),
)

private val AthenaDarkColors = darkColorScheme(
    primary = Color(0xFFB6DCCF),
    onPrimary = Color(0xFF00382E),
    primaryContainer = Color(0xFF175044),
    onPrimaryContainer = Color(0xFFD1F5E9),
    secondary = Color(0xFFC9D98A),
    onSecondary = Color(0xFF323E00),
    secondaryContainer = Color(0xFF495600),
    onSecondaryContainer = Color(0xFFE6F6A3),
    background = Color(0xFF101411),
    onBackground = Color(0xFFE0E4DF),
    surface = Color(0xFF181D1A),
    onSurface = Color(0xFFE0E4DF),
    surfaceVariant = Color(0xFF3F4945),
    onSurfaceVariant = Color(0xFFBFC9C4),
    outline = Color(0xFF89938E),
    error = Color(0xFFFFB4AB),
)

// Stark, 100% black-and-white high-contrast palette designed specifically for E-Ink paper displays.
// Eliminates dithering/ghosting, maximizes sharpness and contrast on E-Reader screens.
private val AthenaEinkColors = lightColorScheme(
    primary = Color(0xFF000000),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFE5E5E5),
    onPrimaryContainer = Color(0xFF000000),
    secondary = Color(0xFF000000),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFF0F0F0),
    onSecondaryContainer = Color(0xFF000000),
    background = Color(0xFFFFFFFF),
    onBackground = Color(0xFF000000),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF000000),
    surfaceVariant = Color(0xFFFFFFFF),
    onSurfaceVariant = Color(0xFF000000),
    outline = Color(0xFF000000),
    outlineVariant = Color(0xFF444444),
    error = Color(0xFF000000),
    onError = Color(0xFFFFFFFF),
)

@Composable
fun AthenaTheme(
    themeMode: ThemeMode = ThemeMode.DAY,
    content: @Composable () -> Unit,
) {
    val colorScheme = when (themeMode) {
        ThemeMode.DAY -> AthenaColors
        ThemeMode.DARK -> AthenaDarkColors
        ThemeMode.EINK -> AthenaEinkColors
    }
    CompositionLocalProvider(LocalThemeMode provides themeMode) {
        MaterialTheme(
            colorScheme = colorScheme,
            content = content,
        )
    }
}

@Composable
fun AthenaTheme(
    darkTheme: Boolean,
    content: @Composable () -> Unit,
) {
    AthenaTheme(
        themeMode = if (darkTheme) ThemeMode.DARK else ThemeMode.DAY,
        content = content,
    )
}
