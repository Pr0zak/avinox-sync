package io.github.pr0zak.avinoxsync

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Units for distance, speed, climb and temperature: US (mi, mph, ft, °F) or
 * metric (km, km/h, m, °C), from Settings. Rides are stored in metric; these
 * convert for display. Dates and times stay US style (12-hour), whatever the
 * phone's locale.
 */
object Units {
    const val KM_PER_MI = 1.609344
    private const val LB_PER_KG = 2.20462
    private val US = Locale.US

    /** Metric when true. Compose state, so screens redraw when it changes. */
    var metric by mutableStateOf(false)

    fun dist(km: Double) = if (metric) km else km / KM_PER_MI
    val distUnit: String get() = if (metric) "km" else "mi"
    fun elev(m: Double) = if (metric) m else m / 0.3048
    val elevUnit: String get() = if (metric) "m" else "ft"
    fun speed(kmh: Double) = if (metric) kmh else kmh / KM_PER_MI
    val speedUnit: String get() = if (metric) "km/h" else "mph"
    /** A rate per km (battery % per km) as a rate per the shown distance unit. */
    fun perDist(perKm: Double) = if (metric) perKm else perKm * KM_PER_MI
    fun temp(c: Float): Float = if (metric) c else c * 9f / 5f + 32f
    val tempUnit: String get() = if (metric) "°C" else "°F"
    fun tempText(c: Float): String = "%.0f%s".format(US, temp(c), tempUnit)
    /** Rider weight, kept in lb: shown in kg when metric. */
    fun weight(lb: Int): Int = if (metric) Math.round(lb / LB_PER_KG).toInt() else lb
    val weightUnit: String get() = if (metric) "kg" else "lb"

    fun duration(s: Int): String = if (s >= 3600) "${s / 3600} h ${(s % 3600) / 60} min" else "${s / 60} min"
    fun monthYear(ms: Long): String = SimpleDateFormat("MMMM yyyy", US).format(Date(ms))
    fun weekdayDate(ms: Long): String = SimpleDateFormat("EEE, MMM d", US).format(Date(ms))
    fun time(ms: Long): String = SimpleDateFormat("h:mm a", US).format(Date(ms))
    fun timeSec(ms: Long): String = SimpleDateFormat("h:mm:ss a", US).format(Date(ms))
    fun date(ms: Long): String = SimpleDateFormat("MMM d, yyyy", US).format(Date(ms))
    fun dateTime(ms: Long): String = SimpleDateFormat("MMM d, h:mm a", US).format(Date(ms))
}
