package com.rimasbac.roadprint.design

import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

// Layout helpers for large text, as iOS: ViewThatFits, minimumScaleFactor, Dynamic Type sizes, Reduce Motion.

/**
 * iOS Dynamic Type sizes as Android font scales. Android's steps are 0.85, 1, 1.15, 1.3, 1.5, 1.8, 2.
 * XXL is about 1.3, the accessibility sizes start about 1.5, and accessibility3 about 1.8.
 */
object TextScale {
    const val XX_LARGE = 1.3f
    const val ACCESSIBILITY = 1.5f
    const val ACCESSIBILITY3 = 1.8f
}

/** True when the text size is at least [scale] (one of [TextScale]). */
@Composable
fun textScaleAtLeast(scale: Float): Boolean = LocalDensity.current.fontScale >= scale - 0.01f

/** iOS Reduce Motion: the animator duration scale is 0 ("Remove animations"). */
@Composable
fun reduceMotion(): Boolean {
    val context = LocalContext.current
    return remember(context) {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
}

/**
 * iOS ViewThatFits(in: .horizontal) with two options: [fits] if its ideal (unwrapped) width fits the width
 * offered, otherwise [otherwise]. Only the chosen option is measured and placed.
 */
@Composable
fun FitsOr(modifier: Modifier = Modifier, fits: @Composable () -> Unit, otherwise: @Composable () -> Unit) {
    Layout(contents = listOf(fits, otherwise), modifier = modifier) { (first, second), constraints ->
        val ideal = first.maxOfOrNull { it.maxIntrinsicWidth(Constraints.Infinity) } ?: 0
        val chosen = if (!constraints.hasBoundedWidth || ideal <= constraints.maxWidth) first else second
        val placeables = chosen.map { it.measure(constraints) }
        val width = (placeables.maxOfOrNull { it.width } ?: 0).coerceIn(constraints.minWidth, constraints.maxWidth)
        val height = (placeables.maxOfOrNull { it.height } ?: 0).coerceIn(constraints.minHeight, constraints.maxHeight)
        layout(width, height) { placeables.forEach { it.place(0, 0) } }
    }
}

/**
 * Two children on one row, or stacked when they don't fit (iOS ViewThatFits over an HStack and a VStack).
 * On the row they share the first text baseline (top-aligned when [baseline] is false), [gap] apart; with
 * [trailing] the second sits at the trailing edge (an HStack with a Spacer). Stacked they are [stackGap] apart.
 */
@Composable
fun FitRow(
    modifier: Modifier = Modifier,
    gap: Dp = Tokens.Space.s.dp,
    stackGap: Dp = Tokens.Space.xs.dp,
    trailing: Boolean = true,
    baseline: Boolean = true,
    content: @Composable () -> Unit,
) {
    Layout(content, modifier) { measurables, constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val placeables = measurables.map { it.measure(loose) }
        val first = placeables.getOrNull(0)
        val second = placeables.getOrNull(1)
        val gapPx = gap.roundToPx()
        val rowWidth = if (trailing && constraints.hasBoundedWidth) constraints.maxWidth
        else (first?.width ?: 0) + gapPx + (second?.width ?: 0)
        if (first == null || second == null) {
            layout(first?.width ?: 0, first?.height ?: 0) { first?.place(0, 0) }
        } else if (first.width + gapPx + second.width <= constraints.maxWidth) {
            val b1 = first[FirstBaseline]
            val b2 = second[FirstBaseline]
            val aligned = baseline && b1 != AlignmentLine.Unspecified && b2 != AlignmentLine.Unspecified
            val above = if (aligned) max(b1, b2) else 0
            val y1 = if (aligned) above - b1 else 0
            val y2 = if (aligned) above - b2 else 0
            val height = max(y1 + first.height, y2 + second.height)
            val x2 = if (trailing) rowWidth - second.width else first.width + gapPx
            layout(rowWidth.coerceIn(constraints.minWidth, constraints.maxWidth), height) {
                first.place(0, y1)
                second.place(x2, y2)
            }
        } else {
            val stack = stackGap.roundToPx()
            val width = max(first.width, second.width).coerceIn(constraints.minWidth, constraints.maxWidth)
            layout(width, first.height + stack + second.height) {
                first.place(0, 0)
                second.place(0, first.height + stack)
            }
        }
    }
}

/**
 * Text that shrinks to fit (iOS lineLimit + minimumScaleFactor): drawn at full size if it fits in [maxLines],
 * otherwise scaled down as far as [minScale]; past that it ends in an ellipsis. Its ideal width is the
 * full-size width, so [FitsOr] still sees how wide it wants to be.
 */
@Composable
fun ShrinkText(
    text: String,
    token: TypeToken,
    color: Color = LocalPalette.current.text,
    modifier: Modifier = Modifier,
    minScale: Float = 0.6f,
    maxLines: Int = 1,
    tabular: Boolean = false,
) {
    val measurer = rememberTextMeasurer()
    val shown = token.text(text)
    val style = token.style(tabular)
    Layout({ TokenText(text, token, color, maxLines = maxLines, tabular = tabular) }, modifier) { measurables, constraints ->
        val child = measurables.single()
        var scale = 1f
        if (constraints.hasBoundedWidth) {
            fun overflows(s: Float) = measurer.measure(
                shown, style, overflow = TextOverflow.Clip, maxLines = maxLines,
                constraints = Constraints(maxWidth = ceil(constraints.maxWidth / s).toInt()),
            ).hasVisualOverflow
            while (scale > minScale && overflows(scale)) scale = max(minScale, scale - 0.02f)
        }
        val inner = if (constraints.hasBoundedWidth) Constraints(maxWidth = ceil(constraints.maxWidth / scale).toInt())
        else Constraints()
        val placeable = child.measure(inner)
        val width = ceil(placeable.width * scale).toInt().coerceIn(constraints.minWidth, constraints.maxWidth)
        val height = ceil(placeable.height * scale).toInt().coerceIn(constraints.minHeight, constraints.maxHeight)
        val base = placeable[FirstBaseline]
        val lines: Map<AlignmentLine, Int> = if (base == AlignmentLine.Unspecified) emptyMap() else mapOf(FirstBaseline to (base * scale).roundToInt())
        layout(width, height, lines) {
            if (scale == 1f) placeable.place(0, 0)
            else placeable.placeWithLayer(0, 0) { scaleX = scale; scaleY = scale; transformOrigin = TransformOrigin(0f, 0f) }
        }
    }
}
