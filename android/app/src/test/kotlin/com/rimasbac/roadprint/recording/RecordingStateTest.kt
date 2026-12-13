package com.rimasbac.roadprint.recording

import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class RecordingStateTest {
    @Test fun fixesDoNotRestartNavigationAndSessionChangesStillArrive() = runBlocking {
        val active = Recording.Active(1000)
        val resumed = Recording.Active(5000, lastFixMs = 9000)
        val events = listOf(
            Recording.Idle, Recording.Starting, active,
            active.copy(lastFixMs = 2000), active.copy(lastFixMs = 3000),
            Recording.Ending, Recording.Ended("trip"), Recording.Idle,
            resumed, resumed.copy(lastFixMs = 10000), Recording.Failed("denied"),
        )
        assertEquals(
            listOf(Recording.Idle, Recording.Starting, active, Recording.Ending, Recording.Ended("trip"),
                Recording.Idle, resumed, Recording.Failed("denied")),
            events.asFlow().sessionChanges().toList(),
        )
    }
}
