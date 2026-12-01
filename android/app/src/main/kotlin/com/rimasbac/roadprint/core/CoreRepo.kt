package com.rimasbac.roadprint.core

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.Executors

/** The open trip needs the driver's decision (iOS RecoverySheet). */
sealed interface Recovery {
    data class ForgotToEnd(val stopSeconds: Double) : Recovery
    data object Interrupted : Recovery
}

data class OpenResult(val recording: Boolean, val recovery: Recovery?)
data class RecordingInfo(val id: String, val startedAtMs: Long, val points: Int)
data class Overview(val careerDistance: Double, val trips: Int, val movingSeconds: Double)
data class Road(val network: String, val ref: String, val name: String)

/** What importing a file would do (iOS import preview sheet). */
data class ImportPreview(val found: Int, val alreadyHere: Int, val importCount: Int, val noTimes: Int, val tooShort: Int, val recording: Int)

/** The core refused the file: `key` is newerVersion, notARoadPrintFile, corrupt or empty (core ImportError). */
class ImportFailure(val key: String) : Exception(key)

data class TripRow(
    val id: String, val startedAtMs: Long, val status: String, val distance: Double, val distanceExact: Double,
    val movingSeconds: Double, val road: Road?, val placesLine: List<String>,
)

data class Career(val total: Int, val added: Int, val remaining: Int, val goalReached: Boolean, val before: Float, val after: Float)
data class ProfilePoint(val distance: Double, val altitude: Double)
data class ProfileTick(val value: Double, val unit: String, val isThousands: Boolean)
data class Profile(
    val series: List<List<ProfilePoint>>, val summit: ProfilePoint, val totalDistance: Double, val yMin: Double, val yMax: Double,
    val xTicks: List<ProfileTick>, val yTicks: List<ProfileTick>, val distanceUnit: String, val altitudeUnit: String,
)

