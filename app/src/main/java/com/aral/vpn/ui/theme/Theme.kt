package com.aral.vpn.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration

private val DarkColors = darkColorScheme(
    primary = AralSand,
    onPrimary = AralInk,
    primaryContainer = AralBrownDark,
    onPrimaryContainer = AralCream,
    secondary = AralTan,
    onSecondary = AralInk,
    secondaryContainer = AralBrown,
    onSecondaryContainer = AralCream,
    background = Color(0xFF000000),
    onBackground = AralCream,
    surface = AralInk,
    onSurface = AralCream,
    surfaceVariant = Color(0xFF2A211A),
    onSurfaceVariant = AralSand,
    error = PingRed,
    onError = AralInk,
    outline = Color(0xFF6A5040),
    outlineVariant = Color(0xFF3B2D22),
    surfaceTint = Color.Transparent
)

private val LightColors = lightColorScheme(
    primary = AralBrownDark,
    onPrimary = AralCream,
    primaryContainer = AralSand,
    onPrimaryContainer = AralInk,
    secondary = AralBrown,
    onSecondary = AralCream,
    secondaryContainer = Color(0xFFEFE1CF),
    onSecondaryContainer = AralBrownDark,
    background = AralCream,
    onBackground = AralInk,
    surface = Color(0xFFFFFBF5),
    onSurface = AralInk,
    surfaceVariant = Color(0xFFEADCC9),
    onSurfaceVariant = Color(0xFF6B4E38),
    error = Color(0xFFB3261E),
    onError = Color.White,
    outline = Color(0xFFC4A382),
    outlineVariant = Color(0xFFE2D0BA),
    surfaceTint = Color.Transparent
)

/** ARAL brand theme with a persisted dark/light mode. */
@Composable
fun AralTheme(darkTheme: Boolean = true, content: @Composable () -> Unit) {
    // Bodoni Moda covers Latin only. Persian UI keeps the system family so
    // headings never fall back to empty glyph boxes.
    val language = LocalConfiguration.current.locales[0].language
    val typography = if (language.startsWith("en")) AralTypography else AralTypographyFa
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = typography,
        content = content
    )
}
