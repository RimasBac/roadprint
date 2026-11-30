package com.rimasbac.roadprint.design

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * One theme's colours and drawing switches (iOS `Color.RP` + `RPTheme.Draw`). Night follows the phone's
 * dark mode, Day its light mode, as on iOS. Share cards use [night] or [day] directly, whatever the theme.
 */
data class Palette(
    val isNight: Boolean,
    val accentText: Color,
    val background: Color,
    val border: Color,
    val buttonPrimary: Color,
    val buttonPrimaryLabel: Color,
    val card: Color,
    val land: Color,
    val route: Color,
    val routeEdge: Color,
    val text: Color,
    val textSecondary: Color,
    val heat: List<Color>,
    val areaFillOpacity: Float,
    val cardBorder: Boolean,
    val elevationFillOpacity: Float,
    val routeEdgeExtra: Float,
    val routeGlow: Boolean,
    val summitOutlineOnBackground: Boolean,
) {
    companion object {
        val night = with(Tokens.Night) {
            Palette(
                isNight = true, accentText = accentText, background = background, border = border,
                buttonPrimary = buttonPrimary, buttonPrimaryLabel = buttonPrimaryLabel, card = card, land = land,
                route = route, routeEdge = route, text = text, textSecondary = textSecondary,
                heat = listOf(heat1, heat2, heat3, heat4, heat5),
                areaFillOpacity = Tokens.DrawNight.areaFillOpacity, cardBorder = Tokens.DrawNight.cardBorder,
                elevationFillOpacity = Tokens.DrawNight.elevationFillOpacity, routeEdgeExtra = Tokens.DrawNight.routeEdgeExtra,
                routeGlow = Tokens.DrawNight.routeGlow, summitOutlineOnBackground = Tokens.DrawNight.summitOutlineOnBackground,
            )
        }
        val day = with(Tokens.Day) {
            Palette(
                isNight = false, accentText = accentText, background = background, border = border,
                buttonPrimary = buttonPrimary, buttonPrimaryLabel = buttonPrimaryLabel, card = card, land = land,
                route = route, routeEdge = routeEdge, text = text, textSecondary = textSecondary,
                heat = listOf(heat1, heat2, heat3, heat4, heat5),
                areaFillOpacity = Tokens.DrawDay.areaFillOpacity, cardBorder = Tokens.DrawDay.cardBorder,
                elevationFillOpacity = Tokens.DrawDay.elevationFillOpacity, routeEdgeExtra = Tokens.DrawDay.routeEdgeExtra,
                routeGlow = Tokens.DrawDay.routeGlow, summitOutlineOnBackground = Tokens.DrawDay.summitOutlineOnBackground,
            )
        }
    }
}

val LocalPalette = staticCompositionLocalOf { Palette.night }
