package com.rimasbac.roadprint.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.rimasbac.roadprint.R
import com.rimasbac.roadprint.design.LocalPalette
import com.rimasbac.roadprint.design.TokenText
import com.rimasbac.roadprint.design.Tokens
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Bumped each time the app returns to the foreground, so screens re-read things the system may have changed
 *  meanwhile, such as location permission (iOS reads them on scenePhase active / onAppear). */
object AppLifecycle {
    private val state = MutableStateFlow(0)
    val resumes: StateFlow<Int> = state
    fun resumed() { state.value++ }
}

/** iOS StorageUnavailableView: the core couldn't open its store, so recording is off. */
@Composable
fun StorageUnavailableScreen(message: String) {
    val p = LocalPalette.current
    Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(Tokens.Space.l.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally) {
        TokenText("\u26A0", Tokens.Type.screenTitle, p.textSecondary)
        TokenText(stringResource(R.string.storage_unavailable), Tokens.Type.screenTitle)
        TokenText(stringResource(R.string.storage_unavailable_message), Tokens.Type.body, p.textSecondary)
        TokenText(message, Tokens.Type.statLabel, p.textSecondary)
    }
}
