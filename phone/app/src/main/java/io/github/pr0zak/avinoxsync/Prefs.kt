package io.github.pr0zak.avinoxsync

import android.content.Context

/** Server settings, bike sync state and the last sync result. */
class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("avinox_sync", Context.MODE_PRIVATE)

    /** Max heart rate for the zones, bpm; 0 = not set (the highest in the rides stands in). */
    var hrMax: Int
        get() = sp.getInt("hr_max", 0)
        set(v) = sp.edit().putInt("hr_max", v).apply()

    /** True once the app has asked for the notification permission (asked once only). */
    var askedNotifications: Boolean
        get() = sp.getBoolean("asked_notifications", false)
        set(v) = sp.edit().putBoolean("asked_notifications", v).apply()

    /** Health server address for ride pushes (the token is in SecretStore); empty = off. */
    var healthUrl: String
        // "myvitals_url" is the key before app 0.14.
        get() = sp.getString("health_url", null) ?: sp.getString("myvitals_url", "") ?: ""
        set(v) = sp.edit().putString("health_url", v.trim().trimEnd('/')).remove("myvitals_url").apply()

    /** The backup folder (a document-tree URI the user picked), "" = none. */
    var backupFolder: String
        get() = sp.getString("backup_folder", "") ?: ""
        set(v) = sp.edit().putString("backup_folder", v).apply()

    var lastBackupAt: Long
        get() = sp.getLong("last_backup_at", 0L)
        set(v) = sp.edit().putLong("last_backup_at", v).apply()

    var lastBackupResult: String
        get() = sp.getString("last_backup_result", "") ?: ""
        set(v) = sp.edit().putString("last_backup_result", v).apply()

    /** What the last backup held (rides and settings), to skip days with nothing new. */
    var backupFingerprint: String
        get() = sp.getString("backup_fingerprint", "") ?: ""
        set(v) = sp.edit().putString("backup_fingerprint", v).apply()

    /** Download rides straight from the bike over Bluetooth during syncs (default on). */
    var bikeDownloads: Boolean
        get() = sp.getBoolean("bike_downloads", true)
        set(v) = sp.edit().putBoolean("bike_downloads", v).apply()

    var lastBikeSyncAt: Long
        get() = sp.getLong("last_bike_sync_at", 0L)
        set(v) = sp.edit().putLong("last_bike_sync_at", v).apply()

    var lastBikeResult: String
        get() = sp.getString("last_bike_result", "") ?: ""
        set(v) = sp.edit().putString("last_bike_result", v).apply()

    /** Bike ride numbers that failed to download repeatedly; not retried. */
    var bikeGaveUp: Set<Long>
        get() = (sp.getStringSet("bike_gave_up", emptySet()) ?: emptySet()).mapNotNull { it.toLongOrNull() }.toSet()
        set(v) = sp.edit().putStringSet("bike_gave_up", v.map { it.toString() }.toSet()).apply()

    /** Counts a failed download of [ride]; returns the new count. */
    fun bumpBikeFailure(ride: Long): Int {
        val n = sp.getInt("bike_fail_$ride", 0) + 1
        sp.edit().putInt("bike_fail_$ride", n).apply()
        return n
    }

    /** Last live battery reading from the bike over Bluetooth, and when (epoch ms, 0 = never). */
    var lastLiveBattery: Int
        get() = sp.getInt("last_live_battery", -1)
        set(v) = sp.edit().putInt("last_live_battery", v).apply()

    var lastLiveAt: Long
        get() = sp.getLong("last_live_at", 0L)
        set(v) = sp.edit().putLong("last_live_at", v).apply()

    /** The bike's last seen state (ON / OFF / AWAY), shown while checking. */
    var lastReach: String
        get() = sp.getString("last_reach", "") ?: ""
        set(v) = sp.edit().putString("last_reach", v).apply()

    var lastResult: String
        get() = sp.getString("last_result", "Not synced yet") ?: "Not synced yet"
        set(v) = sp.edit().putString("last_result", v).apply()

    /** The server's /api/latest JSON from the last successful fetch, for the widget. */
    var latestJson: String
        get() = sp.getString("latest_json", "") ?: ""
        set(v) = sp.edit().putString("latest_json", v).apply()

    /**
     * The suspension setup as last seen or edited on this phone, in the same JSON shape as
     * the server's /api/suspension. Lets the Suspension screen work off Wi-Fi.
     */
    var suspensionJson: String
        get() = sp.getString("suspension_json", "") ?: ""
        set(v) { sp.edit().putString("suspension_json", v).commit() } // commit: an edit must survive a kill

    /** True while suspensionJson holds edits the server has not received yet. */
    var suspensionDirty: Boolean
        get() = sp.getBoolean("suspension_dirty", false)
        set(v) { sp.edit().putBoolean("suspension_dirty", v).commit() }

    /** When the last sync finished (epoch ms), 0 = never. */
    var lastSyncAt: Long
        get() = sp.getLong("last_sync_at", 0L)
        set(v) = sp.edit().putLong("last_sync_at", v).apply()

    /** True while a sync runs, so the widget can show it. */
    var syncing: Boolean
        get() = sp.getBoolean("syncing", false)
        set(v) = sp.edit().putBoolean("syncing", v).apply()

    /** Version being installed by the in-app updater; cleared once it runs. */
    var pendingUpdate: String
        get() = sp.getString("pending_update", "") ?: ""
        set(v) = sp.edit().putString("pending_update", v).apply()

    /** The last answer from GitHub's release list (or its error), and when, for the updater's cache. */
    var githubReleaseJson: String
        get() = sp.getString("github_release_json", "") ?: ""
        set(v) = sp.edit().putString("github_release_json", v).apply()

    var githubCheckedAt: Long
        get() = sp.getLong("github_checked_at", 0L)
        set(v) = sp.edit().putLong("github_checked_at", v).apply()

    var lastUpdateCheck: Long
        get() = sp.getLong("last_update_check", 0L)
        set(v) = sp.edit().putLong("last_update_check", v).apply()
}
