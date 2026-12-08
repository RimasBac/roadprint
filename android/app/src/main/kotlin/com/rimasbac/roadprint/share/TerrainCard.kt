package com.rimasbac.roadprint.share

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.compose.foundation.Canvas as ComposeCanvas
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rimasbac.roadprint.R
import com.rimasbac.roadprint.core.CoreRepo
import com.rimasbac.roadprint.core.contract.MainRoad
import com.rimasbac.roadprint.core.contract.ShareCardDisplay
import com.rimasbac.roadprint.core.contract.TerrainPlanResponse
import com.rimasbac.roadprint.core.contract.TerrainMode
import com.rimasbac.roadprint.core.contract.raw
import com.rimasbac.roadprint.design.Fonts
import com.rimasbac.roadprint.design.PrimaryButton
import com.rimasbac.roadprint.design.RoadSignSpec
import com.rimasbac.roadprint.design.TokenText
import com.rimasbac.roadprint.design.Tokens
import com.rimasbac.roadprint.design.style
import com.rimasbac.roadprint.ui.Format
import com.rimasbac.roadprint.pro.Paywall
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.ByteBuffer
import java.text.NumberFormat

// The Terrain share card (Pro; iOS TerrainCardView, TerrainTiles and the Terrain parts of ShareCardSheet; PARITY_SPEC
// §9d). The core plans the card from the share summary and renders the relief; this file fetches the tiles (the
// app's only network use, ADR 0006), draws the overlays and runs the share-sheet states.

/** Where the Terrain card is in the share sheet (iOS ShareCardSheet.TerrainState). */
sealed interface TerrainPhase {
    data object Idle : TerrainPhase
    data class Loading(val progress: Float?) : TerrainPhase
    data object Offline : TerrainPhase
    data object Failed : TerrainPhase
    class Ready(val picture: Bitmap) : TerrainPhase
}

class TerrainCardState {
    var phase by mutableStateOf<TerrainPhase>(TerrainPhase.Idle)
    var retry by mutableIntStateOf(0)
    var paywall by mutableStateOf(false)
    var sharing by mutableStateOf(false)
}

/** Prepares the card while it is the chosen style and the driver has Pro (iOS prepareTerrain). */
@Composable
fun rememberTerrainCard(tripId: String, card: ShareCardDisplay?, active: Boolean, pro: Boolean): TerrainCardState {
    val context = LocalContext.current
    val state = remember { TerrainCardState() }
    LaunchedEffect(active, pro, card, state.retry) {
        if (!active || !pro || card == null || state.phase is TerrainPhase.Ready) return@LaunchedEffect
        state.phase = TerrainPhase.Loading(0f)
        val main = Handler(Looper.getMainLooper())
        state.phase = try {
            TerrainPhase.Ready(TerrainCardPipeline.prepare(context, tripId, card) { value ->
                main.post { if (state.phase is TerrainPhase.Loading) state.phase = TerrainPhase.Loading((value * 0.8).toFloat()) }
            })
        } catch (e: Throwable) {
            if (e is CancellationException || !currentCoroutineContext().isActive) {
                if (state.phase is TerrainPhase.Loading) state.phase = TerrainPhase.Idle
                throw e
            }
            Log.w("RoadPrint", "Terrain card", e)
            if (e is TerrainTiles.Offline) TerrainPhase.Offline else TerrainPhase.Failed
        }
    }
    return state
}

object TerrainCardPipeline {
    /** Plans the card, fetches its tiles, renders the relief and draws the overlays: the 1080 × 1920 picture. */
    suspend fun prepare(context: Context, tripId: String, card: ShareCardDisplay, progress: (Double) -> Unit): Bitmap =
        make(context, tripId, card.mainRoad, progress) { plan -> strings(context, card, flat = plan.mode == TerrainMode.FLAT) }

    /** The 3D Year Card (iOS YearCardSheet.prepareRelief): the year's roads on the relief, with the year's words in the
     *  Terrain card's places: the "since" line as the kicker, MY ROAD · 2026, the distance, the most driven road's sign
     *  and the trips and places as a chip. */
    suspend fun prepareYear(context: Context, year: Int, texts: YearCardTexts, road: MainRoad?, progress: (Double) -> Unit): Bitmap =
        make(context, "year:$year", road, progress) {
            JSONObject().apply {
                put("date", texts.heroLabel); put("from", ""); put("to", ""); put("title", "${texts.title} · ${texts.year}")
                put("number", texts.distanceValue); put("unit", texts.distanceUnit); put("chips", JSONArray(listOf(texts.tripsLine)))
                put("summitKicker", "")
            }
        }

