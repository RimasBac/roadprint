package com.rimasbac.roadprint.ui

import android.content.Context
import com.rimasbac.roadprint.R
import java.text.NumberFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/** Text for the core's display values, as iOS TripFormatting / TripDetailView format them. */
object Format {
    private fun number(value: Double, decimals: IntRange): String = NumberFormat.getNumberInstance().apply {
        minimumFractionDigits = decimals.first
        maximumFractionDigits = decimals.last
    }.format(value)

    fun unitSymbol(context: Context, unit: String) = context.getString(if (unit == "mi") R.string.unit_mi else R.string.unit_km)

    /** "649.0 mi", "1,044.7 km": exactly one decimal (TripFormatting.distance). */
    fun distance(context: Context, value: Double, unit: String) = "${number(value, 1..1)} ${unitSymbol(context, unit)}"

    /** A display value with 0–1 decimals ("644", "1.7"). */
    fun value(value: Double) = number(value, 0..1)

    fun grouped(value: Int): String = NumberFormat.getIntegerInstance().format(value)

    /** "17m", "1h 5m": whole minutes rounded down (TripFormatting.duration). */
    fun duration(seconds: Double): String {
        val minutes = (maxOf(0.0, seconds) / 60).toInt()
        return if (minutes >= 60) "${minutes / 60}h ${minutes % 60}m" else "${minutes}m"
    }

    /** "3:42": hours and minutes (TripFormatting.clock). */
    fun clock(seconds: Double): String {
        val minutes = (maxOf(0.0, seconds) / 60).toInt()
        return "${minutes / 60}:" + (if (minutes % 60 < 10) "0" else "") + "${minutes % 60}"
    }

    /** H:MM:SS, the recording timer. */
    /** As SwiftUI Text(timerInterval:): "0:12" and "12:34" under an hour, "1:02:03" from an hour. */
    fun timer(ms: Long): String {
        val s = maxOf(0L, ms / 1000)
        return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, (s / 60) % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
    }

    /** Whole metres or feet with grouping, plus the unit: "7,228 ft". */
    fun altitude(context: Context, value: Double, altitudeUnit: String) =
        "${NumberFormat.getIntegerInstance().format(Math.round(value))} ${context.getString(if (altitudeUnit == "foot") R.string.unit_ft else R.string.unit_m)}"

    fun distanceLabel(context: Context, unit: String, value: Double): String = context.getString(
        if (unit == "mi") (if (value == 1.0) R.string.mile else R.string.miles) else (if (value == 1.0) R.string.kilometer else R.string.kilometers))

    fun noun(context: Context, noun: String, count: Int): String = context.getString(
        when (noun) {
            "states" -> if (count == 1) R.string.state else R.string.states
            "provinces" -> if (count == 1) R.string.province else R.string.provinces
            "countries" -> if (count == 1) R.string.country else R.string.countries
            else -> if (count == 1) R.string.region else R.string.regions
        })

    private fun zoned(ms: Long) = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault())

    /** "Nov 4, 2026, 9:41 AM" (rows, pushed detail title). */
    fun dateTime(ms: Long): String = dateAtTime.format(
        DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).format(zoned(ms)),
        DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).format(zoned(ms)))

    /** "%1$s at %2$s" from the app's strings (iOS .abbreviated date, .shortened time: "Nov 4, 2026 at 9:41 AM"). */
    var dateAtTime = "%1\$s at %2\$s"

    /** "November 2026" (All trips month headers). */
    fun month(ms: Long): String = DateTimeFormatter.ofPattern("LLLL yyyy", Locale.getDefault()).format(zoned(ms))

    /** "Wed, Nov 4", plus the year when it isn't this year (summary subtitle). */
    fun summaryDate(ms: Long): String {
        val z = zoned(ms)
        val pattern = if (z.year == java.time.Year.now().value) "EEE, MMM d" else "EEE, MMM d, yyyy"
        return DateTimeFormatter.ofPattern(pattern, Locale.getDefault()).format(z)
    }

    /** Elevation tick text: 0–1 decimals, "8k" for thousands; the last tick adds the unit ("8k ft", "200 mi"). */
    fun tick(context: Context, value: Double, unit: String, isThousands: Boolean, last: Boolean): String {
        val v = if (isThousands) number(value / 1000, 0..1) + "k" else number(value, 0..1)
        if (!last) return v
        val sym = when (unit) { "mile" -> R.string.unit_mi; "kilometer" -> R.string.unit_km; "foot" -> R.string.unit_ft; else -> R.string.unit_m }
        return "$v ${context.getString(sym)}"
    }
}
