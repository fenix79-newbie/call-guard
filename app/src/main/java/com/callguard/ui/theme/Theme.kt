package com.callguard.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val Emerald = Color(0xFF3DDC97)
private val EmeraldDeep = Color(0xFF0E8F5B)
private val Charcoal = Color(0xFF121212)
private val CardDark = Color(0xFF1C1C1E)
private val CardRaised = Color(0xFF2C2C2E)

private val LightColors = lightColorScheme(
    primary = EmeraldDeep,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD7F6E8),
    onPrimaryContainer = Color(0xFF064E32),
    secondary = Color(0xFF1F6B4A),
    background = Color(0xFFF2F3F5),
    onBackground = Color(0xFF141416),
    surface = Color.White,
    onSurface = Color(0xFF141416),
    surfaceVariant = Color(0xFFE7E8EC),
    onSurfaceVariant = Color(0xFF5C5C66),
    outline = Color(0xFFD0D0D6),
    error = Color(0xFFB42318),
)

private val DarkColors = darkColorScheme(
    primary = Emerald,
    onPrimary = Color(0xFF003322),
    primaryContainer = Color(0xFF143D2C),
    onPrimaryContainer = Emerald,
    secondary = Color(0xFF8EE0B8),
    background = Charcoal,
    onBackground = Color(0xFFE8E8EA),
    surface = CardDark,
    onSurface = Color(0xFFE8E8EA),
    surfaceVariant = CardRaised,
    onSurfaceVariant = Color(0xFFB0B0B5),
    outline = Color(0xFF3A3A3C),
    error = Color(0xFFFF8A80),
)

@Composable
fun CallGuardTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) DarkColors else LightColors,
        content = content,
    )
}
