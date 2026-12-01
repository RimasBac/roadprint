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
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableFloatStateOf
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
import com.rimasbac.roadprint.pro.Pro
import com.rimasbac.roadprint.ui.ProUnavailable
import com.rimasbac.roadprint.ui.Segmented
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

/** A style in the strip: its core name, its label and its bundled thumbnail. */
private data class CardStyle(val id: String, val name: Int, val thumbnail: String)

/** The four card styles, in strip order. Terrain (Pro) lives in TerrainCard.kt. */
private val styles = listOf(
    CardStyle("nightHighway", R.string.style_night_highway, "nightHighway.jpg"),
    CardStyle("roadAtlas", R.string.style_road_atlas, "roadAtlas.jpg"),
    CardStyle("print", R.string.style_print, "print.jpg"),
    CardStyle("terrain", R.string.style_terrain, "terrain.jpg"),
)

/** The Print card's state: what it sits on and which details are switched off. */
private class PrintState {
    var backdrop by mutableStateOf(PrintBackdrop.NightSky)
    var photo by mutableStateOf<android.graphics.Bitmap?>(null)
    var hideElevation by mutableStateOf(false)
    val hiddenStats = androidx.compose.runtime.mutableStateListOf<String>()
    /** The layout for the current ink and details, and the preview picture. */
    var layout by mutableStateOf<JSONObject?>(null)
    var preview by mutableStateOf<android.graphics.Bitmap?>(null)
}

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
    val print = remember { PrintState() }
    val pro by Pro.isPro.collectAsState()
    val style = styles[pager.currentPage].id
    val mapCard = style == "nightHighway" || style == "roadAtlas"
    val terrain = rememberTerrainCard(tripId, cards["terrain"]?.first, active = style == "terrain", pro = pro)
    // Format for the map cards: Picture, or Video (Pro). Videos made so far, by style.
    var video by remember { mutableStateOf(false) }
    var paywall by remember { mutableStateOf(false) }
    val videos = remember { mutableStateMapOf<String, File>() }
    var videoProgress by remember { mutableFloatStateOf(0f) }
    var videoFailed by remember { mutableStateOf(false) }
    val currentCard = cards[style]
    LaunchedEffect(mapCard) { if (!mapCard) video = false }
    LaunchedEffect(style, video && pro && mapCard, currentCard != null) {
        videoFailed = false
        val card = currentCard
        if (!video || !pro || !mapCard || card == null || videos[style] != null) return@LaunchedEffect
        videoProgress = 0f
        try {
            videos[style] = makeVideo(context, style, card.first, card.second) { videoProgress = it }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            android.util.Log.w("RoadPrint", "card video failed", e)
            videoFailed = true
        }
    }
    if (paywall) ProUnavailable { paywall = false }
    LaunchedEffect(tripId) {
        for (s in styles) {
            runCatching { CoreRepo.shareCard(tripId, s.id, areaFormat) }.onSuccess { cards[s.id] = it to CardTexts.make(context, it) }
        }
    }
    val printCard = cards["print"]?.first
    LaunchedEffect(printCard, print.backdrop, print.photo, print.hideElevation, print.hiddenStats.toList()) {
        val card = printCard ?: return@LaunchedEffect
        val ink = print.backdrop.ink(print.photo)
        val layout = runCatching {
            CoreRepo.printLayout(tripId, PrintCardContent.strings(context, card).toString(), ink, print.hideElevation, print.hiddenStats.toList())
        }.getOrNull() ?: return@LaunchedEffect
        print.layout = layout
        print.preview = withContext(Dispatchers.Default) {
            PrintCardArt.render(context, layout, card.optJSONObject("mainRoad"), PrintAssets.backdrop(context, print.backdrop, print.photo), scale = 0.5f)
        }
    }
    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            withContext(Dispatchers.IO) { PrintAssets.photo(context, uri) }?.let { print.photo = it; print.backdrop = PrintBackdrop.Photo }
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
                    when (styles[page].id) {
                        "print" -> PrintPreview(print.preview, styles[page])
                        "terrain" -> CardFrame { TerrainPreview(terrain, pro) }
                        else -> CardPreview(styles[page], cards[styles[page].id], animate = video && page == pager.currentPage)
                    }
                }
            }
            StyleStrip(pager.currentPage, locked = { it == "terrain" && !pro }) { scope.launch { pager.animateScrollToPage(it) } }
            if (style == "terrain") {
                TerrainNote(pro)
                TerrainActions(terrain, pro)
            } else if (style == "print") {
                BackdropRow(print.backdrop, hasPhoto = print.photo != null) { b ->
                    if (b == PrintBackdrop.Photo) photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    else print.backdrop = b
                }
                Row(horizontalArrangement = Arrangement.spacedBy(Tokens.Space.m.dp)) {
                    printCard?.let { DetailsMenu(context, it, print, Modifier.weight(1f)) }
                    PrimaryButton(stringResource(if (print.backdrop == PrintBackdrop.Clear) R.string.share_sticker else R.string.share),
                        Modifier.weight(1f), enabled = print.layout != null && !sharing) {
                        val layout = print.layout ?: return@PrimaryButton
                        sharing = true
                        scope.launch {
                            runCatching { sharePrint(context, layout, printCard?.optJSONObject("mainRoad"), print.backdrop, print.photo) }
                            sharing = false
                        }
                    }
                }
            } else {
                // Video is Pro: a free driver gets the paywall and stays on Picture.
                val formatLabel = stringResource(R.string.format)
                Box(Modifier.fillMaxWidth().defaultMinSize(minHeight = 34.dp).semantics { contentDescription = formatLabel },
                    contentAlignment = Alignment.Center) {
                    Segmented(listOf(stringResource(R.string.format_picture), stringResource(if (pro) R.string.format_video else R.string.format_video_pro)),
                        if (video) 1 else 0) { i ->
                        if (i == 1 && !pro) { video = false; paywall = true } else video = i == 1
                    }
                }
                val made = videos[style]
                when {
                    !video -> PrimaryButton(stringResource(R.string.share), enabled = currentCard != null && !sharing) {
                        val card = currentCard ?: return@PrimaryButton
                        sharing = true
                        scope.launch {
                            runCatching { sharePicture(context, style, card.first, card.second) }
                            sharing = false
                        }
                    }
                    made != null -> PrimaryButton(stringResource(R.string.share)) { shareVideo(context, made) }
                    videoFailed -> Box(Modifier.fillMaxWidth().height(Tokens.Size.buttonHeight.dp), contentAlignment = Alignment.Center) {
                        TokenText(stringResource(R.string.video_failed), Tokens.Type.statLabel, p.textSecondary)
                    }
                    else -> Column(Modifier.fillMaxWidth().height(Tokens.Size.buttonHeight.dp),
                        verticalArrangement = Arrangement.spacedBy(Tokens.Space.xs.dp, Alignment.CenterVertically)) {
                        // The progress bar in the accent colour (iOS ProgressView tinted accentText).
                        Box(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(p.border)) {
                            Box(Modifier.fillMaxWidth(videoProgress.coerceIn(0f, 1f)).height(4.dp).clip(CircleShape).background(p.accentText))
                        }
                        TokenText(stringResource(R.string.making_video), Tokens.Type.statLabel, p.textSecondary,
                            modifier = Modifier.align(Alignment.CenterHorizontally))
                    }
                }
            }
        }
    }
}