    /** Plans, fetches the tiles, renders the relief and draws the overlays for `id` (a trip, or "year:2026"). */
    private suspend fun make(context: Context, id: String, road: MainRoad?, progress: (Double) -> Unit,
                             strings: (TerrainPlanResponse) -> JSONObject): Bitmap {
        val plan = CoreRepo.terrainPlan(id)
        val tiles = plan.tiles.map { t -> TerrainTileId(t[0], t[1], t[2]) }
        val packed = TerrainTiles.packed(context, tiles, progress)
        val words = strings(plan)
        val land = withContext(Dispatchers.IO) { TerrainPng.landCover(context) } ?: error("land cover")
        val rendered = CoreRepo.terrainRender(id, words.toString(), packed, land.rgb, land.width, land.height)
        return withContext(Dispatchers.Default) {
            val n = ByteBuffer.wrap(rendered, 0, 4).order(java.nio.ByteOrder.LITTLE_ENDIAN).int
            // The render's layout has no contract type yet (TerrainCardFacade.swift builds it as a dictionary): read as JSON.
            val layout = JSONObject(String(rendered, 4, n, Charsets.UTF_8))
            val w = layout.getInt("width"); val h = layout.getInt("height")
            val relief = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            relief.copyPixelsFromBuffer(ByteBuffer.wrap(rendered, 4 + n, w * h * 4))
            TerrainCardArt.render(context, layout, relief, road).also { relief.recycle() }
        }
    }

    /** The card's words (iOS TerrainCardPipeline.content), from the core's share-card values. */
    fun strings(context: Context, card: ShareCardDisplay, flat: Boolean): JSONObject {
        val texts = CardTexts.make(context, card)
        val title = card.printTitle
        val chips = mutableListOf(Format.duration(card.movingSeconds))
        card.placeCount?.takeIf { it >= 2 }?.let { count ->
            chips += "${NumberFormat.getIntegerInstance().format(count)} ${CardTexts.noun(context, card.placeNoun.orEmpty())}"
        }
        if (flat) chips += context.getString(R.string.terrain_elevation_unavailable)
        return JSONObject().apply {
            put("date", texts.longDate); put("from", title.getOrElse(0) { "" }); put("to", title.getOrElse(1) { "" })
            put("number", texts.distanceValue); put("unit", texts.distanceUnit); put("chips", JSONArray(chips))
            put("summitKicker", context.getString(R.string.terrain_summit_kicker))
            texts.summitAltitude?.let { put("summitValue", it) }
            card.summitName?.ifEmpty { null }?.let { put("summitName", it) }
        }
    }
}

/** Draws the Terrain card over the core's relief (iOS TerrainCardArt), in export pixels. Values from the core's tokens. */
object TerrainCardArt {
    private fun color(hex: String, opacity: Double = 1.0): Int {
        val rgb = android.graphics.Color.parseColor(hex)
        return android.graphics.Color.argb((opacity.coerceIn(0.0, 1.0) * 255).toInt(), android.graphics.Color.red(rgb),
            android.graphics.Color.green(rgb), android.graphics.Color.blue(rgb))
    }

    private fun path(a: JSONArray): Path = Path().apply {
        var i = 0
        while (i + 1 < a.length()) {
            val x = a.getDouble(i).toFloat(); val y = a.getDouble(i + 1).toFloat()
            if (i == 0) moveTo(x, y) else lineTo(x, y)
            i += 2
        }
    }

    private fun runs(a: JSONArray) = (0 until a.length()).map { path(a.getJSONArray(it)) }

