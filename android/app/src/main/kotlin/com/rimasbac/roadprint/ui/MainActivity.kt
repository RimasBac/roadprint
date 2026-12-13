package com.rimasbac.roadprint.ui

import androidx.compose.foundation.layout.Arrangement
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.flowWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.rimasbac.roadprint.BuildConfig
import com.rimasbac.roadprint.R
import com.rimasbac.roadprint.core.CoreRepo
import com.rimasbac.roadprint.design.LocalPalette
import com.rimasbac.roadprint.design.TokenText
import com.rimasbac.roadprint.design.Tokens
import com.rimasbac.roadprint.recording.Recording
import com.rimasbac.roadprint.recording.RecordingService
import com.rimasbac.roadprint.recording.RecordingState
import com.rimasbac.roadprint.recording.sessionChanges
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** iOS AppRoute. */
sealed interface Route {
    data object AllTrips : Route
    data class Trip(val id: String) : Route
    data object Credits : Route
}

class MainActivity : ComponentActivity() {
    private enum class Tab { Drive, Map, You }

    /** Debug only (CI smoke test): `--ez rp.importSample true`, `--ez rp.previewSample true`, `--ez rp.pro true`, `--ez rp.fakeStore true`, `--ez rp.importSampleTrips true`,
     *  `--es rp.tab drive|map|you|alltrips`. */
    private val debugOpen = mutableStateOf<String?>(null)
    private val debugTab = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleDebug(intent)
        Format.dateAtTime = getString(R.string.date_at_time)
        setContent {
            RoadPrintTheme {
                val p = LocalPalette.current
                var firstLaunchDone by remember { mutableStateOf(CoreRepo.didCompleteFirstLaunch) }
                Box(Modifier.fillMaxSize().background(p.background).safeDrawingPadding()) {
                    if (!firstLaunchDone) {
                        FirstLaunchScreen { CoreRepo.didCompleteFirstLaunch = true; firstLaunchDone = true }
                    } else {
                        Shell()
                    }
                }
            }
        }
        resumeRecordingIfNeeded()
    }

    @androidx.compose.runtime.Composable
    private fun Shell() {
        val p = LocalPalette.current
        var ready by remember { mutableStateOf(CoreRepo.ready.isCompleted) }
        var showLoading by remember { mutableStateOf(false) }
        var storageError by remember { mutableStateOf<String?>(null) }
        LaunchedEffect(Unit) {
            launch { delay(300); showLoading = true }
            runCatching { CoreRepo.ready.await() }.onFailure {
                android.util.Log.e("RoadPrint", "store failed to open", it)
                storageError = getString(R.string.storage_error_default)
            }
            ready = true
        }
        storageError?.let { StorageUnavailableScreen(it); return }
        if (!ready) {
            if (showLoading) Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Tokens.Space.s.dp, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally) {
                androidx.compose.material3.CircularProgressIndicator(color = p.textSecondary)
                TokenText(stringResource(R.string.loading_trips), Tokens.Type.body, p.textSecondary)
            }
            return
        }

        var tab by remember { mutableStateOf(Tab.Drive) }
        var summaryTrip by remember { mutableStateOf<String?>(null) }
        val stacks = remember { mapOf(Tab.Drive to mutableStateListOf<Route>(), Tab.Map to mutableStateListOf(), Tab.You to mutableStateListOf()) }
        val stack = stacks.getValue(tab)
        val sessions = remember { RecordingState.flow.sessionChanges().flowWithLifecycle(lifecycle) }
        val recording by sessions.collectAsState(initial = RecordingState.flow.value)
        val recovery by CoreRepo.recovery.collectAsState()

        val requestedTab by debugTab
        val requestedTrip by debugOpen
        LaunchedEffect(requestedTab) {
            if (requestedTab != null) summaryTrip = null
            when (requestedTab?.lowercase()) {
                "drive" -> { tab = Tab.Drive; stacks.getValue(Tab.Drive).clear() }
                "you" -> { tab = Tab.You; stacks.getValue(Tab.You).clear() }
                "map" -> { tab = Tab.Map; stacks.getValue(Tab.Map).clear() }
                "alltrips" -> { tab = Tab.Drive; stacks.getValue(Tab.Drive).apply { clear(); add(Route.AllTrips) } }
            }
        }
        LaunchedEffect(requestedTrip) { requestedTrip?.let { tab = Tab.Drive; stacks.getValue(Tab.Drive).apply { clear(); add(Route.Trip(it)) } } }
        LaunchedEffect(recording) {
            val r = recording
            if (r is Recording.Ended) { RecordingState.acknowledge(); summaryTrip = r.tripId }
        }
        fun openTrip(id: String) { tab = Tab.Drive; stacks.getValue(Tab.Drive).apply { clear(); add(Route.Trip(id)) } }

        BackHandler(enabled = stack.isNotEmpty()) { stack.removeAt(stack.lastIndex) }
        val hideTabs = recording is Recording.Active || recording == Recording.Ending

        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f)) {
                when (val top = stack.lastOrNull()) {
                    null -> when (tab) {
                        Tab.Drive -> DriveScreen(recording, lifecycle, onOpenTrip = { stack.add(Route.Trip(it)) },
                            onAllTrips = { stack.add(Route.AllTrips) })
                        Tab.Map -> MyMapScreen()
                        Tab.You -> YouScreen(onAllTrips = { stack.add(Route.AllTrips) }, onCredits = { stack.add(Route.Credits) }, onOpenTrip = ::openTrip)
                    }
                    Route.AllTrips -> AllTripsScreen(onOpenTrip = { stack.add(Route.Trip(it)) }, onBack = { stack.removeAt(stack.lastIndex) })
                    is Route.Trip -> TripDetailScreen(top.id, summary = false, onClose = { stack.removeAt(stack.lastIndex) },
                        onDeleted = { stack.removeAt(stack.lastIndex) })
                    Route.Credits -> CreditsScreen(onBack = { stack.removeAt(stack.lastIndex) })
                }
            }
            if (!hideTabs) {
                NavigationBar(containerColor = p.card) {
                    for (t in Tab.entries) {
                        NavigationBarItem(
                            selected = tab == t,
                            onClick = { if (tab == t) stacks.getValue(t).clear(); tab = t },
                            icon = {
                                com.rimasbac.roadprint.design.TabGlyph(when (t) {
                                    Tab.Drive -> com.rimasbac.roadprint.design.TabIcon.Drive
                                    Tab.Map -> com.rimasbac.roadprint.design.TabIcon.Map
                                    Tab.You -> com.rimasbac.roadprint.design.TabIcon.You
                                }, if (tab == t) p.accentText else p.textSecondary)
                            },
                            label = { Text(stringResource(when (t) { Tab.Drive -> R.string.tab_drive; Tab.Map -> R.string.tab_map; Tab.You -> R.string.tab_you })) },
                            colors = NavigationBarItemDefaults.colors(selectedTextColor = p.accentText, unselectedTextColor = p.textSecondary,
                                indicatorColor = p.land),
                        )
                    }
                }
            }
        }
        BackHandler(enabled = summaryTrip != null) { summaryTrip = null }
        summaryTrip?.let { id ->
            Box(Modifier.fillMaxSize().background(p.background)) {
                TripDetailScreen(id, summary = true, onClose = { summaryTrip = null }, onDeleted = { summaryTrip = null })
            }
        }
        recovery?.let { RecoverySheet(it, onOpenTrip = ::openTrip) }
    }

    override fun onResume() {
        super.onResume()
        AppLifecycle.resumed()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleDebug(intent)
    }

    /**
     * A trip still recording after the app was closed: restart the service from here (the app is visible, so
     * while-in-use location applies), as iOS resumes capture at launch. The recovery sheet decides the rest.
     */
    private fun resumeRecordingIfNeeded() {
        lifecycleScope.launch {
            val opened = runCatching { CoreRepo.ready.await() }.getOrNull() ?: return@launch
            if (opened.recording && hasFineLocation(this@MainActivity) && RecordingState.flow.value == Recording.Idle) {
                RecordingService.send(this@MainActivity, RecordingService.ACTION_RESUME)
            }
        }
    }

    override fun onStop() {
        super.onStop()
        // iOS flushes the store when the app goes to the background.
        lifecycleScope.launch { runCatching { CoreRepo.flush() } }
    }

    private fun handleDebug(intent: Intent?) {
        if (!BuildConfig.DEBUG || intent == null) return
        if (intent.getBooleanExtra("rp.fakeStore", false)) com.rimasbac.roadprint.pro.Pro.useFakeStore()
        if (intent.hasExtra("rp.pro")) com.rimasbac.roadprint.pro.Pro.setDebug(intent.getBooleanExtra("rp.pro", false))
        if (intent.hasExtra("rp.mapParts")) MapDebug.parts = intent.getIntExtra("rp.mapParts", 0xFF)
        intent.getStringExtra("rp.tab")?.let { debugTab.value = it }
        if (intent.getBooleanExtra("rp.importSample", false) && Samples.available(this)) {
            CoreRepo.didCompleteFirstLaunch = true
            lifecycleScope.launch { runCatching { Samples.add(this@MainActivity) }.getOrNull()?.let { debugOpen.value = it } }
        }
        if (intent.getBooleanExtra("rp.importSampleTrips", false) && Samples.setAvailable(this)) {
            CoreRepo.didCompleteFirstLaunch = true
            lifecycleScope.launch { runCatching { Samples.addSet(this@MainActivity) } }
        }
        if (intent.getBooleanExtra("rp.previewSample", false) && Samples.available(this)) {
            lifecycleScope.launch { Samples.preview(this@MainActivity) }
        }
    }
}