/**
 * The 360 × 640 card scaled to fit, radius 20, hairline border; the thumbnail while it is drawn. With `animate`
 * the card plays its video in a loop, frame by frame from the core's plan.
 */
@Composable
private fun CardPreview(style: CardStyle, card: Pair<JSONObject, CardTexts>?, animate: Boolean = false) {
    val context = LocalContext.current
    val plan = remember(card?.first) { card?.first?.let(CardVideo::plan) }
    val motion: () -> CardMotion = if (animate && plan != null) {
        val transition = rememberInfiniteTransition(label = "cardVideo")
        val seconds = transition.animateFloat(0f, plan.duration,
            infiniteRepeatable(tween((plan.duration * 1000).toInt(), easing = LinearEasing)), label = "seconds")
        // Redraws only when the picture changes: 30 times a second while it moves, never while it holds.
        val index = remember(plan, seconds) { derivedStateOf { plan.frameIndex(seconds.value) } }
        ({ plan.frames[index.value].motion })
    } else ({ CardMotion.STILL })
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
                    ShareCardArt.draw(context, c.nativeCanvas, card.first, card.second, motion())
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

/** The card's frame in the preview: 9:16, radius 20, hairline border. */
@Composable
private fun CardFrame(content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    Box(Modifier.aspectRatio(ShareCardArt.WIDTH / ShareCardArt.HEIGHT).clip(shape).border(0.5.dp, LocalPalette.current.border, shape)
        .background(Tokens.Night.background)) { content() }
}

/** Thumbnails 60 × 106.67, radius 8; the selected one ringed in Night.route, 2.5 wide, 3.5 outside; PRO on a locked style. */
@Composable
private fun StyleStrip(selected: Int, locked: (String) -> Boolean, onSelect: (Int) -> Unit) {
    val context = LocalContext.current
    val p = LocalPalette.current
    // Four equal columns (iOS: each thumb .frame(maxWidth: .infinity)), so the strip fits narrow phones.
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterHorizontally)) {
        styles.forEachIndexed { i, style ->
            val on = i == selected
            val name = stringResource(style.name)
            val label = if (locked(style.id)) stringResource(R.string.style_pro, name) else name
            Column(Modifier.weight(1f).clickable { onSelect(i) }.semantics { contentDescription = label }, horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.size(60.dp + 7.dp, 106.67.dp + 7.dp)
                    .then(if (on) Modifier.border(2.5.dp, Tokens.Night.route, RoundedCornerShape(11.5.dp)) else Modifier),
                    contentAlignment = Alignment.Center) {
                    val shape = RoundedCornerShape(8.dp)
                    Box(Modifier.size(60.dp, 106.67.dp).clip(shape).border(1.dp, if (on) androidx.compose.ui.graphics.Color.Transparent else Tokens.Night.border, shape)) {
                        thumbnail(context, style.thumbnail)?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                        if (locked(style.id)) ProBadge(Modifier.align(Alignment.TopEnd).padding(Tokens.Space.xs.dp))
                    }
                }
                Text(name, maxLines = 1, softWrap = false, style = TextStyle(fontFamily = Fonts.inter, fontSize = 10.5.sp,
                    fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, color = if (on) p.accentText else p.textSecondary))
            }
        }
    }
}

