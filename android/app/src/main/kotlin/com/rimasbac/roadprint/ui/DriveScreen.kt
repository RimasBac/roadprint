package com.rimasbac.roadprint.ui

import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.rimasbac.roadprint.R
import com.rimasbac.roadprint.core.CoreRepo
import com.rimasbac.roadprint.core.Overview
import com.rimasbac.roadprint.core.TripRow
import com.rimasbac.roadprint.design.LocalPalette
import com.rimasbac.roadprint.design.PrimaryButton
import com.rimasbac.roadprint.design.RPCard
import com.rimasbac.roadprint.design.RoadSign
import com.rimasbac.roadprint.design.SecondaryButton
import com.rimasbac.roadprint.design.TokenText
import com.rimasbac.roadprint.design.style
import com.rimasbac.roadprint.design.Tokens
import com.rimasbac.roadprint.recording.Recording
import com.rimasbac.roadprint.recording.RecordingService
import com.rimasbac.roadprint.recording.RecordingState
import kotlinx.coroutines.delay

fun hasFineLocation(context: Context) =
    ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

fun hasAnyLocation(context: Context) = hasFineLocation(context) ||
    ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

fun openAppSettings(context: Context) =
    context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))

private enum class LocationAlert { Off, PreciseOff }

/** The Drive tab (iOS HomeView). */
@Composable
fun DriveScreen(state: Recording, lifecycle: Lifecycle, onOpenTrip: (String) -> Unit, onAllTrips: () -> Unit) {
    val context = LocalContext.current
    val p = LocalPalette.current
    val changed by CoreRepo.tripsChanged.collectAsState()
    var rows by remember { mutableStateOf<List<TripRow>?>(null) }
    var overview by remember { mutableStateOf<Overview?>(null) }
    var offeredYear by remember { mutableStateOf(0) }
    var dismissedYear by remember { mutableStateOf(CoreRepo.yearCardDismissedYear) }
    var yearCardOpen by remember { mutableStateOf(false) }
    var unit by remember { mutableStateOf("km") }
    var alert by remember { mutableStateOf<LocationAlert?>(null) }
    var located by remember { mutableStateOf(hasAnyLocation(context)) }
    val resumes by AppLifecycle.resumes.collectAsState()
    LaunchedEffect(resumes) { located = hasAnyLocation(context) }
    val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
    LaunchedEffect(changed) {
        unit = CoreRepo.unit()
        rows = runCatching { CoreRepo.list() }.getOrDefault(emptyList())
        overview = runCatching { CoreRepo.overview() }.getOrNull()
        offeredYear = runCatching { CoreRepo.yearCard(0, scene = false) }.getOrNull()?.takeIf { it.offered }?.year ?: 0
    }

    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
        CoreRepo.locationAsked = true
        located = hasAnyLocation(context)
        when {
            granted[Manifest.permission.ACCESS_FINE_LOCATION] == true -> {
                haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                RecordingService.send(context, RecordingService.ACTION_START)
            }
            granted[Manifest.permission.ACCESS_COARSE_LOCATION] == true -> alert = LocationAlert.PreciseOff
            else -> alert = LocationAlert.Off
        }
    }
    fun start() {
        when {
            hasFineLocation(context) -> {
                haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                RecordingService.send(context, RecordingService.ACTION_START)
            }
            hasAnyLocation(context) -> alert = LocationAlert.PreciseOff
            else -> {
                val ask = mutableListOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
                if (Build.VERSION.SDK_INT >= 33) ask += Manifest.permission.POST_NOTIFICATIONS
                permissions.launch(ask.toTypedArray())
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(Tokens.Space.xxl.dp),
        ) {
            TokenText(stringResource(R.string.drive_title), Tokens.Type.screenTitle)
            when (val s = state) {
                is Recording.Active, Recording.Ending -> RecordingBlock(s, lifecycle, located, onEnd = {
                    haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                    RecordingService.send(context, RecordingService.ACTION_END)
                })
                else -> Column(verticalArrangement = Arrangement.spacedBy(Tokens.Space.xl.dp)) {
                    PrimaryButton(stringResource(R.string.start_trip), enabled = s !is Recording.Starting) { start() }
                    // "Off" only once the driver has said no; before the first ask, GPS connects after Start.
                    if (!located && CoreRepo.locationAsked && rows != null) {
                        TokenText(stringResource(R.string.location_off_idle), Tokens.Type.body, p.textSecondary)
                    } else {
                        TokenText(stringResource(R.string.gps_connects), Tokens.Type.statLabel, p.textSecondary)
                    }
                    val list = rows
                    if (list != null) {
                        if (list.isEmpty()) {
                            TokenText(stringResource(R.string.no_trips_yet), Tokens.Type.body, p.textSecondary)
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(Tokens.Space.m.dp)) {
                                TokenText(stringResource(R.string.last_trip), Tokens.Type.subtitle)
                                TripRowCard(list.first(), unit) { onOpenTrip(list.first().id) }
                            }
                        }
                        if (offeredYear != 0 && dismissedYear != offeredYear) {
                            com.rimasbac.roadprint.share.YearCardBanner(offeredYear, onOpen = { yearCardOpen = true }, onClose = {
                                CoreRepo.yearCardDismissedYear = offeredYear
                                dismissedYear = offeredYear
                            })
                        }
                        overview?.let {
                            TokenText(stringResource(R.string.career_line, Format.distance(context, it.careerDistance, unit)), Tokens.Type.body, tabular = true)
                        }
                        if (list.size > 1) SecondaryButton(stringResource(R.string.all_trips)) { onAllTrips() }
                    }
                    if (s is Recording.Failed) {
                        AlertDialog(
                            onDismissRequest = { RecordingState.acknowledge() },
                            title = { Text(stringResource(R.string.something_went_wrong)) },
                            text = { Text(s.message) },
                            confirmButton = { TextButton(onClick = { RecordingState.acknowledge() }) { Text(stringResource(R.string.ok)) } },
                        )
                    }
                }
            }
        }
        if (state == Recording.Ending) {
            var show by remember { mutableStateOf(false) }
            LaunchedEffect(Unit) { delay(300); show = true }
            if (show) {
                Box(Modifier.align(Alignment.Center).background(p.card, RoundedCornerShape(Tokens.Radius.card.dp)).padding(Tokens.Space.xl.dp)) {
                    TokenText(stringResource(R.string.finishing_trip), Tokens.Type.body)
                }
            }
        }
    }

    if (yearCardOpen && offeredYear != 0) com.rimasbac.roadprint.share.YearCardSheet(offeredYear) { yearCardOpen = false }

    when (alert) {
        LocationAlert.Off -> AlertDialog(
            onDismissRequest = { alert = null },
            title = { Text(stringResource(R.string.alert_location_off_title)) },
            text = { Text(stringResource(R.string.alert_location_off_message)) },
            confirmButton = { TextButton(onClick = { alert = null; openAppSettings(context) }) { Text(stringResource(R.string.open_settings)) } },
            dismissButton = { TextButton(onClick = { alert = null }) { Text(stringResource(R.string.not_now)) } },
        )
        LocationAlert.PreciseOff -> AlertDialog(
            onDismissRequest = { alert = null },
            title = { Text(stringResource(R.string.alert_precise_off_title)) },
            text = { Text(stringResource(R.string.alert_precise_off_message)) },
            confirmButton = { TextButton(onClick = { alert = null; openAppSettings(context) }) { Text(stringResource(R.string.open_settings)) } },
            // GPS_PROVIDER needs precise location on Android, so "Start anyway" asks for it once more.
            dismissButton = {
                TextButton(onClick = {
                    alert = null
                    permissions.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
                }) { Text(stringResource(R.string.start_anyway)) }
            },
        )
        null -> {}
    }
}

