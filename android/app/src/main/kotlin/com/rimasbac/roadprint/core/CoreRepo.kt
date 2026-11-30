package com.rimasbac.roadprint.core

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.Executors

data class OpenResult(val recording: Boolean, val autoEnded: String?)
data class RecordingInfo(val id: String, val startedAtMs: Long, val points: Int)
data class TripRow(val id: String, val startedAtMs: Long, val status: String, val distance: Double, val places: List<String>)
data class TripDetail(
    val id: String,
    val startedAtMs: Long,
    val endedAtMs: Long?,
    val status: String,
    val distance: Double,
    val movingSeconds: Double,
    val gapCount: Int,
    val places: List<String>,
    val headerPlaces: List<String>,
    val placesNoun: String,
    val mainRoadName: String?,
    val summitAltitude: Double?,
    val altitudeUnit: String,
    val scene: JSONObject?,
)

/**
 * Kotlin's door to the shared core. One thread runs every core call, in order: the last GPS fix
 * reaches the core before End, and blocking Swift calls never run on Swift's own threads.
 * Every call waits for [open].
 */
object CoreRepo {
    private const val TAG = "RoadPrint"
    private val coreThread = Executors.newSingleThreadExecutor { Thread(it, "roadprint-core") }.asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + coreThread)
    private val opened = CompletableDeferred<OpenResult>()
    private lateinit var appContext: Context

    val ready: CompletableDeferred<OpenResult> get() = opened

    fun open(context: Context) {
        if (::appContext.isInitialized) return
        appContext = context.applicationContext
        scope.launch {
            try {
                fun asset(name: String) = appContext.assets.open(name).use { it.readBytes() }
                val json = JSONObject(String(Core.open(appContext.filesDir.path, asset("places.rpgeo"), asset("roads.rpgeo"), asset("areas.rppl"))))
                opened.complete(OpenResult(json.optBoolean("recording"), json.optString("autoEnded").ifEmpty { null }))
            } catch (e: Throwable) {
                Log.e(TAG, "Core.open failed", e)
                opened.completeExceptionally(e)
            }
        }
    }

    private suspend fun <T> call(block: () -> T): T = withContext(coreThread) {
        opened.await()
        block()
    }

    // MARK: settings

    /** "km" or "mi": the saved choice, else the default for the phone's region (from the core). */
    suspend fun unit(): String {
        val prefs = appContext.getSharedPreferences("settings", Context.MODE_PRIVATE)
        prefs.getString("unit", null)?.let { return it }
        return call { String(Core.defaultUnit(Locale.getDefault().country)) }
    }

    fun setUnit(unit: String) {
        appContext.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().putString("unit", unit).apply()
    }

    // MARK: recording

    suspend fun start(): RecordingInfo = call {
        val json = JSONObject(String(Core.start()))
        RecordingInfo(json.getString("id"), json.getLong("startedAtMs"), 0)
    }

    suspend fun recording(): RecordingInfo? = call {
        val json = JSONObject(String(Core.recording()))
        if (!json.has("id")) null else RecordingInfo(json.getString("id"), json.getLong("startedAtMs"), json.optInt("points"))
    }

    suspend fun addFixes(fixes: JSONArray): Int = call { Core.addFixes(fixes.toString().toByteArray()) }

    suspend fun flush() = call { Core.flush() }

    suspend fun end(atMs: Long): String = call { JSONObject(String(Core.end(atMs))).getString("id") }

    // MARK: trips

    suspend fun list(): List<TripRow> {
        val unit = unit()
        return call {
            val rows = JSONArray(String(Core.list(unit)))
            (0 until rows.length()).map { i ->
                val r = rows.getJSONObject(i)
                TripRow(r.getString("id"), r.getLong("startedAt"), r.getString("status"), r.getDouble("distance"), strings(r.getJSONArray("places")))
            }
        }
    }

    suspend fun detail(id: String, widthDp: Double, heightDp: Double, areaFormat: String): TripDetail {
        val unit = unit()
        return call {
            val d = JSONObject(String(Core.detail(id, unit, widthDp, heightDp, areaFormat)))
            TripDetail(
                id = d.getString("id"),
                startedAtMs = d.getLong("startedAt"),
                endedAtMs = if (d.isNull("endedAt") || !d.has("endedAt")) null else d.getLong("endedAt"),
                status = d.getString("status"),
                distance = d.getDouble("distance"),
                movingSeconds = d.getDouble("movingSeconds"),
                gapCount = d.getInt("gapCount"),
                places = strings(d.getJSONArray("places")),
                headerPlaces = strings(d.getJSONArray("headerPlaces")),
                placesNoun = d.getString("placesNoun"),
                mainRoadName = d.optString("mainRoadName").ifEmpty { null },
                summitAltitude = if (d.has("summitAltitude") && !d.isNull("summitAltitude")) d.getDouble("summitAltitude") else null,
                altitudeUnit = d.getString("altitudeUnit"),
                scene = d.optJSONObject("scene"),
            )
        }
    }

    suspend fun delete(id: String) = call { Core.delete(id) }

    /** Imports a GPX or RoadPrint JSON file; returns the first new trip's ID, or null if it was already here. */
    suspend fun importFile(bytes: ByteArray, name: String): String? = call {
        val ids = JSONObject(String(Core.importFile(bytes, name))).getJSONArray("ids")
        if (ids.length() == 0) null else ids.getString(0)
    }

    private fun strings(array: JSONArray) = (0 until array.length()).map { array.getString(it) }
}
