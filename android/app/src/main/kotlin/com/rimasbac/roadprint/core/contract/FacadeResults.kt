package com.rimasbac.roadprint.core.contract

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// The facade's own JSON dictionaries (android/core-android/Sources/AndroidCore): no Swift type stands behind
// these, so each is named after its operation.

/** `open` (AndroidCore.swift). */
@Serializable
data class OpenResponse(
    val recording: Boolean,
    /** The open trip needs the driver's decision (iOS recovery sheet). */
    val recovery: Recovery? = null,
) {
    @Serializable
    data class Recovery(
        val kind: Kind,
        /** Only with `forgotToEnd`. */
        val stopSeconds: Double? = null,
    ) {
        @Serializable
        enum class Kind {
            @SerialName("forgotToEnd") FORGOT_TO_END,
            @SerialName("interrupted") INTERRUPTED,
        }
    }
}

/** `recording` (`{}` when nothing is recording) and `start` (no `points`). */
@Serializable
data class RecordingResponse(
    val id: String? = null,
    val startedAtMs: Long? = null,
    val points: Int? = null,
)

/** `end`, `endAtStop`, `endAtLastPoint`: the ended trip. */
@Serializable
data class TripIdResponse(
    val id: String,
)

/** `overview`: the distance unrounded in the requested unit. */
@Serializable
data class OverviewResponse(
    val careerDistance: Double,
    val trips: Int,
    val movingSeconds: Double,
)

/** `importFile`. */
@Serializable
data class ImportFileResponse(
    val ids: List<String>,
    val alreadyHere: Int,
)

/** `exportNames`: the export file names, as iOS writes them. */
@Serializable
data class ExportNamesResponse(
    val json: String,
    val gpx: String,
)

/** `importPreview`. */
@Serializable
data class ImportPreviewResponse(
    val found: Int,
    val alreadyHere: Int,
    val importCount: Int,
    val noTimes: Int,
    val tooShort: Int,
    val recording: Int,
)

/** RoadPrintCore Cards/TerrainCard.swift `TerrainMode`. */
@Serializable
enum class TerrainMode {
    @SerialName("route") ROUTE,
    @SerialName("places") PLACES,
    @SerialName("flat") FLAT,
}

/** `terrainPlan` (TerrainCardFacade.swift): tile coordinates only, never the route (ADR 0006). */
@Serializable
data class TerrainPlanResponse(
    val mode: TerrainMode,
    val zoom: Int,
    /** `[z, x, y]` per tile. */
    val tiles: List<List<Int>>,
)

/** RoadPrintCore Cards/PrintCard.swift `PrintInk`. */
@Serializable
enum class PrintInk {
    @SerialName("light") LIGHT,
    @SerialName("dark") DARK,
}

/** RoadPrintCore Cards/PrintCard.swift `PrintPaint`. */
@Serializable
enum class PrintPaint {
    @SerialName("text") TEXT,
    @SerialName("muted") MUTED,
    @SerialName("accent") ACCENT,
    @SerialName("route") ROUTE,
    @SerialName("casing") CASING,
    @SerialName("gap") GAP,
    @SerialName("ink") INK,
}

/** RoadPrintCore Cards/CardGeometry.swift `CardTextAnchor`. */
@Serializable
enum class CardTextAnchor {
    @SerialName("start") START,
    @SerialName("middle") MIDDLE,
    @SerialName("end") END,
}

/** RoadPrintCore Cards/CardGeometry.swift `CardTextStyle`. */
@Serializable
data class CardTextStyle(
    val family: String,
    val weight: Int,
    val size: Double,
    val tracking: Double,
)

/**
 * RoadPrintCore `PrintShape` as PrintCardFacade.swift writes it: `type` names the case. Points are flattened
 * `[x0, y0, x1, y1, …]`, in export pixels.
 */
@Serializable
sealed interface PrintShape {
    @Serializable
    @SerialName("text")
    data class Text(
        val string: String,
        val style: CardTextStyle,
        val x: Double,
        val baseline: Double,
        val anchor: CardTextAnchor,
        val paint: PrintPaint,
        val opacity: Double,
    ) : PrintShape

    @Serializable
    @SerialName("stroke")
    data class Stroke(
        val runs: List<List<Double>>,
        val width: Double,
        val paint: PrintPaint,
        val opacity: Double,
        val dash: List<Double>? = null,
    ) : PrintShape

    @Serializable
    @SerialName("fillCircle")
    data class FillCircle(
        val x: Double,
        val y: Double,
        val radius: Double,
        val paint: PrintPaint,
        val opacity: Double,
    ) : PrintShape

    @Serializable
    @SerialName("strokeCircle")
    data class StrokeCircle(
        val x: Double,
        val y: Double,
        val radius: Double,
        val width: Double,
        val paint: PrintPaint,
        val opacity: Double,
        val dash: List<Double>? = null,
    ) : PrintShape

    @Serializable
    @SerialName("dot")
    data class Dot(
        val x: Double,
        val y: Double,
        val radius: Double,
        val fill: PrintPaint,
        val stroke: PrintPaint,
        val strokeWidth: Double,
        val strokeOpacity: Double,
    ) : PrintShape

    @Serializable
    @SerialName("arrow")
    data class Arrow(
        val points: List<Double>,
        val width: Double,
        val paint: PrintPaint,
    ) : PrintShape

    /** The road sign's box: the app draws the sign into it. */
    @Serializable
    @SerialName("sign")
    data class Sign(
        val minX: Double,
        val minY: Double,
        val maxX: Double,
        val maxY: Double,
    ) : PrintShape
}

/** `printLayout` (PrintCardFacade.swift): the Print card laid out by the core, in export pixels. */
@Serializable
data class PrintLayoutResponse(
    val ink: PrintInk,
    /** In draw order. */
    val art: List<PrintShape>,
    /** Route runs to blur under the art (flattened points); empty for dark ink. */
    val glow: List<List<Double>>,
    /** sRGB hex per paint role. */
    val colors: Map<PrintPaint, String>,
    val exportWidth: Double,
    val shadow: Shadow,
    val glowStyle: GlowStyle,
    val fillTopOpacity: Double,
    val fillBottomOpacity: Double,
    val elevationFill: ElevationFill? = null,
) {
    @Serializable
    data class Shadow(
        val color: String,
        val opacity: Double,
        val blur: Double,
        val offsetY: Double,
        val tightOpacity: Double,
        val tightBlur: Double,
        val tightOffsetY: Double,
        val tightSpread: Double,
    )

    @Serializable
    data class GlowStyle(
        val width: Double,
        val opacity: Double,
        val blur: Double,
    )

    /** RoadPrintCore `PrintArea`: closed areas under the elevation line, faded from `top` to `bottom`. */
    @Serializable
    data class ElevationFill(
        val runs: List<List<Double>>,
        val top: Double,
        val bottom: Double,
    )
}
