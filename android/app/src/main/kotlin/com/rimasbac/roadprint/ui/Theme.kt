package com.rimasbac.roadprint.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import com.rimasbac.roadprint.design.LocalPalette
import com.rimasbac.roadprint.design.Palette

/** Night in dark mode, Day in light mode (iOS follows the system the same way). */
@Composable
fun RoadPrintTheme(forceNight: Boolean = false, content: @Composable () -> Unit) {
    val p = if (forceNight || isSystemInDarkTheme()) Palette.night else Palette.day
    val scheme = if (p.isNight) {
        darkColorScheme(primary = p.buttonPrimary, onPrimary = p.buttonPrimaryLabel, background = p.background,
            onBackground = p.text, surface = p.card, onSurface = p.text, surfaceContainer = p.card,
            surfaceContainerHigh = p.card, onSurfaceVariant = p.textSecondary, outline = p.border)
    } else {
        lightColorScheme(primary = p.buttonPrimary, onPrimary = p.buttonPrimaryLabel, background = p.background,
            onBackground = p.text, surface = p.card, onSurface = p.text, surfaceContainer = p.card,
            surfaceContainerHigh = p.card, onSurfaceVariant = p.textSecondary, outline = p.border)
    }
    CompositionLocalProvider(LocalPalette provides p) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}
