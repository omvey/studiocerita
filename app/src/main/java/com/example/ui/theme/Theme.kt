package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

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

private val StudioShapes = Shapes(
    small = androidx.compose.foundation.shape.RoundedCornerShape(10.dp),
    medium = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
    large = androidx.compose.foundation.shape.RoundedCornerShape(22.dp)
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
        shapes = StudioShapes,
        content = content
    )
}
