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
import android.graphics.Typeface
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.res.ResourcesCompat
import com.rimasbac.roadprint.R
import com.rimasbac.roadprint.core.contract.CardPoint
import com.rimasbac.roadprint.core.contract.MapScene
import com.rimasbac.roadprint.core.contract.PlanePoint
import com.rimasbac.roadprint.core.contract.ShareCardDisplay
import com.rimasbac.roadprint.core.contract.ShareCardElevationShape
import com.rimasbac.roadprint.core.contract.ShareCardStyleID
import com.rimasbac.roadprint.design.RoadSignSpec
import com.rimasbac.roadprint.design.Tokens
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * The Night Highway and Road Atlas share cards, drawn as iOS App/Share/ShareCard.swift draws them, on a
 * platform canvas in card points (360 × 640). The preview scales the canvas to fit; the export scales it ×3
 * into a 1080 × 1920 bitmap. Every value comes from the core's `ShareCardDisplay` (made from the trip's
 * share summary only); [CardTexts] holds the app's strings for it.
 */
object ShareCardArt {
    const val WIDTH = 360f
    const val HEIGHT = 640f
    const val EXPORT_SCALE = 3f
    private const val MARGIN = 24f
    private const val SIGNATURE_CENTER = 516.67f
    private const val MARK_SIZE = 18.67f
    private const val MARK_RADIUS = 4.3f
    private const val FADE_TOP = 100f
    private const val FADE_BOTTOM = 80f
    private const val CHIP_HEIGHT = 24f
    private const val RING_RADIUS = 10f

    /** The colours of one card's map marks and labels (iOS ShareCardArt.Ink). */
    private class Ink(
        val text: Color, val secondary: Color, val route: Color, val ground: Color,
        val areaOpacity: Float, val crossedOpacity: Float, val otherOpacity: Float,
    )

    private val night = Ink(Tokens.Night.text, Tokens.Night.textSecondary, Tokens.Night.route, Tokens.Night.background, 0.85f, 0.42f, 0.22f)
    private val paper = Ink(Tokens.Day.text, Tokens.Day.textSecondary, Tokens.Day.route, Tokens.Day.background, 0.75f, 0.5f, 0.28f)

    private val typefaces = HashMap<Int, Typeface>()
    private var mark: Bitmap? = null

    @Synchronized
    private fun font(context: Context, res: Int): Typeface =
        typefaces.getOrPut(res) { ResourcesCompat.getFont(context, res) ?: Typeface.DEFAULT }

    internal fun inter(context: Context, weight: Int) = font(context, when (weight) {
        500 -> R.font.inter_500
        600 -> R.font.inter_600
        700 -> R.font.inter_700
        else -> R.font.inter_400
    })

    internal fun barlow(context: Context) = font(context, R.font.barlowcondensed_700)

