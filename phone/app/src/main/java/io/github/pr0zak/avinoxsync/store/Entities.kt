package io.github.pr0zak.avinoxsync.store

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * One ride, as summarized from its current raw file. The samples are not
 * stored: the raw file is kept (see [RawFileRow]) and read again for charts
 * and the map, so a parser change only needs the summaries rebuilt.
 */
@Entity(
    tableName = "rides",
    indices = [Index(value = ["serial", "ride_id"], unique = true), Index(value = ["start"])],
)
data class RideRow(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val serial: String,
    @ColumnInfo(name = "ride_id") val rideId: Long,
    /** Epoch seconds, UTC. */
    val start: Long,
    val end: Long,
    @ColumnInfo(name = "duration_s") val durationS: Long,
    /** The raw file this summary was built from. */
    @ColumnInfo(name = "raw_sha256") val rawSha256: String,
    @ColumnInfo(name = "source_file") val sourceFile: String?,
    @ColumnInfo(name = "parser_version") val parserVersion: Int,
    @ColumnInfo(name = "distance_km") val distanceKm: Double,
    @ColumnInfo(name = "ascent_m") val ascentM: Double,
    @ColumnInfo(name = "descent_m") val descentM: Double,
    @ColumnInfo(name = "battery_start") val batteryStart: Int?,
    @ColumnInfo(name = "battery_end") val batteryEnd: Int?,
    @ColumnInfo(name = "odometer_end_km") val odometerEndKm: Double?,
    @ColumnInfo(name = "max_speed_kmh") val maxSpeedKmh: Double?,
    @ColumnInfo(name = "avg_rider_power_w") val avgRiderPowerW: Double?,
    @ColumnInfo(name = "avg_motor_power_w") val avgMotorPowerW: Double?,
    @ColumnInfo(name = "max_heart_rate") val maxHeartRate: Int?,
    @ColumnInfo(name = "avg_heart_rate") val avgHeartRate: Double?,
    @ColumnInfo(name = "rider_energy_kj") val riderEnergyKj: Double?,
    @ColumnInfo(name = "moving_time_s") val movingTimeS: Int,
    @ColumnInfo(name = "avg_speed_kmh") val avgSpeedKmh: Double?,
    @ColumnInfo(name = "avg_cadence") val avgCadence: Double?,
    @ColumnInfo(name = "max_rider_power_w") val maxRiderPowerW: Double?,
    @ColumnInfo(name = "max_motor_power_w") val maxMotorPowerW: Double?,
    /** JSON object: assist level (as text) → moving seconds. */
    @ColumnInfo(name = "assist_seconds") val assistSeconds: String,
    @ColumnInfo(name = "sample_count") val sampleCount: Int,
    /** Samples kept for charts (with a time), as the server stores them. */
    @ColumnInfo(name = "stored_count") val storedCount: Int,
    /** JSON object: bpm → samples, for heart-rate zones at any max HR. */
    @ColumnInfo(name = "hr_counts") val hrCounts: String,
    /** JSON object: channel → samples carrying it ("What the bike records"). */
    @ColumnInfo(name = "field_counts") val fieldCounts: String,
)

/**
 * Every distinct ride file received, by content. The file itself is in
 * `files/raw/<sha256>.proto`. [uploadedAt] is null until the server has it;
 * files with [notSent] set are not tried again.
 */
@Entity(
    tableName = "raw_files",
    indices = [Index(value = ["serial", "ride_id"]), Index(value = ["uploaded_at", "received_at"])],
)
data class RawFileRow(
    @PrimaryKey val sha256: String,
    val serial: String,
    @ColumnInfo(name = "ride_id") val rideId: Long,
    @ColumnInfo(name = "size_bytes") val sizeBytes: Long,
    /** File name as received ("cloud_ride_rec_….proto", "bike:…"). */
    @ColumnInfo(name = "source_file") val sourceFile: String?,
    /** Epoch milliseconds. */
    @ColumnInfo(name = "received_at") val receivedAt: Long,
    @ColumnInfo(name = "uploaded_at") val uploadedAt: Long? = null,
    /**
     * Why this file is not sent to the server, or null: "server refused
     * (HTTP 413)", or "shorter than the stored file" (an older copy of a ride
     * the phone already has in full). Cleared by "Resend all rides".
     */
    @ColumnInfo(name = "not_sent") val notSent: String? = null,
)

/** Small settings and state (key → text), like the server's `meta` table. */
@Entity(tableName = "meta")
data class MetaRow(@PrimaryKey val key: String, val value: String)
