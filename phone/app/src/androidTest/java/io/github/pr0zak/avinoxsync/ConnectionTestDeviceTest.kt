package io.github.pr0zak.avinoxsync

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.test.runTest
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Prints each check's outcome against the servers named by arguments (skipped without them). */
@RunWith(AndroidJUnit4::class)
class ConnectionTestDeviceTest {
    private val args = InstrumentationRegistry.getArguments()

    @Test fun run_checks() = runTest {
        assumeTrue(args.getString("checks") != null)
        fun say(what: String, o: ConnectionTest.Outcome) = android.util.Log.i("AvinoxCheck", "$what -> ${o.ok} ${o.message}")
        say("health no scheme", ConnectionTest.healthServer(args.getString("healthHost") ?: "health.example:8000", "wrong-token"))
        say("resolved", ConnectionTest.Outcome(true, "" + Address.resolve(args.getString("healthHost") ?: "health.example:8000", "/") + " " + Address.resolve("github.com", "/")))
        args.getString("health")?.let { say("health wrong token", ConnectionTest.healthServer(it, "wrong-token")) }
        say("nothing listening", ConnectionTest.healthServer("http://127.0.0.1:9", "x"))
        say("bad address", ConnectionTest.healthServer("health.example", "x"))
        say("anthropic key", ConnectionTest.Outcome(true, io.github.pr0zak.avinoxsync.ai.AskAi.testKey(InstrumentationRegistry.getInstrumentation().targetContext)))
    }
}
