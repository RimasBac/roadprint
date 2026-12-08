package com.rimasbac.roadprint.share

import androidx.compose.ui.semantics.paneTitle
import android.content.Context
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
import androidx.compose.foundation.layout.width
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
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
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.rimasbac.roadprint.R
import com.rimasbac.roadprint.core.CoreRepo
import com.rimasbac.roadprint.core.contract.MainRoad
import com.rimasbac.roadprint.core.contract.PrintLayoutResponse
import com.rimasbac.roadprint.core.contract.ShareCardDisplay
import com.rimasbac.roadprint.design.Fonts
import com.rimasbac.roadprint.design.LocalPalette
import com.rimasbac.roadprint.design.PrimaryButton
import com.rimasbac.roadprint.design.SecondaryButton
import com.rimasbac.roadprint.design.TokenText
import com.rimasbac.roadprint.design.Tokens
import com.rimasbac.roadprint.design.style
import com.rimasbac.roadprint.pro.Pro
import com.rimasbac.roadprint.pro.Paywall
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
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
    /** The driver's video behind the card (its first frame is `photo`); null for a still photo. */
    var video by mutableStateOf<android.net.Uri?>(null)
    /** The layout for the current ink and details, and the preview picture (and whether it is the Clear sticker). */
    var layout by mutableStateOf<PrintLayoutResponse?>(null)
    var preview by mutableStateOf<android.graphics.Bitmap?>(null)
    var previewClear by mutableStateOf(false)
    /** True while the layout and preview are made for the current backdrop and details. */
    var preparing by mutableStateOf(true)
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
    val haptics = LocalHapticFeedback.current
    val areaFormat = stringResource(R.string.area_label)
    val cards = remember { mutableStateMapOf<String, Pair<ShareCardDisplay, CardTexts>>() }
    // The cards as first made (their Details items), and what is switched off in Details: one set of ShareCardDetail
    // keys for Night Highway and Road Atlas (iOS mapHidden), and Print's parts switched off whole (iOS printHidden,
    // PrintBlock raw values; board 2026-12-08).
    val fullCards = remember { mutableStateMapOf<String, ShareCardDisplay>() }
    val mapHidden = remember { androidx.compose.runtime.mutableStateListOf<String>() }
    val printHidden = remember { androidx.compose.runtime.mutableStateListOf<String>() }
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
    // Old card files go when the sheet opens and closes; the one last shared stays until the next open.
    DisposableEffect(Unit) {
        CardFiles.clean(context, keepShared = false)
        onDispose { CardFiles.clean(context, keepShared = true) }
    }
    // A selection tick when the style or the format changes (iOS sensoryFeedback(.selection)).
    LaunchedEffect(pager) {
        snapshotFlow { pager.currentPage }.drop(1).collect { haptics.performHapticFeedback(HapticFeedbackType.SegmentTick) }
    }
    LaunchedEffect(Unit) {
        snapshotFlow { video }.drop(1).collect { haptics.performHapticFeedback(HapticFeedbackType.SegmentTick) }
    }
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
    if (paywall) Paywall { paywall = false }
    LaunchedEffect(tripId) {
        for (s in styles) {
            runCatching { CoreRepo.shareCard(tripId, s.id, areaFormat) }.onSuccess {
                cards[s.id] = it to CardTexts.make(context, it)
                fullCards[s.id] = it
            }
        }
    }
    // Details for Night Highway and Road Atlas: remake both with the parts switched off (and drop their videos).
    LaunchedEffect(mapHidden.toList()) {
        if (fullCards.isEmpty()) return@LaunchedEffect
        val hidden = mapHidden.toList()
        for (s in listOf("nightHighway", "roadAtlas")) {
            runCatching {
                CoreRepo.shareCard(tripId, s, areaFormat, hideElevation = "elevation" in hidden, hidden = hidden - "elevation")
            }.onSuccess {
                cards[s] = it to CardTexts.make(context, it)
                videos.remove(s)
            }
        }
    }
    val printCard = cards["print"]?.first
    LaunchedEffect(printCard, print.backdrop, print.photo, printHidden.toList()) {
        val card = printCard ?: return@LaunchedEffect
        print.preparing = true
        val backdrop = print.backdrop
        val ink = backdrop.ink(print.photo)
        val layout = runCatching {
            CoreRepo.printLayout(tripId, PrintCardContent.strings(context, card).toString(), ink, printHidden.toList(), emptyList())
        }.getOrNull()
        if (layout == null) { print.preparing = false; return@LaunchedEffect }
        print.layout = layout
        print.preview = withContext(Dispatchers.Default) {
            PrintCardArt.render(context, layout, card.mainRoad, PrintAssets.backdrop(context, backdrop, print.photo), scale = 0.5f)
        }
        print.previewClear = backdrop == PrintBackdrop.Clear
        print.preparing = false
    }
    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            // A video: the card goes over every frame; its first frame is the preview and picks the ink.
            val isVideo = context.contentResolver.getType(uri)?.startsWith("video/") == true
            val picture = withContext(Dispatchers.IO) { if (isVideo) PrintVideo.firstFrame(context, uri) else PrintAssets.photo(context, uri) }
            picture?.let { print.photo = it; print.video = if (isVideo) uri else null; print.backdrop = PrintBackdrop.Photo }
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
                        "print" -> PrintPreview(print.preview, print.previewClear, styles[page])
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
                    if (b == PrintBackdrop.Photo) photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
                    else print.backdrop = b
                }
                // Details (disabled until the card is laid out), then Share, or a spinner while it is made.
                Row(horizontalArrangement = Arrangement.spacedBy(Tokens.Space.s.dp)) {
                    PrintDetailsMenu(context, fullCards["print"] ?: printCard, printHidden, enabled = print.layout != null, Modifier.weight(1f))
                    val layout = print.layout
                    if (layout == null || print.preparing) SpinnerSlot(Modifier.weight(1f))
                    else PrimaryButton(stringResource(when {
                        sharing && print.video != null && print.backdrop == PrintBackdrop.Photo -> R.string.making_video
                        print.backdrop == PrintBackdrop.Clear -> R.string.share_sticker
                        else -> R.string.share
                    }),
                        Modifier.weight(1f), enabled = !sharing) {
                        sharing = true
                        scope.launch {
                            runCatching { sharePrint(context, layout, printCard?.mainRoad, print.backdrop, print.photo, print.video) }
                            sharing = false
                        }
                    }
                }
            } else {
                // Video is Pro: a free driver gets the paywall and stays on Picture.
                val formatLabel = stringResource(R.string.format)
                Box(Modifier.fillMaxWidth().defaultMinSize(minHeight = 34.dp).semantics { contentDescription = formatLabel },
                    contentAlignment = Alignment.Center) {
                    FormatPicker(listOf(stringResource(R.string.format_picture), stringResource(if (pro) R.string.format_video else R.string.format_video_pro)),
                        if (video) 1 else 0) { i ->
                        if (i == 1 && !pro) { video = false; paywall = true } else video = i == 1
                    }
                }
                val made = videos[style]
                when {
                    !video -> Row(horizontalArrangement = Arrangement.spacedBy(Tokens.Space.s.dp)) {
                        CardDetailsMenu(context, fullCards[style], mapHidden, enabled = true, Modifier.weight(1f))
                        if (currentCard == null) SpinnerSlot(Modifier.weight(1f))
                        else PrimaryButton(stringResource(R.string.share), Modifier.weight(1f), enabled = !sharing) {
                            sharing = true
                            scope.launch {
                                runCatching { sharePicture(context, style, currentCard.first, currentCard.second) }
                                sharing = false
                            }
                        }
                    }
                    made != null -> PrimaryButton(stringResource(R.string.share)) { shareVideo(context, made) }
                    videoFailed -> Box(Modifier.fillMaxWidth().height(Tokens.Size.buttonHeight.dp), contentAlignment = Alignment.Center) {
                        TokenText(stringResource(R.string.video_failed), Tokens.Type.statLabel, p.textSecondary, align = TextAlign.Center)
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

/** A spinner where the Share button will be (iOS ProgressView at button height). */
@Composable
private fun SpinnerSlot(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(Tokens.Size.buttonHeight.dp), contentAlignment = Alignment.Center) {
        Spinner(LocalPalette.current.textSecondary)
    }
}

/** The style's thumbnail, softened, with a spinner: while its card is being made (iOS thumbnailPlaceholder). */
@Composable
private fun ThumbnailPlaceholder(style: CardStyle) {
    val context = LocalContext.current
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        softThumbnail(context, style.thumbnail)?.let { Image(it, null, Modifier.fillMaxSize().alpha(0.6f), contentScale = ContentScale.Crop) }
        Spinner(Tokens.Night.text)
    }
}

/**
 * The 360 × 640 card scaled to fit, radius 20, hairline border; the thumbnail while it is drawn. With `animate`
 * the card plays its video in a loop, frame by frame from the core's plan.
 */
@Composable
private fun CardPreview(style: CardStyle, card: Pair<ShareCardDisplay, CardTexts>?, animate: Boolean = false) {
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
    Box(Modifier.aspectRatio(ShareCardArt.WIDTH / ShareCardArt.HEIGHT).clip(shape).border(hairline(), p.border, shape)
        .background(Tokens.Night.background).semantics { contentDescription = description }) {
        if (card == null) {
            ThumbnailPlaceholder(style)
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

/** The thumbnail blurred 6 card points (iOS blur(radius: 6) on the 360-wide card), made once. */
private fun softThumbnail(context: Context, name: String) = synchronized(thumbnails) {
    thumbnails.getOrPut("soft/$name") {
        runCatching {
            context.assets.open("sharestyles/$name").use { BitmapFactory.decodeStream(it) }
                .let { softened(it, 6f * it.width / ShareCardArt.WIDTH).asImageBitmap() }
        }.getOrNull()
    }
}

/** The card's frame in the preview: 9:16, radius 20, hairline border. */
@Composable
private fun CardFrame(content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    Box(Modifier.aspectRatio(ShareCardArt.WIDTH / ShareCardArt.HEIGHT).clip(shape).border(hairline(), LocalPalette.current.border, shape)
        .background(Tokens.Night.background)) { content() }
}

/**
 * Thumbnails 60 × 106.67, radius 8, 12 apart; the selected one ringed in Night.route, 2.5 wide, 3.5 outside (an
 * overlay: the layout doesn't move); PRO on a locked style. Each is a tab that reads its name (", Pro" when locked).
 */
@Composable
private fun StyleStrip(selected: Int, locked: (String) -> Boolean, onSelect: (Int) -> Unit) {
    val context = LocalContext.current
    val p = LocalPalette.current
    // Four equal columns (iOS: each thumb .frame(maxWidth: .infinity)), so the strip fits narrow phones.
    val stripName = stringResource(R.string.a11y_card_style)
    Row(Modifier.fillMaxWidth().semantics { paneTitle = stripName }.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(Tokens.Space.m.dp),
        verticalAlignment = Alignment.Top) {
        styles.forEachIndexed { i, style ->
            val on = i == selected
            val name = stringResource(style.name)
            val label = if (locked(style.id)) stringResource(R.string.style_pro, name) else name
            Column(Modifier.weight(1f).selectable(selected = on, role = Role.Tab) { onSelect(i) }.semantics { contentDescription = label },
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val shape = RoundedCornerShape(8.dp)
                Box(Modifier.size(60.dp, 106.67.dp).drawWithContent {
                    drawContent()
                    if (on) {
                        // iOS: RoundedRectangle(8).strokeBorder(2.5).padding(-3.5): the stroke's centre 2.25 outside.
                        val width = 2.5.dp.toPx(); val out = 3.5.dp.toPx() - width / 2
                        drawRoundRect(Tokens.Night.route, Offset(-out, -out), Size(size.width + 2 * out, size.height + 2 * out),
                            CornerRadius(8.dp.toPx() - width / 2), style = Stroke(width))
                    }
                }) {
                    Box(Modifier.matchParentSize().clip(shape).then(if (on) Modifier else Modifier.border(1.dp, Tokens.Night.border, shape))) {
                        thumbnail(context, style.thumbnail)?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                    }
                    if (locked(style.id)) ProBadge(Modifier.align(Alignment.TopEnd).padding(Tokens.Space.xs.dp))
                }
                // Shrinks to 0.75 before it clips (iOS minimumScaleFactor 0.75).
                BasicText(name, maxLines = 1, softWrap = false, overflow = TextOverflow.Clip,
                    autoSize = TextAutoSize.StepBased(minFontSize = 7.875.sp, maxFontSize = 10.5.sp, stepSize = 0.125.sp),
                    style = TextStyle(fontFamily = Fonts.inter, fontSize = 10.5.sp, textAlign = TextAlign.Center,
                        fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, color = if (on) p.accentText else p.textSecondary))
            }
        }
    }
}

/**
 * The Print picture as it will be shared, scaled to fit; the thumbnail and a spinner while it is laid out. A Clear
 * sticker sits on a checkerboard of 10 card points in Night.background and Night.border (preview only).
 */
@Composable
private fun PrintPreview(preview: android.graphics.Bitmap?, clear: Boolean, style: CardStyle) {
    val p = LocalPalette.current
    val shape = RoundedCornerShape(20.dp)
    val description = stringResource(R.string.share_card_preview)
    Box(Modifier.aspectRatio(ShareCardArt.WIDTH / ShareCardArt.HEIGHT).clip(shape).border(hairline(), p.border, shape)
        .background(Tokens.Night.background).semantics { contentDescription = description }) {
        if (preview != null) {
            if (clear) TransparencyGrid()
            // Area-averaged to the preview's pixel size: a plain shrink of the 1080 × 1920 picture looks grainy.
            SharpImage(preview, Modifier.fillMaxSize())
        } else ThumbnailPlaceholder(style)
    }
}

/** The checkerboard behind a Clear Print (iOS TransparencyGrid): 10 card points, in night tones. */
@Composable
private fun TransparencyGrid() {
    Canvas(Modifier.fillMaxSize().clearAndSetSemantics {}) {
        val cell = size.width * 10f / ShareCardArt.WIDTH
        drawRect(Tokens.Night.background)
        var y = 0f; var row = 0
        while (y < size.height) {
            var x = if (row % 2 == 0) 0f else cell
            while (x < size.width) {
                drawRect(Tokens.Night.border, Offset(x, y), Size(cell, cell))
                x += cell * 2
            }
            y += cell; row++
        }
    }
}

/** Backdrop chips (iOS PrintBackdropRow): Inter SemiBold 13, height 32; the chosen one in Night.route, marked selected. */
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
                .clickable(role = Role.Button) { onSelect(b) }.semantics { this.selected = on }
                .padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
                Text(stringResource(b.label), maxLines = 1, style = TextStyle(fontFamily = Fonts.inter, fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp, color = if (on) Tokens.Night.background else p.text))
            }
        }
    }
}

