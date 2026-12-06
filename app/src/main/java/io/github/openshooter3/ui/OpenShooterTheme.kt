package io.github.openshooter3.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val DarkPalette = darkColorScheme(
    primary = Color(0xFFFF5252),
    onPrimary = Color.White,
    secondary = Color(0xFF40C4FF),
    background = Color(0xFF0E1116),
    surface = Color(0xFF171B22),
    surfaceVariant = Color(0xFF212731),
    onBackground = Color(0xFFF2F4F8),
    onSurface = Color(0xFFF2F4F8),
    onSurfaceVariant = Color(0xFFA0AAB8)
)

@Composable
fun OpenShooterTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DarkPalette,
        content = content
    )
}
