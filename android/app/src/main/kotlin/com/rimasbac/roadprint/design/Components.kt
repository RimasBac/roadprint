package com.rimasbac.roadprint.design

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

// iOS design components (App/Design: RPButtonStyle, RPCard, RPStat, RPNumberStat, RPSectionTitle).

/**
 * Text in a token style, with the token's upper-casing. A line-limited text ends in an ellipsis, as iOS
 * truncates. [tabular] gives Inter text tabular figures (iOS `.monospacedDigit()`).
 */
@Composable
fun TokenText(
    text: String,
    token: TypeToken,
    color: Color = LocalPalette.current.text,
    modifier: Modifier = Modifier,
    align: TextAlign? = null,
    maxLines: Int = Int.MAX_VALUE,
    tabular: Boolean = false,
) {
    Text(token.text(text), modifier = modifier, color = color, style = token.style(tabular), textAlign = align,
        maxLines = maxLines, overflow = TextOverflow.Ellipsis)
}

/** Full width, min height 50, radius 14, padding 16 × 8. Pressed: scale 0.97, opacity 0.85. Disabled 0.4. */
@Composable
private fun RPButton(label: String, primary: Boolean, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val p = LocalPalette.current
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    // Reduce Motion: no press scale (iOS RPButtonSurface); the opacity still changes.
    val still = reduceMotion()
    val scale by androidx.compose.animation.core.animateFloatAsState(if (pressed && enabled && !still) 0.97f else 1f,
        androidx.compose.animation.core.tween(150), label = "press scale")
    val pressAlpha by androidx.compose.animation.core.animateFloatAsState(if (pressed) 0.85f else 1f,
        androidx.compose.animation.core.tween(150), label = "press alpha")
    val shape = RoundedCornerShape(Tokens.Radius.button.dp)
    Box(
        modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = Tokens.Size.buttonHeight.dp)
            .scale(scale)
            .alpha(if (!enabled) Tokens.Opacity.disabled else pressAlpha)
            .background(if (primary) p.buttonPrimary else p.card, shape)
            .then(if (!primary && p.cardBorder) Modifier.border(BorderStroke(1.dp, p.border), shape) else Modifier)
            .clickable(interactionSource = source, indication = null, enabled = enabled, onClick = onClick)
            .padding(horizontal = Tokens.Space.l.dp, vertical = Tokens.Space.s.dp),
        contentAlignment = Alignment.Center,
    ) {
        TokenText(label, Tokens.Type.button, if (primary) p.buttonPrimaryLabel else p.text, align = TextAlign.Center)
    }
}

@Composable
fun PrimaryButton(label: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) =
    RPButton(label, primary = true, enabled = enabled, modifier = modifier, onClick = onClick)

@Composable
fun SecondaryButton(label: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) =
    RPButton(label, primary = false, enabled = enabled, modifier = modifier, onClick = onClick)

/** `card` fill, radius 20, hairline border in the Day theme only. */
@Composable
fun RPCard(modifier: Modifier = Modifier, padding: Dp = Tokens.Space.l.dp, content: @Composable ColumnScope.() -> Unit) {
    val p = LocalPalette.current
    val shape = RoundedCornerShape(Tokens.Radius.card.dp)
    Column(
        modifier
            .fillMaxWidth()
            .background(p.card, shape)
            .then(if (p.cardBorder) Modifier.border(BorderStroke(1.dp, p.border), shape) else Modifier)
            .padding(padding),
        content = content,
    )
}

/** cardTitle style: uppercase, tracking 0.8, secondary. */
@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) =
    TokenText(text, Tokens.Type.cardTitle, LocalPalette.current.textSecondary, modifier)

/**
 * Value (statNumber) over label (statLabel, secondary), spacing 2. The value shrinks to fit on one line rather
 * than clip; the label may wrap to a second line, as on iOS, before it shrinks.
 */
@Composable
fun NumberStat(value: String, label: String, modifier: Modifier = Modifier, minScale: Float = 0.6f) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        ShrinkText(value, Tokens.Type.statNumber, minScale = minScale)
        ShrinkText(label, Tokens.Type.statLabel, LocalPalette.current.textSecondary, minScale = minScale, maxLines = 2)
    }
}

/** Label (statLabel, secondary) above value (statNumber), spacing 4. */
@Composable
fun LabelStat(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(Tokens.Space.xs.dp)) {
        TokenText(label, Tokens.Type.statLabel, LocalPalette.current.textSecondary)
        TokenText(value, Tokens.Type.statNumber)
    }
}

/** A settings row: label + trailing content. Padding 16 × 8, min height 44. */
@Composable
fun SettingsRow(label: String, labelColor: Color = LocalPalette.current.text, onClick: (() -> Unit)? = null, onClickLabel: String? = null,
                enabled: Boolean = true, trailing: @Composable RowScope.() -> Unit = {}) {
    Row(
        Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = Tokens.Size.minTouch.dp)
            .alpha(if (enabled) 1f else Tokens.Opacity.disabled)
            .then(if (onClick != null) Modifier.clickable(enabled = enabled, onClickLabel = onClickLabel, onClick = onClick) else Modifier)
            .padding(horizontal = Tokens.Space.l.dp, vertical = Tokens.Space.s.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TokenText(label, Tokens.Type.body, labelColor, Modifier.weight(1f))
        Spacer(Modifier.width(Tokens.Space.m.dp))
        trailing()
    }
}

/** 1 pt `border` divider inset 16 on the leading side. */
@Composable
fun RowDivider() {
    Box(Modifier.padding(start = Tokens.Space.l.dp).fillMaxWidth().height(1.dp).background(LocalPalette.current.border))
}