    /** A stroke from a token; `blur` is the Gaussian sigma in export pixels (iOS blur(radius:), tokens' std dev). */
    private fun stroke(s: JSONObject, cap: Paint.Cap = Paint.Cap.ROUND, blur: Double = 0.0) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = s.getDouble("width").toFloat(); strokeCap = cap; strokeJoin = Paint.Join.ROUND
        color = color(s.getString("color"), s.optDouble("opacity", 1.0))
        s.optJSONArray("dash")?.let { d -> pathEffect = DashPathEffect(FloatArray(d.length()) { maxOf(d.getDouble(it), 0.01).toFloat() }, 0f) }
        if (blur > 0) maskFilter = gaussian(blur.toFloat())
    }

    private fun typePaint(type: JSONObject) = CardFonts.paint(type.getString("family"), type.getInt("weight"),
        type.getDouble("size").toFloat(), type.getDouble("tracking").toFloat()).apply { color = color(type.getString("color")) }

    fun render(context: Context, layout: JSONObject, relief: Bitmap, road: MainRoad?): Bitmap {
        val t = layout.getJSONObject("tokens")
        val w = t.getDouble("exportWidth").toInt(); val h = t.getDouble("exportHeight").toInt()
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        // 1. The relief.
        c.drawBitmap(relief, null, RectF(0f, 0f, w.toFloat(), h.toFloat()), Paint(Paint.FILTER_BITMAP_FLAG))
        // 2. The scrims.
        val bg = t.getString("background"); val sc = t.getJSONObject("scrim")
        val topTo = sc.getDouble("topTo").toFloat(); val bottomFrom = sc.getDouble("bottomFrom").toFloat()
        c.drawRect(0f, 0f, w.toFloat(), topTo, Paint().apply {
            shader = LinearGradient(0f, 0f, 0f, topTo, color(bg, sc.getDouble("topOpacity")), color(bg, 0.0), Shader.TileMode.CLAMP)
        })
        c.drawRect(0f, bottomFrom, w.toFloat(), h.toFloat(), Paint().apply {
            shader = LinearGradient(0f, bottomFrom, 0f, h.toFloat(), color(bg, 0.0), color(bg, sc.getDouble("bottomOpacity")), Shader.TileMode.CLAMP)
        })
        // 3. The ribbon.
        ribbon(c, layout.getJSONObject("ribbon"), t.getJSONObject("ribbon"))
        // 4. Markers, the summit label and the type on one layer, with one soft ink shadow under it.
        val layer = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        Canvas(layer).let { lc ->
            places(lc, layout, t)
            layout.optJSONObject("summit")?.let { summit(lc, it, t) }
            type(context, lc, layout.getJSONObject("text"), t, road)
            // "Made with ROADPRINT" as on every other card (iOS TerrainCardView, board 2026-12-08): centred at 1550 px,
            // on this layer so it gets the type's soft shadow.
            lc.save()
            lc.scale(w / ShareCardArt.WIDTH, h / ShareCardArt.HEIGHT)
            ShareCardArt.signature(context, lc, context.getString(R.string.card_made_with), Tokens.Night.accentText, Tokens.Night.textSecondary)
            lc.restore()
        }
        // iOS: a shadow of radius 2·(blur + spread), whose Gaussian sigma is half that radius.
        val ts = t.getJSONObject("textShadow")
        val offset = IntArray(2)
        val sigma = (ts.getDouble("blur") + ts.getDouble("spread")).toFloat()
        val alpha = layer.extractAlpha(Paint().apply { maskFilter = gaussian(sigma) }, offset)
        c.drawBitmap(alpha, offset[0].toFloat(), offset[1].toFloat(), Paint().apply { color = color(ts.getString("color"), ts.getDouble("opacity")) })
        alpha.recycle()
        c.drawBitmap(layer, 0f, 0f, null)
        layer.recycle()
        return out
    }

    /** Hidden runs dashed, gap links dotted, the blurred ground shadow, then the lifted glow, casing, line and ends. */
    private fun ribbon(c: Canvas, r: JSONObject, k: JSONObject) {
        val visible = runs(r.getJSONArray("visible"))
        runs(r.getJSONArray("hidden")).forEach { c.drawPath(it, stroke(k.getJSONObject("occluded"), Paint.Cap.BUTT)) }
        runs(r.getJSONArray("gaps")).forEach { c.drawPath(it, stroke(k.getJSONObject("gap"))) }
        val shadow = k.getJSONObject("shadow")
        visible.forEach { c.drawPath(it, stroke(shadow, blur = shadow.getDouble("blur"))) }
        c.save()
        c.translate(0f, -k.getDouble("lift").toFloat())
        val glow = k.getJSONArray("glow")
        for (i in 0 until glow.length()) {
            val g = glow.getJSONObject(i)
            visible.forEach { c.drawPath(it, stroke(g, blur = g.getDouble("radius"))) }
        }
        visible.forEach { c.drawPath(it, stroke(k.getJSONObject("casing"))) }
        visible.forEach { c.drawPath(it, stroke(k.getJSONObject("line"))) }
        val e = k.getJSONObject("endpoint")
        val ends = r.getJSONArray("ends")
        for (i in 0 until ends.length()) {
            val p = ends.getJSONArray(i)
            val x = p.getDouble(0).toFloat(); val y = p.getDouble(1).toFloat(); val radius = e.getDouble("radius").toFloat()
            c.drawCircle(x, y, radius, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = color(e.getString("color"), e.getDouble("fillOpacity")) })
            c.drawCircle(x, y, radius, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE; strokeWidth = e.getDouble("stroke").toFloat(); color = color(e.getString("color"))
            })
        }
        c.restore()
    }

    private fun marker(c: Canvas, x: Float, y: Float, t: JSONObject) {
        val s = t.getJSONObject("summit")
        val r = s.getDouble("markerRadius").toFloat()
        c.drawCircle(x, y, r + s.getDouble("markerRing").toFloat(), Paint(Paint.ANTI_ALIAS_FLAG).apply { color = color(t.getString("background")) })
        c.drawCircle(x, y, r, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = color(s.getString("markerFill")) })
    }

    private fun places(c: Canvas, layout: JSONObject, t: JSONObject) {
        val places = layout.optJSONArray("places") ?: return
        for (i in 0 until places.length()) places.getJSONArray(i).let { marker(c, it.getDouble(0).toFloat(), it.getDouble(1).toFloat(), t) }
    }

    private fun summit(c: Canvas, s: JSONObject, t: JSONObject) {
        val m = s.getJSONArray("marker"); val end = s.getJSONArray("leaderEnd")
        val leader = t.getJSONObject("summit").getJSONObject("leader")
        c.drawLine(m.getDouble(0).toFloat(), m.getDouble(1).toFloat(), end.getDouble(0).toFloat(), end.getDouble(1).toFloat(),
            stroke(leader, Paint.Cap.BUTT))
        marker(c, m.getDouble(0).toFloat(), m.getDouble(1).toFloat(), t)
        val types = t.getJSONObject("type")
        val lines = s.getJSONArray("lines"); val baselines = s.getJSONArray("baselines")
        val keys = listOf("summitKicker", "summitValue", "summitName")
        for (i in 0 until minOf(lines.length(), baselines.length(), keys.size)) {
            c.drawText(lines.getString(i), s.getDouble("x").toFloat(), baselines.getDouble(i).toFloat(), typePaint(types.getJSONObject(keys[i])))
        }
    }

    private fun type(context: Context, c: Canvas, text: JSONObject, t: JSONObject, road: MainRoad?) {
        val l = t.getJSONObject("layout"); val y = t.getJSONObject("type")
        val side = t.getDouble("side").toFloat()
        c.drawText(text.getString("kicker"), side, l.getDouble("kickerBaseline").toFloat(), typePaint(y.getJSONObject("kicker")))
        val title = text.getJSONArray("title")
        val titlePaint = typePaint(y.getJSONObject("title"))
        for (i in 0 until title.length()) {
            c.drawText(title.getString(i), side, (l.getDouble("titleBaseline") + i * l.getDouble("titleLineHeight")).toFloat(), titlePaint)
        }
        // The number, then the unit at the number's advance + unitGap.
        val numberPaint = typePaint(y.getJSONObject("number"))
        val number = text.getString("number")
        val baseline = l.getDouble("numberBaseline").toFloat()
        c.drawText(number, side, baseline, numberPaint)
        c.drawText(text.getString("unit"), side + numberPaint.measureText(number) + l.getDouble("unitGap").toFloat(), baseline, typePaint(y.getJSONObject("unit")))
        // Road sign, then chips.
        var x = side
        val top = l.getDouble("chipTop").toFloat(); val h = l.getDouble("chipHeight").toFloat(); val gap = l.getDouble("chipGap").toFloat()
        if (road != null) {
            val size = l.getDouble("roadSignSize").toFloat()
            RoadSignSpec.layout(context, road.network.raw(), road.ref, size)?.let { sign ->
                RoadSignSpec.draw(context, c, sign, x, top, size)
                x += RoadSignSpec.width(context, road.network.raw(), road.ref, size) + gap
            }
        }
        val chip = t.getJSONObject("chip"); val chipType = y.getJSONObject("chip")
        val chipPaint = typePaint(chipType)
        val padding = l.getDouble("chipPaddingX").toFloat(); val radius = l.getDouble("chipRadius").toFloat()
        val chips = text.getJSONArray("chips")
        for (i in 0 until chips.length()) {
            val label = chips.getString(i)
            val w = chipPaint.measureText(label) + 2 * padding
            val rect = RectF(x, top, x + w, top + h)
            c.drawRoundRect(rect, radius, radius, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = color(chip.getString("fill")) })
            c.drawRoundRect(rect, radius, radius, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE; strokeWidth = chip.getDouble("strokeWidth").toFloat(); color = color(chip.getString("stroke"))
            })
            c.drawText(label, x + padding, top + h / 2 + chipType.getDouble("size").toFloat() * 0.36f, chipPaint)
            x += w + gap
        }
    }
}

