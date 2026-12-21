package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val NotaFlowLightColorScheme = lightColorScheme(
    primary = DuoEmerald,
    onPrimary = Color.White,
    primaryContainer = DuoEmeraldSoft,
    onPrimaryContainer = DuoEmeraldDark,
    secondary = DuoSky,
    onSecondary = Color.White,
    secondaryContainer = DuoSkySoft,
    onSecondaryContainer = DuoSkyDark,
    tertiary = DuoGold,
    onTertiary = StudioTextPrimary,
    tertiaryContainer = DuoGoldSoft,
    onTertiaryContainer = Color(0xFF9C6600),
    error = DuoCoral,
    onError = Color.White,
    errorContainer = DuoCoralSoft,
    onErrorContainer = DuoCoralDark,
    background = StudioIvory,
    onBackground = StudioTextPrimary,
    surface = StudioCard,
    onSurface = StudioTextPrimary,
    surfaceVariant = StudioSurfaceVariant,
    onSurfaceVariant = StudioTextSecondary,
    outline = StudioBorder
)

private val NotaFlowDarkColorScheme = darkColorScheme(
    primary = DuoEmerald,
    onPrimary = Color(0xFF0B2200),
    primaryContainer = DuoEmeraldDeep,
    onPrimaryContainer = Color(0xFFA7F76B),
    secondary = DuoSky,
    onSecondary = Color(0xFF002133),
    secondaryContainer = DuoSkyDeep,
    onSecondaryContainer = Color(0xFF8CD9FF),
    tertiary = DuoGold,
    onTertiary = Color(0xFF2B1F00),
    tertiaryContainer = DuoGoldDeep,
    onTertiaryContainer = Color(0xFFFFDF6B),
    error = DuoCoral,
    onError = Color(0xFF330606),
    errorContainer = DuoCoralDeep,
    onErrorContainer = Color(0xFFFFA5A5),
    background = StudioDarkBg,
    onBackground = StudioDarkTextPrimary,
    surface = StudioDarkCard,
    onSurface = StudioDarkTextPrimary,
    surfaceVariant = StudioDarkSurfaceVariant,
    onSurfaceVariant = StudioDarkTextSecondary,
    outline = StudioDarkBorder
)

val NotaFlowShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun NotaFlowTheme(
    darkTheme: Boolean = false,
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) NotaFlowDarkColorScheme else NotaFlowLightColorScheme,
        typography = Typography,
        shapes = NotaFlowShapes,
        content = content
    )
}
