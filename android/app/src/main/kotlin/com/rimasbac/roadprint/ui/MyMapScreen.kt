package com.rimasbac.roadprint.ui

import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.stateDescription
import android.graphics.BlurMaskFilter
import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.rimasbac.roadprint.R
import com.rimasbac.roadprint.core.CoreRepo
import com.rimasbac.roadprint.design.LocalPalette
import com.rimasbac.roadprint.design.Palette
import com.rimasbac.roadprint.design.RPCard
import com.rimasbac.roadprint.design.RoadSign
import com.rimasbac.roadprint.design.RowDivider
import com.rimasbac.roadprint.design.SecondaryButton
import com.rimasbac.roadprint.design.SectionTitle
import com.rimasbac.roadprint.design.ShrinkText
import com.rimasbac.roadprint.design.TokenText
import com.rimasbac.roadprint.design.Tokens
import com.rimasbac.roadprint.pro.Pro
import com.rimasbac.roadprint.share.MyMapShareSheet
import org.json.JSONArray
import org.json.JSONObject
import java.text.NumberFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Debug only (CI smoke test `--ei rp.mapParts n`): which My map sections to draw, as bits. */
object MapDebug { var parts by androidx.compose.runtime.mutableIntStateOf(0xFF) }

private fun part(bit: Int) = MapDebug.parts and bit != 0

/** The driver's My map filter (core HeatMapFilter). */
data class MapFilter(val area: String? = null, val period: String = "last30Days", val year: Int? = null,
                     val placeCode: String? = null, val road: String? = null) {
    fun json(): String = JSONObject().apply {
        area?.let { put("area", it) }
        put("period", period)
        year?.let { put("year", it) }
        placeCode?.let { put("placeCode", it) }
        road?.let { put("road", it) }
    }.toString()
}

/**
 * The Map tab (iOS MyMapView/MyMapScreen): every trip merged into one map, brighter where the driver goes
 * more often. The core decides the window, filters, states and totals; this lays them out and draws.
 */
@Composable
fun MyMapScreen() {
    val context = LocalContext.current
    val p = LocalPalette.current
    val pro by Pro.isPro.collectAsState()
    val changed by CoreRepo.tripsChanged.collectAsState()
    var filter by remember(pro) { mutableStateOf(MapFilter(period = if (pro) "allTime" else "last30Days")) }
    var display by remember { mutableStateOf<JSONObject?>(null) }
    var unit by remember { mutableStateOf("km") }
    var paywall by remember { mutableStateOf(false) }
    var share by remember { mutableStateOf(false) }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val mapWidth = maxWidth.value.toDouble()
        LaunchedEffect(changed, filter, pro, mapWidth) {
            unit = CoreRepo.unit()
            display = runCatching { CoreRepo.myMap(filter.json(), pro, mapWidth) }.getOrNull()
        }
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(Tokens.Space.l.dp),
        ) {
            val d = display
            Header(d, onShare = { share = true })
            when (d?.getString("state")) {
                null -> {}
                "empty" -> TokenText(stringResource(R.string.map_empty), Tokens.Type.body, p.textSecondary)
                "outsideWindow" -> Column(verticalArrangement = Arrangement.spacedBy(Tokens.Space.m.dp)) {
                    TokenText(stringResource(R.string.map_outside_window), Tokens.Type.body, p.textSecondary)
                    SecondaryButton(stringResource(R.string.see_pro)) { paywall = true }
                }
                else -> MapContent(d, filter, pro, unit, onFilter = { filter = it }, onPaywall = { paywall = true }, onShare = { share = true })
            }
        }
    }
    if (paywall) ProUnavailable { paywall = false }
    if (share) MyMapShareSheet(filter.json(), pro, subtitle(display)) { share = false }
}

@Composable
private fun Header(d: JSONObject?, onShare: () -> Unit) {
    val p = LocalPalette.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(Tokens.Space.m.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Tokens.Space.xs.dp)) {
            TokenText(stringResource(R.string.my_map), Tokens.Type.screenTitle)
            TokenText(subtitle(d), Tokens.Type.subtitle, p.textSecondary)
        }
        if (part(128) && d?.optBoolean("canShare") == true && d.getString("state") == "map") {
            val label = stringResource(R.string.share_my_map)
            Box(Modifier.size(Tokens.Size.minTouch.dp).background(p.card, CircleShape).border(1.dp, p.border, CircleShape)
                .clickable(onClick = onShare).semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
                ShareIcon(p.accentText)
            }
        }
    }
}

