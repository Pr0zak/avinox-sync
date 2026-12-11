package io.github.pr0zak.avinoxsync

import org.junit.Assert.assertEquals
import org.junit.Test

/** The one-line status the app shows for a sync result. */
class SyncStatusTest {
    private fun at(msg: String) = "Dec 10, 12:00 PM — $msg"

    @Test fun new_rides() {
        assertEquals("2 new rides saved", shortResult(at("bike: 2 of 2 rides downloaded")))
        assertEquals("1 new ride saved", shortResult(at("bike: 1 of 1 ride downloaded")))
        assertEquals(2, uploadedCount("bike: 2 of 5 rides downloaded"))
    }

    @Test fun unchanged_cases() {
        assertEquals("Up to date", shortResult(at("bike: nothing new")))
        assertEquals("Bike is off", shortResult(at("bike: off")))
        assertEquals("Bike connected", shortResult(at("bike: off"), bikeOn = true))
    }
}