// MARK: - share sheet parts

/** The small amber PRO capsule (iOS ProBadge). Hidden from accessibility: the labels say ", Pro" themselves. */
@Composable
fun ProBadge(modifier: Modifier = Modifier) {
    Box(modifier.clearAndSetSemantics {}.height(13.dp).background(Tokens.Night.route, CircleShape).padding(horizontal = 4.5.dp),
        contentAlignment = Alignment.Center) {
        Text("PRO", maxLines = 1, style = TextStyle(fontFamily = Fonts.inter, fontWeight = FontWeight.Bold, fontSize = 7.5.sp,
            letterSpacing = 0.6.sp, color = Tokens.Night.background))
    }
}

private var sample: androidx.compose.ui.graphics.ImageBitmap? = null
private var blurredSample: androidx.compose.ui.graphics.ImageBitmap? = null

/** The Terrain sample picture: sharp (locked), or blurred 14 card points while loading (iOS blur(radius: 14)). */
private fun terrainSample(context: Context, blurred: Boolean) = synchronized(TerrainCardArt) {
    if (blurred) blurredSample ?: runCatching {
        context.assets.open("sharestyles/terrain-sample.jpg").use { BitmapFactory.decodeStream(it) }
            .let { softened(it, 14f * it.width / ShareCardArt.WIDTH).asImageBitmap() }
    }.getOrNull()?.also { blurredSample = it }
    else sample ?: runCatching { context.assets.open("sharestyles/terrain-sample.jpg").use { BitmapFactory.decodeStream(it).asImageBitmap() } }
        .getOrNull()?.also { sample = it }
}

