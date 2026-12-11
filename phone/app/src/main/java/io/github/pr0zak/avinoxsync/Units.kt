package io.github.pr0zak.avinoxsync

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** US units and 12-hour times everywhere in the app, whatever the phone's locale. */
object Units {
    const val KM_PER_MI = 1.609344
    private val US = Locale.US
    fun mi(km: Double) = km / KM_PER_MI
    fun ft(m: Double) = m / 0.3048
    fun mph(kmh: Double) = kmh / KM_PER_MI
    fun duration(s: Int): String = if (s >= 3600) "${s / 3600} h ${(s % 3600) / 60} min" else "${s / 60} min"
    fun monthYear(ms: Long): String = SimpleDateFormat("MMMM yyyy", US).format(Date(ms))
    fun weekdayDate(ms: Long): String = SimpleDateFormat("EEE, MMM d", US).format(Date(ms))
    fun time(ms: Long): String = SimpleDateFormat("h:mm a", US).format(Date(ms))
    fun timeSec(ms: Long): String = SimpleDateFormat("h:mm:ss a", US).format(Date(ms))
    fun date(ms: Long): String = SimpleDateFormat("MMM d, yyyy", US).format(Date(ms))
    fun dateTime(ms: Long): String = SimpleDateFormat("MMM d, h:mm a", US).format(Date(ms))
    fun fahrenheit(c: Float): String = "%.0f°F".format(US, c * 9f / 5f + 32f)
}
