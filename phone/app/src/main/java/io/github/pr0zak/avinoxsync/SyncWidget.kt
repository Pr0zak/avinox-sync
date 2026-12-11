package io.github.pr0zak.avinoxsync

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import org.json.JSONObject

/**
 * Home-screen widget: battery (the last live Bluetooth reading or the end of
 * the last ride, whichever is newer), odometer, the last sync, and a round
 * Sync button. Tapping the rest opens the app. Redrawn when a sync starts or
 * ends and when the app reads the bike live.
 */
class SyncWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        ids.forEach { manager.updateAppWidget(it, views(context)) }
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == ACTION_SYNC) {
            Prefs(context).syncing = true
            refresh(context)
            SyncWorker.syncNow(context)
            return
        }
        super.onReceive(context, intent)
    }

    companion object {
        private const val ACTION_SYNC = "io.github.pr0zak.avinoxsync.SYNC_NOW"
        private const val KM_PER_MI = 1.609344

        /** The broadcast both widgets send for Sync now. */
        fun syncIntent(context: Context): Intent =
            Intent(context, SyncWidget::class.java).setAction(ACTION_SYNC)

        /** Redraw every Avinox widget (this one and the 1x1 Sync now). */
        fun refresh(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, SyncWidget::class.java))
            if (ids.isNotEmpty()) ids.forEach { manager.updateAppWidget(it, views(context)) }
            SyncNowWidget.refresh(context)
        }

        private fun views(context: Context): RemoteViews {
            val prefs = Prefs(context)
            val v = RemoteViews(context.packageName, R.layout.widget_sync)
            val now = System.currentTimeMillis()

            // Battery: the newer of the last live Bluetooth reading and the
            // server's reading (live sync or end of ride), labelled with which it is.
            val latest = runCatching { JSONObject(prefs.latestJson) }.getOrNull()
            val isServerLive = latest?.optString("battery_source") == "live"
            val serverBatt = latest?.takeUnless { it.isNull("battery_pct") }?.optInt("battery_pct")
            val serverAt = (if (isServerLive) latest?.optString("battery_at") else null)
                ?.takeIf { it.isNotBlank() }
                ?.let { runCatching { java.time.OffsetDateTime.parse(it).toInstant().toEpochMilli() }.getOrNull() }
                ?: latest?.optString("as_of")?.let {
                    runCatching { java.time.OffsetDateTime.parse(it).toInstant().toEpochMilli() }.getOrNull()
                }
            val liveAt = prefs.lastLiveAt.takeIf { it > 0 && prefs.lastLiveBattery >= 0 }
            val useLive = liveAt != null && (serverAt == null || liveAt > serverAt)
            val batt = if (useLive) prefs.lastLiveBattery else serverBatt
            v.setTextViewText(R.id.widget_battery, batt?.let { "$it%" } ?: "—")
            v.setViewVisibility(R.id.widget_bar, if (batt == null) android.view.View.INVISIBLE else android.view.View.VISIBLE)
            v.setProgressBar(R.id.widget_bar, 100, batt ?: 0, false)
            v.setTextViewText(
                R.id.widget_source,
                when {
                    useLive -> "Avinox · seen ${ago(liveAt!!, now)}"
                    isServerLive && serverAt != null -> "Avinox · live sync"
                    serverAt != null -> "Avinox · end of last ride"
                    else -> "Avinox"
                },
            )
            val odo = latest?.takeUnless { it.isNull("odometer_km") }?.getDouble("odometer_km")?.div(KM_PER_MI)
            v.setTextViewText(R.id.widget_odo, odo?.let { "%,.0f mi".format(it) } ?: "")

            v.setTextViewText(
                R.id.widget_sync,
                when {
                    prefs.syncing -> "Syncing…"
                    prefs.lastSyncAt == 0L -> "Not synced yet"
                    else -> "${syncVerb(prefs.lastResult)} ${ago(prefs.lastSyncAt, now)} · ${summary(prefs.lastResult)}"
                },
            )
            v.setTextViewText(R.id.widget_sync_label, if (prefs.syncing) "Syncing…" else "Sync now")
            v.setFloat(R.id.widget_sync_icon, "setAlpha", if (prefs.syncing) 0.45f else 1f)

            val sync = PendingIntent.getBroadcast(
                context, 1, syncIntent(context),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            v.setOnClickPendingIntent(R.id.widget_sync_button, sync)
            v.setOnClickPendingIntent(
                R.id.widget_info,
                PendingIntent.getActivity(
                    context, 2, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                ),
            )
            return v
        }

        private fun ago(ms: Long, now: Long): String {
            val m = (now - ms) / 60_000
            return when {
                m < 1 -> "just now"
                m < 60 -> "$m min ago"
                m < 24 * 60 -> "${m / 60} h ago"
                else -> Units.dateTime(ms)
            }
        }

        private fun syncVerb(full: String): String {
            val msg = full.substringAfter(" — ")
            if (uploadProblem(msg) != null) return "Checked"
            if (uploadedCount(msg) > 0) return "Synced"
            if (!isUpToDate(msg)) return "Checked"
            return if (msg.startsWith("Error") || msg.startsWith("Could not") || msg.contains("bike: off") ||
                msg.contains("not nearby") || msg.contains("not in range") || msg.contains("not checked") ||
                msg.contains("unreachable")) "Checked" else "Synced"
        }

        /** The gist of a sync result, e.g. "2 new rides" or "up to date". */
        private fun summary(full: String): String {
            val msg = full.substringAfter(" — ")
            if (msg.startsWith("Error") || msg.startsWith("Could not")) return "failed"
            uploadProblem(msg)?.let { return it.replaceFirstChar { c -> c.lowercase() } }
            val n = uploadedCount(msg)
            // Phone uploads and phone failures come before the bike's state.
            if (n == 0 && !phoneFailed(msg)) {
                val bikeMsg = bikePart(msg)
                if (bikeMsg == "bike: off") return "bike off"
                if (bikeMsg == "bike: not nearby") return "not nearby"
            }
            if (msg.contains("server unreachable")) return "server unreachable"
            val done = "saved"
            return when {
                n == 1 -> "1 new ride $done"
                n > 1 -> "$n new rides $done"
                msg.contains("skipped") -> "skipped, Avinox Ride in use"
                isUpToDate(msg) -> "up to date"
                else -> msg.removePrefix("bike: ").ifBlank { "not synced yet" }
            }
        }
    }
}
