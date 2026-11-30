package com.callguard.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val Teal = Color(0xFF0F6E6E)
private val TealDark = Color(0xFF8ED4CF)
private val Ink = Color(0xFF14221F)
private val Mist = Color(0xFFF3F7F6)
private val Coral = Color(0xFFB42318)

private val LightColors = lightColorScheme(
    primary = Teal,
    onPrimary = Color.White,
    secondary = Color(0xFF3D6B66),
    background = Mist,
    surface = Color.White,
    onBackground = Ink,
    onSurface = Ink,
    error = Coral,
)

private val DarkColors = darkColorScheme(
    primary = TealDark,
    onPrimary = Color(0xFF003230),
    secondary = Color(0xFFB7CCC8),
    background = Color(0xFF101615),
    surface = Color(0xFF1A2422),
    error = Color(0xFFFFB4AB),
)

@Composable
fun CallGuardTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) DarkColors else LightColors,
        content = content,
    )
}
