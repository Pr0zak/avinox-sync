package io.github.pr0zak.avinoxsync

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews

/** 1x1 widget: one tap runs a sync. Shares SyncWidget's Sync now action. */
class SyncNowWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        ids.forEach { manager.updateAppWidget(it, views(context)) }
    }

    companion object {
        fun refresh(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, SyncNowWidget::class.java))
            ids.forEach { manager.updateAppWidget(it, views(context)) }
        }

        private fun views(context: Context): RemoteViews {
            val syncing = Prefs(context).syncing
            val v = RemoteViews(context.packageName, R.layout.widget_sync_small)
            v.setTextViewText(R.id.small_label, if (syncing) "Syncing…" else "Sync now")
            v.setFloat(R.id.small_icon, "setAlpha", if (syncing) 0.45f else 1f)
            val sync = PendingIntent.getBroadcast(
                context, 3, SyncWidget.syncIntent(context),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            v.setOnClickPendingIntent(R.id.small_root, sync)
            return v
        }
    }
}
