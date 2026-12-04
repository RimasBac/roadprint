package com.rimasbac.roadprint.ui

import android.content.Context
import com.rimasbac.roadprint.core.CoreRepo

/** The debug sample trip (I-80, Salt Lake City → Sacramento), present only in debug builds from CI. */
object Samples {
    private const val NAME = "i80-slc-sac.gpx"

    fun available(context: Context): Boolean = runCatching { context.assets.list("")?.contains(NAME) == true }.getOrDefault(false)

    /** Imports it through the core's importer; returns the trip ID (null if it was already here). */
    suspend fun add(context: Context): String? =
        CoreRepo.importFile(context.assets.open(NAME).use { it.readBytes() }, NAME)

    /** The 22 made-up trips on real US routes (Tools/fixtures/make-sample-trips.py), when CI added them. */
    private const val SET = "sample-trips.gpx"

    fun setAvailable(context: Context): Boolean = runCatching { context.assets.list("")?.contains(SET) == true }.getOrDefault(false)

    /** Imports the whole set as Import trips would (preview, then apply); returns how many were added. */
    suspend fun addSet(context: Context): Int {
        CoreRepo.importPreview(context.assets.open(SET).use { it.readBytes() }, SET)
        return CoreRepo.applyImport()
    }

    /** Opens the import preview for it, as if picked in Import trips. */
    suspend fun preview(context: Context) = YourData.preview(context.assets.open(NAME).use { it.readBytes() }, NAME)
}
