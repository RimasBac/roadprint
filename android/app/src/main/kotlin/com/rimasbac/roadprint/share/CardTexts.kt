package com.rimasbac.roadprint.share

import android.content.Context
import android.text.format.DateFormat
import com.rimasbac.roadprint.R
import com.rimasbac.roadprint.core.Road
import com.rimasbac.roadprint.ui.Format
import org.json.JSONObject
import java.text.NumberFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import kotlin.math.max

/**
 * The words on a map card, from the core's `ShareCardDisplay` and the app's strings (iOS ShareCardText).
 * The core decides which chips and stats appear; this only turns them into text.
 */
class CardTexts(
    val distanceValue: String,
    private val distanceAmount: Double,
    val distanceUnit: String,
    val subtitle: String,
    val chips: List<String>,
    val title: String,
    val longDate: String,
    /** The Road Atlas stats: value and label. */
    val stats: List<Pair<String, String>>,
    val startLabel: String?,
    val endLabel: String?,
    val summitLabel: String,
    val summitAltitude: String?,
    val road: Road?,
    val madeWith: String,
) {
    /** The big number while the card animates: counting up in whole units to the final value. */
    fun distanceText(progress: Float): String =
        if (progress >= 1f || distanceAmount <= 0) distanceValue
        else NumberFormat.getIntegerInstance().format(Math.round(distanceAmount * max(progress, 0f)))

    companion object {
        internal fun noun(context: Context, key: String) = context.getString(when (key) {
            "countries" -> R.string.countries
            "state" -> R.string.state
            "states" -> R.string.states
            "province" -> R.string.province
            "provinces" -> R.string.provinces
            "region" -> R.string.region
            else -> R.string.regions
        })

        fun make(context: Context, card: JSONObject): CardTexts {
            val miles = card.getString("unit") == "miles"
            val distance = card.getDouble("distance")
            val value = NumberFormat.getNumberInstance().apply { minimumFractionDigits = 0; maximumFractionDigits = 1 }.format(distance)
            val unitWord = context.getString(if (miles) R.string.miles else R.string.unit_km)
            val moving = card.getDouble("movingSeconds")

            // The trip's day, printed as a calendar date in UTC (iOS ShareCardText).
            val day = card.getJSONObject("day")
            val utc = TimeZone.getTimeZone("UTC")
            val date = Calendar.getInstance(utc).apply { clear(); set(day.getInt("year"), day.getInt("month") - 1, day.getInt("day"), 12, 0) }.time
            val locale = Locale.getDefault()
            fun format(skeleton: String) = java.text.SimpleDateFormat(DateFormat.getBestDateTimePattern(locale, skeleton), locale)
                .apply { timeZone = utc }.format(date)
            val title = card.optString("title")
            val subtitle = listOfNotNull(title.ifEmpty { null }, format("MMMd")).joinToString(" · ")

            val count = if (card.has("placeCount") && !card.isNull("placeCount")) card.getInt("placeCount") else null
            val countText = count?.let { "${NumberFormat.getIntegerInstance().format(it)} ${noun(context, card.getString("placeNoun"))}" }
            val altitudeUnit = card.optString("altitudeUnit", "foot")
            val altitude = if (card.has("summitAltitude") && !card.isNull("summitAltitude"))
                Format.altitude(context, card.getDouble("summitAltitude"), altitudeUnit) else null

            val chipKinds = card.getJSONArray("chips")
            val chips = (0 until chipKinds.length()).mapNotNull {
                when (chipKinds.getString(it)) {
                    "duration" -> Format.duration(moving)
                    "places" -> countText
                    else -> altitude
                }
            }
            val statKinds = card.getJSONArray("stats")
            val stats = (0 until statKinds.length()).mapNotNull {
                when (statKinds.getString(it)) {
                    "distance" -> value to unitWord
                    "hours" -> Format.clock(moving) to context.getString(R.string.card_hours)
                    "places" -> count?.let { c -> NumberFormat.getIntegerInstance().format(c) to noun(context, card.getString("placeNoun")) }
                    else -> altitude?.let { a ->
                        val symbol = a.substringAfterLast(' ')
                        a.substringBeforeLast(' ') to context.getString(R.string.card_summit, symbol)
                    }
                }
            }
            val road = card.optJSONObject("mainRoad")?.let {
                Road(it.getString("network"), it.getString("ref"), card.optString("mainRoadName").ifEmpty { it.getString("ref") })
            }
            return CardTexts(
                distanceValue = value, distanceAmount = distance, distanceUnit = unitWord, subtitle = subtitle, chips = chips,
                title = title, longDate = format("EEEEMMMMdyyyy"), stats = stats,
                startLabel = card.optString("startLabel").ifEmpty { null }, endLabel = card.optString("endLabel").ifEmpty { null },
                summitLabel = card.optString("summitName").ifEmpty { context.getString(R.string.highest_point) },
                summitAltitude = altitude, road = road, madeWith = context.getString(R.string.card_made_with),
            )
        }
    }
}