@Composable
private fun RecordingBlock(state: Recording, lifecycle: Lifecycle, located: Boolean, onEnd: () -> Unit) {
    val p = LocalPalette.current
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    // While the trip is finishing, iOS keeps the timer where it was, so the layout doesn't jump.
    val held = remember { LongArray(2) { -1L } }   // [start of the trip shown, when Ending began]; plain memory, not state
    if (state is Recording.Active) { held[0] = state.startedAtMs; held[1] = -1L }
    if (state == Recording.Ending && held[1] < 0) held[1] = now
    Column(verticalArrangement = Arrangement.spacedBy(Tokens.Space.xl.dp)) {
        TokenText(stringResource(R.string.recording_hint), Tokens.Type.body)
        if (state == Recording.Ending && held[0] >= 0) TokenText(Format.timer(held[1] - held[0]), Tokens.Type.statNumber)
        if (state is Recording.Active) {
            // Read the latest fix on the visible clock tick. The service keeps recording
            // with the screen off, and the first tick on return catches up immediately.
            var since by remember(state.startedAtMs) { mutableLongStateOf(state.lastFixMs ?: state.startedAtMs) }
            LaunchedEffect(lifecycle, state.startedAtMs) {
                lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                    while (true) {
                        val active = RecordingState.flow.value as? Recording.Active ?: break
                        if (active.startedAtMs != state.startedAtMs) break
                        since = active.lastFixMs ?: active.startedAtMs
                        now = System.currentTimeMillis()
                        delay(1000)
                    }
                }
            }
            val elapsedLabel = stringResource(R.string.elapsed_time)
            TokenText(Format.timer(now - state.startedAtMs), Tokens.Type.statNumber,
                modifier = Modifier.semantics { contentDescription = elapsedLabel })
            when {
                !located -> TokenText(stringResource(R.string.location_off_recording), Tokens.Type.statLabel, p.textSecondary)
                now - since >= 15_000 -> TokenText(stringResource(R.string.waiting_for_gps), Tokens.Type.statLabel, p.textSecondary)
            }
        }
        PrimaryButton(stringResource(R.string.end_trip), enabled = state is Recording.Active) { onEnd() }
    }
}

