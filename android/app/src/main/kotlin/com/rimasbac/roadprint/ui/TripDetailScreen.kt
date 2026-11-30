package com.rimasbac.roadprint.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rimasbac.roadprint.R
import com.rimasbac.roadprint.core.CoreRepo
import com.rimasbac.roadprint.core.TripDetail
import com.rimasbac.roadprint.design.Tokens
import kotlinx.coroutines.launch

/** Trip summary (plan §4.3, a first cut): the map, distance, time, places, main road, summit. */
@Composable
fun TripDetailScreen(id: String, onBack: () -> Unit, onDeleted: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var detail by remember { mutableStateOf<TripDetail?>(null) }
    var unit by remember { mutableStateOf("km") }
    var confirmDelete by remember { mutableStateOf(false) }
    val areaFormat = stringResource(R.string.area_label)

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        TextButton(onClick = onBack) { Text("‹ " + stringResource(R.string.back)) }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val width = maxWidth.value.toDouble()
            val height = width * 1.18
            LaunchedEffect(id, width) {
                unit = CoreRepo.unit()
                detail = runCatching { CoreRepo.detail(id, width, height, areaFormat) }.getOrNull()
            }
            detail?.scene?.let { MapCanvas(it, Modifier.fillMaxWidth().height(height.dp)) }
        }
        val d = detail ?: return@Column
        Column(Modifier.padding(Tokens.Space.screenMargin.dp), verticalArrangement = Arrangement.spacedBy(Tokens.Space.m.dp)) {
            if (d.headerPlaces.isNotEmpty()) Text(d.headerPlaces.joinToString(" · "), color = Tokens.Night.text, fontSize = 20.sp)
            Text(Format.date(d.startedAtMs), color = Tokens.Night.textSecondary)
            Stat(stringResource(R.string.detail_distance), Format.distance(context, d.distance, unit))
            Stat(stringResource(R.string.detail_moving), Format.clock(d.movingSeconds))
            if (d.places.isNotEmpty()) Stat(Format.noun(context, d.placesNoun), "${d.places.size} · ${d.places.joinToString(", ")}")
            d.mainRoadName?.let { Stat(stringResource(R.string.detail_main_road), it) }
            d.summitAltitude?.let { Stat(stringResource(R.string.detail_summit), Format.altitude(context, it, d.altitudeUnit)) }
            if (d.gapCount > 0) Text(stringResource(R.string.detail_partial), color = Tokens.Night.textSecondary)
            TextButton(onClick = { confirmDelete = true }) { Text(stringResource(R.string.detail_delete)) }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            text = { Text(stringResource(R.string.detail_delete_confirm)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    scope.launch { runCatching { CoreRepo.delete(id) }; onDeleted() }
                }) { Text(stringResource(R.string.delete)) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun Stat(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = Tokens.Night.textSecondary)
        Text(value, color = Tokens.Night.text)
    }
}
