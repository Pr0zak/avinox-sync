package io.github.pr0zak.avinoxsync

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Process

/**
 * Has the Avinox Ride app run since a given time? It shares the bike's
 * Bluetooth link, so a bike sync stays away while it is in use. Reads
 * Android's app-usage events, which need "Usage access" (granted by the user
 * in Android's settings; without it the check is skipped).
 */
object AvinoxActivity {
    const val AVINOX = "com.avinox.ride"

    fun hasUsageAccess(context: Context): Boolean {
        val ops = context.getSystemService(AppOpsManager::class.java)
        return ops.unsafeCheckOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName,
        ) == AppOpsManager.MODE_ALLOWED
    }

    /**
     * Time (epoch ms) of Avinox Ride's latest usage event after [since]
     * (activity shown/hidden, foreground service started/stopped, …), or null
     * if it did not run. Null also when usage access is missing.
     */
    fun lastSeenAfter(context: Context, since: Long): Long? {
        if (!hasUsageAccess(context)) return null
        val usm = context.getSystemService(UsageStatsManager::class.java)
        val events = usm.queryEvents(since, System.currentTimeMillis()) ?: return null
        val e = UsageEvents.Event()
        var latest: Long? = null
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            if (e.packageName == AVINOX && e.timeStamp > since) latest = maxOf(latest ?: 0L, e.timeStamp)
        }
        return latest
    }
}
