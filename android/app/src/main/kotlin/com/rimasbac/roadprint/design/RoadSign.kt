package com.rimasbac.roadprint.design

import android.content.Context
import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.res.ResourcesCompat
import com.caverock.androidsvg.SVG
import com.rimasbac.roadprint.R
import org.json.JSONObject

/**
 * Road signs as on iOS (App/Design/RoadSign.swift, Design/road-signs/README.md): the SVG template for the
 * network and ref, with the number in Barlow Condensed Bold fitted into the template's text box.
 * The SVGs and signs.json are packaged from Design/road-signs at build time (assets/roadsigns/).
 */
object RoadSignSpec {
    const val CAP_HEIGHT = 0.7f

    data class Template(
        val file: String, val width: Float, val textBoxX: Float, val textBoxY: Float, val textBoxW: Float, val textBoxH: Float,
        val textColor: Int, val fontSize: Float, val baseline: Float, val tracking: Float, val minScale: Float, val uppercase: Boolean,
    )

    data class Rule(val template: String, val wide: String?, val wideAbove: Int?, val small: String?, val smallBelow: Int?, val wideSmall: String?)
    data class Network(val accept: Regex, val rule: Rule, val variants: List<Pair<Regex, Rule>>)
    data class Layout(val template: Template, val text: String, val fontSize: Float, val baseline: Float, val centerX: Float)

    private var loaded: Triple<Float, Map<String, Template>, Map<String, Network>>? = null
    private val svgs = HashMap<String, SVG>()
    private var typeface: Typeface? = null

    @Synchronized
    fun load(context: Context): Triple<Float, Map<String, Template>, Map<String, Network>> {
        loaded?.let { return it }
        val json = JSONObject(context.assets.open("roadsigns/signs.json").bufferedReader().readText())
        val templates = HashMap<String, Template>()
        val t = json.getJSONObject("templates")
        for (name in t.keys()) {
            val o = t.getJSONObject(name)
            val box = o.getJSONObject("textBox")
            templates[name] = Template(
                file = o.getString("file"), width = o.getJSONArray("viewBox").getDouble(2).toFloat(),
                textBoxX = box.getDouble("x").toFloat(), textBoxY = box.getDouble("y").toFloat(),
                textBoxW = box.getDouble("width").toFloat(), textBoxH = box.getDouble("height").toFloat(),
                textColor = android.graphics.Color.parseColor(o.getString("textColor")),
                fontSize = o.getDouble("fontSize").toFloat(), baseline = o.getDouble("baseline").toFloat(),
                tracking = o.optDouble("tracking", 0.0).toFloat(), minScale = o.optDouble("minScale", json.optDouble("minScale", 0.7)).toFloat(),
                uppercase = o.optJSONObject("display")?.optBoolean("uppercase", true) ?: true,
            )
        }
        fun rule(o: JSONObject) = Rule(
            o.getString("template"), o.optString("wide").ifEmpty { null }, if (o.has("wideAbove")) o.getInt("wideAbove") else null,
            o.optString("small").ifEmpty { null }, if (o.has("smallBelow")) o.getInt("smallBelow") else null,
            o.optString("wideSmall").ifEmpty { null })
        val networks = HashMap<String, Network>()
        val n = json.getJSONObject("networks")
        for (name in n.keys()) {
            val o = n.getJSONObject(name)
            val variants = o.optJSONArray("variants")?.let { a -> (0 until a.length()).map { a.getJSONObject(it) }.map { Regex(it.getString("match")) to rule(it) } }
            networks[name] = Network(Regex(o.getString("accept")), rule(o), variants ?: emptyList())
        }
        return Triple(json.getDouble("viewBoxHeight").toFloat(), templates, networks).also { loaded = it }
    }

