package com.rimasbac.roadprint.share

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.media.ExifInterface
import android.net.Uri
import android.text.format.DateFormat
import androidx.core.content.res.ResourcesCompat
import com.rimasbac.roadprint.R
import com.rimasbac.roadprint.design.RoadSignSpec
import com.rimasbac.roadprint.ui.Format
import org.json.JSONArray
import org.json.JSONObject
import java.text.NumberFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import kotlin.math.max
import kotlin.math.pow

/** The bundled fonts by family and weight, as iOS CoreTextMeasurer names them (Regular/Medium/SemiBold/Bold). */
object CardFonts {
    private lateinit var appContext: Context
    private val faces = HashMap<Int, Typeface>()

    fun init(context: Context) { appContext = context.applicationContext }

    @Synchronized
    fun typeface(family: String, weight: Int): Typeface {
        val res = if (family.startsWith("Barlow")) {
            if (weight < 650) R.font.barlowcondensed_600 else R.font.barlowcondensed_700
        } else when {
            weight < 450 -> R.font.inter_400
            weight < 550 -> R.font.inter_500
            weight < 650 -> R.font.inter_600
            else -> R.font.inter_700
        }
        return faces.getOrPut(res) { ResourcesCompat.getFont(appContext, res) ?: Typeface.DEFAULT }
    }

    fun paint(family: String, weight: Int, size: Float, tracking: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = typeface(family, weight)
        textSize = size
        letterSpacing = if (size > 0 && tracking != 0f) tracking / size else 0f
    }

    /** The ink box of `text` set at x 0 on baseline 0, y down: x, width, top, bottom (iOS CTLineGetImageBounds). */
    fun ink(text: String, family: String, weight: Int, size: Float, tracking: Float): FloatArray {
        if (text.isEmpty()) return floatArrayOf(0f, 0f, 0f, 0f)
        val path = Path()
        paint(family, weight, size, tracking).getTextPath(text, 0, text.length, 0f, 0f, path)
        val r = RectF()
        path.computeBounds(r, true)
        return if (r.isEmpty) floatArrayOf(0f, 0f, 0f, 0f) else floatArrayOf(r.left, r.width(), r.top, r.bottom)
    }
}

/** What the Print card sits on (iOS PrintBackdrop). The ink follows the backdrop. */
enum class PrintBackdrop(val id: String, val label: Int) {
    NightSky("nightSky", R.string.backdrop_night_sky),
    BrightSky("brightSky", R.string.backdrop_bright_sky),
    Photo("photo", R.string.backdrop_your_photo),
    Clear("clear", R.string.backdrop_clear);

    fun ink(photo: Bitmap?): String = when (this) {
        NightSky, Clear -> "light"
        BrightSky -> "dark"
        Photo -> photo?.let { PrintInkChooser.ink(it) } ?: "light"
    }
}

/** Dark type on bright photos: mean luminance of the card's lower two thirds above 0.35 (iOS PrintInkChooser). */
object PrintInkChooser {
    const val THRESHOLD = 0.35

    fun ink(photo: Bitmap): String = if (luminance(photo) > THRESHOLD) "dark" else "light"

    fun luminance(photo: Bitmap): Double {
        val w = 9; val h = 16
        val small = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val k = max(w.toDouble() / photo.width, h.toDouble() / photo.height)
        val dw = photo.width * k; val dh = photo.height * k
        Canvas(small).drawBitmap(photo, null, RectF(((w - dw) / 2).toFloat(), ((h - dh) / 2).toFloat(),
            ((w + dw) / 2).toFloat(), ((h + dh) / 2).toFloat()), Paint(Paint.FILTER_BITMAP_FLAG))
        fun lin(c: Int): Double { val v = c / 255.0; return if (v <= 0.04045) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4) }
        var sum = 0.0; var n = 0
        for (y in h / 3 until h) for (x in 0 until w) {
            val c = small.getPixel(x, y)
            sum += 0.2126 * lin((c shr 16) and 0xff) + 0.7152 * lin((c shr 8) and 0xff) + 0.0722 * lin(c and 0xff)
            n++
        }
        return if (n > 0) sum / n else 0.0
    }
}

/** The bundled backdrops and the driver's photo, decoded at card size. */
object PrintAssets {
    private val cache = HashMap<String, Bitmap?>()