/** The segmented Format picker (iOS Picker .segmented): each segment a tab that says whether it is selected. */
@Composable
internal fun FormatPicker(options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    val p = LocalPalette.current
    val shape = RoundedCornerShape(9.dp)
    Row(Modifier.fillMaxWidth().height(32.dp).background(p.land, shape).padding(2.dp).selectableGroup()) {
        options.forEachIndexed { i, label ->
            val on = i == selected
            Box(Modifier.weight(1f).fillMaxSize().background(if (on) p.card else Color.Transparent, RoundedCornerShape(7.dp))
                .selectable(selected = on, role = Role.Tab) { onSelect(i) }, contentAlignment = Alignment.Center) {
                TokenText(label, Tokens.Type.statLabel, p.text, maxLines = 1)
            }
        }
    }
}

/** "Details" for Night Highway and Road Atlas (iOS cardDetailsMenu): one list, the same words on both, and one set of
 *  choices (`hidden`, ShareCardDetail keys) that applies to both (board, 2026-12-08). */
@Composable
private fun CardDetailsMenu(context: Context, full: ShareCardDisplay?, hidden: MutableList<String>, enabled: Boolean, modifier: Modifier) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        SecondaryButton(stringResource(R.string.details), Modifier.fillMaxWidth(), enabled = enabled && full != null) { open = true }
        if (full != null) DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            val items = buildList {
                if (full.elevation != null || full.routeHasAltitude) add("elevation" to context.getString(R.string.share_detail_elevation))
                if (full.mainRoad != null) add("road" to context.getString(R.string.share_detail_road))
                add("duration" to context.getString(R.string.moving_time))
                if (full.placeCount != null) add("places" to CardTexts.noun(context, full.placeNoun.orEmpty()).replaceFirstChar { it.titlecase() })
                if (full.summitAltitude != null) add("summit" to context.getString(R.string.highest_point))
            }
            for ((key, label) in items) {
                val off = key in hidden
                DetailToggle(label, shown = !off) { if (off) hidden.remove(key) else hidden.add(key) }
            }
        }
    }
}