/** iOS withAnimation(.easeOut(duration: 0.35)) when the card is ready. */
private val easeOut = CubicBezierEasing(0f, 0f, 0.58f, 1f)

/** The Terrain page of the preview: the card, or the sample with a message (iOS TerrainPlaceholder). */
@Composable
fun TerrainPreview(state: TerrainCardState, pro: Boolean) {
    val description = stringResource(R.string.share_card_preview)
    Box(Modifier.fillMaxSize().semantics { contentDescription = description }) {
        if (!pro) TerrainPlaceholder(locked = true, offline = false, progress = null)
        else AnimatedContent(state.phase, Modifier.fillMaxSize(), label = "terrain",
            transitionSpec = { fadeIn(tween(350, easing = easeOut)) togetherWith fadeOut(tween(350, easing = easeOut)) },
            contentKey = { it is TerrainPhase.Ready }) { phase ->
            when (phase) {
                // Area-averaged to the preview's pixel size: a plain shrink of the fine relief is grainy and jagged.
                is TerrainPhase.Ready -> SharpImage(phase.picture, Modifier.fillMaxSize())
                is TerrainPhase.Offline, is TerrainPhase.Failed -> TerrainPlaceholder(locked = false, offline = true, progress = null)
                else -> TerrainPlaceholder(locked = false, offline = false, progress = (phase as? TerrainPhase.Loading)?.progress)
            }
        }
    }
}

