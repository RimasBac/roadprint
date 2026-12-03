package com.rimasbac.roadprint.design

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** The tab bar symbols (iOS steeringwheel, map, person.crop.circle), drawn in the tab's colour. */
enum class TabIcon { Drive, Map, You }

@Composable
fun TabGlyph(icon: TabIcon, color: Color, size: Dp = 24.dp) {
    Canvas(Modifier.size(size)) {
        val w = this.size.width
        val line = Stroke(w * 0.08f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        when (icon) {
            TabIcon.Drive -> {
                val c = Offset(w / 2, w / 2)
                drawCircle(color, w * 0.42f, c, style = line)
                drawCircle(color, w * 0.1f, c, style = line)
                drawLine(color, Offset(w * 0.08f, w * 0.5f), Offset(w * 0.4f, w * 0.5f), line.width, StrokeCap.Round)
                drawLine(color, Offset(w * 0.6f, w * 0.5f), Offset(w * 0.92f, w * 0.5f), line.width, StrokeCap.Round)
                drawLine(color, Offset(w * 0.5f, w * 0.6f), Offset(w * 0.5f, w * 0.92f), line.width, StrokeCap.Round)
            }
            TabIcon.Map -> {
                val path = Path().apply {
                    moveTo(w * 0.08f, w * 0.22f); lineTo(w * 0.36f, w * 0.12f); lineTo(w * 0.64f, w * 0.22f); lineTo(w * 0.92f, w * 0.12f)
                    lineTo(w * 0.92f, w * 0.78f); lineTo(w * 0.64f, w * 0.88f); lineTo(w * 0.36f, w * 0.78f); lineTo(w * 0.08f, w * 0.88f); close()
                }
                drawPath(path, color, style = line)
                drawLine(color, Offset(w * 0.36f, w * 0.12f), Offset(w * 0.36f, w * 0.78f), line.width)
                drawLine(color, Offset(w * 0.64f, w * 0.22f), Offset(w * 0.64f, w * 0.88f), line.width)
            }
            TabIcon.You -> {
                drawCircle(color, w * 0.44f, Offset(w / 2, w / 2), style = line)
                drawCircle(color, w * 0.15f, Offset(w / 2, w * 0.4f), style = line)
                drawArc(color, 200f, 140f, false, topLeft = Offset(w * 0.22f, w * 0.62f), size = Size(w * 0.56f, w * 0.5f), style = line)
            }
        }
    }
}
