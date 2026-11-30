package com.rimasbac.roadprint.ui

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rimasbac.roadprint.design.Tokens
import org.json.JSONArray
import org.json.JSONObject

/**
 * Draws the core's MapScene (RoadPrintCore Projection/MapScene.swift; shape as in
 * Fixtures/map-scene-i80-golden.json). The scene is laid out in dp; this only scales and paints it,
 * layer by layer in `drawOrder`.
 */
@Composable
fun MapCanvas(scene: JSONObject, modifier: Modifier = Modifier) {
    val measurer = rememberTextMeasurer()
    val n = Tokens.Night
    Canvas(modifier) {
        val k = size.width / scene.getDouble("width").toFloat()
        fun p(o: JSONObject) = Offset(o.getDouble("x").toFloat() * k, o.getDouble("y").toFloat() * k)
        fun path(points: JSONArray, close: Boolean) = Path().apply {
            for (i in 0 until points.length()) {
                val pt = p(points.getJSONObject(i))
                if (i == 0) moveTo(pt.x, pt.y) else lineTo(pt.x, pt.y)
            }
            if (close) close()
        }
        val outlines = scene.optJSONArray("outlines") ?: JSONArray()
        val routes = scene.optJSONArray("routes") ?: JSONArray()
        fun eachOutline(kind: String, draw: DrawScope.(Path) -> Unit) {
            for (i in 0 until outlines.length()) {
                val o = outlines.getJSONObject(i)
                if (o.getString("kind") != kind) continue
                val rings = o.getJSONArray("rings")
                for (r in 0 until rings.length()) draw(path(rings.getJSONArray(r), close = true))
            }
        }
        fun eachRoute(kind: String, draw: DrawScope.(Path) -> Unit) {
            for (i in 0 until routes.length()) {
                val r = routes.getJSONObject(i)
                if (r.getString("kind") == kind) draw(path(r.getJSONArray("points"), close = false))
            }
        }
        fun label(l: JSONObject?) {
            if (l == null) return
            val b = l.getJSONObject("bounds")
            drawText(measurer, l.getString("text"), topLeft = Offset(b.getDouble("x").toFloat() * k, b.getDouble("y").toFloat() * k),
                style = TextStyle(color = n.textSecondary, fontSize = 11.sp))
        }
        val order = scene.optJSONArray("drawOrder") ?: JSONArray()
        for (i in 0 until order.length()) when (order.getString(i)) {
            "landFill" -> eachOutline("country") { drawPath(it, n.land) }
            "regionBorders" -> eachOutline("region") { drawPath(it, n.border, style = Stroke(Tokens.Stroke.countryBorder.dp.toPx() / 2)) }
            "countryBorders" -> eachOutline("country") { drawPath(it, n.border, style = Stroke(Tokens.Stroke.countryBorder.dp.toPx())) }
            "routeGlow" -> eachRoute("recorded") {
                drawPath(it, n.route.copy(alpha = 0.25f), style = Stroke(Tokens.Stroke.routeGlow.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
            "route" -> {
                eachRoute("recorded") {
                    drawPath(it, n.route, style = Stroke(Tokens.Stroke.route.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
                eachRoute("gap") {
                    val dot = Tokens.Size.gapDotSpacing.dp.toPx()
                    drawPath(it, n.route, style = Stroke(Tokens.Stroke.gap.dp.toPx(), cap = StrokeCap.Round,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(0.1f, dot))))
                }
            }
            "areaCircles" -> for (key in listOf("startArea", "endArea")) {
                val a = scene.optJSONObject(key) ?: continue
                val dash = Tokens.Size.areaDash.dp.toPx()
                drawCircle(n.text, radius = a.getDouble("radius").toFloat() * k, center = p(a.getJSONObject("center")),
                    style = Stroke(Tokens.Stroke.areaCircle.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(dash, dash))))
            }
            "summit" -> scene.optJSONObject("summit")?.let { s ->
                val c = p(s.getJSONObject("position"))
                val w = Tokens.Size.summitWidth.dp.toPx() / 2
                val h = Tokens.Size.summitHeight.dp.toPx()
                val tri = Path().apply { moveTo(c.x, c.y - h); lineTo(c.x - w, c.y); lineTo(c.x + w, c.y); close() }
                drawPath(tri, n.text)
            }
            "labels" -> {
                val labels = scene.optJSONArray("regionLabels") ?: JSONArray()
                for (j in 0 until labels.length()) label(labels.getJSONObject(j))
                label(scene.optJSONObject("startArea")?.optJSONObject("label"))
                label(scene.optJSONObject("endArea")?.optJSONObject("label"))
            }
        }
    }
}