/** The square-and-arrow-up share symbol. */
@Composable
private fun ShareIcon(color: Color) {
    Canvas(Modifier.size(18.dp)) {
        val w = size.width; val h = size.height
        val s = Stroke(w * 0.09f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawPath(Path().apply { moveTo(w * 0.32f, h * 0.42f); lineTo(w * 0.18f, h * 0.42f); lineTo(w * 0.18f, h * 0.95f)
            lineTo(w * 0.82f, h * 0.95f); lineTo(w * 0.82f, h * 0.42f); lineTo(w * 0.68f, h * 0.42f) }, color, style = s)
        drawPath(Path().apply { moveTo(w / 2, h * 0.62f); lineTo(w / 2, h * 0.05f) }, color, style = s)
        drawPath(Path().apply { moveTo(w * 0.32f, h * 0.22f); lineTo(w / 2, h * 0.05f); lineTo(w * 0.68f, h * 0.22f) }, color, style = s)
    }
}

@Composable
private fun subtitle(d: JSONObject?): String {
    if (d == null) return ""
    return when (d.getString("subtitleKind")) {
        "filters" -> {
            val parts = strings(d.getJSONArray("subtitleParts")).toMutableList()
            if (d.optBoolean("appendLast30")) parts += stringResource(R.string.last_30_days)
            parts.joinToString(" · ")
        }
        "last30" -> stringResource(R.string.map_subtitle_last30)
        "since" -> if (d.has("since") && !d.isNull("since")) stringResource(R.string.map_subtitle_since,
            DateTimeFormatter.ofPattern(android.text.format.DateFormat.getBestDateTimePattern(Locale.getDefault(), "MMMyyyy"))
                .format(Instant.ofEpochMilli(d.getLong("since")).atZone(ZoneId.systemDefault()))) else ""
        else -> stringResource(R.string.map_subtitle_empty)
    }
}

private fun strings(a: JSONArray) = (0 until a.length()).map { a.getString(it) }

@Composable
private fun MapContent(d: JSONObject, filter: MapFilter, pro: Boolean, unit: String, onFilter: (MapFilter) -> Unit, onPaywall: () -> Unit,
                       onShare: () -> Unit) {
    val context = LocalContext.current
    val p = LocalPalette.current
    val applied = d.getJSONObject("filter")
    val period = applied.getString("period")
    val areas = strings(d.getJSONArray("areas"))
    val shownArea = d.optString("shownArea").ifEmpty { null }
    if (part(1) && areas.size > 1 && shownArea != null) {
        Segmented(areas.map { areaName(it) }, areas.indexOf(shownArea), label = stringResource(R.string.picker_area)) { i ->
            // Places and roads belong to one part of the world.
            onFilter(filter.copy(area = areas[i], placeCode = null, road = null))
        }
    }
    if (part(1)) Segmented(listOf(stringResource(R.string.last_30_days), stringResource(R.string.all_time)), if (period == "allTime") 1 else 0,
        label = stringResource(R.string.picker_period),
        locked = if (pro) null else 1) { i ->
        if (i == 1 && !pro) onPaywall() else onFilter(filter.copy(period = if (i == 1) "allTime" else "last30Days"))
    }
    if (part(2)) Chips(d, applied, filter, pro, onFilter, onPaywall)
    if (d.getString("state") == "noMatch") {
        Column(Modifier.padding(vertical = Tokens.Space.xl.dp), verticalArrangement = Arrangement.spacedBy(Tokens.Space.m.dp)) {
            TokenText(stringResource(R.string.no_trips_match), Tokens.Type.body, p.textSecondary)
            if (d.optBoolean("isNarrowed")) SecondaryButton(stringResource(R.string.clear_filters)) {
                onFilter(filter.copy(year = null, placeCode = null, road = null))
            }
        }
        return
    }
    // The map runs edge to edge.
    val aspect = d.getDouble("aspect").toFloat()
    val heat = d.optJSONObject("heat")
    if (part(4)) BoxWithConstraints(Modifier.fillMaxWidth()) {
        Box(Modifier.requiredWidth(maxWidth + 40.dp).aspectRatio(aspect).background(p.background), contentAlignment = Alignment.Center) {
            if (heat == null) {
                TokenText(stringResource(R.string.map_too_short), Tokens.Type.body, p.textSecondary, Modifier.padding(Tokens.Space.xl.dp))
            } else {
                HeatMapCanvas(heat, Modifier.fillMaxSize(), stringResource(R.string.map_of_your_trips))
            }
        }
    }
    if (part(8)) Legend(d.getInt("legendMax"))
    if (part(16)) Stats(d, unit)
    if (part(32)) TopRoads(d, filter, pro, unit, onFilter, onPaywall)
    if (part(64)) com.rimasbac.roadprint.design.PrimaryButton(stringResource(R.string.share_my_map), Modifier.padding(top = Tokens.Space.s.dp)) { onShare() }
}

@Composable
private fun areaName(raw: String) = stringResource(when (raw) {
    "northAmerica" -> R.string.area_north_america
    "southAmerica" -> R.string.area_south_america
    "europe" -> R.string.area_europe
    "africa" -> R.string.area_africa
    "asia" -> R.string.area_asia
    else -> R.string.area_oceania
})

/** An iOS-style segmented picker; a locked segment carries a padlock. */
@Composable
internal fun Segmented(options: List<String>, selected: Int, locked: Int? = null, label: String? = null, onSelect: (Int) -> Unit) {
    val p = LocalPalette.current
    val shape = RoundedCornerShape(9.dp)
    Row(Modifier.semantics { if (label != null) paneTitle = label }.fillMaxWidth().height(32.dp).background(p.land, shape).padding(2.dp)) {
        options.forEachIndexed { i, label ->
            val on = i == selected
            Row(Modifier.weight(1f).fillMaxSize().background(if (on) p.card else Color.Transparent, RoundedCornerShape(7.dp))
                .clickable { onSelect(i) }, horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                if (i == locked) { LockIcon(p.text, Modifier.size(10.dp)); Spacer(Modifier.width(4.dp)) }
                TokenText(label, Tokens.Type.statLabel, p.text, maxLines = 1)
            }
        }
    }
}

@Composable
fun LockIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width; val h = size.height
        drawRoundRect(color, topLeft = Offset(0f, h * 0.45f), size = androidx.compose.ui.geometry.Size(w, h * 0.55f),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(w * 0.15f))
        drawArc(color, 180f, 180f, false, topLeft = Offset(w * 0.2f, h * 0.05f), size = androidx.compose.ui.geometry.Size(w * 0.6f, h * 0.7f),
            style = Stroke(w * 0.16f))
    }
}

