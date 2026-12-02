package com.rimasbac.roadprint.share

import com.rimasbac.roadprint.core.Road
import com.rimasbac.roadprint.core.contract.Contract
import com.rimasbac.roadprint.core.contract.MainRoad
import com.rimasbac.roadprint.core.contract.RoadNetwork
import com.rimasbac.roadprint.core.contract.ShareCardDisplay
import com.rimasbac.roadprint.core.roadOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The pure mappings from the typed core results (core/contract) to what the card renderers use. */
class TypedCardValuesTest {
    private fun card(name: String): ShareCardDisplay {
        val text = javaClass.classLoader!!.getResourceAsStream("fixtures/$name.json")!!.use { String(it.readBytes()) }
        return Contract.json.decodeFromString(ShareCardDisplay.serializer(), text)
    }

    @Test
    fun videoPlanFollowsTheCoreFrames() {
        val card = card("shareCard.nightHighway")
        val video = checkNotNull(card.video)
        val plan = checkNotNull(CardVideo.plan(card)) { "no plan for a card with video" }
        assertEquals(video.fps, plan.fps)
        assertEquals(video.frames.size, plan.frames.size)
        video.frames.zip(plan.frames).forEach { (core, frame) ->
            assertEquals(core.progress.toFloat(), frame.motion.progress)
            assertEquals(core.summit.toFloat(), frame.motion.summit)
            assertEquals(core.end.toFloat(), frame.motion.end)
            assertEquals(core.repeatsPrevious, frame.repeatsPrevious)
        }
        assertEquals(video.frames.size.toFloat() / video.fps, plan.duration)
    }

    @Test
    fun aCardWithoutVideoHasNoPlan() {
        assertNull(CardVideo.plan(card("shareCard.print")))
    }

    @Test
    fun roadUsesTheNameOrFallsBackToTheRef() {
        val i80 = MainRoad(RoadNetwork.US_INTERSTATE, "80", "US")
        assertEquals(Road("usInterstate", "80", "I-80"), roadOf(i80, "I-80"))
        assertEquals(Road("usInterstate", "80", "80"), roadOf(i80, ""))
        assertEquals(Road("usInterstate", "80", "80"), roadOf(i80, null))
        assertNull(roadOf(null, "I-80"))
        val fixture = card("shareCard.nightHighway")
        assertEquals(Road("usInterstate", "80", "I-80"), roadOf(fixture.mainRoad, fixture.mainRoadName))
    }
}
