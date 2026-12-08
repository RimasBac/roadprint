package com.rimasbac.roadprint.core

import android.content.Context
import android.util.Log
import com.rimasbac.roadprint.core.contract.Contract
import com.rimasbac.roadprint.core.contract.ExportNamesResponse
import com.rimasbac.roadprint.core.contract.ImportFileResponse
import com.rimasbac.roadprint.core.contract.ImportPreviewResponse
import com.rimasbac.roadprint.core.contract.MainRoad
import com.rimasbac.roadprint.core.contract.MapScene
import com.rimasbac.roadprint.core.contract.MyMapCardDisplay
import com.rimasbac.roadprint.core.contract.MyMapDisplay
import com.rimasbac.roadprint.core.contract.OpenResponse
import com.rimasbac.roadprint.core.contract.OverviewResponse
import com.rimasbac.roadprint.core.contract.PrintLayoutResponse
import com.rimasbac.roadprint.core.contract.ProfileDisplay
import com.rimasbac.roadprint.core.contract.RecordingResponse
import com.rimasbac.roadprint.core.contract.ShareCardDisplay
import com.rimasbac.roadprint.core.contract.TerrainPlanResponse
import com.rimasbac.roadprint.core.contract.TripDetailDisplay
import com.rimasbac.roadprint.core.contract.TripIdResponse
import com.rimasbac.roadprint.core.contract.TripRowDisplay
import com.rimasbac.roadprint.core.contract.YearCardDisplay
import com.rimasbac.roadprint.core.contract.raw
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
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

/** The road sign and name for a core `MainRoad` and its display name (the ref when the name is missing or empty). */
fun roadOf(road: MainRoad?, name: String?): Road? =
    road?.let { Road(it.network.raw(), it.ref, name?.ifEmpty { null } ?: it.ref) }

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
    val altitudeUnit: String, val scene: MapScene?, val hasMap: Boolean, val hasRouteLine: Boolean, val career: Career,
    val profile: Profile?,
)

