package com.rimasbac.roadprint

import android.app.Application
import com.rimasbac.roadprint.core.CoreRepo
import com.rimasbac.roadprint.pro.Pro

class RoadPrintApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        // Opens the shared core in the background; every CoreRepo call waits for it.
        CoreRepo.open(this)
        // The entitlement and Google Play purchases (RevenueCat when this build has a key).
        Pro.start(this)
    }
}
