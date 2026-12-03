package com.rimasbac.roadprint.share

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.rimasbac.roadprint.R
import com.rimasbac.roadprint.core.CoreRepo
import com.rimasbac.roadprint.core.contract.DistanceUnit
import com.rimasbac.roadprint.core.contract.MapScene
import com.rimasbac.roadprint.core.contract.MyMapCardDisplay
import com.rimasbac.roadprint.core.contract.raw
import com.rimasbac.roadprint.design.LocalPalette
import com.rimasbac.roadprint.design.Palette
import com.rimasbac.roadprint.design.PrimaryButton
import com.rimasbac.roadprint.design.RoadSignSpec
import com.rimasbac.roadprint.design.TokenText
import com.rimasbac.roadprint.design.Tokens
import com.rimasbac.roadprint.design.style
import com.rimasbac.roadprint.ui.HeatArt
import com.rimasbac.roadprint.ui.compactDistance
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.NumberFormat

/** The words on the My map card (iOS MyMapCardContent), from the core's `MyMapCardDisplay`. */
class MyMapCardTexts(val distanceValue: String, val distanceUnit: String, val tripsLine: String, val caption: String,
                     val topRoadLine: String?, val madeWith: String) {
    companion object {
        fun tripCount(context: Context, n: Int) =
            if (n == 1) context.getString(R.string.card_one_trip) else context.getString(R.string.card_trips, NumberFormat.getIntegerInstance().format(n))

        fun make(context: Context, card: MyMapCardDisplay, caption: String): MyMapCardTexts {
            val miles = card.unit == DistanceUnit.MILES
            val value = NumberFormat.getNumberInstance().apply { minimumFractionDigits = 0; maximumFractionDigits = 1 }.format(card.distance)
            val parts = mutableListOf(tripCount(context, card.tripCount))
            card.placeCount?.let { count ->
                parts += "${NumberFormat.getIntegerInstance().format(count)} ${CardTexts.noun(context, card.placeNoun.orEmpty())}"
            }
            val top = card.topRoad?.let {
                context.getString(R.string.card_most_driven, it.name, tripCount(context, it.trips))
            }
            return MyMapCardTexts(value, context.getString(if (miles) R.string.miles else R.string.unit_km), parts.joinToString(" · "),
                caption, top, context.getString(R.string.card_made_with))
        }
    }
}

/** The heat map as a picture to share (iOS MyMapCard): always the night palette, 360 × 640 points. */
object MyMapCardArt {
    private const val MARGIN = 24f

    fun draw(context: Context, c: Canvas, card: MyMapCardDisplay, t: MyMapCardTexts) {
        val night = Tokens.Night
        c.save()
        c.clipRect(0f, 0f, ShareCardArt.WIDTH, ShareCardArt.HEIGHT)
        c.drawColor(night.background.toArgb())
        val mapHeight = card.mapHeight.toFloat()
        card.heat?.let { heat ->
            val map = heat.map
            c.save()
            c.clipRect(0f, 0f, ShareCardArt.WIDTH, mapHeight)
            val regions = map.outlines.count { it.kind == MapScene.Outline.Kind.REGION }
            ShareCardArt.base(c, map, dark = true, regionBorders = regions <= 300)
            HeatArt.draw(c, heat, HeatArt.palette(Palette.night), glow = true, k = 1f, softHalo = 4f)
            for (l in card.labels) {
                val b = l.bounds
                val paint = ShareCardArt.textPaint(ShareCardArt.inter(context, 600), 12.67f, night.textSecondary, tracking = 3f,
                    alpha = l.opacity.toFloat()).apply { textAlign = Paint.Align.CENTER }
                val cx = (b.x + b.width / 2).toFloat()
                val cy = (b.y + b.height / 2).toFloat()
                c.drawText(l.text.uppercase(), cx, ShareCardArt.centredBaseline(paint, cy), paint)
            }
            val bg = night.background
            c.drawRect(0f, 0f, ShareCardArt.WIDTH, 100f, Paint().apply {
                shader = LinearGradient(0f, 0f, 0f, 100f, bg.toArgb(), bg.copy(alpha = 0f).toArgb(), Shader.TileMode.CLAMP)
            })
            c.drawRect(0f, mapHeight - 80f, ShareCardArt.WIDTH, mapHeight, Paint().apply {
                shader = LinearGradient(0f, mapHeight - 80f, 0f, mapHeight, bg.copy(alpha = 0f).toArgb(), bg.toArgb(), Shader.TileMode.CLAMP)
            })
            c.restore()
        }
        // The kicker's top at 240 px.
        val kicker = ShareCardArt.textPaint(ShareCardArt.inter(context, 700), 9f, night.accentText, tracking = 3.7f)
        c.drawText(context.getString(R.string.my_map).uppercase(), MARGIN, 80f - kicker.fontMetrics.ascent, kicker)
        // The number at 1240 px, the trips at 1310 px, the caption at 1360 px, the road from 1388 px.
        val number = ShareCardArt.textPaint(ShareCardArt.barlow(context), 84f, night.text, tracking = -0.5f)
        val unit = ShareCardArt.textPaint(ShareCardArt.barlow(context), 24f, night.accentText, tracking = 1f)
        val unitText = t.distanceUnit.uppercase()
        val total = number.measureText(t.distanceValue) + 6f + unit.measureText(unitText)
        val maxWidth = ShareCardArt.WIDTH - (MARGIN - 2f) - MARGIN
        if (total > maxWidth) { val s = maxOf(0.5f, maxWidth / total); number.textSize *= s; unit.textSize *= s }
        c.drawText(t.distanceValue, MARGIN - 2f, 413.33f, number)
        c.drawText(unitText, MARGIN - 2f + number.measureText(t.distanceValue) + 6f, 413.33f, unit)
        val trips = ShareCardArt.textPaint(ShareCardArt.inter(context, 600), 14f, night.text)
        ShareCardArt.fit(trips, t.tripsLine, ShareCardArt.WIDTH - 2 * MARGIN, 0.6f)
        c.drawText(t.tripsLine, MARGIN, 436.67f, trips)
        val caption = ShareCardArt.textPaint(ShareCardArt.inter(context, 500), 10.5f, night.textSecondary)
        ShareCardArt.fit(caption, t.caption, ShareCardArt.WIDTH - 2 * MARGIN, 0.6f)
        c.drawText(t.caption, MARGIN, 453.33f, caption)
        val road = card.topRoad
        if (road != null && t.topRoadLine != null) {
            val r = road.road
            var x = MARGIN
            RoadSignSpec.layout(context, r.network.raw(), r.ref, 64f)?.let { layout ->
                RoadSignSpec.draw(context, c, layout, x, 462.67f, 21.33f)
                x += RoadSignSpec.width(context, r.network.raw(), r.ref, 21.33f, 64f) + 8f
            }
            val line = ShareCardArt.textPaint(ShareCardArt.inter(context, 500), 10f, night.textSecondary)
            ShareCardArt.fit(line, t.topRoadLine, ShareCardArt.WIDTH - MARGIN - x, 0.7f)
            c.drawText(t.topRoadLine, x, ShareCardArt.centredBaseline(line, 462.67f + 21.33f / 2), line)
        }
        ShareCardArt.signature(context, c, t.madeWith, night.accentText, night.textSecondary)
        c.restore()
    }
}

