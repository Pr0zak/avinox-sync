package io.github.pr0zak.avinoxsync

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * App updates from the repo's public GitHub releases (`app-v*` with an
 * .apk). Installing goes through Android's package installer, which refuses
 * an APK not signed with this app's key.
 */
object Updater {
    data class Release(val version: String, val code: Int, val notes: String, val apkPath: String, val size: Long)

    private const val CHANNEL = "updates"
    private const val NOTIFICATION_ID = 2
    private const val DAY_MS = 86_400_000L

    val installedVersion: String get() = BuildConfig.VERSION_NAME
    val installedCode: Int get() = BuildConfig.VERSION_CODE

    /** Why there is no answer, in words for the App card. */
    class Unavailable(message: String) : Exception(message)

    /**
     * The newest release on GitHub. Throws [Unavailable] with a reason when
     * it cannot say (no release yet, not public, unreachable).
     */
    suspend fun latest(prefs: Prefs, force: Boolean = false): Release? = withContext(Dispatchers.IO) {
        if (!BuildConfig.SELF_UPDATE) return@withContext null // the Play build updates through Play
        fromGitHub(prefs, force)
    }

    /** The GitHub repo the releases come from. */
    const val REPO = "Pr0zak/zevosync"
    private const val CACHE_MS = 3 * 3_600_000L
    private const val ERROR_CACHE_MS = 5 * 60_000L
    private const val MAX_APK = 200_000_000L
    private val VERSION = Regex("""^\d{1,4}\.\d{1,4}\.\d{1,4}$""")

    /** A release download of this repo on github.com, with no "..", "%" or user info in it. */
    private fun isRepoDownload(u: String): Boolean {
        val uri = runCatching { java.net.URI(u).normalize() }.getOrNull() ?: return false
        // No "%": an encoded "%2e%2e" would pass the ".." check and still climb out of the path.
        return uri.scheme == "https" && uri.host == "github.com" && uri.port == -1 && uri.userInfo == null &&
            !u.contains("..") && !u.contains('%') &&
            (uri.path ?: "").startsWith("/$REPO/releases/download/")
    }
    private val TAG = Regex("""^app-v(\d+)\.(\d+)\.(\d+)$""")

    /**
     * The newest release straight from GitHub (60 unauthenticated requests an
     * hour per address), cached for 3 hours, failures included.
     */
    private fun fromGitHub(prefs: Prefs, force: Boolean): Release? {
        val now = System.currentTimeMillis()
        val cached = prefs.githubReleaseJson
        val age = now - prefs.githubCheckedAt
        val ttl = if (cached.contains("\"error\"")) ERROR_CACHE_MS else CACHE_MS
        if (!force && age in 0 until ttl && cached.isNotEmpty()) return parseCached(cached)
        val result = runCatching { newestOnGitHub() }
        prefs.githubCheckedAt = now
        prefs.githubReleaseJson = result.fold(
            { r -> if (r == null) """{"error":"No app release on GitHub yet."}""" else JSONObject()
                .put("version", r.version).put("version_code", r.code).put("notes", r.notes)
                .put("apk_url", r.apkPath).put("size", r.size).toString() },
            { e -> JSONObject().put("error", e.message ?: "GitHub could not be reached.").toString() },
        )
        return parseCached(prefs.githubReleaseJson)
    }

    private fun parseCached(json: String): Release? {
        val o = JSONObject(json)
        if (o.has("error")) throw Unavailable(o.getString("error"))
        return Release(o.getString("version"), o.getInt("version_code"), o.optString("notes"), o.getString("apk_url"), o.getLong("size"))
    }

    private fun newestOnGitHub(): Release? {
        val conn = URL("https://api.github.com/repos/$REPO/releases?per_page=20").openConnection() as HttpURLConnection
        conn.connectTimeout = 10_000
        conn.readTimeout = 20_000
        conn.setRequestProperty("Accept", "application/vnd.github+json")
        val text = try {
            val code = try { conn.responseCode } catch (e: java.io.IOException) { throw Unavailable("GitHub could not be reached.") }
            when (code) {
                200 -> conn.inputStream.bufferedReader().use { it.readText() }
                404 -> throw Unavailable("The releases on GitHub are not public.")
                403, 429 -> throw Unavailable("GitHub is limiting requests; try again later.")
                else -> throw Unavailable("GitHub answered HTTP $code.")
            }
        } finally {
            conn.disconnect()
        }
        var best: Release? = null
        val arr = org.json.JSONArray(text)
        for (i in 0 until arr.length()) {
            val rel = arr.optJSONObject(i) ?: continue
            val m = TAG.matchEntire(rel.optString("tag_name")) ?: continue
            if (rel.optBoolean("draft") || rel.optBoolean("prerelease")) continue
            val assets = rel.optJSONArray("assets") ?: continue
            val apk = (0 until assets.length()).mapNotNull { assets.optJSONObject(it) }
                .firstOrNull { it.optString("name").endsWith(".apk") } ?: continue
            val url = apk.optString("browser_download_url")
            if (!isRepoDownload(url)) continue
            val (maj, mn, pat) = m.destructured.toList().map { it.toIntOrNull() ?: -1 }
            if (maj !in 0..9999 || mn !in 0..99 || pat !in 0..99) continue
            val code = maj * 10000 + mn * 100 + pat // same rule as the app's build
            if (best == null || code > best.code) {
                best = Release("$maj.$mn.$pat", code, rel.optString("body").trim().take(2000), url, apk.optLong("size"))
            }
        }
        return best
    }

