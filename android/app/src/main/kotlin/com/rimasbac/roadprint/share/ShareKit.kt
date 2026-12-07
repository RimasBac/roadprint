package com.rimasbac.roadprint.share

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

// Small parts shared by the share sheets: blur that matches iOS, the files handed to other apps, the
// spinner and the hairline.

/**
 * A Gaussian blur of standard deviation `sigma` (px). iOS `blur(radius: r)` is a Gaussian of sigma ≈ r, and the
 * card tokens give their radii as the standard deviation; Android's BlurMaskFilter(radius) uses
 * sigma = 0.57735·radius + 0.5 (Skia), so the radius is converted back. Null when there is nothing to blur.
 */
internal fun gaussian(sigma: Float): BlurMaskFilter? =
    if (sigma <= 0f) null else BlurMaskFilter(max((sigma - 0.5f) / 0.57735f, 0.01f), BlurMaskFilter.Blur.NORMAL)

/**
 * `bitmap` blurred with a Gaussian of `sigma` source pixels, made smaller first (three box passes of radius 2 on
 * the downscaled copy add up to that sigma). Drawn scaled up with filtering, it looks like the iOS `.blur` on the
 * placeholders; Modifier.blur does nothing below API 31, so the placeholders use this everywhere.
 */
internal fun softened(bitmap: Bitmap, sigma: Float): Bitmap {
    val passRadius = 2
    // Three box passes of radius r: variance 3·((2r + 1)² − 1) / 12.
    val boxSigma = sqrt(3f * ((2 * passRadius + 1) * (2 * passRadius + 1) - 1) / 12f)
    val k = max(1f, sigma / boxSigma)
    val w = max(1, (bitmap.width / k).roundToInt()); val h = max(1, (bitmap.height / k).roundToInt())
    val small = Bitmap.createScaledBitmap(bitmap.copy(Bitmap.Config.ARGB_8888, false), w, h, true)
    val px = IntArray(w * h)
    small.getPixels(px, 0, w, 0, 0, w, h)
    val r = if (sigma / k >= boxSigma * 0.5f) passRadius else 1
    val tmp = IntArray(w * h)
    repeat(3) {
        boxPass(px, tmp, w, h, r, horizontal = true)
        boxPass(tmp, px, w, h, r, horizontal = false)
    }
    return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
}

/** One running-sum box blur along rows or columns, edges clamped. */
private fun boxPass(src: IntArray, dst: IntArray, w: Int, h: Int, r: Int, horizontal: Boolean) {
    val lines = if (horizontal) h else w
    val n = if (horizontal) w else h
    val div = 2 * r + 1
    for (line in 0 until lines) {
        fun at(i: Int): Int {
            val j = i.coerceIn(0, n - 1)
            return if (horizontal) src[line * w + j] else src[j * w + line]
        }
        var a = 0; var red = 0; var g = 0; var b = 0
        for (i in -r..r) { val c = at(i); a += c ushr 24; red += (c shr 16) and 0xff; g += (c shr 8) and 0xff; b += c and 0xff }
        for (i in 0 until n) {
            val out = ((a / div) shl 24) or ((red / div) shl 16) or ((g / div) shl 8) or (b / div)
            if (horizontal) dst[line * w + i] = out else dst[i * w + line] = out
            val add = at(i + r + 1); val sub = at(i - r)
            a += (add ushr 24) - (sub ushr 24)
            red += ((add shr 16) and 0xff) - ((sub shr 16) and 0xff)
            g += ((add shr 8) and 0xff) - ((sub shr 8) and 0xff)
            b += (add and 0xff) - (sub and 0xff)
        }
    }
}

/**
 * The pictures and videos handed to other apps, in cacheDir/cards. A share sheet clears them when it opens and
 * when it closes, except the one last shared: the receiving app may still be reading it.
 */
internal object CardFiles {
    @Volatile private var shared: File? = null

    fun dir(context: Context) = File(context.cacheDir, "cards").apply { mkdirs() }

    /** Deletes every card file except the last shared one (`keepShared`) or all of them. */
    fun clean(context: Context, keepShared: Boolean) {
        val keep = if (keepShared) shared else { shared = null; null }
        File(context.cacheDir, "cards").listFiles()?.forEach { if (it != keep) it.delete() }
    }

    /** Opens the system share sheet with `file` (iOS ShareLink); `title` is the preview's title. */
    fun share(context: Context, file: File, mime: String, title: String, text: String? = null) {
        shared = file
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.exports", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_TITLE, title)
            text?.let { putExtra(Intent.EXTRA_TEXT, it) }
            clipData = ClipData.newUri(context.contentResolver, title, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    }
}

/** The small spinner (iOS ProgressView): 20 wide, 2 thick. */
@Composable
internal fun Spinner(color: Color, modifier: Modifier = Modifier) =
    CircularProgressIndicator(modifier.size(20.dp), color = color, strokeWidth = 2.dp)

/** One physical pixel (iOS RPSize.hairline). */
@Composable
internal fun hairline(): Dp = with(LocalDensity.current) { 1f.toDp() }
