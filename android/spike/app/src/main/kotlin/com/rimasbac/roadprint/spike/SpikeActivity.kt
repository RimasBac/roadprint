package com.rimasbac.roadprint.spike

import android.app.Activity
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONObject
import java.nio.ByteBuffer

/**
 * Times the shared Swift core on Android and logs one line, `RPSPIKE {json}`, which CI reads from
 * logcat. The same JSON is shown on screen (selectable, so it can be copied on a phone) with the
 * last terrain render. See docs/designs/android-phase0-spike.md, item 22.
 */
class SpikeActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(TextView(this).apply { text = "Running…" })
        Thread { run() }.start()
    }

    private fun ms(start: Long) = (System.nanoTime() - start) / 1_000_000.0

    private fun timed(times: Int, block: () -> Unit): List<Double> =
        List(times) { val t = System.nanoTime(); block(); ms(t) }

    private fun List<Double>.median() = sorted()[size / 2]

    private fun run() {
        val json = JSONObject()
        var image: Bitmap? = null
        try {
            fun asset(name: String) = assets.open(name).use { it.readBytes() }
            val places = asset("places.rpgeo")
            val roads = asset("roads.rpgeo")
            val areas = asset("areas.rppl")
            val gpx = asset("i80-slc-sac.gpx")
            val golden = asset("processed-trip-i80-golden.json")

            var t = System.nanoTime()
            CoreBridge.warmUp()
            json.put("loadLibraryMs", ms(t))

            t = System.nanoTime()
            CoreBridge.loadIndexes(places, roads, areas)
            json.put("indexLoadMs", ms(t))

            var trip = ByteArray(0)
            val process = timed(5) { trip = CoreBridge.processGpx(gpx) }
            json.put("processMedianMs", process.median())
            json.put("processMaxMs", process.max())
            json.put("tripJsonBytes", trip.size)
            json.put("tripMatchesGolden", trip.contentEquals(golden))

            CoreBridge.prepareBrenner()
            var frame = ByteArray(0)
            val terrain = timed(5) { frame = CoreBridge.renderBrenner() }
            json.put("terrainMedianMs", terrain.median())
            json.put("terrainMaxMs", terrain.max())

            val header = ByteBuffer.wrap(frame, 0, 8)
            val width = header.int
            val height = header.int
            json.put("terrainWidth", width)
            json.put("terrainHeight", height)
            image = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
                copyPixelsFromBuffer(ByteBuffer.wrap(frame, 8, frame.size - 8))
            }

            json.put("abi", Build.SUPPORTED_ABIS[0])
            json.put("sdkInt", Build.VERSION.SDK_INT)
            json.put("device", Build.MODEL)
            json.put("ok", true)
        } catch (e: Throwable) {
            json.put("ok", false)
            json.put("error", e.toString())
        }
        Log.i("RPSPIKE", "RPSPIKE $json")

        runOnUiThread {
            val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            column.addView(TextView(this).apply {
                text = json.toString(2)
                setTextIsSelectable(true)
            })
            image?.let { bitmap ->
                column.addView(ImageView(this).apply {
                    setImageBitmap(bitmap)
                    adjustViewBounds = true
                })
            }
            setContentView(ScrollView(this).apply { addView(column) })
        }
    }
}