    internal fun textPaint(face: Typeface, size: Float, color: Color, tracking: Float = 0f, alpha: Float = 1f) =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = face
            textSize = size
            letterSpacing = if (tracking != 0f) tracking / size else 0f
            this.color = color.copy(alpha = color.alpha * alpha).toArgb()
        }

    /** Shrinks `paint` so `text` fits `maxWidth`, never below `minScale` (SwiftUI minimumScaleFactor). */
    internal fun fit(paint: Paint, text: String, maxWidth: Float, minScale: Float) {
        val width = paint.measureText(text)
        if (width > maxWidth && width > 0) paint.textSize *= max(minScale, maxWidth / width)
    }

    private fun Color.argb(alpha: Float = 1f) = copy(alpha = this.alpha * alpha).toArgb()

    /** Draws the card at 360 × 640 on `canvas` (already scaled to the output). A `motion` other than STILL is a video frame. */
    fun draw(context: Context, canvas: Canvas, card: ShareCardDisplay, texts: CardTexts, motion: CardMotion = CardMotion.STILL) {
        canvas.save()
        canvas.clipRect(0f, 0f, WIDTH, HEIGHT)
        when (card.style) {
            ShareCardStyleID.ROAD_ATLAS -> roadAtlas(context, canvas, card, texts, motion)
            else -> nightHighway(context, canvas, card, texts, motion)
        }
        canvas.restore()
    }

    /** The 1080 × 1920 picture. */
    fun export(context: Context, card: ShareCardDisplay, texts: CardTexts): Bitmap = render { draw(context, it, card, texts) }

    /** A 1080 × 1920 bitmap with `draw` working in card points. */
    fun render(draw: (Canvas) -> Unit): Bitmap {
        val bitmap = Bitmap.createBitmap((WIDTH * EXPORT_SCALE).toInt(), (HEIGHT * EXPORT_SCALE).toInt(), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.scale(EXPORT_SCALE, EXPORT_SCALE)
        draw(canvas)
        return bitmap
    }

    // MARK: Night Highway

    private fun nightHighway(context: Context, c: Canvas, card: ShareCardDisplay, t: CardTexts, motion: CardMotion) {
        val progress = motion.progress
        val shift = card.shift.toFloat()
        val mapHeight = card.mapHeight.toFloat()
        c.drawColor(Tokens.Night.background.toArgb())
        card.scene?.let { scene ->
            c.save()
            c.clipRect(0f, 0f, WIDTH, mapHeight)
            base(c, scene, dark = true)
            val recorded = routes(scene, MapScene.Route.Kind.RECORDED)
            if (progress >= 1f) gaps(c, scene, Tokens.Night.textSecondary)
            val drawn = trimmed(recorded, progress)
            if (drawn.first.isNotEmpty()) {
                for ((width, blur, opacity) in listOf(Triple(30f, 15f, 0.16f), Triple(13f, 7f, 0.38f), Triple(7f, 2.5f, 0.7f))) {
                    val halo = stroke(width, Tokens.Night.route.argb(opacity)).apply { maskFilter = gaussian(blur) }
                    drawn.first.forEach { c.drawPath(it, halo) }
                }
                val core = stroke(3.3f, Tokens.Night.route.argb())
                val centre = stroke(1f, Tokens.Night.heat5.argb(0.85f))
                drawn.first.forEach { c.drawPath(it, core); c.drawPath(it, centre) }
            }
            val tip = drawn.second
            if (progress > 0f && progress < 1f && tip != null) {
                c.drawCircle(tip[0], tip[1], 13.33f, fill(Tokens.Night.heat5.argb(0.45f)).apply { maskFilter = gaussian(5.33f) })
                c.drawCircle(tip[0], tip[1], 2.33f, fill(android.graphics.Color.WHITE))
            }
            marks(context, c, scene, recorded, card, t, night, motion)
            // The fades over the map's top and bottom.
            val bg = Tokens.Night.background
            c.drawRect(0f, 0f, WIDTH, FADE_TOP, Paint().apply { shader = LinearGradient(0f, 0f, 0f, FADE_TOP, bg.argb(), bg.argb(0f), Shader.TileMode.CLAMP) })
            c.drawRect(0f, mapHeight - FADE_BOTTOM, WIDTH, mapHeight, Paint().apply {
                shader = LinearGradient(0f, mapHeight - FADE_BOTTOM, 0f, mapHeight, bg.argb(0f), bg.argb(), Shader.TileMode.CLAMP)
            })
            c.restore()
        }

        if (t.showsStats) {
            // The number at 1150 px, the places at 1222 px, the chips from 1262 px. The number and its unit shrink
            // together to fit between x 21 and the right margin, never below half (iOS minimumScaleFactor 0.5).
            val number = textPaint(barlow(context), 100f, Tokens.Night.text, tracking = -0.67f)
            val unit = textPaint(barlow(context), 26f, Tokens.Night.accentText, tracking = 1f)
            val numberX = MARGIN - 3f
            val unitText = t.distanceUnit.uppercase()
            val maxWidth = WIDTH - numberX - MARGIN
            val words = number.measureText(t.distanceValue) + unit.measureText(unitText)
            if (words + 6f > maxWidth && words > 0f) {
                val s = max(0.5f, (maxWidth - 6f) / words)
                number.textSize *= s; unit.textSize *= s
            }
            val finalWidth = number.measureText(t.distanceValue)
            c.drawText(t.distanceText(progress), numberX, 383.33f + shift, number)
            c.drawText(unitText, numberX + finalWidth + 6f, 383.33f + shift, unit)

            val subtitle = textPaint(inter(context, 600), 14f, Tokens.Night.text)
            fit(subtitle, t.subtitle, WIDTH - 2 * MARGIN, 0.6f)
            c.drawText(t.subtitle, MARGIN, 407.33f + shift, subtitle)

            // The sign 88 px tall, the first chip 22 px to its right.
            val rowTop = 418f + shift
            var x = MARGIN
            t.road?.let { road ->
                RoadSignSpec.layout(context, road.network, road.ref, 88f)?.let { layout ->
                    RoadSignSpec.draw(context, c, layout, x, rowTop, 29.33f)
                    x += RoadSignSpec.width(context, road.network, road.ref, 29.33f, 88f) + 2f + 5.3f
                }
            }
            val chipText = textPaint(inter(context, 500), 11.5f, Tokens.Night.text)
            val chipTop = rowTop + (29.33f - CHIP_HEIGHT) / 2
            for (chip in t.chips) {
                val w = chipText.measureText(chip) + 2 * 11.3f
                val rect = RectF(x, chipTop, x + w, chipTop + CHIP_HEIGHT)
                c.drawRoundRect(rect, CHIP_HEIGHT / 2, CHIP_HEIGHT / 2, fill(Tokens.Night.land.argb()))
                val inset = RectF(rect).apply { inset(0.335f, 0.335f) }
                c.drawRoundRect(inset, CHIP_HEIGHT / 2, CHIP_HEIGHT / 2, stroke(0.67f, Tokens.Night.border.argb(), round = false))
                c.drawText(chip, x + 11.3f, centredBaseline(chipText, chipTop + CHIP_HEIGHT / 2), chipText)
                x += w + 5.3f
            }
        }
        card.elevation?.let { elevation ->
            // The strip from 1370 px, edge to edge, its amber running on to the bottom edge (iOS ShareCard, board
            // 2026-12-07): art fills the band Stories and TikTok cover, the type stays above it.
            c.save()
            c.translate(0f, NIGHT_STRIP_TOP)
            strip(c, elevation, WIDTH, HEIGHT - NIGHT_STRIP_TOP, Tokens.Night.route, 0.45f, 0.1f, Tokens.Night.text, progress,
                  fillMid = 0.2f, curve = 40f)
            c.restore()
        }
        signature(context, c, t, Tokens.Night.accentText, Tokens.Night.textSecondary)
    }

    // MARK: Road Atlas

    private fun roadAtlas(context: Context, c: Canvas, card: ShareCardDisplay, t: CardTexts, motion: CardMotion) {
        val progress = motion.progress
        val shift = card.shift.toFloat()
        val mapTop = card.mapTop.toFloat()
        val mapHeight = card.mapHeight.toFloat()
        c.drawColor(Tokens.Day.background.toArgb())
        if (t.showsHeader) {
            // The header below the top 220 px: title at 300 px, date at 356 px, sign from 226 px.
            val title = textPaint(barlow(context), 30f, Tokens.Day.text)
            val titleText = t.title.uppercase()
            fit(title, titleText, WIDTH - 2 * MARGIN - (if (t.road == null) 0f else 60f), 0.5f)
            c.drawText(titleText, MARGIN, 100f, title)
            c.drawText(t.longDate, MARGIN, 118.67f, textPaint(inter(context, 400), 11.5f, Tokens.Day.textSecondary))
            t.road?.let { road ->
                RoadSignSpec.layout(context, road.network, road.ref, 120f)?.let { layout ->
                    val w = RoadSignSpec.width(context, road.network, road.ref, 40f, 120f)
                    RoadSignSpec.draw(context, c, layout, WIDTH - MARGIN - w, 75.33f, 40f)
                }
            }
        }
        card.scene?.let { scene ->
            c.save()
            c.translate(0f, mapTop)
            c.clipRect(0f, 0f, WIDTH, mapHeight)
            base(c, scene, dark = false)
            val recorded = routes(scene, MapScene.Route.Kind.RECORDED)
            if (progress >= 1f) gaps(c, scene, Tokens.Day.textSecondary)
            val drawn = trimmed(recorded, progress)
            val edge = stroke(3.33f + 0.67f, Tokens.Day.routeEdge.argb())
            val route = stroke(3.33f, Tokens.Day.route.argb())
            drawn.first.forEach { c.drawPath(it, edge) }
            drawn.first.forEach { c.drawPath(it, route) }
            val tip = drawn.second
            if (progress > 0f && progress < 1f && tip != null) {
                c.drawCircle(tip[0], tip[1], 9f, fill(Tokens.Day.route.argb(0.45f)).apply { maskFilter = gaussian(4f) })
                c.drawCircle(tip[0], tip[1], 2.33f, fill(Tokens.Day.routeEdge.argb()))
            }
            marks(context, c, scene, recorded, card, t, paper, motion)
            val rule = fill(Tokens.Day.border.argb())
            c.drawRect(0f, 0f, WIDTH, 0.67f, rule)
            c.drawRect(0f, mapHeight - 0.67f, WIDTH, mapHeight, rule)
            c.restore()
        }
        if (t.showsStats) {
            // The rule at 1212 px, the numbers at 1312 px, their labels at 1352 px.
            c.drawRect(MARGIN, 404f + shift, WIDTH - MARGIN, 405f + shift, fill(Tokens.Day.text.argb()))
            val column = (WIDTH - 2 * MARGIN) / max(t.stats.size, 1)
            t.stats.forEachIndexed { i, stat ->
                val value = textPaint(barlow(context), 26f, Tokens.Day.text)
                fit(value, stat.first, column, 0.6f)
                c.drawText(stat.first, MARGIN + i * column, 437.33f + shift, value)
                val label = textPaint(inter(context, 600), 7.5f, Tokens.Day.textSecondary, tracking = 1.5f)
                val labelText = stat.second.uppercase()
                fit(label, labelText, column, 0.6f)
                c.drawText(labelText, MARGIN + i * column, 450.67f + shift, label)
            }
        }
        card.elevation?.let { elevation ->
            // Edge to edge and on to the bottom edge, like Night Highway.
            c.save()
            c.translate(0f, ATLAS_STRIP_TOP)
            strip(c, elevation, WIDTH, HEIGHT - ATLAS_STRIP_TOP, Tokens.Day.route, 0.4f, 0.1f, null, progress,
                  fillMid = 0.18f, curve = 36.67f)
            c.restore()
        }
        signature(context, c, t, Tokens.Day.text, Tokens.Day.textSecondary)
    }

    // MARK: Shared parts

    private fun stroke(width: Float, color: Int, round: Boolean = true) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = width
        this.color = color
        if (round) { strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    }

    private fun fill(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }

    internal fun centredBaseline(paint: Paint, centreY: Float): Float {
        val fm = paint.fontMetrics
        return centreY - (fm.ascent + fm.descent) / 2
    }

    private fun points(a: List<PlanePoint>): List<FloatArray> = a.map { floatArrayOf(it.x.toFloat(), it.y.toFloat()) }

    private fun cardPoints(a: List<CardPoint>): List<FloatArray> = a.map { floatArrayOf(it.x.toFloat(), it.y.toFloat()) }

    private fun path(points: List<FloatArray>, close: Boolean = false, into: Path = Path()) = into.apply {
        points.forEachIndexed { i, p -> if (i == 0) moveTo(p[0], p[1]) else lineTo(p[0], p[1]) }
        if (close) close()
    }

    private fun routes(scene: MapScene, kind: MapScene.Route.Kind): List<List<FloatArray>> =
        scene.routes.filter { it.kind == kind }.map { points(it.points) }

    /** The land, region and country borders (iOS MapSceneRenderer limited to those layers, at ×3). */
    internal fun base(c: Canvas, scene: MapScene, dark: Boolean, regionBorders: Boolean = true) {
        val land = if (dark) Tokens.Night.land else Tokens.Day.land
        val border = if (dark) Tokens.Night.border else Tokens.Day.border
        val shapes = scene.outlines.map { o ->
            o.kind to Path().apply {
                fillType = Path.FillType.EVEN_ODD
                o.rings.forEach { path(points(it), close = true, into = this) }
            }
        }
        val landPaint = fill(land.argb())
        shapes.forEach { c.drawPath(it.second, landPaint) }
        val region = stroke(1f / EXPORT_SCALE, border.argb(), round = false)
        val country = stroke(Tokens.Stroke.countryBorder, border.argb(), round = false)
        if (regionBorders) shapes.filter { it.first == MapScene.Outline.Kind.REGION }.forEach { c.drawPath(it.second, region) }
        shapes.filter { it.first == MapScene.Outline.Kind.COUNTRY }.forEach { c.drawPath(it.second, country) }
    }

    private fun gaps(c: Canvas, scene: MapScene, color: Color) {
        val paint = stroke(Tokens.Stroke.gap, color.argb()).apply { pathEffect = DashPathEffect(floatArrayOf(0.01f, Tokens.Size.gapDotSpacing), 0f) }
        routes(scene, MapScene.Route.Kind.GAP).forEach { c.drawPath(path(it), paint) }
    }

    private fun length(points: List<FloatArray>) =
        points.zipWithNext().fold(0.0) { s, (a, b) -> s + hypot((b[0] - a[0]).toDouble(), (b[1] - a[1]).toDouble()) }

    /** The recorded lines cut at `progress` of their total length, and the cut's point (iOS ShareCardArt.trimmed). */
    private fun trimmed(routes: List<List<FloatArray>>, progress: Float): Pair<List<Path>, FloatArray?> {
        val lengths = routes.map(::length)
        val total = lengths.sum()
        if (progress >= 1f || total <= 0) return routes.map { path(it) } to null
        var left = total * max(progress, 0f)
        val paths = ArrayList<Path>()
        for ((route, routeLength) in routes.zip(lengths)) {
            if (left >= routeLength) { paths += path(route); left -= routeLength; continue }
            val pts = arrayListOf(route[0])
            for ((a, b) in route.zipWithNext()) {
                val step = hypot((b[0] - a[0]).toDouble(), (b[1] - a[1]).toDouble())
                if (left >= step) { pts += b; left -= step } else {
                    val f = if (step > 0) (left / step).toFloat() else 0f
                    pts += floatArrayOf(a[0] + (b[0] - a[0]) * f, a[1] + (b[1] - a[1]) * f)
                    break
                }
            }
            paths += path(pts)
            return paths to pts.last()
        }
        return paths to null
    }

    /** Start and end rings, the highest point, the start and end names, the summit label and region codes. */
    private fun marks(context: Context, c: Canvas, scene: MapScene, recorded: List<List<FloatArray>>, card: ShareCardDisplay,
                      t: CardTexts, ink: Ink, motion: CardMotion) {
        val sceneWidth = scene.width.toFloat()
        val start = scene.startArea
        val end = scene.endArea
        fun centre(a: MapScene.Area) = floatArrayOf(a.center.x.toFloat(), a.center.y.toFloat())
        val oneArea = start != null && end != null && centre(start).contentEquals(centre(end)) || (start == null && end == null)
        // In the video the highest point and the end fade in over a quarter of a second as the route reaches
        // them (core CardVideoPlan); a picture has everything drawn.
        val endAlpha = motion.end
        for ((area, alpha) in listOfNotNull(start?.let { it to 1f }, if (oneArea) null else end?.let { it to endAlpha })) {
            if (alpha <= 0f) continue
            val (cx, cy) = centre(area).let { it[0] to it[1] }
            c.drawCircle(cx, cy, RING_RADIUS, fill(ink.route.argb(0.13f * alpha)))
            c.drawCircle(cx, cy, RING_RADIUS, stroke(1f, ink.route.argb(alpha)).apply { pathEffect = DashPathEffect(floatArrayOf(1.67f, 2.33f), 0f) })
            c.drawCircle(cx, cy, 3f, fill(ink.ground.argb(alpha)))
            c.drawCircle(cx, cy, 2f, fill(ink.route.argb(alpha)))
        }

        val summit = scene.summit
        val summitAlpha = if (summit != null) motion.summit else 0f
        if (summit != null && summitAlpha > 0f) {
            val p = summit.position
            val x = p.x.toFloat(); val y = p.y.toFloat()
            val grow = 0.6f + 0.4f * summitAlpha
            val w = 8.67f * grow; val h = 7.33f * grow
            c.drawPath(Path().apply { moveTo(x, y - h / 2); lineTo(x + w / 2, y + h / 2); lineTo(x - w / 2, y + h / 2); close() },
                fill(ink.text.argb(summitAlpha)))
        }

        val taken = ArrayList<RectF>()
        val routePoints = recorded.flatten()
        fun areaLabel(area: MapScene.Area?, text: String?, alpha: Float) {
            if (area == null || text.isNullOrEmpty() || alpha <= 0f) return
            val paint = textPaint(inter(context, 600), 7.33f, ink.text, tracking = 0.83f, alpha = ink.areaOpacity * alpha)
            val label = text.uppercase()
            val width = paint.measureText(label)
            val (cx, cy) = centre(area).let { it[0] to it[1] }
            // The label goes on the side of the ring the route does not leave from.
            val near = routePoints.filter { val d = hypot(it[0] - cx, it[1] - cy); d > 12 && d < 70 }
            val pool = near.ifEmpty { routePoints }
            val routeY = if (pool.isEmpty()) cy else pool.map { it[1] }.average().toFloat()
            val baseline = if (routeY > cy) cy - 16.7f else cy + 24f
            val aligned = if (cx < sceneWidth / 2) cx - RING_RADIUS else cx + RING_RADIUS - width
            val x = min(max(aligned, MARGIN), sceneWidth - MARGIN - width)
            c.drawText(label, x, baseline, paint)
            val fm = paint.fontMetrics
            taken += RectF(x, baseline + fm.ascent, x + width, baseline + fm.descent)
        }
        areaLabel(start, t.startLabel, 1f)
        if (!oneArea) areaLabel(end, t.endLabel, endAlpha)

        val box = summit?.labelBounds
        if (summit != null && box != null && summitAlpha > 0f) {
            val bx = box.x.toFloat(); val by = box.y.toFloat()
            val bw = box.width.toFloat(); val bh = box.height.toFloat()
            val right = bx > summit.position.x
            fun line(text: String, paint: Paint, baseline: Float) {
                val x = if (right) bx else bx + bw - paint.measureText(text)
                c.drawText(text, x, baseline, paint)
            }
            line(t.summitLabel, textPaint(inter(context, 700), 9.33f, ink.text, alpha = summitAlpha), by + 7.67f)
            t.summitAltitude?.let { line(it, textPaint(inter(context, 500), 8f, ink.secondary, alpha = summitAlpha), by + 18.33f) }
            taken += RectF(bx, by, bx + bw, by + bh)
        }

        val crossed = card.crossedCodes.toSet()
        for (l in scene.regionLabels) {
            val b = l.bounds
            val r = RectF(b.x.toFloat(), b.y.toFloat(), (b.x + b.width).toFloat(), (b.y + b.height).toFloat())
            val padded = RectF(r).apply { inset(-6f, -6f) }
            if (taken.any { RectF.intersects(it, padded) }) continue
            val isCrossed = l.placeCode.let { !it.isNullOrEmpty() && it in crossed }
            val paint = textPaint(inter(context, 600), 12.67f, ink.secondary, tracking = 3f,
                alpha = if (isCrossed) ink.crossedOpacity else ink.otherOpacity).apply { textAlign = Paint.Align.CENTER }
            c.drawText(l.text.uppercase(), r.centerX(), centredBaseline(paint, r.centerY()), paint)
        }
    }

    private const val NIGHT_STRIP_TOP = 456.67f
    private const val ATLAS_STRIP_TOP = 464f

    /** The elevation line over a fill fading from `fillTop` at the line to `fillBottom` at the bottom edge. With `curve`,
     *  the line sits in the top `curve` points and the fill runs on to the bottom, through `fillMid` at the curve's foot. */
    private fun strip(c: Canvas, elevation: ShareCardElevationShape, w: Float, h: Float, line: Color, fillTop: Float, fillBottom: Float,
                      dot: Color?, progress: Float, lineWidth: Float = 1.5f, topInset: Float = 4f, fillMid: Float? = null, curve: Float? = null) {
        if (progress <= 0f) return
        val finished = progress >= 1f
        val ch = minOf(curve ?: h, h)
        fun at(p: FloatArray) = floatArrayOf(p[0] * w, topInset + (1 - p[1]) * (ch - topInset - lineWidth))
        c.save()
        if (!finished) c.clipRect(0f, 0f, w * progress, h)
        val series = elevation.series.map(::cardPoints)
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = if (fillMid != null) {
                val mid = ((ch - topInset) / maxOf(h - topInset, 1f)).coerceIn(0f, 1f)
                LinearGradient(0f, topInset, 0f, h, intArrayOf(line.argb(fillTop), line.argb(fillMid), line.argb(fillBottom)),
                    floatArrayOf(0f, mid, 1f), Shader.TileMode.CLAMP)
            } else LinearGradient(0f, topInset, 0f, h, line.argb(fillTop), line.argb(fillBottom), Shader.TileMode.CLAMP)
        }
        val linePaint = stroke(lineWidth, line.argb())
        for (s in series) {
            val pts = s.map(::at)
            if (pts.size < 2) continue
            val linePath = path(pts)
            val area = Path(linePath).apply { lineTo(pts.last()[0], h); lineTo(pts[0][0], h); close() }
            c.drawPath(area, fillPaint)
            c.drawPath(linePath, linePaint)
        }
        val summit = floatArrayOf(elevation.summit.x.toFloat(), elevation.summit.y.toFloat())
        if (dot != null && (finished || summit[0] <= progress)) {
            val p = at(summit)
            c.drawCircle(p[0], p[1], 2.5f, fill(dot.argb()))
        }
        // While drawing: a dot at the front, level with the route's headlight (inside the clip, as iOS).
        if (!finished) {
            val front = series.firstNotNullOfOrNull { value(it, progress) }
            if (front != null) {
                val p = at(front)
                c.drawCircle(p[0], p[1], 2.5f, fill(line.argb()))
            }
        }
        c.restore()
    }

    /** The point of `series` at share `x` of the distance, if the series covers it (iOS ShareCardArt.value). */
    private fun value(series: List<FloatArray>, x: Float): FloatArray? {
        if (series.isEmpty() || x < series.first()[0] || x > series.last()[0]) return null
        for ((a, b) in series.zipWithNext()) {
            if (x >= a[0] && x <= b[0]) {
                val t = if (b[0] > a[0]) (x - a[0]) / (b[0] - a[0]) else 0f
                return floatArrayOf(x, a[1] + (b[1] - a[1]) * t)
            }
        }
        return series.last()
    }

    /** The mark and "Made with ROADPRINT", centred at 1550 px. */
    private fun signature(context: Context, c: Canvas, t: CardTexts, word: Color, caption: Color) = signature(context, c, t.madeWith, word, caption)

    internal fun signature(context: Context, c: Canvas, madeWithText: String, word: Color, caption: Color) {
        val small = textPaint(inter(context, 600), 6f, caption, tracking = 1.5f)
        val big = textPaint(inter(context, 700), 10f, word, tracking = 3f)
        val madeWith = madeWithText.uppercase()
        val textWidth = max(small.measureText(madeWith), big.measureText("ROADPRINT"))
        val total = MARK_SIZE + 7f + textWidth
        val left = (WIDTH - total) / 2
        val markTop = SIGNATURE_CENTER - MARK_SIZE / 2
        val bitmap = mark ?: BitmapFactory.decodeResource(context.resources, R.drawable.brand_mark).also { mark = it }
        val rect = RectF(left, markTop, left + MARK_SIZE, markTop + MARK_SIZE)
        c.save()
        c.clipPath(Path().apply { addRoundRect(rect, MARK_RADIUS, MARK_RADIUS, Path.Direction.CW) })
        c.drawBitmap(bitmap, null, rect, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
        c.restore()
        c.drawRoundRect(RectF(rect).apply { inset(0.25f, 0.25f) }, MARK_RADIUS, MARK_RADIUS, stroke(0.5f, caption.argb(0.35f), round = false))
        val fs = small.fontMetrics
        val fb = big.fontMetrics
        val blockHeight = (fs.descent - fs.ascent) + 1.5f + (fb.descent - fb.ascent)
        val top = SIGNATURE_CENTER - blockHeight / 2
        val textX = left + MARK_SIZE + 7f
        c.drawText(madeWith, textX, top - fs.ascent, small)
        c.drawText("ROADPRINT", textX, top + (fs.descent - fs.ascent) + 1.5f - fb.ascent, big)
    }
}
