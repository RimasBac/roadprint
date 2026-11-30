package com.rimasbac.roadprint.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.rimasbac.roadprint.R
import com.rimasbac.roadprint.design.Tokens
import com.rimasbac.roadprint.recording.Recording
import com.rimasbac.roadprint.recording.RecordingService
import com.rimasbac.roadprint.recording.RecordingState
import kotlinx.coroutines.delay

/** Start Trip / End Trip (plan §4.2). Permission: precise location while in use; notifications optional. */
@Composable
fun RecordScreen(onTripEnded: (String) -> Unit) {
    val context = LocalContext.current
    val state by RecordingState.flow.collectAsState()
    var problem by remember { mutableStateOf<Int?>(null) }

    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
        when {
            granted[Manifest.permission.ACCESS_FINE_LOCATION] == true -> {
                problem = null
                RecordingService.send(context, RecordingService.ACTION_START)
            }
            granted[Manifest.permission.ACCESS_COARSE_LOCATION] == true -> problem = R.string.precise_needed
            else -> problem = R.string.location_denied
        }
    }

    LaunchedEffect(state) {
        val s = state
        if (s is Recording.Ended) {
            RecordingState.acknowledge()
            onTripEnded(s.tripId)
        }
    }

    Column(
        Modifier.fillMaxSize().padding(Tokens.Space.screenMargin.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        when (val s = state) {
            is Recording.Active -> {
                var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
                LaunchedEffect(s) { while (true) { now = System.currentTimeMillis(); delay(1000) } }
                Text(stringResource(R.string.recording_hint), color = Tokens.Night.accentText, fontSize = 18.sp)
                Spacer(Modifier.height(Tokens.Space.s.dp))
                Text(stringResource(R.string.recording_elapsed, Format.clock((now - s.startedAtMs) / 1000.0)),
                    color = Tokens.Night.textSecondary)
                Spacer(Modifier.height(Tokens.Space.xxl.dp))
                BigButton(stringResource(R.string.end_trip)) { RecordingService.send(context, RecordingService.ACTION_END) }
            }
            Recording.Starting -> Text(stringResource(R.string.starting), color = Tokens.Night.textSecondary)
            Recording.Ending -> Text(stringResource(R.string.ending), color = Tokens.Night.textSecondary)
            else -> {
                BigButton(stringResource(R.string.start_trip)) {
                    val fine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                    if (fine) {
                        problem = null
                        RecordingService.send(context, RecordingService.ACTION_START)
                    } else {
                        // Fine and coarse together (API 31+), notifications for the recording notice (33+).
                        val ask = mutableListOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
                        if (Build.VERSION.SDK_INT >= 33) ask += Manifest.permission.POST_NOTIFICATIONS
                        permissions.launch(ask.toTypedArray())
                    }
                }
                Spacer(Modifier.height(Tokens.Space.xl.dp))
                Text(stringResource(R.string.driving_rule), color = Tokens.Night.textSecondary, textAlign = TextAlign.Center)
                if (s is Recording.Failed) {
                    Spacer(Modifier.height(Tokens.Space.l.dp))
                    Text(stringResource(R.string.error_generic, s.message), color = Tokens.Night.textSecondary, textAlign = TextAlign.Center)
                }
            }
        }
        problem?.let { message ->
            Spacer(Modifier.height(Tokens.Space.l.dp))
            Text(stringResource(message), color = Tokens.Night.textSecondary, textAlign = TextAlign.Center)
            TextButton(onClick = {
                context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
            }) { Text(stringResource(R.string.open_settings)) }
        }
    }
}

@Composable
fun BigButton(label: String, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().height((Tokens.Size.buttonHeight * 1.4f).dp),
        shape = RoundedCornerShape(Tokens.Radius.button.dp),
    ) { Text(label, style = MaterialTheme.typography.titleLarge) }
}
