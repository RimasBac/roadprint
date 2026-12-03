package com.rimasbac.roadprint.ui

import androidx.compose.foundation.layout.width
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import com.rimasbac.roadprint.recording.Recording
import com.rimasbac.roadprint.recording.RecordingState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.caverock.androidsvg.SVG
import com.rimasbac.roadprint.BuildConfig
import com.rimasbac.roadprint.R
import com.rimasbac.roadprint.core.CoreRepo
import com.rimasbac.roadprint.core.Overview
import com.rimasbac.roadprint.core.Recovery
import com.rimasbac.roadprint.design.FitRow
import com.rimasbac.roadprint.design.LabelStat
import com.rimasbac.roadprint.design.LocalPalette
import com.rimasbac.roadprint.design.PrimaryButton
import com.rimasbac.roadprint.design.RPCard
import com.rimasbac.roadprint.design.RowDivider
import com.rimasbac.roadprint.design.SecondaryButton
import com.rimasbac.roadprint.design.SectionTitle
import com.rimasbac.roadprint.design.SettingsRow
import com.rimasbac.roadprint.design.TokenText
import com.rimasbac.roadprint.design.Tokens
import kotlinx.coroutines.launch

/** The RoadPrint mark: the iOS BrandMark image, clipped to radius 14 at 50 pt. */
@Composable
fun BrandMark(size: androidx.compose.ui.unit.Dp) {
    androidx.compose.foundation.Image(
        androidx.compose.ui.res.painterResource(R.drawable.brand_mark), contentDescription = null,
        modifier = Modifier.size(size).clip(RoundedCornerShape(size * (14f / 50f))),
    )
}

/** First launch (iOS FirstLaunchView). */
@Composable
fun FirstLaunchScreen(onContinue: () -> Unit) {
    val p = LocalPalette.current
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, top = 52.dp, bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(Tokens.Space.xl.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(Tokens.Space.m.dp)) {
            BrandMark(50.dp)
            TokenText(stringResource(R.string.app_name).removeSuffix(" (dev)"), Tokens.Type.screenTitle)
            TokenText(stringResource(R.string.first_launch_intro), Tokens.Type.body, p.textSecondary)
        }
        RPCard {
            SectionTitle(stringResource(R.string.before_you_drive))
            Spacer(Modifier.height(Tokens.Space.s.dp))
            TokenText(stringResource(R.string.driving_rule), Tokens.Type.body)
        }
        TokenText(stringResource(R.string.first_launch_privacy), Tokens.Type.body, p.textSecondary)
        PrimaryButton(stringResource(R.string.continue_button)) { onContinue() }
    }
}

/** The recovery sheet (iOS RecoverySheet): can't be dismissed without a choice. */
@Composable
fun RecoverySheet(recovery: Recovery, onOpenTrip: (String) -> Unit) {
    val p = LocalPalette.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    fun end(block: suspend () -> String) {
        busy = true
        scope.launch {
            runCatching { block() }
                .onSuccess { com.rimasbac.roadprint.recording.RecordingService.stopCapture(context); onOpenTrip(it) }
                .onFailure { error = it.message ?: it.toString() }
            busy = false
        }
    }
    // Can't be dismissed without a choice: no Back, no tap outside (iOS interactiveDismissDisabled).
    androidx.compose.ui.window.Dialog(onDismissRequest = {}, properties = androidx.compose.ui.window.DialogProperties(
        usePlatformDefaultWidth = false, dismissOnBackPress = false, dismissOnClickOutside = false)) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        Column(
            Modifier.fillMaxWidth().fillMaxHeight(0.5f).background(p.background, RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(Tokens.Space.xl.dp),
        ) {
            when (recovery) {
                is Recovery.ForgotToEnd -> {
                    TokenText(stringResource(R.string.recovery_forgot_title), Tokens.Type.screenTitle)
                    TokenText(stringResource(R.string.recovery_forgot_message, Format.duration(recovery.stopSeconds)), Tokens.Type.body, p.textSecondary)
                    Spacer(Modifier.weight(1f))
                    PrimaryButton(stringResource(R.string.recovery_end_at_stop), enabled = !busy) { end { CoreRepo.endAtStop() } }
                    SecondaryButton(stringResource(R.string.recovery_keep_recording), enabled = !busy) { CoreRepo.keepRecording() }
                }
                Recovery.Interrupted -> {
                    TokenText(stringResource(R.string.recovery_interrupted_title), Tokens.Type.screenTitle)
                    TokenText(stringResource(R.string.recovery_interrupted_message), Tokens.Type.body, p.textSecondary)
                    Spacer(Modifier.weight(1f))
                    PrimaryButton(stringResource(R.string.recovery_continue), enabled = !busy) { CoreRepo.keepRecording() }
                    SecondaryButton(stringResource(R.string.recovery_end_here), enabled = !busy) { end { CoreRepo.endAtLastPoint() } }
                }
            }
        }
    }
    }
    error?.let { message ->
        AlertDialog(
            onDismissRequest = { error = null },
            title = { Text(stringResource(R.string.something_went_wrong)) },
            text = { Text(message) },
            confirmButton = { TextButton(onClick = { error = null }) { Text(stringResource(R.string.ok)) } },
        )
    }
}

