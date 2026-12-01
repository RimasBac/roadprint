package com.rimasbac.roadprint.core.contract

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// RoadPrintCore Cards/ShareCardDisplay.swift, Cards/CardVideo.swift, Cards/CardGeometry.swift (CardPoint) and
// Trip/TripShareSummary.swift (ShareDay). Operation result: `shareCard` → ShareCardDisplay.

@Serializable
enum class ShareCardStyleID {
    @SerialName("nightHighway") NIGHT_HIGHWAY,
    @SerialName("roadAtlas") ROAD_ATLAS,
    @SerialName("print") PRINT,
    @SerialName("terrain") TERRAIN,
}

@Serializable
data class CardPoint(
    val x: Double,
    val y: Double,
)

@Serializable
data class ShareDay(
    val year: Int,
    val month: Int,
    val day: Int,
)

/** x is the share of the distance, y the share of the height (0 at the bottom). */
@Serializable
data class ShareCardElevationShape(
    val series: List<List<CardPoint>>,
    val summit: CardPoint,
)

@Serializable
data class CardVideoFrame(
    val progress: Double,
    val summit: Double,
    val end: Double,
    val repeatsPrevious: Boolean,
)

@Serializable
data class CardVideoPlan(
    val fps: Int,
    val frames: List<CardVideoFrame>,
)

@Serializable
data class ShareCardDisplay(
    val style: ShareCardStyleID,
    val unit: DistanceUnit,
    val distance: Double,
    val movingSeconds: Double,
    val title: String,
    val day: ShareDay,
    val placeCount: Int? = null,
    val placeNoun: String? = null,
    val chips: List<Chip>,
    val stats: List<Stat>,
    val crossedCodes: List<String>,
    val startLabel: String? = null,
    val endLabel: String? = null,
    val summitAltitude: Double? = null,
    val altitudeUnit: ProfileUnit,
    val mainRoad: MainRoad? = null,
    val mainRoadName: String? = null,
    val summitName: String? = null,
    val shift: Double,
    val mapTop: Double,
    val mapHeight: Double,
    val scene: MapScene? = null,
    val elevation: ShareCardElevationShape? = null,
    val printTitle: List<String>,
    val routeHasAltitude: Boolean,
    val video: CardVideoPlan? = null,
) {
    @Serializable
    enum class Chip {
        @SerialName("duration") DURATION,
        @SerialName("places") PLACES,
        @SerialName("altitude") ALTITUDE,
    }

    @Serializable
    enum class Stat {
        @SerialName("distance") DISTANCE,
        @SerialName("hours") HOURS,
        @SerialName("places") PLACES,
        @SerialName("summit") SUMMIT,
    }
}