/** The Print picture as it will be shared, scaled to fit; the thumbnail while it is laid out. */
@Composable
private fun PrintPreview(preview: android.graphics.Bitmap?, style: CardStyle) {
    val context = LocalContext.current
    val p = LocalPalette.current
    val shape = RoundedCornerShape(20.dp)
    val description = stringResource(R.string.share_card_preview)
    Box(Modifier.aspectRatio(ShareCardArt.WIDTH / ShareCardArt.HEIGHT).clip(shape).border(0.5.dp, p.border, shape)
        .background(Tokens.Night.background).semantics { contentDescription = description }) {
        if (preview != null) Image(preview.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        else thumbnail(context, style.thumbnail)?.let { Image(it, null, Modifier.fillMaxSize().blur(6.dp).alpha(0.6f), contentScale = ContentScale.Crop) }
    }
}

/** Backdrop chips (iOS PrintBackdropRow): Inter SemiBold 13, height 32; the chosen one in Night.route. */
@Composable
private fun BackdropRow(selected: PrintBackdrop, hasPhoto: Boolean, onSelect: (PrintBackdrop) -> Unit) {
    val p = LocalPalette.current
    // Scrolls when the four chips don't fit a narrow phone.
    Row(Modifier.fillMaxWidth().horizontalScroll(androidx.compose.foundation.rememberScrollState()).defaultMinSize(minHeight = 34.dp),
        horizontalArrangement = Arrangement.spacedBy(Tokens.Space.s.dp),
        verticalAlignment = Alignment.CenterVertically) {
        for (b in PrintBackdrop.entries) {
            val on = b == selected && (b != PrintBackdrop.Photo || hasPhoto)
            Box(Modifier.height(32.dp).background(if (on) Tokens.Night.route else p.card, CircleShape)
                .then(if (on) Modifier else Modifier.border(1.dp, p.border, CircleShape))
                .clickable { onSelect(b) }.padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
                Text(stringResource(b.label), maxLines = 1, style = TextStyle(fontFamily = Fonts.inter, fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp, color = if (on) Tokens.Night.background else p.text))
            }
        }
    }
}

/** "Details": switch the elevation strip and each stat on or off. */
@Composable
private fun DetailsMenu(context: Context, card: JSONObject, print: PrintState, modifier: Modifier) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        com.rimasbac.roadprint.design.SecondaryButton(stringResource(R.string.details), Modifier.fillMaxWidth()) { open = true }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            if (card.optBoolean("routeHasAltitude")) {
                DropdownMenuItem(text = { Text((if (print.hideElevation) "    " else "\u2713  ") + stringResource(R.string.elevation)) },
                    onClick = { print.hideElevation = !print.hideElevation })
            }
            for ((label, _) in PrintCardContent.stats(context, card)) {
                val hidden = label in print.hiddenStats
                DropdownMenuItem(text = { Text((if (hidden) "    " else "\u2713  ") + label.replaceFirstChar { it.titlecase() }) },
                    onClick = { if (hidden) print.hiddenStats.remove(label) else print.hiddenStats.add(label) })
            }
        }
    }
}

/** The Print PNG: opaque over the backdrop, or a transparent sticker for Clear. */
private suspend fun sharePrint(context: Context, layout: JSONObject, road: JSONObject?, backdrop: PrintBackdrop, photo: android.graphics.Bitmap?) {
    val file = withContext(Dispatchers.Default) {
        val bitmap = PrintCardArt.render(context, layout, road, PrintAssets.backdrop(context, backdrop, photo))
        val dir = File(context.cacheDir, "cards").apply { mkdirs() }
        File(dir, "RoadPrint-print-${backdrop.id}.png").also { f -> f.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) } }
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

/** One encoding at a time: a cancelled one finishes its frame and cleans up before the next starts. */
private val videoLock = Mutex()

/** Writes `RoadPrint-trip-<style>.mp4` under cacheDir/cards (iOS CardVideo.write). */
private suspend fun makeVideo(context: Context, style: String, card: JSONObject, texts: CardTexts, onProgress: (Float) -> Unit): File =
    videoLock.withLock {
        withContext(Dispatchers.Default) {
            val dir = File(context.cacheDir, "cards").apply { mkdirs() }
            File(dir, "RoadPrint-trip-$style.mp4").also { CardVideo.write(context, it, card, texts, onProgress) }
        }
    }

/** Opens the share sheet with the MP4 (iOS ShareLink, preview "RoadPrint trip video"). */
private fun shareVideo(context: Context, file: File) {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.exports", file)
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "video/mp4"
        putExtra(Intent.EXTRA_STREAM, uri)
        clipData = ClipData.newUri(context.contentResolver, context.getString(R.string.share_video_preview), uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
}
