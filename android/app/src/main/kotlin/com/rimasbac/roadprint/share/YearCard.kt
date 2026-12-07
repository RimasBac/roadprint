package com.rimasbac.roadprint.share

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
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
import com.rimasbac.roadprint.core.contract.YearCardDisplay
import com.rimasbac.roadprint.core.contract.raw
import com.rimasbac.roadprint.design.LocalPalette
import com.rimasbac.roadprint.design.Palette
import com.rimasbac.roadprint.design.PrimaryButton
import com.rimasbac.roadprint.design.RPCard
import com.rimasbac.roadprint.design.RoadSignSpec
import com.rimasbac.roadprint.design.TokenText
import com.rimasbac.roadprint.design.Tokens
import com.rimasbac.roadprint.design.style
import com.rimasbac.roadprint.ui.Format
import com.rimasbac.roadprint.ui.HeatArt
import com.rimasbac.roadprint.ui.compactDistance
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** The app's Play link for the share text; null until the board adds it (docs/designs/year-card.md). */
private val PLAY_LINK: String? = "https://play.google.com/store/apps/details?id=com.roadprint.app&referrer=utm_source%3Dyearcard"

/** Every word on the Year Card (iOS YearCardTexts), from the core's `YearCardDisplay`. */
class YearCardTexts(val title: String, val year: String, val distanceValue: String, val distanceUnit: String, val heroLabel: String,
                    val tripsLine: String, val topRoadLine: String?, val highestLine: String?, val madeWith: String) {
    companion object {
        fun make(context: Context, card: YearCardDisplay): YearCardTexts {
            val miles = card.unit == DistanceUnit.MILES
            val since = card.since?.let { SimpleDateFormat("MMM yyyy", Locale.getDefault()).format(Date(it)) }.orEmpty()
            val parts = mutableListOf(MyMapCardTexts.tripCount(context, card.tripCount))
            card.placeCount?.let { count ->
                parts += "${NumberFormat.getIntegerInstance().format(count)} ${CardTexts.noun(context, card.placeNoun.orEmpty())}"
            }
            val top = card.topRoad?.let { context.getString(R.string.card_most_driven, it.name, MyMapCardTexts.tripCount(context, it.trips)) }
            val highest = card.highestPoint?.let { point ->
                // Whole metres first, then feet: one number for the highest point everywhere (ROA-132).
                val metres = Math.round(point.altitudeMeters).toDouble()
                val altitude = if (miles) Format.altitude(context, metres * 3.28084, "foot") else Format.altitude(context, metres, "meter")
                point.name?.let { context.getString(R.string.year_card_highest_named, altitude, it) }
                    ?: context.getString(R.string.year_card_highest, altitude)
            }
            return YearCardTexts(
                title = context.getString(R.string.year_card_my_road), year = card.year.toString(),
                distanceValue = compactDistance(card.distance),
                distanceUnit = context.getString(if (miles) R.string.miles else R.string.unit_km),
                heroLabel = context.getString(R.string.year_card_tracked_since, since),
                tripsLine = parts.joinToString(" · "), topRoadLine = top, highestLine = highest,
                madeWith = context.getString(R.string.card_made_with))
        }
    }
}

/** The Year Card (iOS YearCard): laid out like the My map card, with the title above a lower network. */
object YearCardArt {
    private const val MARGIN = 24f
    private const val ROW = 21.33f

