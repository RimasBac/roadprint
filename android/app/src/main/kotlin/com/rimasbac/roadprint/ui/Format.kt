package com.rimasbac.roadprint.ui

import android.content.Context
import com.rimasbac.roadprint.R
import java.text.DateFormat
import java.text.NumberFormat
import java.util.Date

/** Turns the core's display values into text. The values are already converted and rounded in the core. */
object Format {
    fun distance(context: Context, value: Double, unit: String): String {
        val number = NumberFormat.getNumberInstance().apply { maximumFractionDigits = if (value < 10) 1 else 0 }.format(value)
        val unitText = context.getString(if (unit == "mi") R.string.unit_mi else R.string.unit_km)
        return context.getString(R.string.distance_value, number, unitText)
    }

    fun altitude(context: Context, value: Double, unit: String): String {
        val unitText = context.getString(if (unit == "foot") R.string.unit_ft else R.string.unit_m)
        return context.getString(R.string.distance_value, NumberFormat.getIntegerInstance().format(value), unitText)
    }

    /** "10:22": hours and minutes (as iOS ShareCard.clock). */
    fun clock(seconds: Double): String {
        val minutes = (maxOf(0.0, seconds) / 60).toInt()
        return "${minutes / 60}:" + (if (minutes % 60 < 10) "0" else "") + "${minutes % 60}"
    }

    fun date(ms: Long): String = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(ms))

    fun noun(context: Context, noun: String): String = context.getString(
        when (noun) {
            "states" -> R.string.noun_states
            "provinces" -> R.string.noun_provinces
            "countries" -> R.string.noun_countries
            else -> R.string.noun_regions
        })
}
