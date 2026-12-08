package com.rimasbac.roadprint.core

/**
 * The shared Swift core (android/core-android, libRoadPrintCoreJNI.so). JSON comes back as UTF-8 bytes.
 * Swift errors arrive as RuntimeException. Call only through [CoreRepo], which runs every call on one
 * thread in order and after `open`.
 */
internal object Core {
    init {
        System.loadLibrary("RoadPrintCoreJNI")
    }

    external fun open(dir: String, places: ByteArray, roads: ByteArray, areas: ByteArray): ByteArray
    external fun start(): ByteArray
    external fun recording(): ByteArray
    external fun addFixes(fixes: ByteArray): Int
    external fun endAtStop(): ByteArray
    external fun endAtLastPoint(): ByteArray
    external fun overview(unit: String): ByteArray
    external fun flush()
    external fun end(atMs: Long): ByteArray
    external fun list(unit: String): ByteArray
    external fun detail(id: String, unit: String, width: Double, height: Double, areaFormat: String): ByteArray
    external fun delete(id: String)
    external fun importFile(file: ByteArray, name: String): ByteArray
    external fun defaultUnit(region: String): ByteArray
    external fun shareCard(id: String, unit: String, style: String, areaFormat: String, timeZone: String,
                           hideElevation: Boolean, hidden: ByteArray): ByteArray
    external fun myMap(unit: String, filter: ByteArray, pro: Boolean, width: Double, timeZone: String): ByteArray
    external fun myMapCard(unit: String, filter: ByteArray, pro: Boolean, timeZone: String): ByteArray
    /** The Year Card for `year` (0: this season, Dec–Jan); `scene` false skips the heat scene. */
    external fun yearCard(unit: String, year: Int, scene: Boolean, timeZone: String): ByteArray
    external fun printLayout(id: String, strings: ByteArray, ink: String, hiddenBlocks: ByteArray, hiddenStats: ByteArray, timeZone: String): ByteArray
    external fun exportNames(): ByteArray
    /** The Terrain card's tiles for the trip's area: `{"mode", "zoom", "tiles": [[z, x, y]]}`. */
    external fun terrainPlan(id: String, timeZone: String): ByteArray
    /** The Terrain card from the packed tiles and the land cover (RGB): a UInt32 LE JSON length, the JSON, the RGBA relief. */
    external fun terrainRender(id: String, strings: ByteArray, tiles: ByteArray, landCover: ByteArray, landWidth: Int, landHeight: Int,
                               timeZone: String): ByteArray

    /** Called by the core while it lays out the Print card: the ink box of `text` with the app's fonts. */
    @JvmStatic
    fun ink(text: String, family: String, weight: Int, size: Float, tracking: Float): FloatArray =
        com.rimasbac.roadprint.share.CardFonts.ink(text, family, weight, size, tracking)
    external fun exportJSON(appVersion: String): ByteArray
    external fun exportGPX(): ByteArray
    external fun importPreview(file: ByteArray, name: String): ByteArray
    external fun applyImport(): Int
    external fun cancelImport()
    external fun deleteAll()
}