/** "Details" for Print (iOS printDetailsMenu): the card's parts top to bottom, each switched off whole (board,
 *  2026-12-08). The elevation graph is listed only when the trip has one; the last of the title, map and stats stays on
 *  (core PrintCard.canHide), and the wordmark stays when the title goes. `hidden`: PrintBlock raw values. */
@Composable
private fun PrintDetailsMenu(context: Context, card: ShareCardDisplay?, hidden: MutableList<String>, enabled: Boolean, modifier: Modifier) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        SecondaryButton(stringResource(R.string.details), Modifier.fillMaxWidth(), enabled = enabled && card != null) { open = true }
        if (card != null) DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            val parts = buildList {
                add("header" to context.getString(R.string.share_part_header))
                add("route" to context.getString(R.string.route_map))
                if (card.elevation != null || card.routeHasAltitude) add("elevation" to context.getString(R.string.share_detail_elevation))
                add("stats" to context.getString(R.string.share_part_stats))
            }
            for ((key, label) in parts) {
                val off = key in hidden
                val last = !off && key != "elevation" && listOf("header", "route", "stats").none { it != key && it !in hidden }
                DetailToggle(label, shown = !off, enabled = !last) { if (off) hidden.remove(key) else hidden.add(key) }
            }
        }
    }
}