    @Synchronized
    fun backdrop(context: Context, backdrop: PrintBackdrop, photo: Bitmap?): Bitmap? = when (backdrop) {
        PrintBackdrop.NightSky -> cache.getOrPut("night-sky") { asset(context, "sharebackdrops/night-sky.jpg") }
        PrintBackdrop.BrightSky -> cache.getOrPut("bright-sky") { asset(context, "sharebackdrops/bright-sky.jpg") }
        PrintBackdrop.Photo -> photo
        PrintBackdrop.Clear -> null
    }

    private fun asset(context: Context, path: String) = runCatching { context.assets.open(path).use { BitmapFactory.decodeStream(it) } }.getOrNull()

    /**
     * The picked photo, downsampled to about the card's export size and turned upright by its EXIF orientation
     * (iOS UIImage does this), so the preview, the ink choice and the export all see it the right way up.
     */
    fun photo(context: Context, uri: Uri): Bitmap? = runCatching {
        val orientation = context.contentResolver.openInputStream(uri)?.use {
            ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        } ?: ExifInterface.ORIENTATION_NORMAL
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        // Sized as it will stand: a quarter turn swaps the stored width and height.
        val turned = orientation in listOf(ExifInterface.ORIENTATION_TRANSPOSE, ExifInterface.ORIENTATION_ROTATE_90,
            ExifInterface.ORIENTATION_TRANSVERSE, ExifInterface.ORIENTATION_ROTATE_270)
        val w = if (turned) bounds.outHeight else bounds.outWidth
        val h = if (turned) bounds.outWidth else bounds.outHeight
        var sample = 1
        while (w / (sample * 2) >= 1080 && h / (sample * 2) >= 1920) sample *= 2
        val decoded = context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: return@runCatching null
        upright(decoded, orientation)
    }.getOrNull()

