package com.example.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

private val AuraCastDarkScheme = darkColorScheme(
    primary = CyanElectric,
    onPrimary = Obsidian950,
    primaryContainer = CyanContainerDark,
    onPrimaryContainer = CyanSoft,
    secondary = CobaltPrimary,
    onSecondary = Color.White,
    secondaryContainer = CobaltContainerDark,
    onSecondaryContainer = CobaltLight,
    tertiary = EmeraldSignal,
    onTertiary = Obsidian950,
    tertiaryContainer = EmeraldContainerDark,
    onTertiaryContainer = Color(0xFF6EE7B7),
    background = Obsidian950,
    onBackground = SlateTextPrimaryDark,
    surface = Obsidian900,
    onSurface = SlateTextPrimaryDark,
    surfaceVariant = Obsidian850,
    onSurfaceVariant = SlateTextSecondaryDark,
    surfaceContainerLowest = Obsidian950,
    surfaceContainerLow = Obsidian900,
    surfaceContainer = Obsidian850,
    surfaceContainerHigh = Obsidian800,
    surfaceContainerHighest = Obsidian700,
    outline = SlateOutlineDark,
    outlineVariant = Obsidian800,
    error = CoralError,
    onError = Color.White,
    errorContainer = CoralContainerDark,
    onErrorContainer = Color(0xFFFCA5A5)
)

private val AuraCastLightScheme = lightColorScheme(
    primary = CyanLightPrimary,
    onPrimary = Color.White,
    primaryContainer = CyanLightContainer,
    onPrimaryContainer = Color(0xFF0C4A6E),
    secondary = CobaltLightPrimary,
    onSecondary = Color.White,
    secondaryContainer = CobaltLightContainer,
    onSecondaryContainer = Color(0xFF1E3A8A),
    tertiary = EmeraldSignal,
    onTertiary = Color.White,
    background = MistBackground,
    onBackground = InkPrimary,
    surface = MistSurface,
    onSurface = InkPrimary,
    surfaceVariant = MistSurfaceVariant,
    onSurfaceVariant = InkSecondary,
    outline = MistOutline,
    error = CoralError,
    onError = Color.White
)

val AuraCastShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

enum class ThemePreference {
    SYSTEM, DARK, LIGHT
}

@Composable
fun AuraCastTheme(
    themePreference: ThemePreference = ThemePreference.DARK,
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    val isDark = when (themePreference) {
        ThemePreference.DARK -> true
        ThemePreference.LIGHT -> false
        ThemePreference.SYSTEM -> isSystemInDarkTheme()
    }

    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (isDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        isDark -> AuraCastDarkScheme
        else -> AuraCastLightScheme
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = AuraCastTypography,
        shapes = AuraCastShapes,
        content = content
    )
}
