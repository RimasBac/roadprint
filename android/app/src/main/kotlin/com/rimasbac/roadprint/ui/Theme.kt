package com.rimasbac.roadprint.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import com.rimasbac.roadprint.design.Tokens

/** RoadPrint's night theme (Design/tokens.json via the generated Tokens). Day theme comes later. */
@Composable
fun RoadPrintTheme(content: @Composable () -> Unit) {
    val n = Tokens.Night
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = n.buttonPrimary,
            onPrimary = n.buttonPrimaryLabel,
            background = n.background,
            onBackground = n.text,
            surface = n.card,
            onSurface = n.text,
            surfaceContainer = n.card,
            onSurfaceVariant = n.textSecondary,
            outline = n.border,
        ),
        content = content,
    )
}
