package io.github.pr0zak.avinoxsync.store

import android.content.Context
import io.github.pr0zak.avinoxsync.BuildConfig
import io.github.pr0zak.avinoxsync.Prefs
import io.github.pr0zak.avinoxsync.ride.Fit
import io.github.pr0zak.avinoxsync.ride.RideParser
import io.github.pr0zak.avinoxsync.ride.RideStats
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * One file with every ride: the zip used by Export/Import (and, later, the
 * Drive backup).
 *
 *   meta.json              format, version, export time, non-secret settings
 *                          (suspension setup, Max HR). Never a key or token.
 *   raw/<serial>_<n>.proto each ride's file as the bike wrote it
 *   gpx/<date>_<n>.gpx     the track, for other apps (ignored on import)
 *   fit/<date>_<n>.fit     the ride as a FIT activity, for Garmin Connect and
 *                          other apps (ignored on import)
 *
 * Import treats the zip as untrusted: only `meta.json` and `raw/<name>.proto`
 * are read, by name and never written to disk under that name; each entry is
 * capped at 32 MB, the whole zip at 500 MB and 5,000 entries; every ride file
 * goes through the normal ingest (parsed before anything is stored, merged
 * by content and by bike serial and ride number). Nothing on the phone is
 * deleted. Settings in the file are returned to the caller, which applies
 * them only after the user confirms.
 */
object Archive {
    const val FORMAT = "avinox-rides"
    const val VERSION = 1
    private const val MAX_ENTRY = 32L * 1024 * 1024
    private const val MAX_TOTAL = 500L * 1024 * 1024
    private const val MAX_ENTRIES = 5_000
    private val RAW_NAME = Regex("""^raw/[A-Za-z0-9_.\-]{1,100}\.proto$""")

    data class ExportResult(val rides: Int, val gpx: Int, val fit: Int)

    data class Settings(val suspensionJson: String?, val hrMax: Int?) {
        val any get() = suspensionJson != null || hrMax != null
    }

    data class ImportResult(
        val stored: Int, val updated: Int, val same: Int, val skipped: Int,
        val settings: Settings?, val error: String? = null,
    ) {
        val message: String get() = error ?: buildString {
            append(if (stored == 1) "1 new ride" else "$stored new rides")
            if (updated > 0) append(", $updated updated")
            if (same > 0) append(", $same already on the phone")
            if (skipped > 0) append(", $skipped files not read")
        }
    }

    class BadArchive(message: String) : Exception(message)

    suspend fun export(context: Context, out: OutputStream, gpx: Boolean = true, store: LocalStore = LocalStore(context)): ExportResult = withContext(Dispatchers.IO) {
        val prefs = Prefs(context)
        val rows = store.db.rides().rides().sortedBy { it.start }
        var rides = 0
        var tracks = 0
        var fits = 0
        ZipOutputStream(out).use { zip ->
            val settings = JSONObject()
            prefs.suspensionJson.takeIf { it.isNotBlank() }?.let { runCatching { settings.put("suspension", JSONObject(it)) } }
            if (prefs.hrMax > 0) settings.put("hr_max", prefs.hrMax)
            val meta = JSONObject()
                .put("format", FORMAT)
                .put("version", VERSION)
                .put("exported_at", RideStats.iso(System.currentTimeMillis() / 1000))
                .put("app_version", BuildConfig.VERSION_NAME)
                .put("rides", rows.size)
                .put("settings", settings)
            zip.putNextEntry(ZipEntry("meta.json"))
            zip.write(meta.toString(2).toByteArray())
            zip.closeEntry()
            for (row in rows) {
                val f = store.rawFile(row.rawSha256)
                if (!f.exists()) continue
                val data = f.readBytes()
                val base = "${row.serial.filter { it.isLetterOrDigit() }}_${row.rideId}"
                zip.putNextEntry(ZipEntry("raw/$base.proto").apply { time = row.end * 1000 })
                zip.write(data)
                zip.closeEntry()
                rides++
                if (gpx) {
                    val r = runCatching { RideParser.parse(data, row.sourceFile) }.getOrNull() ?: continue
                    val day = RideStats.iso(row.start).take(10)
                    Gpx.of(r, "Ride ${row.rideId}")?.let { g ->
                        zip.putNextEntry(ZipEntry("gpx/${day}_${row.rideId}.gpx").apply { time = row.end * 1000 })
                        zip.write(g.toByteArray())
                        zip.closeEntry()
                        tracks++
                    }
                    Fit.of(r)?.let { f ->
                        zip.putNextEntry(ZipEntry("fit/${day}_${row.rideId}.fit").apply { time = row.end * 1000 })
                        zip.write(f)
                        zip.closeEntry()
                        fits++
                    }
                }
            }
        }
        ExportResult(rides, tracks, fits)
    }

