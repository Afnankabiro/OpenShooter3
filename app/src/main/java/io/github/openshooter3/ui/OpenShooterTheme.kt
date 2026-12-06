package io.github.openshooter3.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object FantechColors {
    val Red = Color(0xFFE50012)
    val RedDark = Color(0xFFB5000E)
    val BgCanvas = Color(0xFF141519)
    val BgPanel = Color(0xFF212227)
    val BgCard = Color(0xFF2B2C32)
    val BgElevated = Color(0xFF363840)
    val Border = Color(0xFF494B54)
    val TextPrimary = Color(0xFFF2F2F4)
    val TextMuted = Color(0xFFA2A6B2)
    val Green = Color(0xFF4CAF50)
    val Amber = Color(0xFFFFB300)
}

private val FantechDarkPalette = darkColorScheme(
    primary = FantechColors.Red,
    onPrimary = Color.White,
    primaryContainer = FantechColors.RedDark,
    onPrimaryContainer = Color.White,
    secondary = Color(0xFF40C4FF),
    background = FantechColors.BgCanvas,
    surface = FantechColors.BgPanel,
    surfaceVariant = FantechColors.BgCard,
    outline = FantechColors.Border,
    onBackground = FantechColors.TextPrimary,
    onSurface = FantechColors.TextPrimary,
    onSurfaceVariant = FantechColors.TextMuted
)

@Composable
fun OpenShooterTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = FantechDarkPalette,
        content = content
    )
}
