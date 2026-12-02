package com.rimasbac.roadprint.ui

import android.graphics.BlurMaskFilter
import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rimasbac.roadprint.design.LocalPalette
import com.rimasbac.roadprint.design.TextScale
import com.rimasbac.roadprint.design.Tokens
import com.rimasbac.roadprint.design.style
import com.rimasbac.roadprint.design.text
import org.json.JSONArray
import org.json.JSONObject

/**
 * Draws the core's MapScene as iOS MapSceneRenderer does: layer by layer in `drawOrder`, in the current
 * theme. The scene is laid out in dp (RoadPrintCore Projection/MapScene.swift; shape as in
 * Fixtures/map-scene-i80-golden.json).
 */
@Composable
fun MapCanvas(
    scene: JSONObject, modifier: Modifier = Modifier, summitName: String? = null, summitAltitude: String? = null,
    description: String = "Route map",
    /** Only these layers of the scene's `drawOrder` (iOS MapSceneRenderer.only); null draws them all. */
    layers: Set<String>? = null,
    /** Drawn over the map, in scene points times `k` (the heat lines). */
    overlay: (DrawScope.(k: Float) -> Unit)? = null,
) {
    val measurer = rememberTextMeasurer()
    val p = LocalPalette.current
    Canvas(modifier.semantics { contentDescription = description }) {
        drawRect(p.background)
        val k = size.width / scene.getDouble("width").toFloat()
        fun pt(o: JSONObject) = Offset(o.getDouble("x").toFloat() * k, o.getDouble("y").toFloat() * k)
        fun line(points: JSONArray, close: Boolean, into: Path = Path()) = into.apply {
            for (i in 0 until points.length()) {
                val q = pt(points.getJSONObject(i))
                if (i == 0) moveTo(q.x, q.y) else lineTo(q.x, q.y)
            }
            if (close) close()
        }
        val outlines = scene.optJSONArray("outlines") ?: JSONArray()
        val routes = scene.optJSONArray("routes") ?: JSONArray()
        fun outlinePaths(kind: String): List<Path> = (0 until outlines.length()).map { outlines.getJSONObject(it) }
            .filter { it.getString("kind") == kind }
            .map { o -> Path().apply { fillType = PathFillType.EvenOdd; val r = o.getJSONArray("rings"); for (i in 0 until r.length()) line(r.getJSONArray(i), true, this) } }
        fun routePaths(kind: String): List<Path> = (0 until routes.length()).map { routes.getJSONObject(it) }
            .filter { it.getString("kind") == kind }.map { line(it.getJSONArray("points"), false) }
        val round = Stroke(Tokens.Stroke.route.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)

        val order = scene.optJSONArray("drawOrder") ?: JSONArray()
        for (i in 0 until order.length()) when (order.getString(i).takeIf { layers == null || it in layers }) {
            "landFill" -> outlinePaths("country").forEach { drawPath(it, p.land) }
            "regionBorders" -> outlinePaths("region").forEach { drawPath(it, p.border, style = Stroke(1f)) }
            "countryBorders" -> outlinePaths("country").forEach { drawPath(it, p.border, style = Stroke(Tokens.Stroke.countryBorder.dp.toPx())) }
            "routeGlow" -> if (p.routeGlow) drawIntoCanvas { c ->
                val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE; strokeWidth = Tokens.Stroke.routeGlow.dp.toPx(); strokeCap = Paint.Cap.ROUND
                    strokeJoin = Paint.Join.ROUND; color = p.route.copy(alpha = Tokens.Opacity.routeGlow).toArgb()
                    maskFilter = com.rimasbac.roadprint.share.gaussian(Tokens.Stroke.routeGlowBlur.dp.toPx())   // iOS blur radius ≈ Gaussian sigma
                }
                routePaths("recorded").forEach { c.nativeCanvas.drawPath(it.asAndroidPath(), glow) }
            }
            "route" -> {
                val dot = Tokens.Size.gapDotSpacing.dp.toPx()
                routePaths("gap").forEach {
                    drawPath(it, p.textSecondary, style = Stroke(Tokens.Stroke.gap.dp.toPx(), cap = StrokeCap.Round,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(0.01f, dot))))
                }
                routePaths("recorded").forEach {
                    if (!p.isNight) drawPath(it, p.routeEdge, style = Stroke((Tokens.Stroke.route + p.routeEdgeExtra).dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                    drawPath(it, p.route, style = round)
                }
            }
            "areaCircles" -> for (key in listOf("startArea", "endArea")) {
                val a = scene.optJSONObject(key) ?: continue
                val c = pt(a.getJSONObject("center"))
                val r = a.getDouble("radius").toFloat() * k
                val dash = Tokens.Size.areaDash.dp.toPx()
                drawCircle(p.route.copy(alpha = p.areaFillOpacity), r, c)
                drawCircle(if (p.isNight) p.route else p.routeEdge, r, c,
                    style = Stroke(Tokens.Stroke.areaCircle.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(dash, dash))))
                drawCircle(p.background, Tokens.Size.mapDotRadius.dp.toPx() + Tokens.Stroke.mapDotRing.dp.toPx(), c)
                drawCircle(p.route, Tokens.Size.mapDotRadius.dp.toPx(), c)
            }
            "summit" -> scene.optJSONObject("summit")?.let { s -> drawSummit(pt(s.getJSONObject("position")), p.text, if (p.summitOutlineOnBackground) p.background else p.land) }
            "labels" -> {
                val regionStyle = Tokens.Type.regionLabel.style().copy(color = p.textSecondary.copy(alpha = Tokens.Opacity.regionLabel), fontSize = (Tokens.Type.regionLabel.size / fontScale).sp)
                val labels = scene.optJSONArray("regionLabels") ?: JSONArray()
                for (j in 0 until labels.length()) {
                    val l = labels.getJSONObject(j)
                    val b = l.getJSONObject("bounds")
                    drawText(measurer, Tokens.Type.regionLabel.text(l.getString("text")), Offset(b.getDouble("x").toFloat() * k, b.getDouble("y").toFloat() * k), style = regionStyle)
                }
                // iOS clamps the map's type sizes at XXL.
                val mapLabelSize = (Tokens.Type.mapLabel.size * minOf(fontScale, TextScale.XX_LARGE) / fontScale).sp
                val areaStyle = Tokens.Type.mapLabel.style().copy(color = p.textSecondary, fontSize = mapLabelSize)
                for (key in listOf("startArea", "endArea")) {
                    val l = scene.optJSONObject(key)?.optJSONObject("label") ?: continue
                    val b = l.getJSONObject("bounds")
                    drawText(measurer, l.getString("text"), Offset(b.getDouble("x").toFloat() * k, b.getDouble("y").toFloat() * k), style = areaStyle)
                }
                val summit = scene.optJSONObject("summit")
                val bounds = summit?.optJSONObject("labelBounds")
                if (bounds != null && summitName != null) {
                    val nameStyle: TextStyle = Tokens.Type.mapLabel.style().copy(color = p.text, fontWeight = FontWeight.SemiBold, fontSize = mapLabelSize)
                    val at = Offset(bounds.getDouble("x").toFloat() * k, bounds.getDouble("y").toFloat() * k)
                    val nameSize = measurer.measure(summitName, nameStyle).size
                    drawText(measurer, summitName, at, style = nameStyle)
                    summitAltitude?.let {
                        drawText(measurer, it, Offset(at.x, at.y + nameSize.height + 2.dp.toPx()), style = areaStyle)
                    }
                }
            }
        }
        overlay?.invoke(this, k)
    }
}

