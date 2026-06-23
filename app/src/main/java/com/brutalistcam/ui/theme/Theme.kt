package com.brutalistcam.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * Global, settings-driven accent colour. Components read it through
 * [LocalAccent] so a single change in settings re-tints the shutter button,
 * active dial values and any other highlighted state across the whole app.
 */
val LocalAccent = staticCompositionLocalOf { AccentLimeDefault }

private val BrutalColorScheme = darkColorScheme(
    primary = BrutalWhite,
    onPrimary = BrutalBlack,
    background = BrutalBlack,
    onBackground = BrutalWhite,
    surface = BrutalBlack,
    onSurface = BrutalWhite,
    surfaceVariant = BrutalBlack,
    onSurfaceVariant = BrutalDim,
    outline = BrutalDivider,
)

@Composable
fun BrutalistCamTheme(
    accent: Color = AccentLimeDefault,
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(LocalAccent provides accent) {
        MaterialTheme(
            colorScheme = BrutalColorScheme,
            typography = BrutalTypography,
            content = content,
        )
    }
}
