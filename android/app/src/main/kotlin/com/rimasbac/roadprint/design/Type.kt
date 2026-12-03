package com.rimasbac.roadprint.design

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.rimasbac.roadprint.R

/** One text style from Design/tokens.json (`type.*`), generated into [Tokens.Type]. */
data class TypeToken(
    val family: String,
    val weight: Int,
    val size: Float,
    val tracking: Float,
    val upper: Boolean,
    val fixed: Boolean,
)

/** The bundled fonts (App/Resources/Fonts, copied at build time), as on iOS (RPFont). */
object Fonts {
    val inter = FontFamily(
        Font(R.font.inter_400, FontWeight.Normal),
        Font(R.font.inter_500, FontWeight.Medium),
        Font(R.font.inter_600, FontWeight.SemiBold),
        Font(R.font.inter_700, FontWeight.Bold),
    )
    val barlowCondensed = FontFamily(
        Font(R.font.barlowcondensed_600, FontWeight.SemiBold),
        Font(R.font.barlowcondensed_700, FontWeight.Bold),
    )

    fun family(name: String): FontFamily = if (name == "Barlow Condensed") barlowCondensed else inter
}

/**
 * A Compose style for a token. Tracking (points on iOS) becomes em of the font size. Barlow numbers always
 * use tabular figures (iOS statNumber is monospacedDigit); [tabular] adds them to Inter text too.
 */
fun TypeToken.style(tabular: Boolean = false): TextStyle = TextStyle(
    fontFamily = Fonts.family(family),
    fontWeight = FontWeight(weight),
    fontSize = size.sp,
    letterSpacing = if (tracking == 0f) TextStyle.Default.letterSpacing else (tracking / size).em,
    fontFeatureSettings = if (tabular || family == "Barlow Condensed") "tnum" else null,
)

/** Applies the token's case (iOS `textCase`). */
fun TypeToken.text(s: String): String = if (upper) s.uppercase() else s
