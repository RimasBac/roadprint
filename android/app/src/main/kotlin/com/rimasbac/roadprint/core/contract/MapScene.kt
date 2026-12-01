package com.rimasbac.roadprint.core.contract

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// RoadPrintCore Projection/MapScene.swift, ViewportFit.swift (PlanePoint) and MapProjection.swift (MapProjectionKind).

/** View points, y down. */
@Serializable
data class PlanePoint(
    val x: Double,
    val y: Double,
)

@Serializable
data class MapRect(
    val x: Double,
    val y: Double,
    val width: Double,
    val height: Double,
)

@Serializable
data class MapLabel(
    val text: String,
    val placeCode: String? = null,
    val bounds: MapRect,
)

/** An empty enum payload: Swift writes a case without associated values as `{"albersUSA": {}}`. */
@Serializable
data object NoValues

/**
 * Swift `MapProjectionKind`, an enum with associated values, which Codable writes as `{"<case>": {<values>}}`.
 * Exactly one property is set.
 */
@Serializable
data class MapProjectionKind(
    val localLAEA: LocalLAEA? = null,
    val albersUSA: NoValues? = null,
    val laeaEurope: NoValues? = null,
    val robinson: Robinson? = null,
) {
    @Serializable
    data class LocalLAEA(
        val centerLat: Double,
        val centerLon: Double,
    )

    @Serializable
    data class Robinson(
        val centralMeridian: Double,
    )
}

@Serializable
data class MapScene(
    val width: Double,
    val height: Double,
    val projection: MapProjectionKind,
    val pointsPerMeter: Double,
    val routes: List<Route>,
    val outlines: List<Outline>,
    val regionLabels: List<MapLabel>,
    val startArea: Area? = null,
    val endArea: Area? = null,
    val summit: Summit? = null,
    val drawOrder: List<Layer>,
    val accessibilitySummary: AccessibilitySummary,
) {
    @Serializable
    enum class Layer {
        @SerialName("landFill") LAND_FILL,
        @SerialName("regionBorders") REGION_BORDERS,
        @SerialName("countryBorders") COUNTRY_BORDERS,
        @SerialName("routeGlow") ROUTE_GLOW,
        @SerialName("route") ROUTE,
        @SerialName("areaCircles") AREA_CIRCLES,
        @SerialName("summit") SUMMIT,
        @SerialName("labels") LABELS,
    }

    @Serializable
    data class Route(
        val kind: Kind,
        val points: List<PlanePoint>,
    ) {
        @Serializable
        enum class Kind {
            @SerialName("recorded") RECORDED,
            @SerialName("gap") GAP,
        }
    }

    @Serializable
    data class Outline(
        val kind: Kind,
        val place: PlaceRef,
        /** Closed rings, even-odd fill. */
        val rings: List<List<PlanePoint>>,
    ) {
        @Serializable
        enum class Kind {
            @SerialName("country") COUNTRY,
            @SerialName("region") REGION,
        }
    }

    @Serializable
    data class Area(
        val center: PlanePoint,
        val radius: Double,
        val label: MapLabel? = null,
    )

    @Serializable
    data class Summit(
        val position: PlanePoint,
        val altitudeMeters: Double,
        val labelBounds: MapRect? = null,
    )

    @Serializable
    data class AccessibilitySummary(
        val orderedRegionNames: List<String>,
        val countryCount: Int,
        val startName: String? = null,
        val endName: String? = null,
        val hasRecordingGap: Boolean,
    )
}
