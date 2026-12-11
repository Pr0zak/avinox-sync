package io.github.pr0zak.avinoxsync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The one-line status the app shows for a sync result. */
class SyncStatusTest {
    private fun at(msg: String) = "Dec 10, 12:00 PM — $msg"

    @Test fun upload_failure_comes_first() {
        val msg = "upload failed: 1 waiting (HTTP 500) · 71 rides on phone: 1 sent, 70 already sent · bike: nothing new"
        assertEquals("Upload failed, 1 ride waiting", shortResult(at(msg)))
        val off = "upload failed: 3 waiting (server unreachable) · bike: 1 of 1 ride downloaded"
        assertEquals("Server unreachable, 3 rides waiting", shortResult(at(off)))
        assertNull(uploadProblem("70 rides on phone: 0 sent, 70 already sent · bike: nothing new"))
    }

    @Test fun new_rides() {
        assertEquals("2 new rides saved", shortResult(at("70 rides on phone: 2 sent, 68 already sent · bike: nothing new")))
        assertEquals("1 new ride saved", shortResult(at("bike: 1 of 1 ride downloaded")))
    }

    @Test fun unchanged_cases() {
        assertEquals("Up to date", shortResult(at("70 rides on phone: 0 sent, 70 already sent · bike: nothing new")))
        assertEquals("Bike is off", shortResult(at("bike: off")))
        assertEquals("Server unreachable", shortResult(at("bike: server unreachable")))
    }
}