/** The You tab (iOS YouView). iCloud sync has no Android twin. */
@Composable
fun YouScreen(onAllTrips: () -> Unit, onCredits: () -> Unit, onOpenTrip: (String) -> Unit) {
    val context = LocalContext.current
    val p = LocalPalette.current
    val scope = rememberCoroutineScope()
    val changed by CoreRepo.tripsChanged.collectAsState()
    var overview by remember { mutableStateOf<Overview?>(null) }
    var unit by remember { mutableStateOf("km") }
    var unitMenu by remember { mutableStateOf(false) }
    LaunchedEffect(changed) { unit = CoreRepo.unit(); overview = runCatching { CoreRepo.overview() }.getOrNull() }
    LaunchedEffect(Unit) { YourData.clearExports(context) }
    val recording by RecordingState.flow.collectAsState()
    @Suppress("UNUSED_VARIABLE") val resumes by AppLifecycle.resumes.collectAsState()
    val importPreview by YourData.preview.collectAsState()
    val dataError by YourData.error.collectAsState()
    var busy by remember { mutableStateOf(false) }
    var confirmDeleteAll by remember { mutableStateOf(false) }
    var deleteAllFailed by remember { mutableStateOf(false) }
    val pro by com.rimasbac.roadprint.pro.Pro.isPro.collectAsState()
    val proWorking by com.rimasbac.roadprint.pro.Pro.isWorking.collectAsState()
    val proError by com.rimasbac.roadprint.pro.Pro.errorMessage.collectAsState()
    var paywall by remember { mutableStateOf(false) }
    val nothingToRestore = stringResource(R.string.nothing_to_restore)
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch { busy = true; YourData.read(context, uri); busy = false }
    }
    val isRecording = recording is Recording.Active || recording is Recording.Starting || recording is Recording.Ending
    val hasTrips = (overview?.trips ?: 0) > 0

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(Tokens.Space.xl.dp),
    ) {
        TokenText(stringResource(R.string.you_title), Tokens.Type.screenTitle)
        overview?.let { o ->
            // iOS: the career distance (an RPStat, spacing 4), then 16 below the two stats, 32 apart on one row
            // or stacked 12 apart when they don't fit.
            RPCard {
                LabelStat(stringResource(R.string.career_distance), Format.distance(context, o.careerDistance, unit))
                Spacer(Modifier.height(Tokens.Space.l.dp))
                FitRow(gap = Tokens.Space.xxl.dp, stackGap = Tokens.Space.m.dp, trailing = false, baseline = false) {
                    LabelStat(stringResource(R.string.trips), Format.grouped(o.trips))
                    LabelStat(stringResource(R.string.time_driving), Format.duration(o.movingSeconds))
                }
            }
        }
        Section(stringResource(R.string.trips)) {
            SettingsRow(stringResource(R.string.all_trips), onClick = onAllTrips) {
                TokenText(Format.grouped(overview?.trips ?: 0), Tokens.Type.body, p.textSecondary)
                Spacer(Modifier.width(Tokens.Space.s.dp))
                Chevron()
            }
        }
        // iOS YouView "RoadPrint Pro": Get Pro (free drivers), Restore purchases, Manage subscription.
        Section(stringResource(R.string.roadprint_pro)) {
            if (!pro) {
                SettingsRow(stringResource(R.string.get_pro), onClick = { paywall = true }) { Chevron() }
                RowDivider()
            }
            SettingsRow(stringResource(R.string.restore_purchases), enabled = !proWorking,
                onClick = { scope.launch { com.rimasbac.roadprint.pro.Pro.restore(nothingToRestore) } }) {
                if (proWorking) androidx.compose.material3.CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = p.textSecondary)
                else Chevron()
            }
            proError?.let {
                TokenText(it, Tokens.Type.statLabel, p.textSecondary,
                    Modifier.padding(start = Tokens.Space.l.dp, end = Tokens.Space.l.dp, bottom = Tokens.Space.s.dp))
            }
            RowDivider()
            SettingsRow(stringResource(R.string.manage_subscription),
                onClick = { com.rimasbac.roadprint.pro.openUrl(context, com.rimasbac.roadprint.pro.Pro.manageSubscriptionsUrl) }) { Chevron() }
        }
        Section(stringResource(R.string.your_data)) {
            SettingsRow(stringResource(R.string.export_all), enabled = hasTrips && !busy,
                onClick = { scope.launch { busy = true; YourData.export(context); busy = false } }) { Chevron() }
            RowDivider()
            SettingsRow(stringResource(R.string.import_trips), enabled = !busy, onClick = { picker.launch(YourData.pickerTypes) }) { Chevron() }
        }
        Section(stringResource(R.string.settings)) {
            Box {
                SettingsRow(stringResource(R.string.units), onClick = { unitMenu = true }) {
                    TokenText(stringResource(if (unit == "mi") R.string.units_miles else R.string.units_kilometres), Tokens.Type.body, p.textSecondary)
                }
                DropdownMenu(expanded = unitMenu, onDismissRequest = { unitMenu = false }) {
                    DropdownMenuItem(text = { Text(stringResource(R.string.units_miles)) }, onClick = { unitMenu = false; CoreRepo.setUnit("mi") })
                    DropdownMenuItem(text = { Text(stringResource(R.string.units_kilometres)) }, onClick = { unitMenu = false; CoreRepo.setUnit("km") })
                }
            }
            RowDivider()
            val access = when {
                hasFineLocation(context) -> R.string.location_on
                hasAnyLocation(context) -> R.string.location_approximate
                CoreRepo.locationAsked -> R.string.location_off
                else -> R.string.location_not_asked
            }
            SettingsRow(stringResource(R.string.location_access), onClick = { openAppSettings(context) },
                onClickLabel = stringResource(R.string.opens_settings)) {
                TokenText(stringResource(access), Tokens.Type.body, p.textSecondary)
                Spacer(Modifier.width(Tokens.Space.s.dp))
                Chevron()
            }
        }
        Section(stringResource(R.string.about_privacy)) {
            SettingsRow(stringResource(R.string.privacy_policy), onClick = { YourData.open(context, YourData.PRIVACY_URL) }) {
                TokenText("›", Tokens.Type.statLabel, p.textSecondary)
            }
            RowDivider()
            SettingsRow(stringResource(R.string.support), onClick = { YourData.open(context, YourData.SUPPORT_URL) }) {
                TokenText("›", Tokens.Type.statLabel, p.textSecondary)
            }
            RowDivider()
            val canDelete = !isRecording && !busy
            SettingsRow(stringResource(R.string.delete_all_data), labelColor = p.accentText, enabled = canDelete,
                onClick = { confirmDeleteAll = true }) { Chevron() }
            RowDivider()
            SettingsRow(stringResource(R.string.version)) {
                TokenText("${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})", Tokens.Type.body, p.textSecondary)
            }
            RowDivider()
            SettingsRow(stringResource(R.string.credits), onClick = onCredits) { Chevron() }
            if (BuildConfig.DEBUG && Samples.available(context)) {
                RowDivider()
                SettingsRow(stringResource(R.string.debug_add_sample), onClick = {
                    scope.launch { Samples.add(context)?.let(onOpenTrip) ?: Toast.makeText(context, "Already here", Toast.LENGTH_SHORT).show() }
                })
            }
            RowDivider()
            TokenText(stringResource(R.string.driving_rule), Tokens.Type.body, p.textSecondary, Modifier.padding(Tokens.Space.l.dp))
        }
    }

    importPreview?.let { preview ->
        ImportPreviewSheet(preview, busy,
            onImport = { scope.launch { busy = true; YourData.apply(); busy = false } },
            onCancel = { scope.launch { YourData.cancel() } })
    }
    if (dataError != null && importPreview == null) {
        AlertDialog(
            onDismissRequest = { YourData.error.value = null },
            title = { Text(stringResource(R.string.couldnt_finish)) },
            text = { Text(stringResource(dataError!!)) },
            confirmButton = { TextButton(onClick = { YourData.error.value = null }) { Text(stringResource(R.string.ok)) } },
        )
    }
    if (confirmDeleteAll) {
        AlertDialog(
            onDismissRequest = { confirmDeleteAll = false },
            title = { Text(stringResource(R.string.delete_all_title)) },
            text = { Text(stringResource(R.string.delete_all_message)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDeleteAll = false
                    scope.launch {
                        busy = true
                        deleteAllFailed = runCatching {
                            CoreRepo.deleteAll()
                            // The Terrain card's cached elevation tiles go too (ADR 0006).
                            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                com.rimasbac.roadprint.share.TerrainTiles.purge(context)
                            }
                        }.isFailure
                        busy = false
                    }
                }) { Text(stringResource(R.string.delete_all_data), color = p.accentText) }
            },
            dismissButton = { TextButton(onClick = { confirmDeleteAll = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    if (deleteAllFailed) {
        AlertDialog(
            onDismissRequest = { deleteAllFailed = false },
            title = { Text(stringResource(R.string.something_went_wrong)) },
            text = { Text(stringResource(R.string.delete_all_failed)) },
            confirmButton = { TextButton(onClick = { deleteAllFailed = false }) { Text(stringResource(R.string.ok)) } },
        )
    }
    if (paywall) com.rimasbac.roadprint.pro.Paywall { paywall = false }
}

/** iOS chevron.right in statLabel, secondary. */
@Composable
fun Chevron() {
    val color = LocalPalette.current.textSecondary
    Canvas(Modifier.size(7.dp, 12.dp)) {
        drawPath(androidx.compose.ui.graphics.Path().apply { moveTo(size.width * 0.15f, 0f); lineTo(size.width * 0.85f, size.height / 2); lineTo(size.width * 0.15f, size.height) },
            color, style = androidx.compose.ui.graphics.drawscope.Stroke(1.8.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round,
                join = androidx.compose.ui.graphics.StrokeJoin.Round))
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(Tokens.Space.s.dp)) {
        SectionTitle(title, Modifier.padding(horizontal = 4.dp))
        RPCard(padding = 0.dp) { content() }
    }
}

/** Credits (iOS CreditsView). */
@Composable
fun CreditsScreen(onBack: () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        NavBar(stringResource(R.string.credits), onBack)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(Tokens.Space.xl.dp)) {
            for ((title, text) in listOf(R.string.credits_map_data to R.string.credits_map_data_text,
                    R.string.credits_elevation to R.string.credits_elevation_text,
                    R.string.credits_photos to R.string.credits_photos_text, R.string.credits_fonts to R.string.credits_fonts_text)) {
                Column(verticalArrangement = Arrangement.spacedBy(Tokens.Space.s.dp)) {
                    SectionTitle(stringResource(title))
                    TokenText(stringResource(text), Tokens.Type.body)
                }
            }
        }
    }
}
