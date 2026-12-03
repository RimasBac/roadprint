package com.rimasbac.roadprint.pro

import android.app.Activity
import android.content.Context
import com.revenuecat.purchases.CustomerInfo
import com.revenuecat.purchases.LogLevel
import com.revenuecat.purchases.Package
import com.revenuecat.purchases.PackageType
import com.revenuecat.purchases.PurchaseParams
import com.revenuecat.purchases.Purchases
import com.revenuecat.purchases.PurchasesConfiguration
import com.revenuecat.purchases.PurchasesTransactionException
import com.revenuecat.purchases.awaitCustomerInfo
import com.revenuecat.purchases.awaitOfferings
import com.revenuecat.purchases.awaitPurchase
import com.revenuecat.purchases.awaitRestore
import com.revenuecat.purchases.interfaces.UpdatedCustomerInfoListener
import java.util.concurrent.ConcurrentHashMap

/**
 * RevenueCat over Google Play Billing (iOS RevenueCatPurchaseService), used anonymously: no account and no user id
 * of ours (plan §6, §8). The current offering's annual and monthly packages are the two plans.
 */
class RevenueCatPurchaseService(context: Context, apiKey: String) : PurchaseService {
    private val packages = ConcurrentHashMap<String, Package>()

    init {
        Purchases.logLevel = LogLevel.WARN
        Purchases.configure(PurchasesConfiguration.Builder(context, apiKey).build())
    }

    private fun entitled(info: CustomerInfo) = info.entitlements[Pro.ENTITLEMENT]?.isActive == true

    override suspend fun isPro(): Boolean = entitled(Purchases.sharedInstance.awaitCustomerInfo())

    override fun listen(onChange: (Boolean) -> Unit) {
        Purchases.sharedInstance.updatedCustomerInfoListener = UpdatedCustomerInfoListener { onChange(entitled(it)) }
    }

    override suspend fun offers(): List<PurchaseOffer> {
        val current = Purchases.sharedInstance.awaitOfferings().current ?: return emptyList()
        packages.clear()
        return current.availablePackages.mapNotNull { pkg ->
            val period = when (pkg.packageType) {
                PackageType.ANNUAL -> PurchaseOffer.Period.YEARLY
                PackageType.MONTHLY -> PurchaseOffer.Period.MONTHLY
                else -> return@mapNotNull null
            }
            packages[pkg.identifier] = pkg
            // Play only offers the free trial to drivers who are eligible (new to this subscription), so the
            // default option has a free phase exactly when the trial applies.
            val trial = pkg.product.defaultOption?.freePhase != null
            PurchaseOffer(pkg.identifier, period, pkg.product.price.formatted, trial)
        }
    }

    override suspend fun purchase(activity: Activity, offer: PurchaseOffer): Boolean? {
        val pkg = packages[offer.id] ?: return null
        return try {
            entitled(Purchases.sharedInstance.awaitPurchase(PurchaseParams.Builder(activity, pkg).build()).customerInfo)
        } catch (e: PurchasesTransactionException) {
            if (e.userCancelled) null else throw e
        }
    }

    override suspend fun restore(): Boolean = entitled(Purchases.sharedInstance.awaitRestore())
}