/** Share the heat map as a picture (iOS MyMapShareSheet): a preview and the system share sheet. */
@Composable
fun MyMapShareSheet(filter: String, pro: Boolean, caption: String, onDone: () -> Unit) {
    Dialog(onDismissRequest = onDone, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val context = LocalContext.current
        val p = LocalPalette.current
        val scope = rememberCoroutineScope()
        var card by remember { mutableStateOf<Pair<MyMapCardDisplay, MyMapCardTexts>?>(null) }
        var sharing by remember { mutableStateOf(false) }
        // Old card files go when the sheet opens and closes; the one last shared stays until the next open.
        DisposableEffect(Unit) {
            CardFiles.clean(context, keepShared = false)
            onDispose { CardFiles.clean(context, keepShared = true) }
        }
        LaunchedEffect(filter, pro) {
            runCatching { CoreRepo.myMapCard(filter, pro) }.onSuccess { card = it to MyMapCardTexts.make(context, it, caption) }
        }
        Column(Modifier.fillMaxSize().background(p.background).padding(top = 8.dp, bottom = 12.dp)) {
            Box(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
                TextButton(onClick = onDone, modifier = Modifier.align(Alignment.CenterStart)) {
                    Text(stringResource(R.string.done), color = p.accentText, style = Tokens.Type.button.style())
                }
                TokenText(stringResource(R.string.share_my_map), Tokens.Type.button, modifier = Modifier.align(Alignment.Center), maxLines = 1)
            }
            Column(Modifier.weight(1f).padding(20.dp), verticalArrangement = Arrangement.spacedBy(Tokens.Space.l.dp)) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    val shape = RoundedCornerShape(Tokens.Radius.card.dp)
                    val description = stringResource(R.string.share_map_preview)
                    card?.let { (display, texts) ->
                        androidx.compose.foundation.Canvas(Modifier.aspectRatio(ShareCardArt.WIDTH / ShareCardArt.HEIGHT).clip(shape)
                            .border(hairline(), p.border, shape).semantics { contentDescription = description }) {
                            drawIntoCanvas { c ->
                                c.nativeCanvas.save()
                                c.nativeCanvas.scale(size.width / ShareCardArt.WIDTH, size.width / ShareCardArt.WIDTH)
                                MyMapCardArt.draw(context, c.nativeCanvas, display, texts)
                                c.nativeCanvas.restore()
                            }
                        }
                    }
                }
                // A spinner until the card is ready (iOS ProgressView), then Share.
                val ready = card
                if (ready == null) {
                    Box(Modifier.fillMaxWidth().height(Tokens.Size.buttonHeight.dp), contentAlignment = Alignment.Center) { Spinner(p.textSecondary) }
                } else PrimaryButton(stringResource(R.string.share), enabled = !sharing) {
                    sharing = true
                    scope.launch {
                        runCatching { shareMap(context, ready.first, ready.second) }
                        sharing = false
                    }
                }
            }
        }
    }
}

private suspend fun shareMap(context: Context, card: MyMapCardDisplay, texts: MyMapCardTexts) {
    val file = withContext(Dispatchers.Default) {
        val bitmap = ShareCardArt.render { MyMapCardArt.draw(context, it, card, texts) }
        File(CardFiles.dir(context), "RoadPrint-map.png").also { f -> f.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) } }
    }
    CardFiles.share(context, file, "image/png", context.getString(R.string.share_map_preview))
}
