package com.rimasbac.roadprint.recording

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** What the recording service is doing, for the Record screen. The service is the only writer. */
sealed interface Recording {
    data object Idle : Recording
    data object Starting : Recording
    /** `lastFixMs`: when the last fix the core kept arrived (iOS shows "Waiting for GPS" after 15 s without one). */
    data class Active(val startedAtMs: Long, val lastFixMs: Long? = null) : Recording
    data object Ending : Recording
    data class Ended(val tripId: String) : Recording
    data class Failed(val message: String) : Recording
}

object RecordingState {
    private val state = MutableStateFlow<Recording>(Recording.Idle)
    val flow: StateFlow<Recording> = state
    internal fun set(value: Recording) {
        state.value = value
    }
    /** The Record screen has shown the ended trip or the error. */
    fun acknowledge() {
        if (state.value is Recording.Ended || state.value is Recording.Failed) state.value = Recording.Idle
    }
}
