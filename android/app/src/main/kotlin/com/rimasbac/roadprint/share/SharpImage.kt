package com.rimasbac.roadprint.share

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * A full-size card picture shown fitted in a small preview, without grain: the 1080 × 1920 Terrain relief and Print
 * cards are shrunk about 2× on a phone, and a bilinear draw (Compose's filterQuality is only on or off on Android:
 * Low, Medium and High are the same filter) samples a few source pixels per screen pixel and skips the rest, so
 * the fine relief turns grainy and jagged. iOS scales with mipmaps. Here the picture is area-averaged to the exact
 * pixel size of the box once, off the main thread, and then drawn 1:1; the full picture shows until then.
 */
@Composable
internal fun SharpImage(bitmap: Bitmap, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier) {
        val fit = min(constraints.maxWidth.toFloat() / bitmap.width, constraints.maxHeight.toFloat() / bitmap.height)
        val w = max(1, (bitmap.width * fit).roundToInt()); val h = max(1, (bitmap.height * fit).roundToInt())
        val small by produceState<Bitmap?>(null, bitmap, w, h) {
            value = if (fit >= 1f || !constraints.hasBoundedWidth) null
                    else withContext(Dispatchers.Default) { runCatching { downsampled(bitmap, w, h) }.getOrNull() }
        }
        Image((small ?: bitmap).asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
    }
}

/** `bitmap` shrunk to `w` × `h` by area averaging (`areaAverage`). */
internal fun downsampled(bitmap: Bitmap, w: Int, h: Int): Bitmap {
    val source = if (bitmap.config == Bitmap.Config.HARDWARE) bitmap.copy(Bitmap.Config.ARGB_8888, false) else bitmap
    val sw = source.width; val sh = source.height
    val px = IntArray(sw * sh)
    source.getPixels(px, 0, sw, 0, 0, sw, sh)
    return Bitmap.createBitmap(areaAverage(px, sw, sh, w, h), w, h, Bitmap.Config.ARGB_8888)
}

/**
 * Resamples ARGB pixels (unpremultiplied, as Bitmap.getPixels gives them) from `sw` × `sh` to a smaller `dw` × `dh`:
 * every output pixel is the average of the source area it covers, partial pixels weighted by their share. Colour is
 * averaged premultiplied, so a transparent Clear Print gets no dark fringes.
 */
internal fun areaAverage(src: IntArray, sw: Int, sh: Int, dw: Int, dh: Int): IntArray {
    require(src.size == sw * sh && dw in 1..sw && dh in 1..sh)
    val tx = Taps(sw, dw); val ty = Taps(sh, dh)
    // Along x, straight from the pixels: four premultiplied channels per sample.
    val rows = FloatArray(dw * sh * 4)
    for (y in 0 until sh) for (d in 0 until dw) {
        var a = 0f; var r = 0f; var g = 0f; var b = 0f
        for (t in tx.first[d] until tx.first[d + 1]) {
            val c = src[y * sw + tx.index[t]]; val wa = (c ushr 24) / 255f * tx.weight[t]
            a += wa; r += ((c shr 16) and 0xff) * wa; g += ((c shr 8) and 0xff) * wa; b += (c and 0xff) * wa
        }
        val o = 4 * (y * dw + d)
        rows[o] = a; rows[o + 1] = r; rows[o + 2] = g; rows[o + 3] = b
    }
    // Along y, then back to unpremultiplied ARGB.
    val out = IntArray(dw * dh)
    val acc = FloatArray(4)
    for (d in 0 until dh) for (x in 0 until dw) {
        acc.fill(0f)
        for (t in ty.first[d] until ty.first[d + 1]) {
            val o = 4 * (ty.index[t] * dw + x); val w = ty.weight[t]
            for (k in 0 until 4) acc[k] += rows[o + k] * w
        }
        val a = acc[0]
        fun channel(k: Int) = if (a <= 0f) 0 else (acc[k] / a).roundToInt().coerceIn(0, 255)
        out[d * dw + x] = ((a * 255f).roundToInt().coerceIn(0, 255) shl 24) or (channel(1) shl 16) or (channel(2) shl 8) or channel(3)
    }
    return out
}

/** For each of `n` outputs over `from` inputs: the inputs it covers (`index`, from `first[d]` to `first[d + 1]`) and their shares. */
private class Taps(from: Int, n: Int) {
    val first = IntArray(n + 1)
    val index: IntArray
    val weight: FloatArray

    init {
        val step = from.toDouble() / n
        val idx = ArrayList<Int>(); val wts = ArrayList<Float>()
        for (d in 0 until n) {
            val start = d * step; val end = (d + 1) * step
            for (s in floor(start).toInt() until min(from, ceil(end).toInt())) {
                val w = ((min(end, s + 1.0) - max(start, s.toDouble())) / step).toFloat()
                if (w > 0f) { idx += s; wts += w }
            }
            first[d + 1] = idx.size
        }
        index = idx.toIntArray(); weight = wts.toFloatArray()
    }
}