@Composable
private fun ChevronDown(color: Color) {
    Canvas(Modifier.size(9.dp)) {
        drawPath(Path().apply { moveTo(0f, size.height * 0.3f); lineTo(size.width / 2, size.height * 0.75f); lineTo(size.width, size.height * 0.3f) },
            color, style = Stroke(size.width * 0.16f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

/** Year, place and road chips: a menu for Pro, the paywall for free drivers. */
@Composable
private fun Chips(d: JSONObject, applied: JSONObject, filter: MapFilter, pro: Boolean, onFilter: (MapFilter) -> Unit, onPaywall: () -> Unit) {
    val places = d.getJSONArray("places").let { a -> (0 until a.length()).map { a.getJSONObject(it).let { o -> o.getString("code") to o.getString("name") } } }
    val roads = strings(d.getJSONArray("roads"))
    val years = d.getJSONArray("years").let { a -> (0 until a.length()).map { a.getInt(it) } }
    val year = if (applied.has("year")) applied.getInt("year") else null
    val placeCode = applied.optString("placeCode").ifEmpty { null }
    val road = applied.optString("road").ifEmpty { null }
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Tokens.Space.s.dp)) {
        if (d.optBoolean("showYearChip")) {
            Chip(year?.toString() ?: stringResource(R.string.all_years), year != null, pro, onPaywall, stringResource(R.string.picker_year),
                listOf<Pair<String, () -> Unit>>(stringResource(R.string.all_years) to { onFilter(filter.copy(year = null)) }) +
                    years.map { y -> y.toString() to { onFilter(filter.copy(year = y)) } })
        }
        if (places.isNotEmpty()) {
            Chip(places.firstOrNull { it.first == placeCode }?.second ?: stringResource(R.string.all_places), placeCode != null, pro, onPaywall,
                stringResource(R.string.picker_place),
                listOf<Pair<String, () -> Unit>>(stringResource(R.string.all_places) to { onFilter(filter.copy(placeCode = null)) }) +
                    places.map { (code, name) -> name to { onFilter(filter.copy(placeCode = code)) } })
        }
        if (roads.isNotEmpty()) {
            Chip(road ?: stringResource(R.string.all_roads), road != null, pro, onPaywall, stringResource(R.string.picker_road),
                listOf<Pair<String, () -> Unit>>(stringResource(R.string.all_roads) to { onFilter(filter.copy(road = null)) }) +
                    roads.map { r -> r to { onFilter(filter.copy(road = r)) } })
        }
    }
}

@Composable
private fun Chip(title: String, active: Boolean, pro: Boolean, onPaywall: () -> Unit, name: String, options: List<Pair<String, () -> Unit>>) {
    val p = LocalPalette.current
    var open by remember { mutableStateOf(false) }
    Box {
        Row(Modifier.semantics { stateDescription = name }.defaultMinSize(minHeight = Tokens.Size.minTouch.dp).clickable(interactionSource = null, indication = null) { if (pro) open = true else onPaywall() }
            .wrapContentHeight().background(p.card, CircleShape)
            .border(1.dp, if (active) p.accentText else p.border, CircleShape)
            .padding(horizontal = Tokens.Space.m.dp, vertical = Tokens.Space.s.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Tokens.Space.xs.dp)) {
            val color = if (active) p.accentText else p.text
            TokenText(title, Tokens.Type.body, color, maxLines = 1)
            if (pro) ChevronDown(color) else LockIcon(color, Modifier.size(11.dp))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            for ((label, action) in options) DropdownMenuItem(text = { Text(label) }, onClick = { open = false; action() })
        }
    }
}

/** "Times driven": 1× to the busiest road's count, over the heat palette. */
@Composable
private fun Legend(max: Int) {
    val p = LocalPalette.current
    Column(verticalArrangement = Arrangement.spacedBy(Tokens.Space.s.dp)) {
        TokenText(stringResource(R.string.times_driven), Tokens.Type.statLabel, p.textSecondary)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Tokens.Space.s.dp)) {
            TokenText("1×", Tokens.Type.axis, p.textSecondary)
            Box(Modifier.weight(1f).height(6.dp).background(Brush.horizontalGradient(HeatArt.palette(p)), CircleShape))
            TokenText("${NumberFormat.getIntegerInstance().format(max)}×", Tokens.Type.axis, p.textSecondary)
        }
    }
}

