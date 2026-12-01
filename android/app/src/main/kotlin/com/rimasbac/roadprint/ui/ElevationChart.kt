package com.rimasbac.roadprint.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.rimasbac.roadprint.R
import com.rimasbac.roadprint.core.Profile
import com.rimasbac.roadprint.core.ProfilePoint
import com.rimasbac.roadprint.design.LocalPalette
import com.rimasbac.roadprint.design.RPCard
import com.rimasbac.roadprint.design.SectionTitle
import com.rimasbac.roadprint.design.TokenText
import com.rimasbac.roadprint.design.Tokens
import com.rimasbac.roadprint.design.style
import kotlin.math.abs
import kotlin.math.floor

/** The elevation card (iOS ElevationChartView): area fill, line, summit dot, ticks, scrubbing. */
@Composable
fun ElevationChart(profile: Profile) {
    val context = LocalContext.current
    val p = LocalPalette.current
    val haptics = LocalHapticFeedback.current
    val measurer = rememberTextMeasurer()
    val samples = remember(profile) { profile.series.flatten() }
    var scrub by remember { mutableStateOf<ProfilePoint?>(null) }
    val distSym = if (profile.distanceUnit == "mile") stringResource(R.string.unit_mi) else stringResource(R.string.unit_km)
    val distWord = if (profile.distanceUnit == "mile") stringResource(R.string.mile) else stringResource(R.string.unit_km)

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
                        Tokens.Type.axis, p.text, maxLines = 1)
                }
            }
            val baseline = profile.yTicks.firstOrNull()?.value ?: profile.yMin
            val top = maxOf(profile.yMax, baseline + 1)
            var lastUnit by remember { mutableStateOf(-1L) }
            fun pick(x: Float, width: Float) {
                val d = (x / width).coerceIn(0f, 1f) * profile.totalDistance
                val nearest = samples.minByOrNull { abs(it.distance - d) } ?: return
                scrub = nearest
                val unitIndex = floor(nearest.distance).toLong()
                if (unitIndex != lastUnit) { lastUnit = unitIndex; haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
            }
            Canvas(
                Modifier.fillMaxWidth().height(Tokens.Size.chartHeight.dp).padding(top = 16.dp)
                    .pointerInput(profile) {
                        detectDragGestures(onDragStart = { pick(it.x, size.width.toFloat()) }, onDragEnd = { scrub = null; lastUnit = -1 }, onDragCancel = { scrub = null; lastUnit = -1 }) { change, _ ->
                            pick(change.position.x, size.width.toFloat())
                        }
                    }
                    .pointerInput(profile) { detectTapGestures(onPress = { pick(it.x, size.width.toFloat()); tryAwaitRelease(); scrub = null; lastUnit = -1 }) },
            ) {
                val axisStyle = Tokens.Type.axis.style().copy(color = p.textSecondary)
                val labelRoom = 14.dp.toPx()
                val plotH = size.height - labelRoom
                fun x(d: Double) = (d / profile.totalDistance).toFloat() * size.width
                fun y(a: Double) = plotH - ((a - baseline) / (top - baseline)).toFloat() * plotH
                // Horizontal grid lines with y labels on the leading side.
                profile.yTicks.forEachIndexed { i, t ->
                    val yy = y(t.value)
                    drawLine(p.border, Offset(0f, yy), Offset(size.width, yy), strokeWidth = 1f)
                    val text = Format.tick(context, t.value, t.unit, t.isThousands, i == profile.yTicks.lastIndex)
                    drawText(measurer, text, Offset(0f, yy - measurer.measure(text, axisStyle).size.height), style = axisStyle)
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
                // chartDot is the dot's diameter (iOS Circle().frame(width: chartDot)); hidden while scrubbing.
                if (scrub == null) {
                    val summit = Offset(x(profile.summit.distance), y(profile.summit.altitude))
                    drawCircle(p.card, (Tokens.Size.chartDot / 2 + Tokens.Stroke.chartDotRing).dp.toPx(), summit)
                    drawCircle(p.route, (Tokens.Size.chartDot / 2).dp.toPx(), summit)
                }
                // X tick labels: first top-leading, last top-trailing, the rest centred.
                profile.xTicks.forEachIndexed { i, t ->
                    val text = Format.tick(context, t.value, t.unit, t.isThousands, i == profile.xTicks.lastIndex)
                    val w = measurer.measure(text, axisStyle).size.width
                    val xx = when (i) { 0 -> 0f; profile.xTicks.lastIndex -> size.width - w; else -> x(t.value) - w / 2 }
                    drawText(measurer, text, Offset(xx.coerceIn(0f, size.width - w), plotH + 2.dp.toPx()), style = axisStyle)
                }
                scrub?.let { s ->
                    val sx = x(s.distance)
                    drawLine(p.text.copy(alpha = Tokens.Opacity.scrubRule), Offset(sx, 0f), Offset(sx, plotH), strokeWidth = 1f)
                    drawCircle(p.route, (Tokens.Size.chartDot / 2).dp.toPx(), Offset(sx, y(s.altitude)))
                }
            }
        }
    }
}

/** Two children on one row (the second at the trailing edge, 8 dp apart), or stacked 4 dp apart when they don't fit. */
@Composable
private fun FitRow(content: @Composable () -> Unit) {
    androidx.compose.ui.layout.Layout(content) { measurables, constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val placeables = measurables.map { it.measure(loose) }
        val first = placeables.getOrNull(0)
        val second = placeables.getOrNull(1)
        val gap = 8.dp.roundToPx()
        if (first == null || second == null) {
            layout(constraints.maxWidth, first?.height ?: 0) { first?.place(0, 0) }
        } else if (first.width + gap + second.width <= constraints.maxWidth) {
            val height = maxOf(first.height, second.height)
            layout(constraints.maxWidth, height) {
                first.place(0, height - first.height)
                second.place(constraints.maxWidth - second.width, height - second.height)
            }
        } else {
            val stack = 4.dp.roundToPx()
            layout(constraints.maxWidth, first.height + stack + second.height) {
                first.place(0, 0)
                second.place(0, first.height + stack)
            }
        }
    }
}
