package io.github.pr0zak.avinoxsync.store

import android.content.Context
import io.github.pr0zak.avinoxsync.Prefs
import io.github.pr0zak.avinoxsync.ride.Drain
import io.github.pr0zak.avinoxsync.ride.HrZones
import io.github.pr0zak.avinoxsync.ride.Fit
import io.github.pr0zak.avinoxsync.ride.RideParser
import io.github.pr0zak.avinoxsync.ride.RideStats
import io.github.pr0zak.avinoxsync.ride.RideSummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * The rides on this phone as the JSON the screens and the dashboard read
 * (`/api/rides`, `/api/rides/{id}`, `/api/latest`, `/api/hr-zones`). Built from the `rides` table and, for one
 * ride's charts and map, from its raw file.
 */
class LocalApi(context: Context, private val store: LocalStore = LocalStore(context)) {
    private val dao = store.db.rides()

    /** Every ride, newest first, as `/api/rides` lists them. */
    suspend fun rides(): List<JSONObject> = withContext(Dispatchers.IO) {
        dao.rides().sortedByDescending { it.start }.map { json(summary(it)) as JSONObject }
    }

    /** One ride as a FIT activity file: (file name, bytes); null when missing or unreadable. */
    suspend fun fit(id: Long): Pair<String, ByteArray>? = withContext(Dispatchers.IO) {
        val row = dao.ride(id) ?: return@withContext null
        val f = store.rawFile(row.rawSha256)
        if (!f.exists()) return@withContext null
        val r = runCatching { RideParser.parse(f.readBytes(), row.sourceFile) }.getOrNull() ?: return@withContext null
        val bytes = Fit.of(r) ?: return@withContext null
        "zevosync-${RideStats.iso(row.start).take(10)}-${row.rideId}.fit" to bytes
    }

    /** One ride with its track, series and battery drain, as `/api/rides/{id}`; null when missing or unreadable. */
    suspend fun ride(id: Long): JSONObject? = withContext(Dispatchers.IO) {
        val row = dao.ride(id) ?: return@withContext null
        val f = store.rawFile(row.rawSha256)
        if (!f.exists()) return@withContext null
        val r = runCatching { RideParser.parse(f.readBytes(), row.sourceFile) }.getOrNull() ?: return@withContext null
        val stored = RideStats.stored(r)
        val d = Drain.of(stored)
        val series = RideStats.series(stored).also { it["battery_drain_pct_per_km"] = d.perKm }
        val out = summary(row)
        out["track"] = RideStats.track(stored)
        out["series"] = series
        out["drain"] = linkedMapOf(
            "stretches" to d.stretches, "measured_pct" to d.measuredPct, "measured_km" to d.measuredKm,
        )
        json(out) as JSONObject
    }

    /**
     * Heart-rate zone bounds (bpm where zones 2..5 start): from the Max HR
     * setting, else the highest heart rate in the stored rides; empty when
     * neither is known.
     */
    suspend fun hrBounds(prefs: Prefs): List<Int> = withContext(Dispatchers.IO) {
        val max = prefs.hrMax.takeIf { it > 0 } ?: observedMaxHr()
        if (max == null || max <= 0) emptyList() else HrZones.bounds(max).map { it.toInt() }
    }

    /** Highest heart rate in any stored ride, or null. */
    suspend fun observedMaxHr(): Int? = withContext(Dispatchers.IO) {
        dao.rides().mapNotNull { row ->
            runCatching { JSONObject(row.hrCounts).keys().asSequence().mapNotNull { it.toIntOrNull() }.maxOrNull() }.getOrNull()
        }.maxOrNull()
    }

    /**
     * The bike's last known state, as `/api/latest`: the newest ride's end,
     * or the live Bluetooth battery reading when that is newer. Null when
     * there are no rides.
     */
    suspend fun latest(prefs: Prefs): JSONObject? = withContext(Dispatchers.IO) {
        val row = dao.rides().maxByOrNull { it.start } ?: return@withContext null
        val endMs = row.end * 1000
        val live = prefs.lastLiveBattery in 0..100 && prefs.lastLiveAt > endMs
        val liveAt = RideStats.iso(prefs.lastLiveAt / 1000)
        val summary = summary(row)
        // The dashboard's "Phone" card: this phone's own last sync.
        val lastSync = if (prefs.lastSyncAt > 0) linkedMapOf(
            "at" to RideStats.iso(prefs.lastSyncAt / 1000),
            "mode" to "bike",
            "message" to prefs.lastResult.substringAfter(" — "),
            "failed" to 0, "sent" to 0, "already_sent" to 0, "rides_on_phone" to dao.count(),
        ) else null
        json(linkedMapOf(
            "last_sync" to lastSync,
            "as_of" to RideStats.iso(row.end),
            "serial" to row.serial,
            "battery_pct" to if (live) prefs.lastLiveBattery.toLong() else row.batteryEnd?.toLong(),
            "battery_source" to if (live) "live" else "last_ride",
            "battery_at" to if (live) liveAt else RideStats.iso(row.end),
            "odometer_km" to summary["odometer_end_km"],
            "last_ride" to summary,
        )) as JSONObject
    }

    private fun summary(row: RideRow): LinkedHashMap<String, Any?> = RideStats.apiSummary(
        row.id, row.rideId, row.serial, row.start, row.end, row.durationS,
        RideSummary(
            distanceKm = row.distanceKm, ascentM = row.ascentM, descentM = row.descentM,
            batteryStart = row.batteryStart, batteryEnd = row.batteryEnd, odometerEndKm = row.odometerEndKm,
            maxSpeedKmh = row.maxSpeedKmh, avgRiderPowerW = row.avgRiderPowerW, avgMotorPowerW = row.avgMotorPowerW,
            maxHeartRate = row.maxHeartRate, avgHeartRate = row.avgHeartRate, riderEnergyKj = row.riderEnergyKj,
            movingTimeS = row.movingTimeS, avgSpeedKmh = row.avgSpeedKmh, avgCadence = row.avgCadence,
            maxRiderPowerW = row.maxRiderPowerW, maxMotorPowerW = row.maxMotorPowerW,
            assistSeconds = JSONObject(row.assistSeconds).let { o ->
                o.keys().asSequence().associateWith { o.getInt(it) }.toSortedMap()
            },
            sampleCount = row.sampleCount,
        ),
    )

    companion object {
        /** Maps and lists to org.json, keeping nulls (as JSON null) and turning non-finite numbers into null. */
        fun json(v: Any?): Any = when (v) {
            null -> JSONObject.NULL
            is Map<*, *> -> JSONObject().also { o -> for ((k, x) in v) o.put(k.toString(), json(x)) }
            is List<*> -> JSONArray().also { a -> for (x in v) a.put(json(x)) }
            is Double -> if (v.isFinite()) v else JSONObject.NULL
            is Float -> if (v.isFinite()) v.toDouble() else JSONObject.NULL
            else -> v
        }
    }
}
