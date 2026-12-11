package io.github.pr0zak.avinoxsync.store

import android.content.Context
import androidx.room.withTransaction
import io.github.pr0zak.avinoxsync.ride.Ride
import io.github.pr0zak.avinoxsync.ride.RideParser
import io.github.pr0zak.avinoxsync.ride.RideStats
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/**
 * Rides stored on the phone: every ride file received (from Avinox Ride's
 * folder or the bike) is kept, parsed and summarized here first, with or
 * without a server. The server path mirrors backend/src/avinox/service.py:
 * same de-duplication by content, same "one ride per (serial, ride id), the
 * newest file wins", same rebuild when the parser changes.
 */
class LocalStore(
    context: Context,
    internal val db: RideDb = RideDb.get(context),
    rawDir: File? = null,
) {
    private val dao = db.rides()
    private val appContext = context.applicationContext ?: context
    private val rawDir: File by lazy { rawDir ?: File(appContext.filesDir, "raw") }

    data class IngestResult(val status: String, val rideId: Long?, val serial: String?)

    fun rawFile(sha: String): File = File(rawDir, "$sha.proto")

    /**
     * Store one ride file. "stored" for a new ride, "updated" when it
     * replaces an older file of the same ride, "older" when it is a shorter
     * copy of a ride already stored (kept, not used, not uploaded),
     * "duplicate" when these exact bytes were received before. Throws RideParser.FormatException for a
     * file that is not a ride (nothing is stored then).
     */
    suspend fun ingest(
        data: ByteArray,
        sourceFile: String?,
        now: Long = System.currentTimeMillis(),
    ): IngestResult =
        withContext(Dispatchers.IO) {
            lock.withLock {
                val sha = sha256(data)
                dao.raw(sha)?.let { old ->
                    keepRaw(sha, data) // in case the file went missing
                    return@withLock IngestResult("duplicate", old.rideId, old.serial)
                }
                val r = RideParser.parse(data, sourceFile)
                val fresh = keepRaw(sha, data)
                val status = try {
                    db.withTransaction {
                        val old = dao.ride(r.serial, r.rideId)
                        if (old != null && r.samples.size < old.sampleCount) {
                            // An older, shorter copy of a ride already stored in
                            // full (e.g. Avinox Ride's file from mid-ride): keep
                            // the longer one and do not send this to the server,
                            // where it would replace the full ride.
                            dao.insertRaw(
                                RawFileRow(sha, r.serial, r.rideId, data.size.toLong(), sourceFile, now,
                                    notSent = "shorter than the stored file"),
                            )
                            "older"
                        } else {
                            save(r, sha, sourceFile)
                            dao.insertRaw(
                                RawFileRow(sha, r.serial, r.rideId, data.size.toLong(), sourceFile, now),
                            )
                            if (old != null) "updated" else "stored"
                        }
                    }
                } catch (e: Exception) {
                    if (fresh) rawFile(sha).delete() // no row points to it
                    throw e
                }
                IngestResult(status, r.rideId, r.serial)
            }
        }

    /** Ride numbers stored on the phone. */
    suspend fun rideIds(): Set<Long> = dao.rideIds().toSet()

    suspend fun count(): Int = dao.count()




    /**
     * Rebuild every ride whose summary came from an older parser, from its
     * raw file. Rides whose raw file is missing are left as they are.
     * Returns the number rebuilt.
     */
    suspend fun rebuildIfParserChanged(): Int = withContext(Dispatchers.IO) {
        lock.withLock {
            var rebuilt = 0
            for (row in dao.ridesNotAt(RideParser.PARSER_VERSION)) {
                val f = rawFile(row.rawSha256)
                if (!f.exists()) continue
                val r = runCatching { RideParser.parse(f.readBytes(), row.sourceFile) }.getOrNull() ?: continue
                db.withTransaction { save(r, row.rawSha256, row.sourceFile) }
                rebuilt++
            }
            rebuilt
        }
    }

    /** Insert or replace the ride's summary; true when it replaced one. */
    private suspend fun save(r: Ride, sha: String, sourceFile: String?): Boolean {
        val s = RideStats.summarize(r)
        val stored = RideStats.stored(r)
        val old = dao.ride(r.serial, r.rideId)
        val row = RideRow(
            id = old?.id ?: 0,
            serial = r.serial,
            rideId = r.rideId,
            start = r.start,
            end = r.end,
            durationS = r.durationS,
            rawSha256 = sha,
            sourceFile = sourceFile ?: old?.sourceFile,
            parserVersion = RideParser.PARSER_VERSION,
            distanceKm = s.distanceKm,
            ascentM = s.ascentM,
            descentM = s.descentM,
            batteryStart = s.batteryStart,
            batteryEnd = s.batteryEnd,
            odometerEndKm = s.odometerEndKm,
            maxSpeedKmh = s.maxSpeedKmh,
            avgRiderPowerW = s.avgRiderPowerW,
            avgMotorPowerW = s.avgMotorPowerW,
            maxHeartRate = s.maxHeartRate,
            avgHeartRate = s.avgHeartRate,
            riderEnergyKj = s.riderEnergyKj,
            movingTimeS = s.movingTimeS,
            avgSpeedKmh = s.avgSpeedKmh,
            avgCadence = s.avgCadence,
            maxRiderPowerW = s.maxRiderPowerW,
            maxMotorPowerW = s.maxMotorPowerW,
            assistSeconds = JSONObject(s.assistSeconds as Map<*, *>).toString(),
            sampleCount = s.sampleCount,
            storedCount = stored.size,
            hrCounts = JSONObject(RideStats.hrCounts(stored).mapKeys { it.key.toString() } as Map<*, *>).toString(),
            fieldCounts = JSONObject(RideStats.fieldCounts(stored) as Map<*, *>).toString(),
        )
        if (old == null) dao.insert(row) else dao.update(row)
        return old != null
    }

    /**
     * Write atomically: a half-written file never takes the final name.
     * True when the file was written now (false when it was already there).
     */
    private fun keepRaw(sha: String, data: ByteArray): Boolean {
        val f = rawFile(sha)
        if (f.exists() && f.length() == data.size.toLong()) return false
        rawDir.mkdirs()
        val tmp = File(rawDir, "$sha.tmp")
        try {
            tmp.outputStream().use { out ->
                out.write(data)
                out.fd.sync()
            }
            if (!tmp.renameTo(f)) throw java.io.IOException("could not save ride file $sha")
        } catch (e: Exception) {
            tmp.delete()
            throw e
        }
        return true
    }

    companion object {
        // One writer at a time across every LocalStore (worker, Sync now).
        private val lock = Mutex()

        fun sha256(data: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(data).joinToString("") { String.format(java.util.Locale.ROOT, "%02x", it) }
    }
}