    suspend fun import(context: Context, input: InputStream, store: LocalStore = LocalStore(context)): ImportResult = withContext(Dispatchers.IO) {
        var stored = 0
        var updated = 0
        var same = 0
        var skipped = 0
        var settings: Settings? = null
        var sawMeta = false
        var entries = 0
        var total = 0L
        try {
            ZipInputStream(input).use { zip ->
                while (true) {
                    val e = zip.nextEntry ?: break
                    if (++entries > MAX_ENTRIES) throw BadArchive("The file has more than $MAX_ENTRIES entries.")
                    val name = e.name
                    val wanted = !e.isDirectory && (name == "meta.json" || RAW_NAME.matches(name))
                    // Every entry is read through here, even one that is skipped: closing an
                    // entry unread would still inflate all of it, with no limit.
                    if (!wanted) { total += discard(zip, MAX_TOTAL - total); zip.closeEntry(); continue }
                    val bytes = readCapped(zip, MAX_ENTRY)
                    if (bytes == null) {
                        skipped++
                        total += MAX_ENTRY + discard(zip, MAX_TOTAL - total - MAX_ENTRY)
                        zip.closeEntry()
                        continue
                    }
                    zip.closeEntry()
                    total += bytes.size
                    if (total > MAX_TOTAL) throw BadArchive("The file holds more than 500 MB.")
                    if (name == "meta.json") {
                        sawMeta = true
                        settings = parseMeta(bytes)
                        continue
                    }
                    try {
                        when (store.ingest(bytes, name.removePrefix("raw/")).status) {
                            "stored" -> stored++
                            "updated" -> updated++
                            else -> same++ // duplicate, or an older shorter copy
                        }
                    } catch (e: RideParser.FormatException) {
                        skipped++
                    }
                }
            }
        } catch (e: BadArchive) {
            return@withContext ImportResult(stored, updated, same, skipped, null, e.message)
        } catch (e: java.util.zip.ZipException) {
            // Android 14+ refuses entry names with ".." or a leading "/" here (zip path traversal).
            val why = if (e.message?.contains("path", ignoreCase = true) == true) "The file has an entry with an unsafe name; nothing more was read."
                else "Not a readable zip file."
            return@withContext ImportResult(stored, updated, same, skipped, null, why)
        }
        if (!sawMeta && stored + updated + same == 0) {
            return@withContext ImportResult(0, 0, 0, skipped, null, "Not an Avinox rides file.")
        }
        ImportResult(stored, updated, same, skipped, settings?.takeIf { it.any })
    }

    /** Applies settings read from a file (after the user confirmed). */
    fun applySettings(context: Context, s: Settings) {
        val prefs = Prefs(context)
        s.suspensionJson?.let { prefs.suspensionJson = it }
        s.hrMax?.let { prefs.hrMax = it }
    }

    private fun parseMeta(bytes: ByteArray): Settings? {
        val o = runCatching { JSONObject(String(bytes, Charsets.UTF_8)) }.getOrNull() ?: return null
        if (o.optString("format") != FORMAT) return null
        val s = o.optJSONObject("settings") ?: return null
        val susp = s.optJSONObject("suspension")?.takeIf { io.github.pr0zak.avinoxsync.isValidSuspension(it) }?.toString()
        val hr = if (s.has("hr_max")) s.optInt("hr_max", 0).takeIf { it in 100..250 } else null
        return Settings(susp, hr)
    }

    /** Reads and drops the rest of an entry; refuses the file when it runs past [budget] bytes. */
    private fun discard(input: InputStream, budget: Long): Long {
        val buf = ByteArray(64 * 1024)
        var n = 0L
        while (true) {
            val r = input.read(buf)
            if (r < 0) return n
            n += r
            if (n > budget) throw BadArchive("The file holds more than 500 MB.")
        }
    }

    /** The entry's bytes, or null when it is larger than [cap] (read no further than the cap). */
    private fun readCapped(input: InputStream, cap: Long): ByteArray? {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(64 * 1024)
        var n = 0L
        while (true) {
            val r = input.read(buf)
            if (r < 0) break
            n += r
            if (n > cap) return null
            out.write(buf, 0, r)
        }
        return out.toByteArray()
    }
}

/** A ride's track as GPX 1.1 (time, elevation, heart rate). Null when it has no positions. */
object Gpx {
    fun of(r: io.github.pr0zak.avinoxsync.ride.Ride, name: String): String? {
        val pts = RideStats.stored(r).filter { it.latitude != null && it.longitude != null }
        if (pts.isEmpty()) return null
        val sb = StringBuilder()
        sb.append("""<?xml version="1.0" encoding="UTF-8"?>""").append('\n')
        sb.append("""<gpx version="1.1" creator="ZevoSync" xmlns="http://www.topografix.com/GPX/1/1" """)
        sb.append("""xmlns:gpxtpx="http://www.garmin.com/xmlschemas/TrackPointExtension/v1">""").append('\n')
        sb.append("<trk><name>").append(name).append("</name><type>cycling</type><trkseg>\n")
        for (s in pts) {
            sb.append("""<trkpt lat="${"%.7f".format(java.util.Locale.ROOT, s.latitude)}" lon="${"%.7f".format(java.util.Locale.ROOT, s.longitude)}">""")
            s.altitudeM?.let { sb.append("<ele>").append("%.1f".format(java.util.Locale.ROOT, it)).append("</ele>") }
            s.timestamp?.let { sb.append("<time>").append(RideStats.iso(it).replace("+00:00", "Z")).append("</time>") }
            s.heartRate?.takeIf { it > 0 }?.let {
                sb.append("<extensions><gpxtpx:TrackPointExtension><gpxtpx:hr>").append(it)
                    .append("</gpxtpx:hr></gpxtpx:TrackPointExtension></extensions>")
            }
            sb.append("</trkpt>\n")
        }
        sb.append("</trkseg></trk></gpx>\n")
        return sb.toString()
    }
}
