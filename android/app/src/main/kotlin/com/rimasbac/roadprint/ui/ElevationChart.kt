package com.rimasbac.roadprint.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.rimasbac.roadprint.R
import com.rimasbac.roadprint.core.Profile
import com.rimasbac.roadprint.core.ProfilePoint
import com.rimasbac.roadprint.design.FitRow
import com.rimasbac.roadprint.design.LocalPalette
import com.rimasbac.roadprint.design.RPCard
import com.rimasbac.roadprint.design.SectionTitle
import com.rimasbac.roadprint.design.TextScale
import com.rimasbac.roadprint.design.TokenText
import com.rimasbac.roadprint.design.Tokens
import com.rimasbac.roadprint.design.style
import com.rimasbac.roadprint.design.textScaleAtLeast
import kotlin.math.abs
import kotlin.math.floor

/** The elevation card (iOS ElevationChartView): area fill, line, summit dot, ticks, scrubbing. */
@Composable
fun ElevationChart(profile: Profile) {
    val context = LocalContext.current
    val p = LocalPalette.current
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val measurer = rememberTextMeasurer()
    val samples = remember(profile) { profile.series.flatten() }
    // The finger's sample, and the last one, which stays drawn while the rule fades out.
    var scrub by remember { mutableStateOf<ProfilePoint?>(null) }
    var lastScrub by remember { mutableStateOf<ProfilePoint?>(null) }
    // iOS animates the scrub rule, its dot and the summit dot over RPMotion.fast (0.15 s).
    val scrubAlpha by animateFloatAsState(if (scrub != null) 1f else 0f, tween(150), label = "scrub")
    val distSym = if (profile.distanceUnit == "mile") stringResource(R.string.unit_mi) else stringResource(R.string.unit_km)
    val distWord = if (profile.distanceUnit == "mile") stringResource(R.string.mile) else stringResource(R.string.unit_km)
    // 140 dp, 180 from XXL text up; at accessibility sizes only the lowest and highest y labels, so they never overlap.
    val chartHeight = if (textScaleAtLeast(TextScale.XX_LARGE)) Tokens.Size.chartHeightLarge else Tokens.Size.chartHeight
    val fewTicks = textScaleAtLeast(TextScale.ACCESSIBILITY)

    RPCard {
        Column(verticalArrangement = Arrangement.spacedBy(Tokens.Space.m.dp)) {
            // iOS ViewThatFits: title and detail on one row, the detail below when they don't fit.
            FitRow {
                SectionTitle(stringResource(R.string.elevation))
                val s = scrub
                if (s == null) {
                    // The summit as everywhere else: whole metres first, then feet.
                    val summitValue = if (profile.altitudeUnit == "foot") Math.round(profile.summit.altitude * 0.3048) / 0.3048 else profile.summit.altitude
                    TokenText(stringResource(R.string.highest_point_line, Format.altitude(context, summitValue, profile.altitudeUnit),
                        distWord, Format.grouped(Math.round(profile.summit.distance).toInt())), Tokens.Type.axis, p.textSecondary, maxLines = 1)
                } else {
                    TokenText("${Format.grouped(Math.round(s.distance).toInt())} $distSym · ${Format.altitude(context, s.altitude, profile.altitudeUnit)}",
                        Tokens.Type.axis, p.text, maxLines = 1, tabular = true)
                }
            }
            val baseline = profile.yTicks.firstOrNull()?.value ?: profile.yMin
            val top = maxOf(profile.yMax, baseline + 1)
            val axisStyle = Tokens.Type.axis.style().copy(color = p.textSecondary)
            // Y labels on the leading side, as iOS Charts: the plot starts after the widest label.
            val yLabels = remember(profile, fewTicks, axisStyle, density) {
                profile.yTicks.indices
                    .filter { !fewTicks || it == 0 || it == profile.yTicks.lastIndex }
                    .map { i ->
                        val t = profile.yTicks[i]
                        t to measurer.measure(Format.tick(context, t.value, t.unit, t.isThousands, i == profile.yTicks.lastIndex), axisStyle)
                    }
            }
            val xLabels = remember(profile, axisStyle, density) {
                profile.xTicks.mapIndexed { i, t ->
                    t to measurer.measure(Format.tick(context, t.value, t.unit, t.isThousands, i == profile.xTicks.lastIndex), axisStyle)
                }
            }
            val labelGap = with(density) { Tokens.Space.xs.dp.toPx() }
            val plotLeft = (yLabels.maxOfOrNull { it.second.size.width } ?: 0) + if (yLabels.isEmpty()) 0f else labelGap
            var lastUnit by remember { mutableStateOf(-1L) }
            fun pick(x: Float, width: Float) {
                val d = ((x - plotLeft) / (width - plotLeft)).coerceIn(0f, 1f) * profile.totalDistance
                val nearest = samples.minByOrNull { abs(it.distance - d) } ?: return
                scrub = nearest
                lastScrub = nearest
                val unitIndex = floor(nearest.distance).toLong()
                if (unitIndex != lastUnit) { lastUnit = unitIndex; haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
            }
            fun release() { scrub = null; lastUnit = -1 }
            Canvas(
                // Room above the plot for the top label, clear of the title (iOS padding top 16).
                Modifier.fillMaxWidth().padding(top = 16.dp).height(chartHeight.dp)
                    .pointerInput(profile, plotLeft) {
                        detectDragGestures(onDragStart = { pick(it.x, size.width.toFloat()) }, onDragEnd = { release() }, onDragCancel = { release() }) { change, _ ->
                            pick(change.position.x, size.width.toFloat())
                        }
                    }
                    .pointerInput(profile, plotLeft) { detectTapGestures(onPress = { pick(it.x, size.width.toFloat()); tryAwaitRelease(); release() }) },
            ) {
                val labelRoom = (xLabels.maxOfOrNull { it.second.size.height } ?: 0) + 2.dp.toPx()
                val plotW = size.width - plotLeft
                val plotH = size.height - labelRoom
                fun x(d: Double) = plotLeft + (d / profile.totalDistance).toFloat() * plotW
                fun y(a: Double) = plotH - ((a - baseline) / (top - baseline)).toFloat() * plotH
                // Horizontal grid lines across the plot, each label centred on its line.
                for ((t, label) in yLabels) {
                    val yy = y(t.value)
                    drawLine(p.border, Offset(plotLeft, yy), Offset(size.width, yy), strokeWidth = 1f)
                    drawText(label, topLeft = Offset(plotLeft - labelGap - label.size.width, yy - label.size.height / 2f))
                }
                for (series in profile.series) {
                    if (series.size < 2) continue
                    val line = Path().apply { series.forEachIndexed { i, s -> if (i == 0) moveTo(x(s.distance), y(s.altitude)) else lineTo(x(s.distance), y(s.altitude)) } }
                    val area = Path().apply {
                        addPath(line)
                        lineTo(x(series.last().distance), y(baseline)); lineTo(x(series.first().distance), y(baseline)); close()
                    }
                    drawPath(area, Brush.verticalGradient(listOf(p.route.copy(alpha = p.elevationFillOpacity), p.route.copy(alpha = 0f)), endY = plotH))
                    drawPath(line, p.route, style = Stroke(Tokens.Stroke.chartLine.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
                // chartDot is the dot's diameter (iOS Circle().frame(width: chartDot)); it fades out while scrubbing.
                if (scrubAlpha < 1f) {
                    val summit = Offset(x(profile.summit.distance), y(profile.summit.altitude))
                    drawCircle(p.card, (Tokens.Size.chartDot / 2 + Tokens.Stroke.chartDotRing).dp.toPx(), summit, alpha = 1f - scrubAlpha)
                    drawCircle(p.route, (Tokens.Size.chartDot / 2).dp.toPx(), summit, alpha = 1f - scrubAlpha)
                }
                // X tick labels: first top-leading, last top-trailing, the rest centred. A middle label that would
                // run into a neighbour is left out, as Swift Charts resolves label collisions.
                val starts = xLabels.mapIndexed { i, (t, label) ->
                    val w = label.size.width
                    val xx = when (i) { 0 -> plotLeft; xLabels.lastIndex -> size.width - w; else -> x(t.value) - w / 2 }
                    xx.coerceIn(0f, maxOf(0f, size.width - w))
                }
                val room = Tokens.Space.xs.dp.toPx()
                var shownEnd = Float.NEGATIVE_INFINITY
                xLabels.forEachIndexed { i, (_, label) ->
                    val start = starts[i]
                    val end = start + label.size.width
                    val last = i == xLabels.lastIndex
                    val clearOfLast = last || end + room <= starts.last()
                    if (i == 0 || last || (start >= shownEnd + room && clearOfLast)) {
                        drawText(label, topLeft = Offset(start, plotH + 2.dp.toPx()))
                        shownEnd = end
                    }
                }
                val s = scrub ?: lastScrub
                if (s != null && scrubAlpha > 0f) {
                    val sx = x(s.distance)
                    drawLine(p.text.copy(alpha = Tokens.Opacity.scrubRule * scrubAlpha), Offset(sx, 0f), Offset(sx, plotH), strokeWidth = 1f)
                    drawCircle(p.route, (Tokens.Size.chartDot / 2).dp.toPx(), Offset(sx, y(s.altitude)), alpha = scrubAlpha)
                }
            }
        }
    }
}
