package com.powertether.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val BgDark = Color(0xFF0B1220)
val SurfaceDark = Color(0xFF131C2E)
val SurfaceVariantDark = Color(0xFF1E293B)
val AccentCyan = Color(0xFF38BDF8)
val AccentEmerald = Color(0xFF34D399)
val AccentAmber = Color(0xFFFBBF24)
val AccentRose = Color(0xFFFB7185)
val AccentIndigo = Color(0xFF818CF8)

private val PowerTetherColorScheme = darkColorScheme(
    primary = AccentCyan,
    onPrimary = Color(0xFF062033),
    secondary = AccentEmerald,
    onSecondary = Color(0xFF052E23),
    tertiary = AccentAmber,
    onTertiary = Color(0xFF332100),
    background = BgDark,
    onBackground = Color(0xFFF1F5F9),
    surface = SurfaceDark,
    onSurface = Color(0xFFF1F5F9),
    surfaceVariant = SurfaceVariantDark,
    onSurfaceVariant = Color(0xFF94A3B8),
    error = AccentRose,
    onError = Color(0xFF3B0814)
)

@Composable
fun PowerTetherTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = PowerTetherColorScheme,
        content = content
    )
}
