package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val StudioLightColorScheme = lightColorScheme(
    primary = ElectricIndigo,
    onPrimary = Color.White,
    primaryContainer = SoftTint,
    onPrimaryContainer = IndigoInk,
    secondary = WarmGold,
    onSecondary = WarmGoldInk,
    secondaryContainer = Color(0xFFFFF4D6),
    onSecondaryContainer = WarmGoldInk,
    tertiary = ElectricIndigoLight,
    onTertiary = Color.White,
    background = SoftBg,
    onBackground = IndigoInk,
    surface = CardWhite,
    onSurface = IndigoInk,
    surfaceVariant = SoftPre,
    onSurfaceVariant = MutedText,
    outline = BorderLine,
    error = BadRed,
    onError = Color.White,
    errorContainer = BadBg,
    onErrorContainer = ErrBoxText
)

private val StudioDarkColorScheme = darkColorScheme(
    primary = ElectricIndigoLight,
    onPrimary = Color.White,
    primaryContainer = DarkSurfaceVariant,
    onPrimaryContainer = DarkOnSurface,
    secondary = WarmGold,
    onSecondary = WarmGoldInk,
    secondaryContainer = Color(0xFF42320B),
    onSecondaryContainer = WarmGoldLight,
    tertiary = ElectricIndigo,
    onTertiary = Color.White,
    background = DarkBg,
    onBackground = DarkOnSurface,
    surface = DarkSurface,
    onSurface = DarkOnSurface,
    surfaceVariant = DarkSurfaceVariant,
    onSurfaceVariant = DarkMuted,
    outline = DarkBorder,
    error = Color(0xFFF87171),
    onError = Color(0xFF450A0A),
    errorContainer = Color(0xFF5C1919),
    onErrorContainer = Color(0xFFFECACA)
)

@Composable
fun StudioCeritaTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) StudioDarkColorScheme else StudioLightColorScheme
    MaterialTheme(
        colorScheme = colorScheme,
        typography = StudioTypography,
        content = content
    )
}