private fun DrawScope.drawSummit(c: Offset, fill: androidx.compose.ui.graphics.Color, outline: androidx.compose.ui.graphics.Color) {
    val w = Tokens.Size.summitWidth.dp.toPx() / 2
    val h = Tokens.Size.summitHeight.dp.toPx()
    val tri = Path().apply { moveTo(c.x, c.y - h); lineTo(c.x - w, c.y); lineTo(c.x + w, c.y); close() }
    drawPath(tri, outline, style = Stroke(Tokens.Stroke.summitOutline.dp.toPx() * 2, join = StrokeJoin.Round))
    drawPath(tri, fill)
}

/** "Route map. Salt Lake City area to Sacramento area, through Utah, Nevada and California. Highest point 7,228 ft." */
fun mapDescription(context: android.content.Context, scene: JSONObject?, summitText: String?): String {
    val summary = scene?.optJSONObject("accessibilitySummary") ?: return context.getString(com.rimasbac.roadprint.R.string.route_map)
    val names = summary.optJSONArray("orderedRegionNames")?.let { a -> (0 until a.length()).map { a.getString(it) } } ?: emptyList()
    val list = android.icu.text.ListFormatter.getInstance().format(names)
    val parts = mutableListOf(context.getString(com.rimasbac.roadprint.R.string.map_a11y_route))
    val start = summary.optString("startName").ifEmpty { null }
    val end = summary.optString("endName").ifEmpty { null }
    if (start != null && end != null) parts += context.getString(com.rimasbac.roadprint.R.string.map_a11y_from_to, start, end, list)
    else if (names.isNotEmpty()) parts += context.getString(com.rimasbac.roadprint.R.string.map_a11y_through, list)
    if (scene.optJSONObject("summit") != null && summitText != null) parts += context.getString(com.rimasbac.roadprint.R.string.map_a11y_summit, summitText)
    return parts.joinToString(" ")
}
