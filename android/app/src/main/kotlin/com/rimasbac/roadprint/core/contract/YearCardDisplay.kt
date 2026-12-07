package com.rimasbac.roadprint.core.contract

import kotlinx.serialization.Serializable

// RoadPrintCore Trip/YearCardDisplay.swift. Operation result: `yearCard` → YearCardDisplay.

@Serializable
data class YearCardDisplay(
    /** The card's year; 0 when "this season" was asked for outside Dec–Jan. */
    val year: Int,
    /** The season is open for `year` and it has at least 3 trips: show the banner and the row. */
    val offered: Boolean,
    val unit: DistanceUnit,
    /** The year's total in the display unit. */
    val distance: Double,
    val tripCount: Int,
    val placeCount: Int? = null,
    val placeNoun: String? = null,
    /** The year's first trip, epoch ms (the card shows its month and year). */
    val since: Long? = null,
    val topRoad: MyMapDisplay.TopRoadRow? = null,
    val highestPoint: HighestPoint? = null,
    val defaultShowMap: Boolean,
    val mapHeight: Double,
    val heat: HeatScene? = null,
    val labels: List<MyMapCardDisplay.Label>,
) {
    @Serializable
    data class HighestPoint(
        val altitudeMeters: Double,
        val name: String? = null,
    )

    companion object {
        const val MINIMUM_TRIPS = 3
    }
}