    fun isNewer(r: Release?): Boolean = r != null && r.code > installedCode

    /**
     * Downloads the APK from GitHub, checks its size, and installs it.
     * The install replaces this app, so the process is killed partway: the
     * new version shows "Updated" when it next opens.
     */
    suspend fun install(context: Context, prefs: Prefs, r: Release, progress: (String) -> Unit) {
        check(BuildConfig.SELF_UPDATE) { "Updates come from Google Play." }
        val dir = File(context.getExternalFilesDir(null), "update").apply {
            mkdirs()
            listFiles()?.forEach { it.delete() }
        }
        if (!VERSION.matches(r.version)) throw IllegalStateException("bad version ${r.version.take(20)}")
        if (r.size !in 1..MAX_APK) throw IllegalStateException("bad size")
        // Only this repo's release downloads on github.com.
        if (!isRepoDownload(r.apkPath)) throw IllegalStateException("not a release download of $REPO")
        val url = r.apkPath
        val apk = File(dir, "zevosync-${r.version}.apk")
        progress("Downloading ${r.version}…")
        withContext(Dispatchers.IO) {
            val conn = URL(url).openConnection() as HttpURLConnection
            conn.connectTimeout = 10_000
            conn.readTimeout = 120_000
            try {
                if (conn.responseCode != 200) throw IllegalStateException("download failed: HTTP ${conn.responseCode}")
                conn.inputStream.use { input ->
                    apk.outputStream().use { out ->
                        val buf = ByteArray(64 * 1024)
                        var total = 0L
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            total += n
                            if (total > r.size) throw IllegalStateException("download larger than the release says")
                            out.write(buf, 0, n)
                        }
                    }
                }
            } catch (e: Exception) {
                apk.delete()
                throw e
            } finally {
                conn.disconnect()
            }
        }
        if (apk.length() != r.size) { apk.delete(); throw IllegalStateException("download incomplete") }
        prefs.pendingUpdate = r.version
        progress("Installing ${r.version}…")
        installWithSystem(context, apk)
    }

    /** Thrown when Android has not allowed this app to install updates yet. */
    class NeedsInstallPermission : Exception("Allow ZevoSync to install updates.")

    /** The settings page where the user allows this app to install updates. */
    fun installPermissionIntent(context: Context) = Intent(
        android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
        android.net.Uri.parse("package:${context.packageName}"),
    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /**
     * Installs through Android's package installer: the system shows its
     * "update this app?" confirmation (InstallReceiver opens it), then
     * replaces the app.
     */
    private suspend fun installWithSystem(context: Context, apk: File) = withContext(Dispatchers.IO) {
        if (!context.packageManager.canRequestPackageInstalls()) throw NeedsInstallPermission()
        val installer = context.packageManager.packageInstaller
        val params = android.content.pm.PackageInstaller.SessionParams(
            android.content.pm.PackageInstaller.SessionParams.MODE_FULL_INSTALL,
        ).apply { setAppPackageName(context.packageName) }
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            session.openWrite("base.apk", 0, apk.length()).use { out ->
                apk.inputStream().use { it.copyTo(out) }
                session.fsync(out)
            }
            val pi = PendingIntent.getBroadcast(
                context, id, Intent(context, InstallReceiver::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
            )
            session.commit(pi.intentSender)
        }
    }

    /** Once a day, from the sync worker: notify when a newer release exists. */
    suspend fun dailyCheck(context: Context) {
        if (!BuildConfig.SELF_UPDATE) return
        val prefs = Prefs(context)
        if (System.currentTimeMillis() - prefs.lastUpdateCheck < DAY_MS) return
        val r = runCatching { latest(prefs) }.getOrNull() ?: return
        prefs.lastUpdateCheck = System.currentTimeMillis()
        if (!isNewer(r)) return
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "App updates", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(
            context, 4, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("ZevoSync ${r.version} is available")
            .setContentText("Installed: ${installedVersion}.")
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, n) }
    }
}
