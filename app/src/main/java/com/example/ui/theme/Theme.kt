package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

private val WindowsColorScheme = lightColorScheme(
    primary = WinPalette.AccentBlue,
    onPrimary = Color.White,
    primaryContainer = WinPalette.ButtonHoverBg,
    onPrimaryContainer = WinPalette.TextPrimary,
    secondary = WinPalette.ButtonBg,
    onSecondary = WinPalette.TextPrimary,
    background = WinPalette.ClientBg,
    onBackground = WinPalette.TextPrimary,
    surface = WinPalette.InputBg,
    onSurface = WinPalette.TextPrimary,
    surfaceVariant = WinPalette.ClientBg,
    onSurfaceVariant = WinPalette.TextSecondary,
    outline = WinPalette.ButtonBorder,
    error = WinPalette.RecordRed,
    onError = Color.White
)

private val WindowsShapes = Shapes(
    extraSmall = RoundedCornerShape(1.dp),
    small = RoundedCornerShape(2.dp),
    medium = RoundedCornerShape(2.dp),
    large = RoundedCornerShape(2.dp),
    extraLarge = RoundedCornerShape(2.dp)
)

@Composable
fun MyApplicationTheme(
    content: @Composable () -> Unit
) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        MaterialTheme(
            colorScheme = WindowsColorScheme,
            typography = Typography,
            shapes = WindowsShapes,
            content = content
        )
    }
}
