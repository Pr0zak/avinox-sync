package io.github.pr0zak.avinoxsync.store

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.pr0zak.avinoxsync.ride.RideParser
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream

/** Runs on a phone: the ride store with Room and real files, on synthetic rides. */
@RunWith(AndroidJUnit4::class)
class LocalStoreTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var db: RideDb
    private lateinit var store: LocalStore

    private lateinit var dir: java.io.File

    @Before fun open() {
        db = Room.inMemoryDatabaseBuilder(context, RideDb::class.java).build()
        dir = java.io.File(context.cacheDir, "test-raw-${System.nanoTime()}")
        store = LocalStore(context, db, dir)
    }

    @After fun close() {
        db.close()
        dir.deleteRecursively()
    }




    @Test fun local_api_gives_the_dashboard_shapes() = runTest {
        store.ingest(ride(701, start = 1_760_000_000), "a.proto")
        store.ingest(ride(702, start = 1_760_100_000), "b.proto")
        val api = LocalApi(context, store)
        val list = api.rides()
        assertEquals(listOf(702L, 701L), list.map { it.getLong("ride_id") }) // newest first
        val id = list[0].getLong("id")
        val d = api.ride(id)!!
        for (k in listOf("track", "series", "drain", "distance_km", "battery_pct_per_km")) assertTrue(k, d.has(k))
        val series = d.getJSONObject("series")
        assertEquals(series.getJSONArray("t").length(), series.getJSONArray("battery_drain_pct_per_km").length())
        assertTrue(d.isNull("max_heart_rate") || d.get("max_heart_rate") is Number)
        assertEquals(null, api.ride(999_999))
        val latest = api.latest(io.github.pr0zak.avinoxsync.Prefs(context))!!
        assertEquals(702L, latest.getJSONObject("last_ride").getLong("ride_id"))
    }

    private fun otherStore(): Pair<LocalStore, RideDb> {
        val db2 = Room.inMemoryDatabaseBuilder(context, RideDb::class.java).build()
        return LocalStore(context, db2, java.io.File(context.cacheDir, "test-raw2-${System.nanoTime()}")) to db2
    }

    private fun zip(vararg entries: Pair<String, ByteArray>): ByteArray {
        val bos = java.io.ByteArrayOutputStream()
        java.util.zip.ZipOutputStream(bos).use { z ->
            for ((n, b) in entries) { z.putNextEntry(java.util.zip.ZipEntry(n)); z.write(b); z.closeEntry() }
        }
        return bos.toByteArray()
    }

    @Test fun export_then_import_into_an_empty_phone() = runTest {
        store.ingest(ride(801), "a.proto"); store.ingest(ride(802), "b.proto")
        val bos = java.io.ByteArrayOutputStream()
        val ex = Archive.export(context, bos, gpx = true, store = store)
        assertEquals(2, ex.rides)
        val (other, db2) = otherStore()
        try {
            val r = Archive.import(context, java.io.ByteArrayInputStream(bos.toByteArray()), other)
            assertEquals(null, r.error)
            assertEquals(2, r.stored)
            assertEquals(setOf(801L, 802L), other.rideIds())
            // Again: nothing new, nothing removed.
            val again = Archive.import(context, java.io.ByteArrayInputStream(bos.toByteArray()), other)
            assertEquals(0, again.stored); assertEquals(2, again.same)
            assertEquals(2, other.count())
        } finally { db2.close() }
    }

    @Test fun import_reads_only_rides_and_meta() = runTest {
        val good = ride(811)
        // Names that climb out of the folder: the whole file is refused.
        for (evil in listOf("../evil.proto", "raw/../../evil.proto", "/abs/raw/x.proto")) {
            val r = Archive.import(context, java.io.ByteArrayInputStream(zip(evil to ride(812), "raw/good.proto" to good)), store)
            assertTrue(evil, r.error != null || store.rideIds() == setOf(811L))
            assertFalse(evil, 812L in store.rideIds())
        }
        val data = zip(
            "raw/sub/dir.proto" to ride(815),
            "other/x.proto" to ride(816),
            "raw/notaride.proto" to ByteArray(500) { 7 },
            "raw/good.proto" to good,
            "meta.json" to """{"format":"avinox-rides","settings":{"hr_max":185,"suspension":{"fork":{},"shock":{}}}}""".toByteArray(),
        )
        val r = Archive.import(context, java.io.ByteArrayInputStream(data), store)
        assertEquals(setOf(811L), store.rideIds())
        assertEquals(1, r.skipped) // the file that is not a ride
        assertEquals(185, r.settings?.hrMax)
        assertTrue(r.settings?.suspensionJson != null)
    }

    @Test fun import_refuses_junk() = runTest {
        val notZip = Archive.import(context, java.io.ByteArrayInputStream(ByteArray(100) { 1 }), store)
        assertTrue(notZip.error != null)
        val empty = Archive.import(context, java.io.ByteArrayInputStream(zip("readme.txt" to "hi".toByteArray())), store)
        assertEquals("Not an Avinox rides file.", empty.error)
        val badSettings = Archive.import(context, java.io.ByteArrayInputStream(
            zip("meta.json" to """{"format":"avinox-rides","settings":{"hr_max":9999}}""".toByteArray(), "raw/a.proto" to ride(821))), store)
        assertEquals(null, badSettings.settings) // an out-of-range Max HR is ignored
        assertEquals(0, store.count() - 1)
    }

    @Test fun an_oversized_entry_is_skipped_without_reading_it_all() = runTest {
        val big = ByteArray(33 * 1024 * 1024) // 33 MB of zeros: tiny compressed
        val r = Archive.import(context, java.io.ByteArrayInputStream(zip("raw/big.proto" to big, "raw/ok.proto" to ride(831))), store)
        assertEquals(1, r.skipped)
        assertEquals(1, r.stored)
    }

    // --- a tiny ride-file writer -------------------------------------------
    private fun varint(out: ByteArrayOutputStream, v: Long) {
        var x = v
        while (true) {
            if (x and 0x7FL.inv() == 0L) { out.write(x.toInt()); return }
            out.write(((x and 0x7F) or 0x80).toInt()); x = x ushr 7
        }
    }

    private fun field(out: ByteArrayOutputStream, n: Int, v: Long) { varint(out, n.toLong() shl 3); varint(out, v) }

    /** A ride of [n] seconds at 18 km/h, battery stepping down, HR 120-139. */
    private fun ride(rideId: Long, n: Int = 600, start: Long = 1_760_000_000, extra: Int = 0): ByteArray {
        val h = ByteArray(RideParser.HEADER_SIZE)
        fun le32(p: Int, v: Long) { for (i in 0 until 4) h[p + i] = ((v ushr (8 * i)) and 0xFF).toByte() }
        le32(0, 0xA5A5A5A5L); le32(6, rideId); le32(10, start); le32(14, start + n)
        le32(22, 40.5f.toRawBits().toLong()); le32(26, 38.0f.toRawBits().toLong())
        "TESTSERIAL0001".toByteArray().copyInto(h, 110)
        val out = ByteArrayOutputStream()
        out.write(h)
        for (i in 0 until n + extra) {
            val p = ByteArrayOutputStream()
            field(p, 7, 1800); field(p, 8, 2); field(p, 13, 15000)
            field(p, 23, (i * 5).toLong()); field(p, 51, (120 + i % 20).toLong())
            field(p, 71, (90 - i / 100).toLong()); field(p, 72, start + i)
            val b = p.toByteArray()
            out.write(0xEB); out.write(0x02); out.write(b.size and 0xFF); out.write(b.size shr 8)
            out.write(b); out.write(0); out.write(0)
        }
        return out.toByteArray()
    }
    // -----------------------------------------------------------------------

    @Test fun stores_once_and_deduplicates() = runTest {
        val data = ride(501)
        assertEquals("stored", store.ingest(data, "a.proto").status)
        assertEquals("duplicate", store.ingest(data, "a.proto").status)
        assertEquals(1, store.count())
        assertEquals(setOf(501L), store.rideIds())
        val sha = LocalStore.sha256(data)
        assertTrue(store.rawFile(sha).exists())
        assertEquals(data.size.toLong(), store.rawFile(sha).length())

        val row = db.rides().ride("TESTSERIAL0001", 501)!!
        assertEquals(600L, row.durationS)
        assertEquals(2.995, row.distanceKm, 1e-9)
        assertEquals(90, row.batteryStart)
        assertEquals(85, row.batteryEnd)
        assertEquals(600, row.movingTimeS)
        assertEquals(600, row.storedCount)
        assertEquals(30, JSONObject(row.hrCounts).getInt("120"))
        assertEquals(600, JSONObject(row.fieldCounts).getInt("speed_kmh"))
        assertEquals(0, JSONObject(row.fieldCounts).getInt("latitude"))
        assertEquals("{\"2\":600}", row.assistSeconds)
        assertEquals(RideParser.PARSER_VERSION, row.parserVersion)
    }

    @Test fun a_newer_file_of_the_same_ride_replaces_it() = runTest {
        store.ingest(ride(502, n = 300), "early.proto")
        val id = db.rides().ride("TESTSERIAL0001", 502)!!.id
        assertEquals("updated", store.ingest(ride(502, n = 300, extra = 100), "later.proto").status)
        val row = db.rides().ride("TESTSERIAL0001", 502)!!
        assertEquals(id, row.id) // same ride, same id
        assertEquals(400, row.sampleCount)
        assertEquals("later.proto", row.sourceFile)
        assertEquals(1, store.count())
    }


    @Test fun not_a_ride_stores_nothing() = runTest {
        val junk = ByteArray(400) { 7 }
        assertThrows(RideParser.FormatException::class.java) { kotlinx.coroutines.runBlocking { store.ingest(junk, "junk") } }
        assertEquals(0, store.count())
        assertFalse(store.rawFile(LocalStore.sha256(junk)).exists())
    }

    @Test fun rebuild_after_a_parser_change() = runTest {
        store.ingest(ride(505), "a.proto")
        db.openHelper.writableDatabase.execSQL("UPDATE rides SET parser_version = 1, distance_km = 0")
        assertEquals(1, store.rebuildIfParserChanged())
        val row = db.rides().ride("TESTSERIAL0001", 505)!!
        assertEquals(RideParser.PARSER_VERSION, row.parserVersion)
        assertEquals(2.995, row.distanceKm, 1e-9)
        assertEquals(0, store.rebuildIfParserChanged())
    }

    @Test fun meta_values() = runTest {
        val dao = db.rides()
        assertNull(dao.meta("hr_max"))
        dao.putMeta(MetaRow("hr_max", "185"))
        assertEquals("185", dao.meta("hr_max"))
        dao.deleteMeta("hr_max")
        assertNull(dao.meta("hr_max"))
        assertNotNull(dao.rides())
    }

    @Test fun an_older_shorter_copy_does_not_replace_the_ride() = runTest {
        val full = ride(701, n = 300, extra = 100)
        val early = ride(701, n = 300)
        store.ingest(full, "bike:701")
        assertEquals("older", store.ingest(early, "cloud_ride_rec_TESTSERIAL0001_701.proto").status)
        val row = db.rides().ride("TESTSERIAL0001", 701)!!
        assertEquals(400, row.sampleCount)
        assertEquals(LocalStore.sha256(full), row.rawSha256)
        // The shorter copy is stored as a duplicate; the ride keeps the full file.
        assertEquals("duplicate", store.ingest(early, "again").status)
    }




}
