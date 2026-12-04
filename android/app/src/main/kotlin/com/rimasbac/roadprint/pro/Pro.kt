package com.rimasbac.roadprint.pro

import android.app.Activity
import android.content.Context
import com.rimasbac.roadprint.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** One thing the driver can buy (iOS PurchaseOffer). Prices come from Google Play as localized text, never hard-coded. */
data class PurchaseOffer(val id: String, val period: Period, val price: String, val hasFreeTrial: Boolean) {
    enum class Period { YEARLY, MONTHLY }
}

/**
 * Everything the app knows about purchases (iOS PurchaseService). Feature code talks to [Pro], never to RevenueCat
 * or Play Billing (AGENTS.md §7.4).
 */
interface PurchaseService {
    suspend fun isPro(): Boolean
    /** Calls back whenever the entitlement may have changed (renewal, expiry, a purchase on another device). */
    fun listen(onChange: (Boolean) -> Unit) {}
    suspend fun offers(): List<PurchaseOffer>
    /** The new entitlement, or null when the driver cancelled. */
    suspend fun purchase(activity: Activity, offer: PurchaseOffer): Boolean?
    suspend fun restore(): Boolean
}

/** No store (no RevenueCat key in this build): everyone is free and nothing can be bought (iOS OfflinePurchaseService). */
object OfflinePurchaseService : PurchaseService {
    override suspend fun isPro() = false
    override suspend fun offers() = emptyList<PurchaseOffer>()
    override suspend fun purchase(activity: Activity, offer: PurchaseOffer): Boolean? = false
    override suspend fun restore() = false
}

/**
 * Debug builds only (`--ez rp.fakeStore true`, iOS `-RPFakeStore YES`): the two offers at their test prices, and a
 * purchase that makes the driver Pro until the app is closed.
 */
class FakePurchaseService : PurchaseService {
    private var bought = false
    override suspend fun isPro() = false
    override suspend fun offers() = listOf(
        PurchaseOffer("\$rc_annual", PurchaseOffer.Period.YEARLY, "\$39.99", hasFreeTrial = true),
        PurchaseOffer("\$rc_monthly", PurchaseOffer.Period.MONTHLY, "\$4.99", hasFreeTrial = true),
    )
    override suspend fun purchase(activity: Activity, offer: PurchaseOffer): Boolean? { bought = true; return true }
    override suspend fun restore() = bought
}

/**
 * Closed-test builds ([BuildConfig.TESTER_PRO], iOS TesterProPurchaseService, ROA-124): Pro without the paywall until
 * [until], so testers never pay. Nothing is bought or restored through the store while it lasts. After [until] the
 * real store decides again, so a tester build that reached production by mistake stops giving Pro away.
 */
class TesterProPurchaseService(
    private val store: PurchaseService,
    private val until: Long,
    private val now: () -> Long = System::currentTimeMillis,
) : PurchaseService {
    private val active: Boolean get() = now() < until
    override suspend fun isPro() = active || store.isPro()
    override fun listen(onChange: (Boolean) -> Unit) = store.listen { onChange(active || it) }
    override suspend fun offers() = store.offers()
    override suspend fun purchase(activity: Activity, offer: PurchaseOffer): Boolean? =
        if (active) true else store.purchase(activity, offer)
    override suspend fun restore() = active || store.restore()
}

/**
 * The driver's entitlement and the offers (iOS ProStore), observed by the screens. [start] picks the service once,
 * from the Application: RevenueCat when this build has a key, else the offline one, wrapped for tester Pro in
 * closed-test builds.
 */
object Pro {
    /** The RevenueCat entitlement shared with iOS (docs/pro.md). Feature code never checks products. */
    const val ENTITLEMENT = "pro"
    const val PRIVACY_URL = "https://rimasbac.github.io/roadprint/privacy.html"
    /** Google Play's Terms of Service, until the board writes RoadPrint's own terms (iOS links Apple's standard EULA). */
    const val TERMS_URL = "https://play.google.com/about/play-terms/"

    /** Google Play's subscription page for this app (iOS manageSubscriptionsURL). */
    val manageSubscriptionsUrl: String
        get() = "https://play.google.com/store/account/subscriptions?package=${BuildConfig.APPLICATION_ID}"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var service: PurchaseService = OfflinePurchaseService
    /** Debug only: `rp.pro` fixes the entitlement for screenshots and smoke tests. */
    private var debugForced = false

    private val state = MutableStateFlow(false)
    val isPro: StateFlow<Boolean> = state
    private val offerState = MutableStateFlow<List<PurchaseOffer>>(emptyList())
    val offers: StateFlow<List<PurchaseOffer>> = offerState
    private val failedState = MutableStateFlow(false)
    val offersFailed: StateFlow<Boolean> = failedState
    private val workingState = MutableStateFlow(false)
    val isWorking: StateFlow<Boolean> = workingState
    private val errorState = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = errorState

    /** Once, from the Application. */
    fun start(context: Context) {
        val key = BuildConfig.REVENUECAT_ANDROID_KEY
        val store = if (key.isBlank()) OfflinePurchaseService else RevenueCatPurchaseService(context.applicationContext, key)
        use(if (BuildConfig.TESTER_PRO) TesterProPurchaseService(store, BuildConfig.TESTER_PRO_UNTIL) else store)
    }

    private fun use(next: PurchaseService) {
        service = next
        offerState.value = emptyList()
        next.listen { if (!debugForced) state.value = it }
        scope.launch {
            val pro = runCatching { next.isPro() }.getOrDefault(false)
            if (!debugForced) state.value = pro
        }
    }

    suspend fun loadOffers() {
        failedState.value = false
        try {
            val loaded = service.offers()
            offerState.value = loaded
            failedState.value = loaded.isEmpty()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failedState.value = true
        }
    }

    /** True when the purchase made the driver Pro. */
    suspend fun purchase(activity: Activity, offer: PurchaseOffer): Boolean {
        workingState.value = true
        errorState.value = null
        try {
            service.purchase(activity, offer)?.let { state.value = it }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            errorState.value = e.message
        } finally {
            workingState.value = false
        }
        return state.value
    }

    /** True when the restore found Pro. [nothingToRestore] is shown when it didn't. */
    suspend fun restore(nothingToRestore: String): Boolean {
        workingState.value = true
        errorState.value = null
        try {
            state.value = service.restore()
            if (!state.value) errorState.value = nothingToRestore
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            errorState.value = e.message
        } finally {
            workingState.value = false
        }
        return state.value
    }

    fun clearError() { errorState.value = null }

    /** Debug only (CI smoke test `--ez rp.pro true`). */
    fun setDebug(pro: Boolean) {
        if (!BuildConfig.DEBUG) return
        debugForced = true
        state.value = pro
    }

    /** Debug only (`--ez rp.fakeStore true`): the test offers in place of the store. */
    fun useFakeStore() {
        if (BuildConfig.DEBUG) use(FakePurchaseService())
    }
}