/** One Details item: a checkbox (iOS Toggle in a Menu), with a tick while the part is shown. */
@Composable
private fun DetailToggle(label: String, shown: Boolean, enabled: Boolean = true, onToggle: () -> Unit) {
    DropdownMenuItem(text = { Text(label) }, onClick = onToggle, enabled = enabled,
        leadingIcon = { Box(Modifier.width(16.dp).clearAndSetSemantics {}) { if (shown) Text("✓") } },
        modifier = Modifier.semantics { role = Role.Checkbox; toggleableState = ToggleableState(shown) })
}

/** The Print PNG: opaque over the backdrop, or a transparent sticker for Clear (preview "RoadPrint trip card"); over
 *  the driver's video, an MP4 of the card on every frame. */
private suspend fun sharePrint(context: Context, layout: PrintLayoutResponse, road: MainRoad?, backdrop: PrintBackdrop, photo: android.graphics.Bitmap?,
                               video: android.net.Uri? = null) {
    if (backdrop == PrintBackdrop.Photo && video != null) {
        val overlay = withContext(Dispatchers.Default) { PrintCardArt.render(context, layout, road, null) }
        val movie = PrintVideo.export(context, video, overlay)
        CardFiles.share(context, movie, "video/mp4", context.getString(R.string.share_video_preview))
        return
    }
    val file = withContext(Dispatchers.Default) {
        val bitmap = PrintCardArt.render(context, layout, road, PrintAssets.backdrop(context, backdrop, photo))
        File(CardFiles.dir(context), "RoadPrint-print-${backdrop.id}.png").also { f -> f.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) } }
    }
    CardFiles.share(context, file, "image/png", context.getString(R.string.share_card_preview))
}