    /** `bitmap` turned and mirrored as its EXIF orientation says. */
    private fun upright(bitmap: Bitmap, orientation: Int): Bitmap {
        val m = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.setScale(-1f, 1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> m.setRotate(180f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> { m.setRotate(180f); m.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_TRANSPOSE -> { m.setRotate(90f); m.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_ROTATE_90 -> m.setRotate(90f)
            ExifInterface.ORIENTATION_TRANSVERSE -> { m.setRotate(-90f); m.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_ROTATE_270 -> m.setRotate(-90f)
            else -> return bitmap
        }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, m, true).also { if (it !== bitmap) bitmap.recycle() }
    }
}

/** The words of the Print card (iOS PrintCardContent.input), from the core's share-card values. */
object PrintCardContent {
    /** (label, value) stats, in order: moving time, places, highest point. */
    fun stats(context: Context, card: JSONObject): List<Pair<String, String>> {
        val out = mutableListOf(context.getString(R.string.moving_time) to Format.duration(card.getDouble("movingSeconds")))
        if (card.has("placeCount") && !card.isNull("placeCount")) {
            out += CardTexts.noun(context, card.getString("placeNoun")) to NumberFormat.getIntegerInstance().format(card.getInt("placeCount"))
        }
        altitude(context, card)?.let { if (card.optBoolean("routeHasAltitude")) out += context.getString(R.string.highest_point) to it }
        return out
    }

    private fun altitude(context: Context, card: JSONObject) =
        if (card.has("summitAltitude") && !card.isNull("summitAltitude")) Format.altitude(context, card.getDouble("summitAltitude"), card.optString("altitudeUnit", "foot")) else null

    fun strings(context: Context, card: JSONObject): JSONObject {
        val day = card.getJSONObject("day")
        val utc = TimeZone.getTimeZone("UTC")
        val date = Calendar.getInstance(utc).apply { clear(); set(day.getInt("year"), day.getInt("month") - 1, day.getInt("day"), 12, 0) }.time
        val locale = Locale.getDefault()
        val dateText = java.text.SimpleDateFormat(DateFormat.getBestDateTimePattern(locale, "EEEEMMMMd"), locale).apply { timeZone = utc }.format(date)
        val miles = card.getString("unit") == "miles"
        val title = card.getJSONArray("printTitle")
        val road = card.optJSONObject("mainRoad")
        val signAspect = road?.let {
            val w = RoadSignSpec.width(context, it.getString("network"), it.getString("ref"), 44f, 132f)
            if (w > 0) w / 44f else null
        }
        return JSONObject().apply {
            put("from", title.optString(0)); put("to", title.optString(1)); put("date", dateText); put("wordmark", "RoadPrint")
            put("startLabel", card.optString("startLabel")); put("endLabel", card.optString("endLabel"))
            put("distanceValue", NumberFormat.getNumberInstance().apply { maximumFractionDigits = 1 }.format(card.getDouble("distance")))
            put("distanceUnit", context.getString(if (miles) R.string.miles else R.string.unit_km).uppercase(locale))
            put("stats", JSONArray().apply { stats(context, card).forEach { (l, v) -> put(JSONArray().put(l).put(v)) } })
            put("elevationKicker", context.getString(R.string.elevation))
            put("summitLabel", context.getString(R.string.print_summit_label, altitude(context, card) ?: ""))
            signAspect?.let { put("signAspect", it.toDouble()) }
        }
    }
}

/**
 * Draws the core's Print layout (iOS PrintCardArt): the shadow (light ink) or halo (dark ink) of the art, the
 * route glow, the elevation fill, then the art, over the backdrop. Layout units are export pixels (1080 wide).
 */
object PrintCardArt {
    private fun color(layout: JSONObject, paint: String, opacity: Double = 1.0): Int {
        val hex = layout.getJSONObject("colors").optString(paint, "#ffffff")
        val rgb = android.graphics.Color.parseColor(hex)
        return android.graphics.Color.argb((opacity.coerceIn(0.0, 1.0) * 255).toInt(), android.graphics.Color.red(rgb),
            android.graphics.Color.green(rgb), android.graphics.Color.blue(rgb))
    }

    private fun points(a: JSONArray): Path = Path().apply {
        var i = 0
        while (i + 1 < a.length()) {
            val x = a.getDouble(i).toFloat(); val y = a.getDouble(i + 1).toFloat()
            if (i == 0) moveTo(x, y) else lineTo(x, y)
            i += 2
        }
    }

    private fun stroke(width: Double, color: Int, dash: JSONArray? = null) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = width.toFloat(); strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
        this.color = color
        if (dash != null) pathEffect = DashPathEffect(FloatArray(dash.length()) { max(dash.getDouble(it), 0.01).toFloat() }, 0f)
    }

    /** Every mark and text of the card, in export pixels. */
    private fun art(context: Context, c: Canvas, layout: JSONObject, road: JSONObject?) {
        val art = layout.getJSONArray("art")
        for (i in 0 until art.length()) {
            val s = art.getJSONObject(i)
            when (s.getString("type")) {
                "text" -> {
                    val st = s.getJSONObject("style")
                    val p = CardFonts.paint(st.getString("family"), st.getInt("weight"), st.getDouble("size").toFloat(), st.getDouble("tracking").toFloat()).apply {
                        color = color(layout, s.getString("paint"), s.optDouble("opacity", 1.0))
                        textAlign = when (s.getString("anchor")) { "middle" -> Paint.Align.CENTER; "end" -> Paint.Align.RIGHT; else -> Paint.Align.LEFT }
                    }
                    c.drawText(s.getString("string"), s.getDouble("x").toFloat(), s.getDouble("baseline").toFloat(), p)
                }
                "stroke" -> {
                    val p = stroke(s.getDouble("width"), color(layout, s.getString("paint"), s.optDouble("opacity", 1.0)), s.optJSONArray("dash"))
                    val runs = s.getJSONArray("runs")
                    for (r in 0 until runs.length()) if (runs.getJSONArray(r).length() >= 4) c.drawPath(points(runs.getJSONArray(r)), p)
                }
                "fillCircle" -> c.drawCircle(s.getDouble("x").toFloat(), s.getDouble("y").toFloat(), s.getDouble("radius").toFloat(),
                    Paint(Paint.ANTI_ALIAS_FLAG).apply { color = color(layout, s.getString("paint"), s.optDouble("opacity", 1.0)) })
                "strokeCircle" -> c.drawCircle(s.getDouble("x").toFloat(), s.getDouble("y").toFloat(), s.getDouble("radius").toFloat(),
                    stroke(s.getDouble("width"), color(layout, s.getString("paint"), s.optDouble("opacity", 1.0)), s.optJSONArray("dash")))
                "dot" -> {
                    val x = s.getDouble("x").toFloat(); val y = s.getDouble("y").toFloat(); val r = s.getDouble("radius").toFloat()
                    c.drawCircle(x, y, r, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = color(layout, s.getString("fill")) })
                    c.drawCircle(x, y, r, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        style = Paint.Style.STROKE; strokeWidth = s.getDouble("strokeWidth").toFloat()
                        color = color(layout, s.getString("stroke"), s.optDouble("strokeOpacity", 1.0))
                    })
                }
                "arrow" -> c.drawPath(points(s.getJSONArray("points")), stroke(s.getDouble("width"), color(layout, s.getString("paint"))))
                "sign" -> if (road != null) {
                    val h = (s.getDouble("maxY") - s.getDouble("minY")).toFloat()
                    RoadSignSpec.layout(context, road.getString("network"), road.getString("ref"), h)?.let {
                        RoadSignSpec.draw(context, c, it, s.getDouble("minX").toFloat(), s.getDouble("minY").toFloat(), h)
                    }
                }
            }
        }
    }

