package com.maty.gastos.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val Light = lightColorScheme(
    primary = Color(0xFF1B6B4A),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFB7F1D0),
    onPrimaryContainer = Color(0xFF002114),
    secondary = Color(0xFF4D6357),
    background = Color(0xFFF6FBF5),
    surface = Color(0xFFF6FBF5),
)

private val Dark = darkColorScheme(
    primary = Color(0xFF9BD4B4),
    onPrimary = Color(0xFF003824),
    primaryContainer = Color(0xFF00513A),
    onPrimaryContainer = Color(0xFFB7F1D0),
    secondary = Color(0xFFB3CCBD),
    background = Color(0xFF101512),
    surface = Color(0xFF101512),
)

@Composable
fun GastosTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) Dark else Light, content = content)
}
