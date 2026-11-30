package com.rimasbac.roadprint.spike

/**
 * The four calls into libRoadPrintBridge.so (android/core-bridge). Only byte arrays cross the bridge.
 * The first access to this object runs System.loadLibrary, which is what `loadLibraryMs` measures.
 */
object CoreBridge {
    init {
        System.loadLibrary("RoadPrintBridge")
    }

    fun warmUp() {}

    external fun loadIndexes(places: ByteArray, roads: ByteArray, areas: ByteArray)

    /** The processed trip as export JSON (UTF-8). */
    external fun processGpx(gpx: ByteArray): ByteArray

    external fun prepareBrenner()

    /** 8-byte header (width, height as big-endian Int32), then RGBA pixels. */
    external fun renderBrenner(): ByteArray
}
