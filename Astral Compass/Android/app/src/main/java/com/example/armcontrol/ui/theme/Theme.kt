package com.example.armcontrol.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// Deep-space dark palette with a soft indigo accent; light mode stays close to Material defaults.
private val DarkColors = darkColorScheme(
    primary = Color(0xFF9FA8FF),
    onPrimary = Color(0xFF111A66),
    secondaryContainer = Color(0xFF2A3057),
    onSecondaryContainer = Color(0xFFDDE1FF),
    background = Color(0xFF0E1120),
    onBackground = Color(0xFFE4E5F2),
    surface = Color(0xFF12152A),
    onSurface = Color(0xFFE4E5F2),
    surfaceVariant = Color(0xFF232743),
    onSurfaceVariant = Color(0xFFB9BCD6),
    outline = Color(0xFF6B7096)
)
private val LightColors = lightColorScheme(
    primary = Color(0xFF3F51B5)
)

@Composable
fun ArmControlTheme(content: @Composable () -> Unit) {
    val colors = if (isSystemInDarkTheme()) DarkColors else LightColors
    MaterialTheme(colorScheme = colors, content = content)
}
