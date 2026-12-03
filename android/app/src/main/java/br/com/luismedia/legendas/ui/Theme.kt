package br.com.luismedia.legendas.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val Accent = Color(0xFF818CF8)
val AccentStrong = Color(0xFF6366F1)
val Bg = Color(0xFF0B0C12)
val Surface1 = Color(0xFF141623)
val Surface2 = Color(0xFF1E2133)
val Muted = Color(0xFF9AA0B8)

@Composable
fun LuisTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Accent, onPrimary = Color.White, primaryContainer = AccentStrong,
            background = Bg, surface = Surface1, surfaceVariant = Surface2, onSurface = Color(0xFFECEEF7),
            onSurfaceVariant = Muted, secondaryContainer = Surface2, onSecondaryContainer = Color.White,
        ),
        content = content,
    )
}
