package io.github.pr0zak.avinoxsync.store

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.pr0zak.avinoxsync.SecretStore
import kotlinx.coroutines.test.runTest
import org.junit.Assume.assumeTrue
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** Sends every stored ride to the health server stand-in named by the `vitals` argument (skipped without it). */
@RunWith(AndroidJUnit4::class)
class HealthPushTest {
    @Test fun sends_all_rides_with_the_token() = runTest {
        val url = InstrumentationRegistry.getArguments().getString("vitals")
        assumeTrue(url != null)
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val n = LocalStore(context).count()
        SecretStore(context).put(SecretStore.HEALTH_TOKEN, "phone-token")
        val r = HealthPush.run(context, all = true)
        assertEquals(null, r.error)
        assertEquals(n, r.pushed)
    }
}