/** "5,243" in full, then "60.3K", "725K" (three significant digits). */
fun compactDistance(value: Double): String {
    if (value < 10_000) return NumberFormat.getIntegerInstance().format(Math.round(value))
    val (scaled, suffix) = when {
        value >= 1e9 -> value / 1e9 to "B"
        value >= 1e6 -> value / 1e6 to "M"
        else -> value / 1e3 to "K"
    }
    val digits = when { scaled >= 100 -> 0; scaled >= 10 -> 1; else -> 2 }
    return NumberFormat.getNumberInstance().apply { maximumFractionDigits = digits; minimumFractionDigits = 0 }.format(scaled) + suffix
}

@Composable
private fun Stats(d: JSONObject, unit: String) {
    val context = LocalContext.current
    val tripCount = d.getInt("tripCount")
    val maxCount = d.optInt("maxCount")
    Row(Modifier.fillMaxWidth().padding(top = Tokens.Space.s.dp), horizontalArrangement = Arrangement.spacedBy(Tokens.Space.m.dp)) {
        Stat(compactDistance(d.getDouble("distance")), stringResource(if (unit == "mi") R.string.miles else R.string.unit_km))
        if (d.has("placeCount") && !d.isNull("placeCount")) {
            Stat(NumberFormat.getIntegerInstance().format(d.getInt("placeCount")), placeNoun(context, d.getString("placeNoun")))
        }
        Stat(NumberFormat.getIntegerInstance().format(tripCount), stringResource(if (tripCount == 1) R.string.trip_word else R.string.trips_word))
        if (maxCount > 1) Stat("${NumberFormat.getIntegerInstance().format(maxCount)}×", stringResource(R.string.top_road))
    }
}