/**
 * Kotlin's door to the shared core. Results are decoded strictly into the contract classes (core/contract) and
 * mapped to the types the screens use, or handed over typed (cards, My map, the map scene). Only the Terrain render's
 * layout is still read as JSON (it has no contract type yet). One thread runs every core call, in order: the last GPS fix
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
                val o = Contract.decode<OpenResponse>(
                    Core.open(appContext.filesDir.path, asset("places.rpgeo"), asset("roads.rpgeo"), asset("areas.rppl")))
                val r = o.recovery?.let {
                    when (it.kind) {
                        OpenResponse.Recovery.Kind.FORGOT_TO_END -> Recovery.ForgotToEnd(checkNotNull(it.stopSeconds))
                        OpenResponse.Recovery.Kind.INTERRUPTED -> Recovery.Interrupted
                    }
                }
                recovery.value = r
                opened.complete(OpenResult(o.recording, r))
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
        val r = Contract.decode<RecordingResponse>(Core.start())
        RecordingInfo(checkNotNull(r.id), checkNotNull(r.startedAtMs), 0)
    }

    suspend fun recording(): RecordingInfo? = call {
        val r = Contract.decode<RecordingResponse>(Core.recording())
        if (r.id == null) null else RecordingInfo(r.id, checkNotNull(r.startedAtMs), r.points ?: 0)
    }

    suspend fun addFixes(fixes: JSONArray): Int = call { Core.addFixes(fixes.toString().toByteArray()) }

    suspend fun flush() = call { Core.flush() }

    suspend fun end(atMs: Long): String = call { Contract.decode<TripIdResponse>(Core.end(atMs)).id }.also { notifyChanged() }

    suspend fun endAtStop(): String =
        call { Contract.decode<TripIdResponse>(Core.endAtStop()).id }.also { recovery.value = null; notifyChanged() }

    suspend fun endAtLastPoint(): String =
        call { Contract.decode<TripIdResponse>(Core.endAtLastPoint()).id }.also { recovery.value = null; notifyChanged() }

    fun keepRecording() { recovery.value = null }

    // MARK: trips

    suspend fun overview(): Overview {
        val unit = unit()
        return call {
            val o = Contract.decode<OverviewResponse>(Core.overview(unit))
            Overview(o.careerDistance, o.trips, o.movingSeconds)
        }
    }

    suspend fun list(): List<TripRow> {
        val unit = unit()
        return call {
            Contract.decode<List<TripRowDisplay>>(Core.list(unit)).map { r ->
                TripRow(r.id.lowercase(), r.startedAt, r.status.raw(), r.distance, r.distanceExact, r.movingSeconds,
                    roadOf(r.mainRoad, r.mainRoadName), r.placesLine)
            }
        }
    }

    suspend fun detail(id: String, widthDp: Double, heightDp: Double, areaFormat: String): TripDetail {
        val unit = unit()
        return call {
            val d = Contract.decode<TripDetailDisplay>(Core.detail(id, unit, widthDp, heightDp, areaFormat))
            val c = d.career
            TripDetail(
                id = d.id.lowercase(), startedAtMs = d.startedAt, endedAtMs = d.endedAt,
                status = d.status.raw(), distance = d.distance, distanceExact = d.distanceExact,
                unit = unit, movingSeconds = d.movingSeconds, gapCount = d.gapCount,
                places = d.places, headerPlaces = d.headerPlaces,
                placesLine = d.placesLine, placesNoun = d.placesNoun.raw(), road = roadOf(d.mainRoad, d.mainRoadName),
                summitAltitude = d.summitAltitude, summitName = d.summitName?.ifEmpty { null }, altitudeUnit = d.altitudeUnit.raw(),
                scene = d.scene,
                hasMap = d.hasMap, hasRouteLine = d.hasRouteLine,
                career = Career(c.total, c.added, c.remaining, c.goalReached, c.beforeFraction.toFloat(), c.afterFraction.toFloat()),
                profile = d.profile?.let(::profile),
            )
        }
    }

    suspend fun delete(id: String) = call { Core.delete(id) }.also { notifyChanged() }

    /** Imports a GPX or RoadPrint JSON file; returns the first new trip's ID, or null if it was already here. */
    suspend fun importFile(bytes: ByteArray, name: String): String? = call {
        Contract.decode<ImportFileResponse>(Core.importFile(bytes, name)).ids.firstOrNull()
    }.also { notifyChanged() }

    /** The core's `ShareCardDisplay` for a card style (the card renderers read it directly). `hideElevation` and
     *  `hidden` (chip/stat raw values, "road") are the map cards' Details. */
    suspend fun shareCard(id: String, style: String, areaFormat: String, hideElevation: Boolean = false,
                          hidden: Collection<String> = emptyList()): ShareCardDisplay {
        val unit = unit()
        val keys = JSONArray(hidden.toList()).toString().toByteArray()
        return call { Contract.decode<ShareCardDisplay>(Core.shareCard(id, unit, style, areaFormat, java.util.TimeZone.getDefault().id, hideElevation, keys)) }
    }

    /** The core's `MyMapDisplay` for the Map tab. `filter` is a HeatMapFilter as JSON. */
    suspend fun myMap(filter: String, pro: Boolean, widthDp: Double): MyMapDisplay {
        val unit = unit()
        return call {
            Log.i(TAG, "myMap start")
            val bytes = Core.myMap(unit, filter.toByteArray(), pro, widthDp, java.util.TimeZone.getDefault().id)
            Log.i(TAG, "myMap done: ${bytes.size} bytes")
            Contract.decode<MyMapDisplay>(bytes)
        }
    }

    /** The core's `MyMapCardDisplay` for Share my map. */
    suspend fun myMapCard(filter: String, pro: Boolean): MyMapCardDisplay {
        val unit = unit()
        return call { Contract.decode<MyMapCardDisplay>(Core.myMapCard(unit, filter.toByteArray(), pro, java.util.TimeZone.getDefault().id)) }
    }

    /** The core's `YearCardDisplay`: `year` 0 for this season (Dec–Jan); `scene` false for a cheap "is it offered?". */
    suspend fun yearCard(year: Int, scene: Boolean): YearCardDisplay {
        val unit = unit()
        return call { Contract.decode<YearCardDisplay>(Core.yearCard(unit, year, scene, java.util.TimeZone.getDefault().id)) }
    }

    /** The year whose Year Card banner the driver closed (0: none). */
    var yearCardDismissedYear: Int
        get() = prefs.getInt("yearCardDismissedYear", 0)
        set(value) = prefs.edit().putInt("yearCardDismissedYear", value).apply()

    /** The core's Print card layout for `ink` ("light"/"dark"). `strings` as PrintCardContent.strings builds it;
     *  `hiddenBlocks` the parts switched off in Details (header, route, elevation, stats). */
    suspend fun printLayout(id: String, strings: String, ink: String, hiddenBlocks: List<String>, hiddenStats: List<String>): PrintLayoutResponse = call {
        Contract.decode<PrintLayoutResponse>(Core.printLayout(id, strings.toByteArray(), ink, JSONArray(hiddenBlocks).toString().toByteArray(),
            JSONArray(hiddenStats).toString().toByteArray(), java.util.TimeZone.getDefault().id))
    }

    /** The Terrain card's plan: tile coordinates only (ADR 0006). */
    suspend fun terrainPlan(id: String): TerrainPlanResponse =
        call { Contract.decode<TerrainPlanResponse>(Core.terrainPlan(id, java.util.TimeZone.getDefault().id)) }

    /** The Terrain card rendered by the core, packed as `Core.terrainRender` returns it. */
    suspend fun terrainRender(id: String, strings: String, tiles: ByteArray, landCover: ByteArray, landWidth: Int, landHeight: Int): ByteArray =
        call { Core.terrainRender(id, strings.toByteArray(), tiles, landCover, landWidth, landHeight, java.util.TimeZone.getDefault().id) }

    // MARK: your data (iOS ImportExportService)

    /** Writes `RoadPrint-YYYY-MM-DD.json` and `.gpx` into [dir] (emptied first). Throws if there are no trips. */
    suspend fun exportFiles(dir: java.io.File, appVersion: String): List<java.io.File> = call {
        val names = Contract.decode<ExportNamesResponse>(Core.exportNames())
        val json = Core.exportJSON(appVersion)
        val gpx = Core.exportGPX()
        dir.deleteRecursively()
        dir.mkdirs()
        listOf(java.io.File(dir, names.json).apply { writeBytes(json) },
            java.io.File(dir, names.gpx).apply { writeBytes(gpx) })
    }

    suspend fun importPreview(bytes: ByteArray, name: String): ImportPreview = call {
        val result = try {
            Core.importPreview(bytes, name)
        } catch (e: RuntimeException) {
            val m = e.message.orEmpty()
            throw if (m.startsWith("import:")) ImportFailure(m.removePrefix("import:")) else e
        }
        val o = Contract.decode<ImportPreviewResponse>(result)
        ImportPreview(o.found, o.alreadyHere, o.importCount, o.noTimes, o.tooShort, o.recording)
    }

    suspend fun applyImport(): Int = call { Core.applyImport() }.also { notifyChanged() }

    suspend fun cancelImport() = call { Core.cancelImport() }

    suspend fun deleteAll() = call { Core.deleteAll() }.also { notifyChanged() }

    private fun profile(p: ProfileDisplay): Profile {
        fun point(o: ProfileDisplay.Point) = ProfilePoint(o.distance, o.altitude)
        fun ticks(a: List<ProfileDisplay.Tick>) = a.map { ProfileTick(it.value, it.unit.raw(), it.isThousands) }
        return Profile(
            series = p.series.map { it.map(::point) }, summit = point(p.summit), totalDistance = p.totalDistance,
            yMin = p.yMin, yMax = p.yMax, xTicks = ticks(p.xTicks), yTicks = ticks(p.yTicks),
            distanceUnit = p.distanceUnit.raw(), altitudeUnit = p.altitudeUnit.raw(),
        )
    }
}
