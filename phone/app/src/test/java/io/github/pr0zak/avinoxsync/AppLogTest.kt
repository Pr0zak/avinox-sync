package io.github.pr0zak.avinoxsync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What Share log removes before the log leaves the phone. */
class AppLogTest {
    @Test fun removes_private_details() {
        val text = """
            Connecting to AVINOX a1b2c3… 02:00:00:00:00:01 and Avinox_7Q2X91
            serial ABC123XYZ9 ride 2001 at 37.8324567,-122.4795321 (or 37.832,-122.479)
            upload to http://ridebox.lan:8000/api/ingest failed; server 192.0.2.10
            UnknownHostException: Unable to resolve host "box.lan" or nas.local
            route fe80::1c2b:3aff:fe4d:5e6f and 2001:db8:85a3:0:0:8a2e:370:7334
            key sk-ant-api03-abcdefghijklmnop token=0123456789abcdef0123 from me@example.com
            password: hunter2hunter2 cookie=abc/def+ghi== ghp_abcdefghijklmnopqrstuvwxyz0123
            my upload token is TOKEN-VALUE-123 exactly
            bike: 2 new rides, 12.5 km, Avinox Ride in use
        """.trimIndent()
        val out = AppLog.redact(text, listOf("ABC123XYZ9", "http://ridebox.lan:8000", "ridebox.lan", "TOKEN-VALUE-123"))
        for (gone in listOf("a1b2c3", "02:00:00:00:00:01", "7Q2X91", "ABC123XYZ9", "37.8324567", "-122.4795321", "37.832", "122.479",
                "ridebox.lan", "192.0.2.10", "box.lan", "nas.local", "fe80::1c2b", "2001:db8", "sk-ant-api03",
                "0123456789abcdef0123", "me@example.com", "hunter2hunter2", "abc/def", "ghp_abcdef", "TOKEN-VALUE-123")) {
            assertFalse(gone, out.contains(gone, ignoreCase = true))
        }
        assertTrue(out, out.contains("bike: 2 new rides, 12.5 km, Avinox Ride in use")) // ordinary text stays
    }

    @Test fun removes_named_secrets_ipv6_and_file_serials() {
        val text = """
            api_key=abcdef0123456789 access_token: "zyxw9876543210" client_secret=Q1w2E3r4T5y6
            Authorization: Basic dXNlcjpwYXNzd29yZA== github_pat_11ABCDEFG0123456789_abcdefghijklmnop
            hosts 2001:db8::1 fd12:3456::1 2001:0000:1234:5678:0000:0000:0000:0001
            ingest failed: cloud_ride_rec_1A2B3C4D5E6F_1077.proto
            Connecting to AVINOX-AB-1234 and AVINOX Pro 2
        """.trimIndent()
        val out = AppLog.redact(text, emptyList())
        for (gone in listOf("abcdef0123456789", "zyxw9876543210", "Q1w2E3r4T5y6", "dXNlcjpwYXNzd29yZA", "github_pat_11",
                "2001:db8::1", "fd12:3456::1", "2001:0000:1234", "1A2B3C4D5E6F", "AB-1234", "Pro 2")) {
            assertFalse(gone, out.contains(gone, ignoreCase = true))
        }
        assertTrue(out, out.contains("api_key=[removed]"))
        assertTrue(out, out.contains("cloud_ride_rec_[serial]_1077.proto"))
    }

    @Test fun times_become_relative_and_dates_go() {
        val fmt = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", java.util.Locale.ROOT)
        val now = fmt.parse("2026-12-10 16:20:00.000")!!.time
        val out = AppLog.relativeTimes("2026-12-10 14:06:55.120 I AvinoxSync: sync result: up to date\nplain line", now)
        assertEquals("-2:13:04 I AvinoxSync: sync result: up to date\nplain line", out)
    }
}
