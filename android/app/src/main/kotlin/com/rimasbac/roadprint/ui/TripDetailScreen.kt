package com.rimasbac.roadprint.ui

import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import kotlin.math.abs
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.rimasbac.roadprint.R
import com.rimasbac.roadprint.core.CoreRepo
import com.rimasbac.roadprint.core.TripDetail
import com.rimasbac.roadprint.design.FitRow
import com.rimasbac.roadprint.design.FitsOr
import com.rimasbac.roadprint.design.LocalPalette
import com.rimasbac.roadprint.design.ShrinkText
import com.rimasbac.roadprint.design.TextScale
import com.rimasbac.roadprint.design.reduceMotion
import com.rimasbac.roadprint.design.textScaleAtLeast
import com.rimasbac.roadprint.design.NumberStat
import com.rimasbac.roadprint.design.PrimaryButton
import com.rimasbac.roadprint.design.RoadSign
import com.rimasbac.roadprint.design.SecondaryButton
import com.rimasbac.roadprint.design.TokenText
import com.rimasbac.roadprint.design.Tokens
import com.rimasbac.roadprint.design.style
import com.rimasbac.roadprint.share.ShareSheet
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Trip detail (pushed from a list) and Trip summary (full screen after End), as iOS TripDetailView.
 */
@Composable
fun TripDetailScreen(id: String, summary: Boolean, onClose: () -> Unit, onDeleted: () -> Unit) {
    val context = LocalContext.current
    val p = LocalPalette.current
    val scope = rememberCoroutineScope()
    var detail by remember { mutableStateOf<TripDetail?>(null) }
    var missing by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    var showLoading by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var share by remember { mutableStateOf(false) }
    var deleteError by remember { mutableStateOf<String?>(null) }
    // iOS plays a success haptic once when the summary has loaded.
    val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
    var hapticFired by remember { mutableStateOf(false) }
    LaunchedEffect(detail) {
        if (summary && detail != null && !hapticFired) {
            hapticFired = true
            haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.Confirm)
        }
    }
    val areaFormat = stringResource(R.string.area_label)
    val screenHeight = LocalConfiguration.current.screenHeightDp
    val mapHeight = (screenHeight * 0.47).coerceIn(300.0, 460.0)
    LaunchedEffect(Unit) { delay(300); showLoading = true }
    val scroll = rememberScrollState()

    Column(Modifier.fillMaxSize().background(p.background)) {
        if (!summary) {
            NavBar(detail?.let { Format.dateTime(it.startedAtMs) } ?: "", onClose) {
                Box {
                    val moreLabel = stringResource(R.string.more)
                    TextButton(onClick = { menu = true }, modifier = Modifier.semantics { contentDescription = moreLabel }) {
                        Text("⋯", color = p.accentText, style = Tokens.Type.screenTitle.style())
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text(stringResource(R.string.delete_trip), color = p.accentText) },
                            onClick = { menu = false; confirmDelete = true })
                    }
                }
            }
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val width = maxWidth.value.toDouble()
            LaunchedEffect(id, width, attempt) {
                runCatching { CoreRepo.detail(id, width, mapHeight, areaFormat) }
                    .onSuccess { detail = it; missing = false }
                    .onFailure { missing = true }
            }
            Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(bottom = 24.dp)) {
                val d = detail
                if (summary && d != null) SummaryHeader(d, atTop = { scroll.value == 0 }, onClose)
                when {
                    d == null && missing -> MissingState(summary, onRetry = { attempt++ }, onDone = onClose)
                    d == null -> if (showLoading) Column(Modifier.fillMaxWidth().padding(top = Tokens.Space.xxl.dp),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Tokens.Space.s.dp)) {
                        androidx.compose.material3.CircularProgressIndicator(color = p.textSecondary)
                        TokenText(stringResource(R.string.loading_trip), Tokens.Type.body, p.textSecondary)
                    }
                    else -> {
                        if (d.hasMap) d.scene?.let { scene ->
                            MapCanvas(scene, Modifier.padding(top = if (summary) 12.dp else 0.dp).fillMaxWidth().height(mapHeight.dp),
                                summitName = d.summitName ?: stringResource(R.string.highest_point),
                                summitAltitude = d.summitAltitude?.let { Format.altitude(context, it, d.altitudeUnit) },
                                description = mapDescription(context, scene, d.summitAltitude?.let { Format.altitude(context, it, d.altitudeUnit) }))
                        }
                        DetailContent(d, summary)
                    }
                }
            }
        }
        val canShare = detail?.hasMap == true
        if (detail != null && (summary || canShare)) {
            Column(Modifier.fillMaxWidth().background(p.background)) {
                Box(Modifier.fillMaxWidth().height(1.dp).background(p.border))
                val barPadding = Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 8.dp)
                // iOS: stacked, with Done full width, from accessibility3 up; otherwise one row with Done 120 wide.
                if (textScaleAtLeast(TextScale.ACCESSIBILITY3)) {
                    Column(barPadding, verticalArrangement = Arrangement.spacedBy(Tokens.Space.m.dp)) {
                        if (canShare) PrimaryButton(stringResource(R.string.share_trip_card)) { share = true }
                        if (summary) SecondaryButton(stringResource(R.string.done)) { onClose() }
                    }
                } else {
                    Row(barPadding, horizontalArrangement = Arrangement.spacedBy(Tokens.Space.m.dp)) {
                        if (canShare) PrimaryButton(stringResource(R.string.share_trip_card), Modifier.weight(1f)) { share = true }
                        else Spacer(Modifier.weight(1f))
                        if (summary) SecondaryButton(stringResource(R.string.done), Modifier.width(120.dp)) { onClose() }
                    }
                }
            }
        }
    }

    if (share) ShareSheet(id) { share = false }
    deleteError?.let { message ->
        AlertDialog(
            onDismissRequest = { deleteError = null },
            title = { Text(stringResource(R.string.something_went_wrong)) },
            text = { Text(message) },
            confirmButton = { TextButton(onClick = { deleteError = null }) { Text(stringResource(R.string.ok)) } },
        )
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.delete_trip_title)) },
            text = { Text(stringResource(R.string.delete_trip_message)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    scope.launch {
                        runCatching { CoreRepo.delete(id) }.onFailure { deleteError = it.message ?: it.toString() }
                        onDeleted()
                    }
                }) { Text(stringResource(R.string.delete), color = p.accentText) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun SummaryHeader(detail: TripDetail?, atTop: () -> Boolean, onClose: () -> Unit) {
    val p = LocalPalette.current
    val closeLabel = stringResource(R.string.close)
    // The 32 dp circle in a 44 dp touch area, its right edge on the 20 dp margin.
    Row(Modifier.fillMaxWidth().swipeDownToClose(atTop, onClose).padding(start = 20.dp, end = 14.dp, top = 16.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Tokens.Space.m.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Tokens.Space.xs.dp)) {
            TokenText(stringResource(R.string.trip_complete), Tokens.Type.screenTitle)
            detail?.let {
                val places = it.headerPlaces.joinToString(" → ")
                // iOS: 1 line (3 at accessibility sizes), shrinking as far as 0.8 before it truncates.
                ShrinkText(Format.summaryDate(it.startedAtMs) + if (places.isNotEmpty()) " · $places" else "",
                    Tokens.Type.subtitle, p.textSecondary, minScale = 0.8f,
                    maxLines = if (textScaleAtLeast(TextScale.ACCESSIBILITY)) 3 else 1)
            }
        }
        Box(Modifier.size(44.dp).clickable(onClick = onClose).semantics { contentDescription = closeLabel }, contentAlignment = Alignment.Center) {
            Box(Modifier.size(32.dp).background(p.land, CircleShape), contentAlignment = Alignment.Center) {
                TokenText("✕", Tokens.Type.statLabel, p.text)
            }
        }
    }
}

