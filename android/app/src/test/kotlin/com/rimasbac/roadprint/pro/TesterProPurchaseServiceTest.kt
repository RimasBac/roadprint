package com.rimasbac.roadprint.pro

import android.app.Activity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Closed-test builds: Pro without the store until the build's end date, then the store decides again. */
class TesterProPurchaseServiceTest {
    private class Store(var pro: Boolean) : PurchaseService {
        var listener: ((Boolean) -> Unit)? = null
        var restores = 0
        override suspend fun isPro() = pro
        override fun listen(onChange: (Boolean) -> Unit) { listener = onChange }
        override suspend fun offers() = listOf(PurchaseOffer("\$rc_monthly", PurchaseOffer.Period.MONTHLY, "\$4.99", true))
        override suspend fun purchase(activity: Activity, offer: PurchaseOffer): Boolean? = error("no store purchases in tests")
        override suspend fun restore(): Boolean { restores++; return pro }
    }

    private var clock = 1_000L
    private fun tester(store: Store) = TesterProPurchaseService(store, until = 2_000L, now = { clock })

    @Test
    fun proWithoutTheStoreBeforeTheEndDate() = runBlocking {
        val store = Store(pro = false)
        val service = tester(store)
        assertTrue(service.isPro())
        assertTrue(service.restore())
        assertEquals(0, store.restores)
        var seen: Boolean? = null
        service.listen { seen = it }
        store.listener!!(false)
        assertEquals(true, seen)
        assertEquals(1, service.offers().size)
    }

    @Test
    fun theStoreDecidesAfterTheEndDate() = runBlocking {
        val store = Store(pro = false)
        val service = tester(store)
        clock = 2_000L
        assertFalse(service.isPro())
        assertFalse(service.restore())
        assertEquals(1, store.restores)
        var seen: Boolean? = null
        service.listen { seen = it }
        store.listener!!(false)
        assertEquals(false, seen)
        store.pro = true
        assertTrue(service.isPro())
    }
}