    fun draw(context: Context, c: Canvas, card: YearCardDisplay, t: YearCardTexts, showMap: Boolean) {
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
            if (showMap) HeatArt.draw(c, heat, HeatArt.palette(Palette.night), glow = true, k = 1f, softHalo = 4f)
            for (l in card.labels) {
                val b = l.bounds
                val paint = ShareCardArt.textPaint(ShareCardArt.inter(context, 600), 12.67f, night.textSecondary, tracking = 3f,
                    alpha = l.opacity.toFloat()).apply { textAlign = Paint.Align.CENTER }
                c.drawText(l.text.uppercase(), (b.x + b.width / 2).toFloat(), ShareCardArt.centredBaseline(paint, (b.y + b.height / 2).toFloat()), paint)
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
        // Title "MY ROAD · 2026" at 384 px, the year in amber.
        val title = ShareCardArt.textPaint(ShareCardArt.barlow(context), 30f, night.text)
        val head = t.title.uppercase() + " · "
        val titleWidth = title.measureText(head + t.year)
        if (titleWidth > ShareCardArt.WIDTH - 2 * MARGIN) title.textSize *= maxOf(0.6f, (ShareCardArt.WIDTH - 2 * MARGIN) / titleWidth)
        c.drawText(head, MARGIN, 128f, title)
        val yearPaint = Paint(title).apply { color = night.accentText.toArgb() }
        c.drawText(t.year, MARGIN + title.measureText(head), 128f, yearPaint)
        // The number at 1200 px, its label at 1269 px, the trips at 1320 px, the road from 1388 px.
        val number = ShareCardArt.textPaint(ShareCardArt.barlow(context), 84f, night.text, tracking = -0.5f)
        val unit = ShareCardArt.textPaint(ShareCardArt.barlow(context), 24f, night.accentText, tracking = 1f)
        val unitText = t.distanceUnit.uppercase()
        val total = number.measureText(t.distanceValue) + 6f + unit.measureText(unitText)
        val maxWidth = ShareCardArt.WIDTH - (MARGIN - 2f) - MARGIN
        if (total > maxWidth) { val s = maxOf(0.5f, maxWidth / total); number.textSize *= s; unit.textSize *= s }
        c.drawText(t.distanceValue, MARGIN - 2f, 400f, number)
        c.drawText(unitText, MARGIN - 2f + number.measureText(t.distanceValue) + 6f, 400f, unit)
        val label = ShareCardArt.textPaint(ShareCardArt.inter(context, 600), 11f, night.textSecondary, tracking = 1.5f)
        val labelText = t.heroLabel.uppercase()
        ShareCardArt.fit(label, labelText, ShareCardArt.WIDTH - 2 * MARGIN, 0.6f)
        c.drawText(labelText, MARGIN, 423f, label)
        val trips = ShareCardArt.textPaint(ShareCardArt.inter(context, 600), 14f, night.text)
        ShareCardArt.fit(trips, t.tripsLine, ShareCardArt.WIDTH - 2 * MARGIN, 0.6f)
        c.drawText(t.tripsLine, MARGIN, 440f, trips)
        val road = card.topRoad
        var nextTop = 462.67f
        if (road != null && t.topRoadLine != null) {
            val r = road.road
            var x = MARGIN
            RoadSignSpec.layout(context, r.network.raw(), r.ref, 64f)?.let { layout ->
                RoadSignSpec.draw(context, c, layout, x, nextTop, ROW)
                x += RoadSignSpec.width(context, r.network.raw(), r.ref, ROW, 64f) + 8f
            }
            val line = ShareCardArt.textPaint(ShareCardArt.inter(context, 500), 10f, night.textSecondary)
            ShareCardArt.fit(line, t.topRoadLine, ShareCardArt.WIDTH - MARGIN - x, 0.7f)
            c.drawText(t.topRoadLine, x, ShareCardArt.centredBaseline(line, nextTop + ROW / 2), line)
            nextTop = 488f
        }
        t.highestLine?.let { text ->
            val line = ShareCardArt.textPaint(ShareCardArt.inter(context, 500), 10f, night.textSecondary)
            ShareCardArt.fit(line, text, ShareCardArt.WIDTH - 2 * MARGIN, 0.7f)
            c.drawText(text, MARGIN, ShareCardArt.centredBaseline(line, nextTop + 6f), line)
        }
        ShareCardArt.signature(context, c, t.madeWith, night.accentText, night.textSecondary)
        c.restore()
    }
}

/** The Drive tab's invitation to make the Year Card (iOS YearCardBanner). */
@Composable
fun YearCardBanner(year: Int, onOpen: () -> Unit, onClose: () -> Unit) {
    val p = LocalPalette.current
    RPCard {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f).clickable(onClick = onOpen), verticalArrangement = Arrangement.spacedBy(Tokens.Space.xs.dp)) {
                TokenText(stringResource(R.string.year_card_banner_title, year.toString()), Tokens.Type.subtitle)
                TokenText(stringResource(R.string.year_card_banner_action), Tokens.Type.statLabel, p.accentText)
            }
            val close = stringResource(R.string.not_now)
            Box(Modifier.size(Tokens.Size.minTouch.dp).clickable(onClick = onClose).semantics { contentDescription = close },
                contentAlignment = Alignment.Center) {
                Text("✕", color = p.textSecondary, style = Tokens.Type.statLabel.style())
            }
        }
    }
}