    /** The 1080 × 1920 picture: over `backdrop` (full bleed), or transparent when it is null. */
    fun render(context: Context, layout: JSONObject, road: JSONObject?, backdrop: Bitmap?, scale: Float = 1f): Bitmap {
        val w = (1080 * scale).toInt(); val h = (1920 * scale).toInt()
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        backdrop?.let { b ->
            val k = max(w.toFloat() / b.width, h.toFloat() / b.height)
            val m = Matrix().apply { setScale(k, k); postTranslate((w - b.width * k) / 2, (h - b.height * k) / 2) }
            c.drawBitmap(b, m, Paint(Paint.FILTER_BITMAP_FLAG))
        }
        // The art on its own layer, so its shadow can be drawn first.
        val artLayer = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        Canvas(artLayer).apply { scale(scale, scale); art(context, this, layout, road) }

        // 1. The soft shadow (light ink) or halo (dark ink): a wide pass and a tight pass drawn twice. iOS draws
        // them as shadows of radius 2·blur, whose Gaussian sigma is half the radius: the token's blur, as in the
        // design's SVG (Design/cards/print/README.md).
        val sh = layout.getJSONObject("shadow")
        val shadowRgb = android.graphics.Color.parseColor(sh.getString("color"))
        fun shadowPass(sigma: Double, dy: Double, opacity: Double) {
            if (opacity <= 0 || sigma <= 0) return
            val offset = IntArray(2)
            val alpha = artLayer.extractAlpha(Paint().apply { maskFilter = gaussian((sigma * scale).toFloat()) }, offset)
            val paint = Paint().apply { color = android.graphics.Color.argb((opacity * 255).toInt(), android.graphics.Color.red(shadowRgb),
                android.graphics.Color.green(shadowRgb), android.graphics.Color.blue(shadowRgb)) }
            c.drawBitmap(alpha, offset[0].toFloat(), offset[1] + (dy * scale).toFloat(), paint)
            alpha.recycle()
        }
        shadowPass(sh.getDouble("blur"), sh.getDouble("offsetY"), sh.getDouble("opacity"))
        repeat(2) { shadowPass(sh.getDouble("tightBlur") + sh.getDouble("tightSpread") / 2, sh.getDouble("tightOffsetY"), sh.getDouble("tightOpacity")) }

        c.save()
        c.scale(scale, scale)
        // 2. The route glow (light ink only).
        val glow = layout.getJSONArray("glow")
        if (glow.length() > 0) {
            val g = layout.getJSONObject("glowStyle")
            // iOS blur(radius: blur): a Gaussian of sigma blur, in layout pixels (the canvas is scaled).
            val p = stroke(g.getDouble("width"), color(layout, "route", g.getDouble("opacity"))).apply {
                maskFilter = gaussian(g.getDouble("blur").toFloat())
            }
            for (i in 0 until glow.length()) c.drawPath(points(glow.getJSONArray(i)), p)
        }
        // 3. The elevation fill, above the shadow so the shadow never greys it.
        layout.optJSONObject("elevationFill")?.let { fill ->
            val top = fill.getDouble("top").toFloat(); val bottom = fill.getDouble("bottom").toFloat()
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(0f, top, 0f, bottom, color(layout, "route", layout.getDouble("fillTopOpacity")),
                    color(layout, "route", layout.getDouble("fillBottomOpacity")), Shader.TileMode.CLAMP)
            }
            val runs = fill.getJSONArray("runs")
            for (i in 0 until runs.length()) if (runs.getJSONArray(i).length() > 4) c.drawPath(points(runs.getJSONArray(i)).apply { close() }, p)
        }
        c.restore()
        // 4. The art.
        c.drawBitmap(artLayer, 0f, 0f, null)
        artLayer.recycle()
        return out
    }
}
