package io.github.pr0zak.avinoxsync.store

import android.content.Context
import io.github.pr0zak.avinoxsync.Prefs
import io.github.pr0zak.avinoxsync.SecretStore
import io.github.pr0zak.avinoxsync.ride.Py
import io.github.pr0zak.avinoxsync.ride.RideParser
import io.github.pr0zak.avinoxsync.ride.RideStats
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Sends rides to a health server (POST /integrations/avinox/push): a
 * self-hosted health tracker that keys rides by the bike's ride number, so a
 * repeat replaces the ride there. Each ride is sent once, again when its
 * file changes.
 */
object HealthPush {
    data class Result(val pushed: Int, val failed: Int, val error: String? = null)

    const val LEDGER = "health_pushed"
    private const val OLD_LEDGER = "myvitals_pushed" // before app 0.14 // meta: JSON object "serial:ride_id" → raw sha pushed, plus the address
    private const val URL_KEY = "_url"

    // One push run at a time (sync and "Send all rides"), so neither
    // overwrites the other's ledger.
    private val lock = Mutex()

    fun configured(prefs: Prefs) = prefs.healthUrl.isNotBlank()

    /** Push rides not pushed yet (or changed since); [all] pushes every ride again. */
    suspend fun run(context: Context, all: Boolean = false): Result = withContext(Dispatchers.IO) {
        lock.withLock { runLocked(context, all) }
    }

    private suspend fun runLocked(context: Context, all: Boolean): Result {
        val prefs = Prefs(context)
        val base = prefs.healthUrl // read once: an edit mid-run does not split rides between hosts
        if (base.isBlank()) return Result(0, 0)
        if (!base.startsWith("http://") && !base.startsWith("https://")) return Result(0, 0, "The health server address must start with http:// or https://")
        val store = LocalStore(context)
        val dao = store.db.rides()
        // The sent list belongs to one health server address; a new address starts empty.
        val ledger = runCatching { JSONObject(dao.meta(LEDGER) ?: dao.meta(OLD_LEDGER) ?: "{}") }.getOrDefault(JSONObject())
            .takeIf { it.optString(URL_KEY) == base } ?: JSONObject().put(URL_KEY, base)
        val token = SecretStore(context).get(SecretStore.HEALTH_TOKEN)?.takeIf { SecretStore.isHeaderSafe(it) }
        var pushed = 0
        var failed = 0
        for (row in dao.rides().sortedBy { it.start }) {
            val k = "${row.serial}:${row.rideId}"
            if (!all && ledger.optString(k) == row.rawSha256) continue
            val payload = payload(store, row) ?: run { failed++; null } ?: continue
            val code = try {
                post(base, token, payload.toString())
            } catch (e: IOException) {
                return Result(pushed, failed + 1, "Health server unreachable")
            } catch (e: IllegalArgumentException) {
                return Result(pushed, failed + 1, "The health server address is not valid")
            }
            if (code in 200..299) {
                pushed++
                ledger.put(k, row.rawSha256)
                dao.putMeta(MetaRow(LEDGER, ledger.toString()))
            } else {
                failed++
                if (code == 401 || code == 403) return Result(pushed, failed, "The health server refused the token (HTTP $code)")
                // A wrong address or a server error: stop instead of trying every ride.
                if (code !in 400..499 || code == 404) return Result(pushed, failed, "Health server error (HTTP $code)")
            }
        }
        return Result(pushed, failed)
    }


