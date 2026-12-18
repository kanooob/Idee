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

private val LightColorScheme = lightColorScheme(
    primary = OlivePrimary,
    onPrimary = Color.White,
    primaryContainer = OliveContainerLight,
    onPrimaryContainer = OnOliveContainerLight,
    secondary = SecondarySlateLight,
    onSecondary = Color.White,
    tertiary = TertiaryAmberLight,
    background = CanvasLight,
    onBackground = InkLight,
    surface = CardLight,
    onSurface = InkLight,
    surfaceVariant = SurfaceVariantLight,
    onSurfaceVariant = MutedInkLight,
    outlineVariant = FrameBorderLight,
    error = ErrorRedLight,
)

private val DarkColorScheme = darkColorScheme(
    primary = OlivePrimaryDark,
    onPrimary = OnOliveContainerLight,
    primaryContainer = OliveContainerDark,
    onPrimaryContainer = OnOliveContainerDark,
    secondary = SecondarySlateDark,
    onSecondary = CanvasDark,
    tertiary = TertiaryAmberDark,
    background = CanvasDark,
    onBackground = InkDark,
    surface = CardDark,
    onSurface = InkDark,
    surfaceVariant = SurfaceVariantDark,
    onSurfaceVariant = MutedInkDark,
    outlineVariant = FrameBorderDark,
    error = ErrorRedDark,
)

private val AppShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
)

@Composable
fun MesIdeeTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = AppTypography,
        shapes = AppShapes,
        content = content,
    )
}