private fun placeNoun(context: android.content.Context, key: String) = context.getString(when (key) {
    "countries" -> R.string.countries
    "state" -> R.string.state
    "states" -> R.string.states
    "province" -> R.string.province
    "provinces" -> R.string.provinces
    "region" -> R.string.region
    else -> R.string.regions
})

@Composable
private fun androidx.compose.foundation.layout.RowScope.Stat(value: String, label: String) {
    val p = LocalPalette.current
    // iOS: one line each, shrinking as far as 0.6 rather than clipping.
    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Tokens.Space.xs.dp)) {
        ShrinkText(value, Tokens.Type.statNumber, minScale = 0.6f)
        ShrinkText(label, Tokens.Type.statLabel, p.textSecondary, minScale = 0.6f)
    }
}

/** Mockup 3's top lanes: a tap filters the map to that road (Pro); another tap clears it. */
@Composable
private fun TopRoads(d: JSONObject, filter: MapFilter, pro: Boolean, unit: String, onFilter: (MapFilter) -> Unit, onPaywall: () -> Unit) {
    val p = LocalPalette.current
    val top = d.getJSONArray("topRoads").let { a -> (0 until a.length()).map { a.getJSONObject(it) } }
    if (top.isEmpty()) return
    val chosenRoad = d.getJSONObject("filter").optString("road").ifEmpty { null }
    val unitWord = stringResource(if (unit == "mi") R.string.miles else R.string.unit_km)
    Column(Modifier.padding(top = Tokens.Space.m.dp), verticalArrangement = Arrangement.spacedBy(Tokens.Space.m.dp)) {
        SectionTitle(stringResource(R.string.top_roads))
        RPCard(padding = 0.dp) {
            top.forEachIndexed { i, row ->
                if (i > 0) RowDivider()
                val name = row.getString("name")
                val chosen = chosenRoad == name
                val road = row.getJSONObject("road")
                Row(Modifier.fillMaxWidth().background(if (chosen) p.accentText.copy(alpha = 0.08f) else Color.Transparent)
                    .clickable { if (pro) onFilter(filter.copy(road = if (chosen) null else name)) else onPaywall() }
                    .padding(horizontal = Tokens.Space.l.dp, vertical = Tokens.Space.m.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Tokens.Space.m.dp)) {
                    Box(Modifier.width(44.dp)) { RoadSign(road.getString("network"), road.getString("ref"), name, 32.dp) }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        TokenText(name, Tokens.Type.body.copy(weight = 600))
                        TokenText("${compactDistance(row.getDouble("distance"))} $unitWord", Tokens.Type.statLabel, p.textSecondary)
                    }
                    ShrinkText("${NumberFormat.getIntegerInstance().format(row.getInt("trips"))}×", Tokens.Type.statNumber,
                        if (chosen) p.accentText else p.text, minScale = 0.6f)
                }
            }
        }
    }
}

/** Until Play billing arrives (batch B6), Pro can't be bought on Android: the paywall says so. */
@Composable
fun ProUnavailable(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.roadprint_pro)) },
        text = { Text(stringResource(R.string.pro_unavailable)) },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.ok)) } },
    )
}

/** The heat map: the base map with its labels, then the heat lines (iOS HeatMapView + HeatMapArt). */
@Composable
fun HeatMapCanvas(heat: JSONObject, modifier: Modifier, description: String) {
    val p = LocalPalette.current
    val map = heat.getJSONObject("map")
    val regions = map.optJSONArray("outlines")?.let { o -> (0 until o.length()).count { o.getJSONObject(it).getString("kind") == "region" } } ?: 0
    // More region outlines than this would turn the map into a net (Europe's counties).
    val layers = buildSet { add("landFill"); add("countryBorders"); add("labels"); if (regions <= 300) add("regionBorders") }
    MapCanvas(map, modifier, description = description, layers = layers, overlay = { k ->
        drawIntoCanvas { HeatArt.draw(it.nativeCanvas, heat.getJSONArray("lines"), HeatArt.palette(p), glow = p.routeGlow, k = k) }
    })
}

