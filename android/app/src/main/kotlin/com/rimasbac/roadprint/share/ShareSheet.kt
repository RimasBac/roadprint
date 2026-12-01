package com.rimasbac.roadprint.share

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import com.rimasbac.roadprint.R
import com.rimasbac.roadprint.core.CoreRepo
import com.rimasbac.roadprint.design.Fonts
import com.rimasbac.roadprint.design.LocalPalette
import com.rimasbac.roadprint.design.PrimaryButton
import com.rimasbac.roadprint.design.TokenText
import com.rimasbac.roadprint.design.Tokens
import com.rimasbac.roadprint.design.style
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

/** A style in the strip: its core name, its label and its bundled thumbnail. */
private data class CardStyle(val id: String, val name: Int, val thumbnail: String)

/** The picture cards so far. Print (B4) and Terrain (B7, Pro) join the strip in later batches. */
private val styles = listOf(
    CardStyle("nightHighway", R.string.style_night_highway, "nightHighway.jpg"),
    CardStyle("roadAtlas", R.string.style_road_atlas, "roadAtlas.jpg"),
)

/**
 * Share a trip as a picture (iOS ShareCardSheet, SCREENS S1): the big preview (swipe it to change style),
 * the strip of styles, then Share. Cards are drawn from the core's share summary only (AGENTS.md §7b.3).
 */
@Composable
fun ShareSheet(tripId: String, onDone: () -> Unit) {
    Dialog(onDismissRequest = onDone, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        ShareSheetContent(tripId, onDone)
    }
}

@Composable
private fun ShareSheetContent(tripId: String, onDone: () -> Unit) {
    val context = LocalContext.current
    val p = LocalPalette.current
    val scope = rememberCoroutineScope()
    val areaFormat = stringResource(R.string.area_label)
    val cards = remember { mutableStateMapOf<String, Pair<JSONObject, CardTexts>>() }
    val pager = rememberPagerState { styles.size }
    var sharing by remember { mutableStateOf(false) }
    LaunchedEffect(tripId) {
        for (style in styles) {
            runCatching { CoreRepo.shareCard(tripId, style.id, areaFormat) }.onSuccess { cards[style.id] = it to CardTexts.make(context, it) }
        }
    }

    Column(Modifier.fillMaxSize().background(p.background).padding(top = 8.dp, bottom = 12.dp)) {
        Box(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
            TextButton(onClick = onDone, modifier = Modifier.align(Alignment.CenterStart)) {
                Text(stringResource(R.string.done), color = p.accentText, style = Tokens.Type.button.style())
            }
            TokenText(stringResource(R.string.share_trip_card), Tokens.Type.button, modifier = Modifier.align(Alignment.Center), maxLines = 1)
        }
        Column(Modifier.weight(1f).padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth()) { page ->
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CardPreview(styles[page], cards[styles[page].id])
                }
            }
            StyleStrip(pager.currentPage) { scope.launch { pager.animateScrollToPage(it) } }
            val current = cards[styles[pager.currentPage].id]
            PrimaryButton(stringResource(R.string.share), enabled = current != null && !sharing) {
                val card = current ?: return@PrimaryButton
                sharing = true
                scope.launch {
                    runCatching { sharePicture(context, styles[pager.currentPage].id, card.first, card.second) }
                    sharing = false
                }
            }
        }
    }
}

/** The 360 × 640 card scaled to fit, radius 20, hairline border; the thumbnail while it is drawn. */
@Composable
private fun CardPreview(style: CardStyle, card: Pair<JSONObject, CardTexts>?) {
    val context = LocalContext.current
    val p = LocalPalette.current
    val shape = RoundedCornerShape(20.dp)
    val description = stringResource(R.string.share_card_preview)
    Box(Modifier.aspectRatio(ShareCardArt.WIDTH / ShareCardArt.HEIGHT).clip(shape).border(0.5.dp, p.border, shape)
        .background(Tokens.Night.background).semantics { contentDescription = description }) {
        if (card == null) {
            thumbnail(context, style.thumbnail)?.let {
                Image(it, null, Modifier.fillMaxSize().blur(6.dp).alpha(0.6f), contentScale = ContentScale.Crop)
            }
        } else {
            Canvas(Modifier.fillMaxSize()) {
                drawIntoCanvas { c ->
                    c.nativeCanvas.save()
                    c.nativeCanvas.scale(size.width / ShareCardArt.WIDTH, size.width / ShareCardArt.WIDTH)
                    ShareCardArt.draw(context, c.nativeCanvas, card.first, card.second)
                    c.nativeCanvas.restore()
                }
            }
        }
    }
}

private val thumbnails = HashMap<String, androidx.compose.ui.graphics.ImageBitmap?>()

private fun thumbnail(context: Context, name: String) = synchronized(thumbnails) {
    thumbnails.getOrPut(name) {
        runCatching { context.assets.open("sharestyles/$name").use { BitmapFactory.decodeStream(it).asImageBitmap() } }.getOrNull()
    }
}

/** Thumbnails 60 × 106.67, radius 8; the selected one ringed in Night.route, 2.5 wide, 3.5 outside. */
@Composable
private fun StyleStrip(selected: Int, onSelect: (Int) -> Unit) {
    val context = LocalContext.current
    val p = LocalPalette.current
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterHorizontally)) {
        styles.forEachIndexed { i, style ->
            val on = i == selected
            val name = stringResource(style.name)
            Column(Modifier.clickable { onSelect(i) }.semantics { contentDescription = name }, horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.size(60.dp + 7.dp, 106.67.dp + 7.dp)
                    .then(if (on) Modifier.border(2.5.dp, Tokens.Night.route, RoundedCornerShape(11.5.dp)) else Modifier),
                    contentAlignment = Alignment.Center) {
                    val shape = RoundedCornerShape(8.dp)
                    Box(Modifier.size(60.dp, 106.67.dp).clip(shape).border(1.dp, if (on) androidx.compose.ui.graphics.Color.Transparent else Tokens.Night.border, shape)) {
                        thumbnail(context, style.thumbnail)?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                    }
                }
                Text(name, style = TextStyle(fontFamily = Fonts.inter, fontSize = 10.5.sp,
                    fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, color = if (on) p.accentText else p.textSecondary))
            }
        }
    }
}

/** Writes the 1080 × 1920 PNG and opens the share sheet (iOS ShareLink, preview "RoadPrint trip card"). */
private suspend fun sharePicture(context: Context, style: String, card: JSONObject, texts: CardTexts) {
    val file = withContext(Dispatchers.Default) {
        val bitmap = ShareCardArt.export(context, card, texts)
        val dir = File(context.cacheDir, "cards").apply { mkdirs() }
        File(dir, "RoadPrint-trip-$style.png").also { f -> f.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) } }
    }
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.exports", file)
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "image/png"
        putExtra(Intent.EXTRA_STREAM, uri)
        clipData = ClipData.newUri(context.contentResolver, context.getString(R.string.share_card_preview), uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
}