/**
 * The summary has no system swipe-down while the map and the scroll own touches: the header does, as iOS.
 * A drag that ends more than 100 dp lower, mostly vertical, closes. It only watches, so scrolling still works.
 */
private fun Modifier.swipeDownToClose(atTop: () -> Boolean, onClose: () -> Unit) = pointerInput(Unit) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        val fromTop = atTop()
        while (true) {
            val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
            if (!change.pressed) {
                val dx = change.position.x - down.position.x
                val dy = change.position.y - down.position.y
                if (fromTop && dy > 100.dp.toPx() && abs(dx) < dy) onClose()
                break
            }
        }
    }
}

@Composable
private fun MissingState(summary: Boolean, onRetry: () -> Unit, onDone: () -> Unit) {
    val p = LocalPalette.current
    // iOS failure: the screen margin plus 32 more on top, spacing 16, body text in the default colour.
    Column(Modifier.fillMaxWidth().padding(20.dp).padding(top = if (summary) Tokens.Space.xxl.dp else 0.dp),
        verticalArrangement = Arrangement.spacedBy(Tokens.Space.l.dp)) {
        if (summary) {
            TokenText(stringResource(R.string.trip_failed), Tokens.Type.body)
            PrimaryButton(stringResource(R.string.try_again)) { onRetry() }
            SecondaryButton(stringResource(R.string.done)) { onDone() }
        } else {
            TokenText(stringResource(R.string.trip_missing), Tokens.Type.body, p.textSecondary)
        }
    }
}

