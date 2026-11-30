package com.rimasbac.roadprint

import android.app.Application
import com.rimasbac.roadprint.core.CoreRepo

class RoadPrintApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        // Opens the shared core in the background; every CoreRepo call waits for it.
        CoreRepo.open(this)
    }
}
