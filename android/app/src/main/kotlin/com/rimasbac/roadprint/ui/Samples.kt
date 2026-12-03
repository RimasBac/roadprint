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

    /** Opens the import preview for it, as if picked in Import trips. */
    suspend fun preview(context: Context) = YourData.preview(context.assets.open(NAME).use { it.readBytes() }, NAME)
}
