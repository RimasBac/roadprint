package com.rimasbac.roadprint.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.rimasbac.roadprint.BuildConfig
import com.rimasbac.roadprint.R
import com.rimasbac.roadprint.core.CoreRepo
import com.rimasbac.roadprint.design.Tokens
import com.rimasbac.roadprint.recording.Recording
import com.rimasbac.roadprint.recording.RecordingService
import com.rimasbac.roadprint.recording.RecordingState
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private enum class Tab { Record, Trips, You }

    /** Debug only (CI smoke test): `--ez rp.importSample true` opens the sample trip, `--es rp.tab trips`. */
    private val debugOpen = mutableStateOf<String?>(null)
    private val debugTab = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleDebug(intent)
        setContent {
            RoadPrintTheme {
                var tab by rememberSaveable { mutableStateOf(Tab.Record) }
                var openTrip by rememberSaveable { mutableStateOf<String?>(null) }
                var refresh by rememberSaveable { mutableIntStateOf(0) }
                val requestedTab by debugTab
                val requestedTrip by debugOpen
                LaunchedEffect(requestedTab) { requestedTab?.let { t -> tab = Tab.entries.first { it.name.equals(t, true) }; openTrip = null } }
                LaunchedEffect(requestedTrip) { requestedTrip?.let { openTrip = it; refresh++ } }

                BackHandler(enabled = openTrip != null) { openTrip = null }
                Scaffold(
                    containerColor = Tokens.Night.background,
                    bottomBar = {
                        if (openTrip == null) NavigationBar(containerColor = Tokens.Night.card) {
                            for (t in Tab.entries) {
                                NavigationBarItem(
                                    selected = tab == t,
                                    onClick = { tab = t; if (t == Tab.Trips) refresh++ },
                                    icon = {},
                                    label = { Text(stringResource(when (t) { Tab.Record -> R.string.tab_record; Tab.Trips -> R.string.tab_trips; Tab.You -> R.string.tab_you })) },
                                )
                            }
                        }
                    },
                ) { padding ->
                    Box(Modifier.fillMaxSize().background(Tokens.Night.background).padding(padding).safeDrawingPadding()) {
                        val trip = openTrip
                        when {
                            trip != null -> TripDetailScreen(trip, onBack = { openTrip = null }, onDeleted = { openTrip = null; refresh++ })
                            tab == Tab.Record -> RecordScreen(onTripEnded = { openTrip = it; refresh++ })
                            tab == Tab.Trips -> TripsScreen(refresh, onOpen = { openTrip = it })
                            else -> YouScreen(onSampleAdded = { openTrip = it; refresh++ })
                        }
                    }
                }
            }
        }
        resumeRecordingIfNeeded()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleDebug(intent)
    }

    /**
     * A trip still recording after the app was closed: restart the service from here (the app is visible,
     * so while-in-use location applies). The core already ended a trip that stopped long ago.
     */
    private fun resumeRecordingIfNeeded() {
        lifecycleScope.launch {
            val opened = runCatching { CoreRepo.ready.await() }.getOrNull() ?: return@launch
            opened.autoEnded?.let { Toast.makeText(this@MainActivity, R.string.auto_ended, Toast.LENGTH_LONG).show() }
            val fine = ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
            if (opened.recording && fine && RecordingState.flow.value == Recording.Idle) {
                RecordingService.send(this@MainActivity, RecordingService.ACTION_RESUME)
            }
        }
    }

    private fun handleDebug(intent: Intent?) {
        if (!BuildConfig.DEBUG || intent == null) return
        intent.getStringExtra("rp.tab")?.let { debugTab.value = it }
        if (intent.getBooleanExtra("rp.importSample", false) && Samples.available(this)) {
            lifecycleScope.launch { runCatching { Samples.add(this@MainActivity) }.getOrNull()?.let { debugOpen.value = it } }
        }
    }
}