@Composable
internal fun TerrainPlaceholder(locked: Boolean, offline: Boolean, progress: Float?) {
    val context = LocalContext.current
    Box(Modifier.fillMaxSize().background(Tokens.Night.background), contentAlignment = Alignment.Center) {
        terrainSample(context, blurred = !locked)?.let {
            Image(it, null, Modifier.fillMaxSize().alpha(if (locked) 0.55f else 0.7f), contentScale = ContentScale.Crop)
        }
        Box(Modifier.fillMaxSize().background(Tokens.Night.background.copy(alpha = if (locked) 0.25f else 0.35f)))
        Column(Modifier.padding(Tokens.Space.l.dp)
            .background(Tokens.Night.background.copy(alpha = 0.86f), RoundedCornerShape(Tokens.Radius.card.dp))
            .padding(horizontal = Tokens.Space.xl.dp, vertical = Tokens.Space.l.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Tokens.Space.s.dp)) {
            val bold = TextStyle(fontFamily = Fonts.inter, fontWeight = FontWeight.Bold, fontSize = 17.sp, color = Tokens.Night.text, textAlign = TextAlign.Center)
            val small = TextStyle(fontFamily = Fonts.inter, fontSize = 12.sp, color = Tokens.Night.textSecondary, textAlign = TextAlign.Center)
            when {
                locked -> {
                    ProBadge(Modifier.scale(1.6f).padding(bottom = Tokens.Space.xs.dp))
                    Text(stringResource(R.string.terrain_locked_title), style = bold)
                    Text(stringResource(R.string.terrain_locked_subtitle), style = small)
                }
                offline -> WifiSlash(Tokens.Night.textSecondary)
                else -> {
                    Text(stringResource(R.string.terrain_loading_title), style = bold)
                    Text(stringResource(R.string.terrain_loading_subtitle), style = small)
                    LinearProgressIndicator(progress = { progress ?: 0.05f }, modifier = Modifier.width(150.dp),
                        color = Tokens.Night.route, trackColor = Tokens.Night.border)
                }
            }
        }
    }
}

/** The `wifi.slash` symbol. */
@Composable
private fun WifiSlash(color: Color) {
    ComposeCanvas(Modifier.size(30.dp, 26.dp)) {
        val w = size.width; val h = size.height
        val s = Stroke(w * 0.08f, cap = StrokeCap.Round)
        val centre = Offset(w / 2, h * 0.92f)
        for (k in listOf(0.9f, 0.62f, 0.34f)) {
            val r = w * k / 2 * 1.1f
            drawArc(color, 225f, 90f, false, Offset(centre.x - r, centre.y - r), androidx.compose.ui.geometry.Size(2 * r, 2 * r), style = s)
        }
        drawCircle(color, w * 0.06f, centre)
        drawLine(color, Offset(w * 0.12f, h * 0.05f), Offset(w * 0.88f, h * 0.95f), w * 0.08f, StrokeCap.Round)
    }
}

/** The line under the strip (iOS terrain option row): leading, centred in the row's 34 height. */
@Composable
fun TerrainNote(pro: Boolean) {
    Box(Modifier.fillMaxWidth().defaultMinSize(minHeight = 34.dp), contentAlignment = Alignment.CenterStart) {
        TokenText(stringResource(if (pro) R.string.terrain_note else R.string.terrain_note_locked), Tokens.Type.statLabel,
            com.rimasbac.roadprint.design.LocalPalette.current.textSecondary, Modifier.fillMaxWidth(), align = TextAlign.Start)
    }
}

/** The Terrain action: unlock, a disabled Share while it loads, Share, or the message with Try again. */
@Composable
fun TerrainActions(state: TerrainCardState, pro: Boolean) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val p = com.rimasbac.roadprint.design.LocalPalette.current
    val phase = state.phase
    when {
        !pro -> PrimaryButton(stringResource(R.string.terrain_unlock)) { state.paywall = true }
        phase is TerrainPhase.Ready -> PrimaryButton(stringResource(R.string.share), enabled = !state.sharing) {
            state.sharing = true
            scope.launch {
                runCatching { shareTerrain(context, phase.picture) }
                state.sharing = false
            }
        }
        phase is TerrainPhase.Offline || phase is TerrainPhase.Failed -> Column(
            Modifier.fillMaxWidth().defaultMinSize(minHeight = Tokens.Size.buttonHeight.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Tokens.Space.xs.dp)) {
            TokenText(stringResource(if (phase is TerrainPhase.Offline) R.string.terrain_offline else R.string.terrain_failed),
                Tokens.Type.statLabel, p.textSecondary, align = TextAlign.Center)
            // The message stays until loading starts again (iOS terrainRetry += 1).
            TextButton(onClick = { state.retry++ }) {
                Text(stringResource(R.string.try_again), color = p.accentText, style = Tokens.Type.button.style())
            }
        }
        else -> PrimaryButton(stringResource(R.string.share), enabled = false) {}
    }
    if (state.paywall) Paywall { state.paywall = false }
}

/** Writes the 1080 × 1920 PNG and opens the share sheet (iOS ShareLink, preview "RoadPrint trip card"). */
private suspend fun shareTerrain(context: Context, picture: Bitmap) {
    val file = withContext(Dispatchers.IO) {
        File(CardFiles.dir(context), "RoadPrint-trip-terrain.png").also { f -> f.outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    }
    CardFiles.share(context, file, "image/png", context.getString(R.string.share_card_preview))
}