@Composable
private fun DetailContent(d: TripDetail, summary: Boolean) {
    val context = LocalContext.current
    val p = LocalPalette.current
    Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 16.dp), verticalArrangement = Arrangement.spacedBy(Tokens.Space.xl.dp)) {
        if (d.hasMap && !d.hasRouteLine) TokenText(stringResource(R.string.short_trip_note), Tokens.Type.statLabel, p.textSecondary)
        // Stats row (iOS ViewThatFits): distance, moving time, places, and the road sign on the right; without a
        // sign the columns share the width. If that doesn't fit: the columns 32 apart, the sign below.
        val distanceLabel = Format.distanceLabel(context, d.unit, d.distance)
        val movingLabel = stringResource(R.string.hours_moving)
        val placesLabel = Format.noun(context, d.placesNoun, d.places.size)
        val columns: @Composable (Modifier) -> Unit = { each ->
            NumberStat(Format.value(d.distance), distanceLabel, each)
            NumberStat(Format.clock(d.movingSeconds), movingLabel, each)
            if (d.places.isNotEmpty()) NumberStat(d.places.size.toString(), placesLabel, each)
        }
        FitsOr(
            fits = {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Tokens.Space.l.dp)) {
                    val road = d.road
                    if (road != null) {
                        columns(Modifier)
                        Spacer(Modifier.weight(1f))
                        RoadSign(road.network, road.ref, road.name, 48.dp)
                    } else {
                        columns(Modifier.weight(1f))
                    }
                }
            },
            otherwise = {
                Column(verticalArrangement = Arrangement.spacedBy(Tokens.Space.l.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(Tokens.Space.xxl.dp)) { columns(Modifier.weight(1f, fill = false)) }
                    d.road?.let { RoadSign(it.network, it.ref, it.name, 48.dp) }
                }
            },
        )
        if (!summary && d.placesLine.isNotEmpty()) TokenText(d.placesLine.joinToString(" · "), Tokens.Type.subtitle, p.textSecondary)
        if (d.status == "partial") TokenText(stringResource(R.string.partial_note), Tokens.Type.statLabel, p.textSecondary)
        d.profile?.let { ElevationChart(it) }
        CareerBlock(d, animate = summary)
    }
}

/** RPMotion.spring: response 0.35 s, so stiffness (2π / 0.35)² ≈ 322, damping 0.85. */
private val careerSpring = spring<Float>(dampingRatio = 0.85f, stiffness = 322f)

@Composable
private fun CareerBlock(d: TripDetail, animate: Boolean) {
    val context = LocalContext.current
    val p = LocalPalette.current
    val c = d.career
    // iOS shows the end state at once under Reduce Motion.
    val animated = animate && !reduceMotion()
    val fraction = remember { Animatable(if (animated) c.before else c.after) }
    val addedAlpha = remember { Animatable(if (animated) 0f else 1f) }
    LaunchedEffect(c) {
        if (animated) {
            delay(300)
            launch { addedAlpha.animateTo(1f, careerSpring) }
            fraction.animateTo(c.after, careerSpring)
        } else {
            addedAlpha.snapTo(1f)
            fraction.snapTo(c.after)
        }
    }
    val unitText = Format.unitSymbol(context, d.unit)
    Column(verticalArrangement = Arrangement.spacedBy(Tokens.Space.s.dp)) {
        // iOS ViewThatFits: one row sharing the first baseline, or stacked 4 apart when it doesn't fit.
        FitRow(Modifier.fillMaxWidth(), gap = Tokens.Space.s.dp, stackGap = Tokens.Space.xs.dp) {
            Text(
                buildAnnotatedString {
                    withStyle(SpanStyle(color = p.textSecondary)) { append(stringResource(R.string.career_label)) }
                    withStyle(SpanStyle(color = p.text, fontWeight = FontWeight.Bold)) { append("${Format.grouped(c.total)} $unitText") }
                    withStyle(SpanStyle(color = p.accentText.copy(alpha = addedAlpha.value))) {
                        append(stringResource(R.string.career_added, Format.grouped(c.added)))
                    }
                },
                style = Tokens.Type.subtitle.style(),
            )
            TokenText(
                if (c.goalReached) stringResource(R.string.million_reached) else stringResource(R.string.to_go, Format.grouped(c.remaining)),
                Tokens.Type.subtitle, p.textSecondary,
            )
        }
        BoxWithConstraints(Modifier.fillMaxWidth().height(6.dp).background(p.border, RoundedCornerShape(3.dp))) {
            val w = maxWidth * fraction.value
            Box(Modifier.width(if (w < 6.dp) 6.dp else w).height(6.dp).background(p.route, RoundedCornerShape(3.dp)))
        }
    }
}
