package com.rimasbac.roadprint.share

import android.content.Context
import android.text.format.DateFormat
import com.rimasbac.roadprint.R
import com.rimasbac.roadprint.core.Road
import com.rimasbac.roadprint.core.contract.DistanceUnit
import com.rimasbac.roadprint.core.contract.ShareCardDisplay
import com.rimasbac.roadprint.core.contract.raw
import com.rimasbac.roadprint.core.roadOf
import com.rimasbac.roadprint.ui.Format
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
    /** Details (board, 2026-12-08, iOS ShareCardContent): Road Atlas's title, date and sign; the distance with its stats
     *  (Night Highway: the number, places line, sign and chips; Road Atlas: the rule and the stats row). */
    val showsHeader: Boolean = true,
    val showsStats: Boolean = true,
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

        /** `hidden`: the parts switched off in Details (ShareCardParts keys: header, route, elevation, stats). */
        fun make(context: Context, card: ShareCardDisplay, hidden: Collection<String> = emptyList()): CardTexts {
            val miles = card.unit == DistanceUnit.MILES
            val distance = card.distance
            val value = NumberFormat.getNumberInstance().apply { minimumFractionDigits = 0; maximumFractionDigits = 1 }.format(distance)
            val unitWord = context.getString(if (miles) R.string.miles else R.string.unit_km)
            val moving = card.movingSeconds

            // The trip's day, printed as a calendar date in UTC (iOS ShareCardText).
            val day = card.day
            val utc = TimeZone.getTimeZone("UTC")
            val date = Calendar.getInstance(utc).apply { clear(); set(day.year, day.month - 1, day.day, 12, 0) }.time
            val locale = Locale.getDefault()
            fun format(skeleton: String) = java.text.SimpleDateFormat(DateFormat.getBestDateTimePattern(locale, skeleton), locale)
                .apply { timeZone = utc }.format(date)
            val title = card.title
            val subtitle = listOfNotNull(title.ifEmpty { null }, format("MMMd")).joinToString(" · ")

            val count = card.placeCount
            val countText = count?.let { "${NumberFormat.getIntegerInstance().format(it)} ${noun(context, card.placeNoun.orEmpty())}" }
            val altitude = card.summitAltitude?.let { Format.altitude(context, it, card.altitudeUnit.raw()) }

            val chips = card.chips.mapNotNull {
                when (it) {
                    ShareCardDisplay.Chip.DURATION -> Format.duration(moving)
                    ShareCardDisplay.Chip.PLACES -> countText
                    ShareCardDisplay.Chip.ALTITUDE -> altitude
                }
            }
            val stats = card.stats.mapNotNull {
                when (it) {
                    ShareCardDisplay.Stat.DISTANCE -> value to unitWord
                    ShareCardDisplay.Stat.HOURS -> Format.clock(moving) to context.getString(R.string.card_hours)
                    ShareCardDisplay.Stat.PLACES -> count?.let { c -> NumberFormat.getIntegerInstance().format(c) to noun(context, card.placeNoun.orEmpty()) }
                    ShareCardDisplay.Stat.SUMMIT -> altitude?.let { a ->
                        val symbol = a.substringAfterLast(' ')
                        a.substringBeforeLast(' ') to context.getString(R.string.card_summit, symbol)
                    }
                }
            }
            val road = roadOf(card.mainRoad, card.mainRoadName)
            return CardTexts(
                distanceValue = value, distanceAmount = distance, distanceUnit = unitWord, subtitle = subtitle, chips = chips,
                title = title, longDate = format("EEEEMMMMdyyyy"), stats = stats,
                startLabel = card.startLabel?.ifEmpty { null }, endLabel = card.endLabel?.ifEmpty { null },
                summitLabel = card.summitName?.ifEmpty { null } ?: context.getString(R.string.highest_point),
                summitAltitude = altitude, road = road, madeWith = context.getString(R.string.card_made_with),
                showsHeader = "header" !in hidden, showsStats = "stats" !in hidden,
            )
        }
    }
}