    /** Step 1 of the README: the template for this network, ref and size (dp). */
    fun templateName(context: Context, network: String, ref: String, height: Float): String {
        val spec = load(context).third[network] ?: return "generic"
        val text = ref.uppercase()
        if (!spec.accept.containsMatchIn(text)) return "generic"
        val r = spec.variants.firstOrNull { it.first.containsMatchIn(text) }?.second ?: spec.rule
        val wide = r.wide != null && r.wideAbove != null && text.length > r.wideAbove
        val small = r.smallBelow != null && height < r.smallBelow
        return when {
            wide && small -> r.wideSmall ?: r.wide ?: r.template
            wide -> r.wide ?: r.template
            small -> r.small ?: r.template
            else -> r.template
        }
    }

    private fun font(context: Context): Typeface =
        typeface ?: (ResourcesCompat.getFont(context, R.font.barlowcondensed_700) ?: Typeface.DEFAULT_BOLD).also { typeface = it }

    fun paint(context: Context, size: Float, tracking: Float, color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = font(context)
        textSize = size
        letterSpacing = if (size > 0) tracking / size else 0f
        this.color = color
        textAlign = Paint.Align.CENTER
    }

    /** Steps 2–4: size and place of the number, in viewBox units. */
    private fun fit(context: Context, name: String, ref: String, force: Boolean): Layout? {
        val template = load(context).second[name] ?: return null
        val text = if (template.uppercase) ref.uppercase() else ref
        val width = paint(context, template.fontSize, 0f, 0).measureText(text) + template.tracking * maxOf(text.length - 1, 0)
        var scale = if (width > template.textBoxW) template.textBoxW / width else 1f
        if (scale < template.minScale) {
            if (!force) return null
            scale = template.minScale
        }
        val baseline = if (scale >= 1f) template.baseline
        else template.textBoxY + (template.textBoxH + CAP_HEIGHT * template.fontSize * scale) / 2
        return Layout(template, text, template.fontSize * scale, baseline, template.textBoxX + template.textBoxW / 2)
    }

    fun layout(context: Context, network: String, ref: String, height: Float): Layout? =
        fit(context, templateName(context, network, ref, height), ref, force = false) ?: fit(context, "generic", ref, force = true)

    @Synchronized
    fun svg(context: Context, file: String): SVG = svgs.getOrPut(file) { SVG.getFromAsset(context.assets, "roadsigns/$file") }

    /** Draws the sign with its top-left at (x, y), `height` px tall, on a platform canvas. */
    fun draw(context: Context, canvas: android.graphics.Canvas, layout: Layout, x: Float, y: Float, height: Float) {
        val viewBox = load(context).first
        val scale = height / viewBox
        val svg = svg(context, layout.template.file)
        canvas.save()
        canvas.translate(x, y)
        canvas.scale(scale, scale)
        synchronized(svg) {
            // Document size in viewBox units; the canvas scale turns them into pixels.
            svg.setDocumentWidth(layout.template.width)
            svg.setDocumentHeight(viewBox)
            svg.renderToCanvas(canvas)
        }
        canvas.restore()
        val p = paint(context, layout.fontSize * scale, layout.template.tracking * scale, layout.template.textColor)
        canvas.drawText(layout.text, x + layout.centerX * scale, y + layout.baseline * scale, p)
    }

    fun width(context: Context, network: String, ref: String, height: Float, detailHeight: Float = height): Float {
        val l = layout(context, network, ref, detailHeight) ?: return 0f
        return l.template.width * height / load(context).first
    }
}

/** A road sign `height` tall. `detailHeight` is the size it really ends up at (picks the small templates). */
@Composable
fun RoadSign(network: String, ref: String, name: String, height: Dp, modifier: Modifier = Modifier, detailHeight: Dp = height) {
    val context = LocalContext.current
    val layout = remember(network, ref, detailHeight) { RoadSignSpec.layout(context, network, ref, detailHeight.value) } ?: return
    val viewBox = remember { RoadSignSpec.load(context).first }
    val width = height * (layout.template.width / viewBox)
    Canvas(modifier.size(width, height).semantics { contentDescription = name }) {
        drawIntoCanvas { RoadSignSpec.draw(context, it.nativeCanvas, layout, 0f, 0f, size.height) }
    }
}
