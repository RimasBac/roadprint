package com.rimasbac.roadprint.core.contract

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// RoadPrintCore Trip/HeatMap.swift (HeatScene) and Trip/MyMapDisplay.swift. Operation results: `myMap` → MyMapDisplay,
// `myMapCard` → MyMapCardDisplay.

@Serializable
data class HeatScene(
    /** Outlines and labels; its own `routes` only place the labels. Draw `lines`. */
    val map: MapScene,
    /** Coldest first. */
    val lines: List<Line>,
    val maxCount: Int,
) {
    @Serializable
    data class Line(
        val points: List<PlanePoint>,
        val count: Int,
        val heat: Double,
    )
}

@Serializable
enum class HeatWorldArea {
    @SerialName("northAmerica") NORTH_AMERICA,
    @SerialName("southAmerica") SOUTH_AMERICA,
    @SerialName("europe") EUROPE,
    @SerialName("africa") AFRICA,
    @SerialName("asia") ASIA,
    @SerialName("oceania") OCEANIA,
}

@Serializable
data class HeatMapFilter(
    val area: HeatWorldArea? = null,
    val period: Period,
    val year: Int? = null,
    val placeCode: String? = null,
    val road: String? = null,
) {
    @Serializable
    enum class Period {
        @SerialName("last30Days") LAST_30_DAYS,
        @SerialName("allTime") ALL_TIME,
    }
}

@Serializable
data class MyMapDisplay(
    val state: State,
    val filter: HeatMapFilter,
    val subtitleKind: SubtitleKind,
    val subtitleParts: List<String>,
    val appendLast30: Boolean,
    /** Epoch milliseconds. */
    val since: Long? = null,
    val areas: List<HeatWorldArea>,
    val shownArea: HeatWorldArea? = null,
    val showYearChip: Boolean,
    val years: List<Int>,
    val places: List<Place>,
    val roads: List<String>,
    val isNarrowed: Boolean,
    val canShare: Boolean,
    val distance: Double,
    val placeCount: Int? = null,
    val placeNoun: String? = null,
    val tripCount: Int,
    val topRoads: List<TopRoadRow>,
    val aspect: Double,
    val heat: HeatScene? = null,
    val maxCount: Int,
    val legendMax: Int,
) {
    @Serializable
    enum class State {
        @SerialName("empty") EMPTY,
        @SerialName("outsideWindow") OUTSIDE_WINDOW,
        @SerialName("noMatch") NO_MATCH,
        @SerialName("map") MAP,
    }

    @Serializable
    enum class SubtitleKind {
        @SerialName("everyRoad") EVERY_ROAD,
        @SerialName("filters") FILTERS,
        @SerialName("last30") LAST_30,
        @SerialName("since") SINCE,
    }

    @Serializable
    data class Place(
        val code: String,
        val name: String,
    )

    @Serializable
    data class TopRoadRow(
        val road: MainRoad,
        val name: String,
        val trips: Int,
        val distance: Double,
    )
}

@Serializable
data class MyMapCardDisplay(
    val unit: DistanceUnit,
    val distance: Double,
    val tripCount: Int,
    val placeCount: Int? = null,
    val placeNoun: String? = null,
    val topRoad: MyMapDisplay.TopRoadRow? = null,
    val mapHeight: Double,
    val heat: HeatScene? = null,
    val labels: List<Label>,
) {
    @Serializable
    data class Label(
        val text: String,
        val bounds: MapRect,
        val opacity: Double,
    )
}