/** Make and share the Year Card (iOS YearCardSheet): the Show map switch, a preview and the system share sheet. */
@Composable
fun YearCardSheet(year: Int, onDone: () -> Unit) {
    Dialog(onDismissRequest = onDone, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val context = LocalContext.current
        val p = LocalPalette.current
        val scope = rememberCoroutineScope()
        var card by remember { mutableStateOf<Pair<YearCardDisplay, YearCardTexts>?>(null) }
        var showMap by remember { mutableStateOf(true) }
        var sharing by remember { mutableStateOf(false) }
        DisposableEffect(Unit) {
            CardFiles.clean(context, keepShared = false)
            onDispose { CardFiles.clean(context, keepShared = true) }
        }
        LaunchedEffect(year) {
            runCatching { CoreRepo.yearCard(year, scene = true) }.onSuccess {
                card = it to YearCardTexts.make(context, it)
                showMap = it.defaultShowMap
            }
        }
        Column(Modifier.fillMaxSize().background(p.background).padding(top = 8.dp, bottom = 12.dp)) {
            Box(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
                TextButton(onClick = onDone, modifier = Modifier.align(Alignment.CenterStart)) {
                    Text(stringResource(R.string.done), color = p.accentText, style = Tokens.Type.button.style())
                }
                TokenText(stringResource(R.string.year_card_title, year.toString()), Tokens.Type.button, modifier = Modifier.align(Alignment.Center), maxLines = 1)
            }
            Column(Modifier.weight(1f).padding(20.dp), verticalArrangement = Arrangement.spacedBy(Tokens.Space.l.dp)) {
                val ready = card
                val tooFew = ready != null && ready.first.tripCount < YearCardDisplay.MINIMUM_TRIPS
                if (tooFew) {
                    TokenText(stringResource(R.string.year_card_too_few, year.toString(), year.toString()), Tokens.Type.body, p.textSecondary)
                } else {
                if (ready != null) {
                    Column(verticalArrangement = Arrangement.spacedBy(Tokens.Space.xs.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            TokenText(stringResource(R.string.year_card_show_map), Tokens.Type.body, modifier = Modifier.weight(1f))
                            Switch(checked = showMap, onCheckedChange = { showMap = it },
                                colors = SwitchDefaults.colors(checkedTrackColor = p.accentText))
                        }
                        TokenText(stringResource(R.string.year_card_map_note), Tokens.Type.statLabel, p.textSecondary)
                    }
                }
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    val shape = RoundedCornerShape(Tokens.Radius.card.dp)
                    val description = stringResource(R.string.year_card_title, year.toString())
                    ready?.let { (display, texts) ->
                        val lines = showMap
                        androidx.compose.foundation.Canvas(Modifier.aspectRatio(ShareCardArt.WIDTH / ShareCardArt.HEIGHT).clip(shape)
                            .border(hairline(), p.border, shape).semantics { contentDescription = description }) {
                            drawIntoCanvas { c ->
                                c.nativeCanvas.save()
                                c.nativeCanvas.scale(size.width / ShareCardArt.WIDTH, size.width / ShareCardArt.WIDTH)
                                YearCardArt.draw(context, c.nativeCanvas, display, texts, lines)
                                c.nativeCanvas.restore()
                            }
                        }
                    }
                }
                if (ready == null) {
                    Box(Modifier.fillMaxWidth().height(Tokens.Size.buttonHeight.dp), contentAlignment = Alignment.Center) { Spinner(p.textSecondary) }
                } else PrimaryButton(stringResource(R.string.share), enabled = !sharing) {
                    sharing = true
                    val lines = showMap
                    scope.launch {
                        runCatching { shareYearCard(context, ready.first, ready.second, lines) }
                        sharing = false
                    }
                }
                }
            }
        }
    }
}

private suspend fun shareYearCard(context: Context, card: YearCardDisplay, texts: YearCardTexts, showMap: Boolean) {
    val file = withContext(Dispatchers.Default) {
        val bitmap = ShareCardArt.render { YearCardArt.draw(context, it, card, texts, showMap) }
        File(CardFiles.dir(context), "RoadPrint-${card.year}.png").also { f ->
            f.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
    val text = context.getString(R.string.year_card_made_with) + (PLAY_LINK?.let { " $it" } ?: "")
    CardFiles.share(context, file, "image/png", context.getString(R.string.year_card_title, card.year.toString()), text)
}
