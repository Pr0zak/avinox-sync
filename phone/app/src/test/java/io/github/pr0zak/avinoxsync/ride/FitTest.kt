package io.github.pr0zak.avinoxsync.ride

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.time.ZoneOffset

/** Synthetic rides only, so CI needs no private ride data. */
class FitTest {

    private val t0 = 1_765_000_000L

    private fun ride(n: Int = 60, gps: Boolean = true) = Ride(
        rideId = 42,
        start = t0,
        end = t0 + n,
        ascentM = 12.0,
        descentM = 10.0,
        serial = "SERIALNOTWRITTEN",
        samples = (0 until n).map { i ->
            Sample(
                timestamp = t0 + i,
                speed = 18.0,
                assist = 2,
                cadence = 70.0,
                riderPower = 150.0,
                motorPower = 250.0,
                distanceKm = i * 0.005,
                latitude = if (gps) 38.9 + i * 1e-5 else null,
                longitude = if (gps) -94.6 else null,
                altitudeM = 300.0,
                heartRate = 120 + i % 10,
                riderEnergyKj = i * 0.15,
                batteryPct = 90,
                temperatureC = 12.0,
            )
        },
    )

    /** Message counts by global number, after checking header and both CRCs. */
    private fun messages(b: ByteArray): Map<Int, Int> {
        assertEquals(14, b[0].toInt())
        assertEquals(".FIT", String(b, 8, 4))
        val headerCrc = (b[12].toInt() and 0xFF) or ((b[13].toInt() and 0xFF) shl 8)
        assertEquals(Fit.crc(b, 0, 12), headerCrc)
        val size = (0 until 4).sumOf { ((b[4 + it].toLong() and 0xFF) shl (8 * it)) }.toInt()
        assertEquals(b.size, 14 + size + 2)
        val fileCrc = (b[b.size - 2].toInt() and 0xFF) or ((b[b.size - 1].toInt() and 0xFF) shl 8)
        assertEquals(Fit.crc(b, 0, b.size - 2), fileCrc)

        val defs = HashMap<Int, Pair<Int, Int>>() // local -> (global, data size)
        val counts = sortedMapOf<Int, Int>()
        var p = 14
        while (p < 14 + size) {
            val h = b[p++].toInt() and 0xFF
            val local = h and 0x0F
            if (h and 0x40 != 0) {
                p += 2
                val global = (b[p].toInt() and 0xFF) or ((b[p + 1].toInt() and 0xFF) shl 8)
                p += 2
                val n = b[p++].toInt() and 0xFF
                var len = 0
                repeat(n) { len += b[p + 1].toInt() and 0xFF; p += 3 }
                defs[local] = global to len
            } else {
                val (global, len) = defs.getValue(local)
                counts.merge(global, 1, Int::plus)
                p += len
            }
        }
        assertEquals(14 + size, p)
        return counts
    }

    @Test
    fun writes_a_valid_activity_file() {
        val b = Fit.of(ride(), ZoneOffset.ofHours(-6))!!
        // file_id, 2 events, 60 records, lap, session, activity
        assertEquals(mapOf(0 to 1, 18 to 1, 19 to 1, 20 to 60, 21 to 2, 34 to 1), messages(b))
        File("build/fit-test").apply { mkdirs() }.resolve("ride.fit").writeBytes(b) // for a check with another decoder
    }

    @Test
    fun same_ride_gives_the_same_file_and_no_serial() {
        val a = Fit.of(ride(), ZoneOffset.UTC)!!
        assertArrayEquals(a, Fit.of(ride(), ZoneOffset.UTC))
        assertEquals(-1, String(a, Charsets.ISO_8859_1).indexOf("SERIAL"))
    }

    @Test
    fun ride_without_gps_still_writes_records() {
        assertEquals(60, messages(Fit.of(ride(gps = false), ZoneOffset.UTC)!!)[20])
    }

    @Test
    fun ride_without_samples_gives_null() {
        assertNull(Fit.of(ride(n = 0), ZoneOffset.UTC))
    }

    /** The owner's own rides, when present (never in CI): every one encodes; files go to build/ for a check with another decoder. */
    @Test
    fun real_rides_encode() {
        val dir = File("../../data/rides")
        assumeTrue(dir.isDirectory)
        val out = File("build/fit-test/real").apply { mkdirs() }
        for (f in dir.listFiles { x -> x.name.endsWith(".proto") }!!) {
            val r = RideParser.parse(f.readBytes(), f.name)
            val b = Fit.of(r) ?: continue
            messages(b)
            out.resolve("${r.rideId}.fit").writeBytes(b)
        }
    }

    @Test
    fun crc_matches_the_reference_value() {
        // CRC-16/ARC of "123456789" is 0xBB3D; FIT uses the same polynomial.
        assertEquals(0xBB3D, Fit.crc("123456789".toByteArray(), 0, 9))
    }
}
