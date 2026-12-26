package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val SafeNestLightColorScheme = lightColorScheme(
    primary = DeepPine,
    onPrimary = CrispWhite,
    primaryContainer = PineContainerLight,
    onPrimaryContainer = OnPineContainerLight,
    secondary = SeafoamTeal,
    onSecondary = CrispWhite,
    secondaryContainer = SeafoamContainerLight,
    onSecondaryContainer = OnSeafoamContainerLight,
    tertiary = WarmAmber,
    onTertiary = CrispWhite,
    tertiaryContainer = AmberContainerLight,
    onTertiaryContainer = OnAmberContainerLight,
    error = AlertCoral,
    onError = CrispWhite,
    errorContainer = AlertContainerLight,
    onErrorContainer = OnAlertContainerLight,
    background = IvoryCanvas,
    onBackground = SlateInk,
    surface = CrispWhite,
    onSurface = SlateInk,
    surfaceVariant = MistSurface,
    onSurfaceVariant = SlateMuted,
    outline = HairlineLight,
    outlineVariant = Color(0xFFE2EAE8)
)

private val SafeNestDarkColorScheme = darkColorScheme(
    primary = SkyTealLight,
    onPrimary = DeepPineDark,
    primaryContainer = Color(0xFF0E3F56),
    onPrimaryContainer = PineContainerLight,
    secondary = MintBright,
    onSecondary = Color(0xFF022C22),
    secondaryContainer = Color(0xFF0D3D39),
    onSecondaryContainer = SeafoamContainerLight,
    tertiary = AmberGold,
    onTertiary = Color(0xFF3A1D00),
    tertiaryContainer = Color(0xFF4D2A05),
    onTertiaryContainer = AmberContainerLight,
    error = Color(0xFFF87171),
    onError = Color(0xFF450A0A),
    errorContainer = Color(0xFF5C1515),
    onErrorContainer = AlertContainerLight,
    background = AbyssCanvas,
    onBackground = DarkInk,
    surface = AbyssCard,
    onSurface = DarkInk,
    surfaceVariant = AbyssElevated,
    onSurfaceVariant = DarkMuted,
    outline = HairlineDark,
    outlineVariant = Color(0xFF1D313C)
)

val SafeNestShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun SafeNestTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) SafeNestDarkColorScheme else SafeNestLightColorScheme
    MaterialTheme(
        colorScheme = colorScheme,
        typography = AppTypography,
        shapes = SafeNestShapes,
        content = content
    )
}