/** iOS HeatMapArt: colours, widths, the 12 levels and the night glow. */
object HeatArt {
    const val LEVELS = 12

    fun palette(p: Palette): List<Color> = p.heat.drop(1)

    fun color(heat: Double, palette: List<Color>): Color {
        if (palette.size < 2) return palette.firstOrNull() ?: Color.Unspecified
        val position = heat.coerceIn(0.0, 1.0) * (palette.size - 1)
        val index = minOf(position.toInt(), palette.size - 2)
        return lerp(palette[index], palette[index + 1], (position - index).toFloat())
    }

    /** Busier roads are thicker as well as brighter. */
    fun width(heat: Double): Float = 1.5f + 2.3f * heat.coerceIn(0.0, 1.0).toFloat()

    /** A line through the points with its corners rounded off. */
    private fun smooth(points: JSONArray, k: Float, into: Path) {
        val n = points.length()
        if (n == 0) return
        fun x(i: Int) = points.getJSONObject(i).getDouble("x").toFloat() * k
        fun y(i: Int) = points.getJSONObject(i).getDouble("y").toFloat() * k
        into.moveTo(x(0), y(0))
        for (i in 1 until n - 1) into.quadraticTo(x(i), y(i), (x(i) + x(i + 1)) / 2, (y(i) + y(i + 1)) / 2)
        into.lineTo(x(n - 1), y(n - 1))
    }

    /** Cold roads first and hot ones on top; at night a soft light and a tighter one, and pale cores. */
    fun draw(c: android.graphics.Canvas, lines: JSONArray, palette: List<Color>, glow: Boolean, k: Float, softHalo: Float = 7f) {
        val paths = List(LEVELS) { Path() }
        val used = BooleanArray(LEVELS)
        for (i in 0 until lines.length()) {
            val line = lines.getJSONObject(i)
            val level = minOf(LEVELS - 1, maxOf(0, Math.round(line.getDouble("heat") * (LEVELS - 1)).toInt()))
            smooth(line.getJSONArray("points"), k, paths[level])
            used[level] = true
        }
        val levels = (0 until LEVELS).filter { used[it] }
        if (levels.isEmpty()) return
        val hottest = palette.last()
        fun heat(level: Int) = level.toDouble() / (LEVELS - 1)
        fun paint(width: Float, color: Color, blur: Float = 0f) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
            strokeWidth = width * k
            this.color = color.toArgb()
            if (blur > 0f) maskFilter = com.rimasbac.roadprint.share.gaussian(blur * k)   // iOS blur radius ≈ Gaussian sigma
        }
        if (glow) {
            for ((blur, opacity, extra, half) in listOf(Quad(softHalo, 0.34f, softHalo, true), Quad(2.2f, 0.6f, 2.2f, false))) {
                for (level in levels) {
                    val color = color(if (half) heat(level) * 0.5 else heat(level), palette)
                    c.drawPath(paths[level].asAndroidPath(), paint(width(heat(level)) + extra, color.copy(alpha = opacity), blur))
                }
            }
        } else {
            for (level in levels) c.drawPath(paths[level].asAndroidPath(), paint(width(heat(level)) + 1.6f, hottest.copy(alpha = 0.3f)))
        }
        for (level in levels) c.drawPath(paths[level].asAndroidPath(), paint(width(heat(level)), color(heat(level), palette)))
        if (glow) for (level in levels.filter { heat(it) > 0.55 }) {
            c.drawPath(paths[level].asAndroidPath(), paint(width(heat(level)) * 0.4f, hottest.copy(alpha = ((heat(level) - 0.55) / 0.45 * 0.9).toFloat())))
        }
    }

    private data class Quad(val blur: Float, val opacity: Float, val extra: Float, val half: Boolean)
}
