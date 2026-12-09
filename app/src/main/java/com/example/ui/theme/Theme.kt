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

private val LightColors = lightColorScheme(
    primary = CobaltPrimary,
    onPrimary = Color.White,
    primaryContainer = CobaltContainer,
    onPrimaryContainer = OnCobaltContainer,
    secondary = SlateSecondary,
    onSecondary = Color.White,
    secondaryContainer = SlateContainer,
    onSecondaryContainer = DeepInk,
    tertiary = TerracottaTertiary,
    onTertiary = Color.White,
    tertiaryContainer = TerracottaContainer,
    onTertiaryContainer = OnTerracottaContainer,
    background = IvoryPaper,
    onBackground = DeepInk,
    surface = CrispSurface,
    onSurface = DeepInk,
    surfaceVariant = WarmStone,
    onSurfaceVariant = MutedInk,
    surfaceContainerLow = CrispSurface,
    surfaceContainer = WarmStone,
    surfaceContainerHigh = WarmStoneHigh,
    outline = HairlineOutline,
    outlineVariant = WarmStoneHigh,
    error = ErrorCrimson,
    onError = Color.White,
    errorContainer = ErrorContainerLight,
    onErrorContainer = Color(0xFF410E0B)
)

private val DarkColors = darkColorScheme(
    primary = CobaltLight,
    onPrimary = OnCobaltDark,
    primaryContainer = CobaltContainerDark,
    onPrimaryContainer = Color(0xFFDCEBFF),
    secondary = Color(0xFFB5C4D8),
    onSecondary = Color(0xFF1D2836),
    secondaryContainer = Color(0xFF2B3646),
    onSecondaryContainer = DarkInk,
    tertiary = TerracottaLight,
    onTertiary = Color(0xFF3D1402),
    tertiaryContainer = TerracottaContainerDark,
    onTertiaryContainer = Color(0xFFFFDBCA),
    background = DarkCanvas,
    onBackground = DarkInk,
    surface = DarkSurfaceCard,
    onSurface = DarkInk,
    surfaceVariant = DarkSurfaceHigh,
    onSurfaceVariant = DarkMutedInk,
    surfaceContainerLow = DarkSurfaceCard,
    surfaceContainer = DarkSurfaceHigh,
    surfaceContainerHigh = Color(0xFF2D3746),
    outline = DarkOutline,
    outlineVariant = Color(0xFF293240),
    error = Color(0xFFF2B8B5),
    onError = Color(0xFF601410),
    errorContainer = Color(0xFF8C1D18),
    onErrorContainer = Color(0xFFF9DEDC)
)

val CampusShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp)
)

@Composable
fun CampusRoomsTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColors else LightColors
    MaterialTheme(
        colorScheme = colorScheme,
        typography = CampusTypography,
        shapes = CampusShapes,
        content = content
    )
}
