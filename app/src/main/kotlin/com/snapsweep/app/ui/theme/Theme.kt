package com.snapsweep.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val SnapSweepDarkColorScheme = darkColorScheme(
    primary = AccentWhite,
    onPrimary = AmoledBlack,
    primaryContainer = SurfaceElevated,
    onPrimaryContainer = TextPrimary,
    secondary = KeepGreen,
    onSecondary = AmoledBlack,
    error = TrashRed,
    onError = Color.White,
    errorContainer = TrashRedDark,
    onErrorContainer = Color(0xFFFECACA),
    background = AmoledBlack,
    onBackground = TextPrimary,
    surface = SurfaceDark,
    onSurface = TextPrimary,
    surfaceVariant = SurfaceElevated,
    onSurfaceVariant = TextSecondary,
    outline = SurfaceBorder,
)

@Composable
fun SnapSweepTheme(
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = SnapSweepDarkColorScheme,
        typography = Typography,
        content = content,
    )
}