/** Trip row card (iOS TripListView): date, distance and duration, places, road sign, chevron. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TripRowCard(row: TripRow, unit: String, onClick: () -> Unit) {
    val p = LocalPalette.current
    val context = LocalContext.current
    RPCard(Modifier.clickable(onClick = onClick)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Tokens.Space.m.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Tokens.Space.xs.dp)) {
                TokenText(Format.dateTime(row.startedAtMs), Tokens.Type.statLabel, p.textSecondary)
                // iOS ViewThatFits: one row 16 apart, or stacked 8 apart.
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Tokens.Space.l.dp), verticalArrangement = Arrangement.spacedBy(Tokens.Space.s.dp)) {
                    TokenText(Format.distance(context, row.distanceExact, unit), Tokens.Type.statNumber, maxLines = 1)
                    TokenText(Format.duration(row.movingSeconds), Tokens.Type.statNumber, maxLines = 1)
                }
                if (row.placesLine.isNotEmpty()) TokenText(row.placesLine.joinToString(" · "), Tokens.Type.statLabel, p.textSecondary)
            }
            row.road?.let { RoadSign(it.network, it.ref, it.name, 30.dp) }
            TokenText("›", Tokens.Type.statLabel, p.textSecondary)
        }
    }
}

/** All trips, grouped by month (iOS AllTripsView). */
@Composable
fun AllTripsScreen(onOpenTrip: (String) -> Unit, onBack: () -> Unit) {
    val p = LocalPalette.current
    val changed by CoreRepo.tripsChanged.collectAsState()
    var rows by remember { mutableStateOf<List<TripRow>?>(null) }
    var unit by remember { mutableStateOf("km") }
    LaunchedEffect(changed) {
        unit = CoreRepo.unit()
        rows = runCatching { CoreRepo.list() }.getOrDefault(emptyList())
    }
    Column(Modifier.fillMaxSize()) {
        NavBar(stringResource(R.string.all_trips), onBack)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(Tokens.Space.xl.dp)) {
            val list = rows ?: return@Column
            if (list.isEmpty()) TokenText(stringResource(R.string.no_trips_yet), Tokens.Type.body, p.textSecondary)
            for ((month, group) in list.groupBy { Format.month(it.startedAtMs) }) {
                Column(verticalArrangement = Arrangement.spacedBy(Tokens.Space.m.dp)) {
                    TokenText(month, Tokens.Type.cardTitle, p.textSecondary)
                    for (row in group) TripRowCard(row, unit) { onOpenTrip(row.id) }
                }
            }
        }
    }
}

/** An inline navigation bar: back chevron, centred title. */
@Composable
fun NavBar(title: String, onBack: () -> Unit, trailing: @Composable () -> Unit = {}) {
    val p = LocalPalette.current
    Box(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)) {
        val backLabel = stringResource(R.string.back)
        TextButton(onClick = onBack, modifier = Modifier.align(Alignment.CenterStart).semantics { contentDescription = backLabel }) {
            Text("‹", color = p.accentText, style = Tokens.Type.screenTitle.style())
        }
        // Clear of the back and trailing buttons: a long title at large text ends in an ellipsis, as iOS.
        TokenText(title, Tokens.Type.button, modifier = Modifier.align(Alignment.Center).padding(horizontal = 64.dp), maxLines = 1)
        Box(Modifier.align(Alignment.CenterEnd)) { trailing() }
    }
}