    /** The ride as the health server expects it, from the ride's row and raw file. */
    internal fun payload(store: LocalStore, row: RideRow): JSONObject? {
        val f = store.rawFile(row.rawSha256)
        if (!f.exists()) return null
        val r = runCatching { RideParser.parse(f.readBytes(), row.sourceFile) }.getOrNull() ?: return null
        val s = RideStats.stored(r)
        fun r1(v: Double?) = v?.takeIf { it != 0.0 }?.let { Py.round(it, 1) }
        fun r0(v: Double?) = v?.takeIf { it != 0.0 }?.let { Py.roundInt(it) }
        val series = linkedMapOf<String, Any?>(
            "t" to s.map { it.timestamp },
            "distance_km" to s.map { it.distanceKm },
            "speed_kmh" to s.map { it.speed },
            "assist" to s.map { it.assist },
            "gear" to s.map { it.gear },
            "cadence" to s.map { it.cadence },
            "rider_power_w" to s.map { it.riderPower },
            "motor_power_w" to s.map { it.motorPower },
            "rider_torque_nm" to s.map { it.riderTorque },
            "motor_torque_nm" to s.map { it.motorTorque },
            "total_power_w" to s.map { it.totalPower },
            "total_torque_nm" to s.map { it.totalTorque },
            "altitude_m" to s.map { it.altitudeM },
            "gradient_pct" to s.map { it.gradientPct },
            "heart_rate" to s.map { it.heartRate },
            "battery_pct" to s.map { it.batteryPct },
            "temperature_c" to s.map { it.temperatureC },
            "lat" to s.map { it.latitude },
            "lon" to s.map { it.longitude },
        )
        val hr = s.filter { (it.heartRate ?: 0) > 30 && it.timestamp != null }
            .map { listOf(RideStats.iso(it.timestamp!!), it.heartRate) }
        val out = linkedMapOf<String, Any?>(
            "id" to row.id,
            "serial" to row.serial,
            "ride_id" to row.rideId,
            "start" to RideStats.iso(row.start),
            "end" to RideStats.iso(row.end),
            "duration_s" to row.durationS,
            "moving_time_s" to (row.movingTimeS.takeIf { it != 0 }?.toLong() ?: row.durationS),
            "distance_km" to Py.round(row.distanceKm, 3),
            "ascent_m" to Py.round(row.ascentM, 1),
            "descent_m" to Py.round(row.descentM, 1),
            "battery_start" to row.batteryStart,
            "battery_end" to row.batteryEnd,
            "battery_used_pct" to if (row.batteryStart != null && row.batteryEnd != null) row.batteryStart - row.batteryEnd else null,
            "odometer_end_km" to r1(row.odometerEndKm),
            "max_speed_kmh" to r1(row.maxSpeedKmh),
            "avg_speed_kmh" to r1(row.avgSpeedKmh),
            "avg_rider_power_w" to r0(row.avgRiderPowerW),
            "max_rider_power_w" to r0(row.maxRiderPowerW),
            "avg_motor_power_w" to r0(row.avgMotorPowerW),
            "max_motor_power_w" to r0(row.maxMotorPowerW),
            "avg_cadence" to r1(row.avgCadence),
            "max_heart_rate" to row.maxHeartRate,
            "avg_heart_rate" to r0(row.avgHeartRate),
            "rider_energy_kj" to r1(row.riderEnergyKj),
            "assist_seconds" to JSONObject(row.assistSeconds).let { o -> o.keys().asSequence().associateWith { o.getInt(it) } },
            "sample_count" to row.sampleCount,
            "track" to RideStats.track(s),
            "series" to series,
            "hr_samples" to hr,
        )
        return LocalApi.json(out) as JSONObject
    }

    private fun post(baseUrl: String, token: String?, body: String): Int {
        val conn = URL("${baseUrl.trimEnd('/')}/integrations/avinox/push").openConnection() as HttpURLConnection
        conn.requestMethod = "POST"
        conn.doOutput = true
        // A redirect would resend the token elsewhere, or turn the POST into a GET that "succeeds".
        conn.instanceFollowRedirects = false
        conn.connectTimeout = 10_000
        conn.readTimeout = 30_000
        conn.setRequestProperty("Content-Type", "application/json")
        token?.takeIf { it.isNotBlank() }?.let { conn.setRequestProperty("Authorization", "Bearer $it") }
        val bytes = body.toByteArray()
        conn.setFixedLengthStreamingMode(bytes.size)
        return try {
            conn.outputStream.use { it.write(bytes) }
            conn.responseCode
        } finally {
            conn.disconnect()
        }
    }
}
