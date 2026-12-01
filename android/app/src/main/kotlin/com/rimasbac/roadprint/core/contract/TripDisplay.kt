package com.rimasbac.roadprint.core.contract

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// RoadPrintCore Trip/TripDisplay.swift and the small types it uses. Operation results: `list` → List<TripRowDisplay>,
// `detail` → TripDetailDisplay.

/** Model/Trip.swift `TripStatus`. */
@Serializable
enum class TripStatus {
    @SerialName("recording") RECORDING,
    @SerialName("completed") COMPLETED,
    @SerialName("partial") PARTIAL,
}

/** Model/UserProfile.swift `DistanceUnit`. */
@Serializable
enum class DistanceUnit {
    @SerialName("kilometers") KILOMETERS,
    @SerialName("miles") MILES,
}

/** Elevation/ElevationProfile.swift `ProfileUnit`. */
@Serializable
enum class ProfileUnit {
    @SerialName("mile") MILE,
    @SerialName("kilometer") KILOMETER,
    @SerialName("foot") FOOT,
    @SerialName("meter") METER,
}

/** Trip/TripSummaryInfo.swift `TripPlaceSummary`; only its `Noun` crosses the bridge. */
object TripPlaceSummary {
    @Serializable
    enum class Noun {
        @SerialName("states") STATES,
        @SerialName("provinces") PROVINCES,
        @SerialName("countries") COUNTRIES,
        @SerialName("regions") REGIONS,
    }
}

/** Trip/RoadIndex.swift `RoadNetwork`. */
@Serializable
enum class RoadNetwork {
    @SerialName("usInterstate") US_INTERSTATE,
    @SerialName("usHighway") US_HIGHWAY,
    @SerialName("canadaHighway") CANADA_HIGHWAY,
    @SerialName("eRoad") E_ROAD,
    @SerialName("ukMotorway") UK_MOTORWAY,
    @SerialName("ukARoad") UK_A_ROAD,
    @SerialName("australia") AUSTRALIA,
    @SerialName("generic") GENERIC,
}

/** Trip/RoadIndex.swift `MainRoad`. */
@Serializable
data class MainRoad(
    val network: RoadNetwork,
    val ref: String,
    val countryCode: String? = null,
)

/** Trip/PlaceIndex.swift `PlaceRef`. */
@Serializable
data class PlaceRef(
    val code: String,
    val name: String,
)

@Serializable
data class TripRowDisplay(
    val id: String,
    /** Epoch milliseconds. */
    val startedAt: Long,
    val status: TripStatus,
    val distance: Double,
    val unit: DistanceUnit,
    val places: List<String>,
    val distanceExact: Double,
    val movingSeconds: Double,
    val mainRoad: MainRoad? = null,
    val mainRoadName: String? = null,
    val placesLine: List<String>,
)

@Serializable
data class CareerDisplay(
    val total: Int,
    val added: Int,
    val remaining: Int,
    val goalReached: Boolean,
    val beforeFraction: Double,
    val afterFraction: Double,
)

@Serializable
data class ProfileDisplay(
    val series: List<List<Point>>,
    val summit: Point,
    val totalDistance: Double,
    val yMin: Double,
    val yMax: Double,
    val xTicks: List<Tick>,
    val yTicks: List<Tick>,
    val distanceUnit: ProfileUnit,
    val altitudeUnit: ProfileUnit,
) {
    @Serializable
    data class Point(
        val distance: Double,
        val altitude: Double,
    )

    @Serializable
    data class Tick(
        val value: Double,
        val unit: ProfileUnit,
        val isThousands: Boolean,
    )
}

@Serializable
data class TripDetailDisplay(
    val id: String,
    /** Epoch milliseconds. */
    val startedAt: Long,
    val endedAt: Long? = null,
    val status: TripStatus,
    val distance: Double,
    val unit: DistanceUnit,
    val movingSeconds: Double,
    val elapsedSeconds: Double,
    val gapCount: Int,
    val places: List<String>,
    val headerPlaces: List<String>,
    val placesNoun: TripPlaceSummary.Noun,
    val mainRoad: MainRoad? = null,
    val mainRoadName: String? = null,
    val summitAltitude: Double? = null,
    val altitudeUnit: ProfileUnit,
    val scene: MapScene? = null,
    val distanceExact: Double,
    val placesLine: List<String>,
    val hasMap: Boolean,
    val hasRouteLine: Boolean,
    val summitName: String? = null,
    val career: CareerDisplay,
    val profile: ProfileDisplay? = null,
)