data class TripDetail(
    val id: String, val startedAtMs: Long, val endedAtMs: Long?, val status: String, val distance: Double, val distanceExact: Double,
    val unit: String, val movingSeconds: Double, val gapCount: Int, val places: List<String>, val headerPlaces: List<String>,
    val placesLine: List<String>, val placesNoun: String, val road: Road?, val summitAltitude: Double?, val summitName: String?,
    val altitudeUnit: String, val scene: JSONObject?, val hasMap: Boolean, val hasRouteLine: Boolean, val career: Career,
    val profile: Profile?,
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

    /** Bumped whenever trips change, so screens reload (iOS reloads its rows the same way). */
    private val changes = MutableStateFlow(0)
    val tripsChanged: StateFlow<Int> = changes
    fun notifyChanged() { changes.value++ }

    /** The recovery decision still pending (shown as a sheet until answered). */
    val recovery = MutableStateFlow<Recovery?>(null)

    fun open(context: Context) {
        if (::appContext.isInitialized) return
        appContext = context.applicationContext
        com.rimasbac.roadprint.share.CardFonts.init(appContext)
        scope.launch {
            try {
                fun asset(name: String) = appContext.assets.open(name).use { it.readBytes() }
                val json = JSONObject(String(Core.open(appContext.filesDir.path, asset("places.rpgeo"), asset("roads.rpgeo"), asset("areas.rppl"))))
                val r = json.optJSONObject("recovery")?.let {
                    if (it.getString("kind") == "forgotToEnd") Recovery.ForgotToEnd(it.getDouble("stopSeconds")) else Recovery.Interrupted
                }
                recovery.value = r
                opened.complete(OpenResult(json.optBoolean("recording"), r))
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

    // MARK: settings (iOS AppSettings)

    private val prefs get() = appContext.getSharedPreferences("settings", Context.MODE_PRIVATE)

    /** "km" or "mi": the saved choice, else the default for the phone's region (from the core). */
    suspend fun unit(): String {
        prefs.getString("unit", null)?.let { return it }
        return call { String(Core.defaultUnit(Locale.getDefault().country)) }
    }

    fun setUnit(unit: String) {
        prefs.edit().putString("unit", unit).apply()
        notifyChanged()
    }

    /** True once the location prompt has been shown, so You can say "Off" instead of "Not asked yet". */
    var locationAsked: Boolean
        get() = prefs.getBoolean("locationAsked", false)
        set(value) = prefs.edit().putBoolean("locationAsked", value).apply()

    var didCompleteFirstLaunch: Boolean
        get() = prefs.getBoolean("didCompleteFirstLaunch", false)
        set(value) = prefs.edit().putBoolean("didCompleteFirstLaunch", value).apply()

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

    suspend fun end(atMs: Long): String = call { JSONObject(String(Core.end(atMs))).getString("id") }.also { notifyChanged() }

    suspend fun endAtStop(): String = call { JSONObject(String(Core.endAtStop())).getString("id") }.also { recovery.value = null; notifyChanged() }

    suspend fun endAtLastPoint(): String =
        call { JSONObject(String(Core.endAtLastPoint())).getString("id") }.also { recovery.value = null; notifyChanged() }

    fun keepRecording() { recovery.value = null }

    // MARK: trips

    suspend fun overview(): Overview {
        val unit = unit()
        return call {
            val o = JSONObject(String(Core.overview(unit)))
            Overview(o.getDouble("careerDistance"), o.getInt("trips"), o.getDouble("movingSeconds"))
        }
    }

    suspend fun list(): List<TripRow> {
        val unit = unit()
        return call {
            val rows = JSONArray(String(Core.list(unit)))
            (0 until rows.length()).map { i ->
                val r = rows.getJSONObject(i)
                TripRow(r.getString("id").lowercase(), r.getLong("startedAt"), r.getString("status"), r.getDouble("distance"),
                    r.getDouble("distanceExact"), r.getDouble("movingSeconds"), road(r), strings(r.getJSONArray("placesLine")))
            }
        }
    }

    suspend fun detail(id: String, widthDp: Double, heightDp: Double, areaFormat: String): TripDetail {
        val unit = unit()
        return call {
            val d = JSONObject(String(Core.detail(id, unit, widthDp, heightDp, areaFormat)))
            val c = d.getJSONObject("career")
            TripDetail(
                id = d.getString("id").lowercase(), startedAtMs = d.getLong("startedAt"),
                endedAtMs = if (d.has("endedAt") && !d.isNull("endedAt")) d.getLong("endedAt") else null,
                status = d.getString("status"), distance = d.getDouble("distance"), distanceExact = d.getDouble("distanceExact"),
                unit = unit, movingSeconds = d.getDouble("movingSeconds"), gapCount = d.getInt("gapCount"),
                places = strings(d.getJSONArray("places")), headerPlaces = strings(d.getJSONArray("headerPlaces")),
                placesLine = strings(d.getJSONArray("placesLine")), placesNoun = d.getString("placesNoun"), road = road(d),
                summitAltitude = if (d.has("summitAltitude") && !d.isNull("summitAltitude")) d.getDouble("summitAltitude") else null,
                summitName = d.optString("summitName").ifEmpty { null }, altitudeUnit = d.getString("altitudeUnit"),
                scene = d.optJSONObject("scene"), hasMap = d.getBoolean("hasMap"), hasRouteLine = d.getBoolean("hasRouteLine"),
                career = Career(c.getInt("total"), c.getInt("added"), c.getInt("remaining"), c.getBoolean("goalReached"),
                    c.getDouble("beforeFraction").toFloat(), c.getDouble("afterFraction").toFloat()),
                profile = d.optJSONObject("profile")?.let(::profile),
            )
        }
    }

    suspend fun delete(id: String) = call { Core.delete(id) }.also { notifyChanged() }

    /** Imports a GPX or RoadPrint JSON file; returns the first new trip's ID, or null if it was already here. */
    suspend fun importFile(bytes: ByteArray, name: String): String? = call {
        val ids = JSONObject(String(Core.importFile(bytes, name))).getJSONArray("ids")
        if (ids.length() == 0) null else ids.getString(0)
    }.also { notifyChanged() }

    /** The core's `ShareCardDisplay` for a map card, raw (the card renderer reads it directly). */
    suspend fun shareCard(id: String, style: String, areaFormat: String): JSONObject {
        val unit = unit()
        return call { JSONObject(String(Core.shareCard(id, unit, style, areaFormat, java.util.TimeZone.getDefault().id))) }
    }

    /** The core's `MyMapDisplay` for the Map tab, raw. `filter` is a HeatMapFilter as JSON. */
    suspend fun myMap(filter: String, pro: Boolean, widthDp: Double): JSONObject {
        val unit = unit()
        return call {
            Log.i(TAG, "myMap start")
            val bytes = Core.myMap(unit, filter.toByteArray(), pro, widthDp, java.util.TimeZone.getDefault().id)
            Log.i(TAG, "myMap done: ${bytes.size} bytes")
            JSONObject(String(bytes))
        }
    }

    /** The core's `MyMapCardDisplay` for Share my map, raw. */
    suspend fun myMapCard(filter: String, pro: Boolean): JSONObject {
        val unit = unit()
        return call { JSONObject(String(Core.myMapCard(unit, filter.toByteArray(), pro, java.util.TimeZone.getDefault().id))) }
    }

    /** The core's Print card layout for `ink` ("light"/"dark"), raw. `strings` as PrintCardContent.strings builds it. */
    suspend fun printLayout(id: String, strings: String, ink: String, hideElevation: Boolean, hiddenStats: List<String>): JSONObject = call {
        JSONObject(String(Core.printLayout(id, strings.toByteArray(), ink, hideElevation, JSONArray(hiddenStats).toString().toByteArray(),
            java.util.TimeZone.getDefault().id)))
    }

    /** The Terrain card's plan, raw: `{"mode", "zoom", "tiles": [[z, x, y]]}` (tile coordinates only, ADR 0006). */
    suspend fun terrainPlan(id: String): JSONObject = call { JSONObject(String(Core.terrainPlan(id, java.util.TimeZone.getDefault().id))) }

    /** The Terrain card rendered by the core, packed as `Core.terrainRender` returns it. */
    suspend fun terrainRender(id: String, strings: String, tiles: ByteArray, landCover: ByteArray, landWidth: Int, landHeight: Int): ByteArray =
        call { Core.terrainRender(id, strings.toByteArray(), tiles, landCover, landWidth, landHeight, java.util.TimeZone.getDefault().id) }

    // MARK: your data (iOS ImportExportService)

    /** Writes `RoadPrint-YYYY-MM-DD.json` and `.gpx` into [dir] (emptied first). Throws if there are no trips. */
    suspend fun exportFiles(dir: java.io.File, appVersion: String): List<java.io.File> = call {
        val names = JSONObject(String(Core.exportNames()))
        val json = Core.exportJSON(appVersion)
        val gpx = Core.exportGPX()
        dir.deleteRecursively()
        dir.mkdirs()
        listOf(java.io.File(dir, names.getString("json")).apply { writeBytes(json) },
            java.io.File(dir, names.getString("gpx")).apply { writeBytes(gpx) })
    }

    suspend fun importPreview(bytes: ByteArray, name: String): ImportPreview = call {
        val o = try {
            JSONObject(String(Core.importPreview(bytes, name)))
        } catch (e: RuntimeException) {
            val m = e.message.orEmpty()
            throw if (m.startsWith("import:")) ImportFailure(m.removePrefix("import:")) else e
        }
        ImportPreview(o.getInt("found"), o.getInt("alreadyHere"), o.getInt("importCount"), o.getInt("noTimes"), o.getInt("tooShort"), o.getInt("recording"))
    }

    suspend fun applyImport(): Int = call { Core.applyImport() }.also { notifyChanged() }

    suspend fun cancelImport() = call { Core.cancelImport() }

    suspend fun deleteAll() = call { Core.deleteAll() }.also { notifyChanged() }

    private fun road(o: JSONObject): Road? {
        val r = o.optJSONObject("mainRoad") ?: return null
        return Road(r.getString("network"), r.getString("ref"), o.optString("mainRoadName").ifEmpty { r.getString("ref") })
    }

    private fun profile(p: JSONObject): Profile {
        fun point(o: JSONObject) = ProfilePoint(o.getDouble("distance"), o.getDouble("altitude"))
        fun ticks(a: JSONArray) = (0 until a.length()).map { a.getJSONObject(it) }
            .map { ProfileTick(it.getDouble("value"), it.getString("unit"), it.getBoolean("isThousands")) }
        val series = p.getJSONArray("series")
        return Profile(
            series = (0 until series.length()).map { s -> series.getJSONArray(s).let { a -> (0 until a.length()).map { point(a.getJSONObject(it)) } } },
            summit = point(p.getJSONObject("summit")), totalDistance = p.getDouble("totalDistance"),
            yMin = p.getDouble("yMin"), yMax = p.getDouble("yMax"), xTicks = ticks(p.getJSONArray("xTicks")),
            yTicks = ticks(p.getJSONArray("yTicks")), distanceUnit = p.getString("distanceUnit"), altitudeUnit = p.getString("altitudeUnit"),
        )
    }

    private fun strings(array: JSONArray) = (0 until array.length()).map { array.getString(it) }
}