/** Writes the 1080 × 1920 PNG and opens the share sheet (iOS ShareLink, preview "RoadPrint trip card"). */
private suspend fun sharePicture(context: Context, style: String, card: ShareCardDisplay, texts: CardTexts) {
    val file = withContext(Dispatchers.Default) {
        val bitmap = ShareCardArt.export(context, card, texts)
        File(CardFiles.dir(context), "RoadPrint-trip-$style.png").also { f -> f.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) } }
    }
    CardFiles.share(context, file, "image/png", context.getString(R.string.share_card_preview))
}

/** One encoding at a time: a cancelled one finishes its frame and cleans up before the next starts. */
private val videoLock = Mutex()

/** Writes `RoadPrint-trip-<style>.mp4` under cacheDir/cards (iOS CardVideo.write). */
private suspend fun makeVideo(context: Context, style: String, card: ShareCardDisplay, texts: CardTexts, onProgress: (Float) -> Unit): File =
    videoLock.withLock {
        withContext(Dispatchers.Default) {
            File(CardFiles.dir(context), "RoadPrint-trip-$style.mp4").also { CardVideo.write(context, it, card, texts, onProgress) }
        }
    }

/** Opens the share sheet with the MP4 (iOS ShareLink, preview "RoadPrint trip video"). */
private fun shareVideo(context: Context, file: File) =
    CardFiles.share(context, file, "video/mp4", context.getString(R.string.share_video_preview))
