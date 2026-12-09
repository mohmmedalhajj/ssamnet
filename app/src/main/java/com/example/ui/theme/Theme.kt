package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

private val SamDarkColorScheme = darkColorScheme(
    primary = SamSkyBlue,
    onPrimary = Color.White,
    primaryContainer = SamBlueContainer,
    onPrimaryContainer = Color(0xFFD6E5FF),
    secondary = SamGold,
    onSecondary = Color(0xFF1D1400),
    secondaryContainer = SamGoldContainer,
    onSecondaryContainer = SamGoldLight,
    tertiary = StatusInfo,
    onTertiary = Color(0xFF001F2E),
    background = SamObsidian,
    onBackground = SamTextPrimary,
    surface = SamSurfaceDark,
    onSurface = SamTextPrimary,
    surfaceVariant = SamCardDark,
    onSurfaceVariant = SamTextSecondary,
    surfaceContainerHigh = SamElevatedDark,
    outline = SamOutlineDark,
    error = StatusError,
    onError = Color.White,
    errorContainer = StatusErrorContainer,
    onErrorContainer = Color(0xFFFFDAD6),
)

private val SamLightColorScheme = lightColorScheme(
    primary = SamElectricBlue,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDCE8FF),
    onPrimaryContainer = Color(0xFF06255B),
    secondary = Color(0xFFB57C12),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFFFEBC2),
    onSecondaryContainer = Color(0xFF382300),
    background = SamLightBg,
    onBackground = SamLightTextPrimary,
    surface = SamLightSurface,
    onSurface = SamLightTextPrimary,
    surfaceVariant = SamLightSurfaceVariant,
    onSurfaceVariant = SamLightTextSecondary,
    outline = SamLightOutline,
    error = Color(0xFFC62828),
    onError = Color.White,
)

private val SamShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun SamNetTheme(
    darkTheme: Boolean = true,
    layoutDirection: LayoutDirection = LayoutDirection.Rtl,
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) SamDarkColorScheme else SamLightColorScheme
    CompositionLocalProvider(LocalLayoutDirection provides layoutDirection) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = SamNetTypography,
            shapes = SamShapes,
            content = content,
        )
    }
}
