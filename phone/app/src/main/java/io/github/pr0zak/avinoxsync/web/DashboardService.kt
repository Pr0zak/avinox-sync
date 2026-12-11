package io.github.pr0zak.avinoxsync.web

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.os.IBinder
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat
import io.github.pr0zak.avinoxsync.AppLog
import io.github.pr0zak.avinoxsync.MainActivity
import io.github.pr0zak.avinoxsync.R
import java.net.Inet4Address
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/**
 * Runs the [DashboardServer] while the user has it switched on: a
 * foreground service (type specialUse) with a notification showing the
 * address and a Stop button. It binds only to the phone's Wi-Fi address,
 * stops when Wi-Fi drops (it does not restart by itself), and stops after
 * 60 minutes without a request.
 */
class DashboardService : Service() {
    private var server: DashboardServer? = null
    private val timer = Executors.newSingleThreadScheduledExecutor()
    private var idle: ScheduledFuture<*>? = null
    @Volatile private var lastActivity = System.currentTimeMillis()
    private var wifiCallback: ConnectivityManager.NetworkCallback? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) { stopSelf(); return START_NOT_STICKY }
        if (server != null) return START_NOT_STICKY
        val wifi = wifiNetwork(this)
        // Foreground first: Android requires it soon after startForegroundService, even when we stop at once.
        val note = notification(wifi?.let { "http://${it.second}:${DashboardServer.PORT}" } ?: "Starting…")
        // The specialUse type exists from Android 14; passing it earlier throws.
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIFICATION_ID, note, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, note)
        }
        if (wifi == null) {
            status = "Not on Wi-Fi."
            stopSelf()
            return START_NOT_STICKY
        }
        val (network, ip) = wifi
        val address = "http://$ip:${DashboardServer.PORT}"
        try {
            server = DashboardServer(applicationContext, ip, DashboardServer.PORT) { lastActivity = System.currentTimeMillis() }.also { it.start() }
        } catch (e: Exception) {
            AppLog.w("AvinoxWeb", "dashboard did not start", e)
            status = "Could not start (${e.javaClass.simpleName})."
            stopSelf()
            return START_NOT_STICKY
        }
        running = address
        current = server
        status = null
        lastActivity = System.currentTimeMillis()
        idle = timer.scheduleWithFixedDelay({
            if (System.currentTimeMillis() - lastActivity > IDLE_MS) {
                AppLog.i("AvinoxWeb", "stopping after 60 minutes without use")
                status = "Stopped after 60 minutes without use."
                stopSelf()
            }
        }, 1, 1, TimeUnit.MINUTES)
        watchWifi(network, ip)
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        idle?.cancel(false)
        timer.shutdownNow()
        wifiCallback?.let { runCatching { getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(it) } }
        val s = server
        server = null
        current = null
        running = null
        s?.dropSessions() // signed out at once, before the socket finishes closing
        if (s != null) Thread { s.stop() }.start()
        super.onDestroy()
    }

    /** Stops when the Wi-Fi network it was started on goes away or changes address. */
    private fun watchWifi(bound: Network, ip: String) {
        val cm = getSystemService(ConnectivityManager::class.java)
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onLost(network: Network) { if (network == bound) stop() }
            override fun onLinkPropertiesChanged(network: Network, lp: LinkProperties) {
                if (network == bound && lp.linkAddresses.none { it.address.hostAddress == ip }) stop()
            }
            private fun stop() {
                run {
                    AppLog.i("AvinoxWeb", "Wi-Fi changed; stopping")
                    status = "Stopped: Wi-Fi changed."
                    stopSelf()
                }
            }
        }
        cm.registerNetworkCallback(
            android.net.NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build(), cb,
        )
        wifiCallback = cb
    }

    private fun notification(address: String): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Dashboard", NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(this, 7, Intent(this, DashboardService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE)
        val open = PendingIntent.getActivity(this, 8, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_logo_a)
            .setContentTitle("Dashboard on")
            .setContentText(address)
            .setOngoing(true)
            .setContentIntent(open)
            .addAction(0, "Stop", stop)
            .build()
    }

    companion object {
        private const val CHANNEL = "dashboard"
        private const val NOTIFICATION_ID = 9
        private const val ACTION_STOP = "stop"
        private const val IDLE_MS = 60 * 60_000L

        /** The address while running, else null (for the Settings screen). */
        var running by mutableStateOf<String?>(null)
            private set
        /** Why it stopped or did not start, when it did not stop on request. */
        var status by mutableStateOf<String?>(null)

        /** Starts it, or says why not (not on Wi-Fi). */
        fun start(context: Context) {
            if (wifiNetwork(context) == null) { status = "Not on Wi-Fi."; return }
            context.startForegroundService(Intent(context, DashboardService::class.java))
        }

        @Volatile private var current: DashboardServer? = null

        /** Signs every browser out (after a new passcode). */
        fun dropSessions() = current?.dropSessions()
        fun stop(context: Context) = context.stopService(Intent(context, DashboardService::class.java))

        /** The phone's Wi-Fi network and its IPv4 address (never a VPN), or null when not on Wi-Fi. */
        fun wifiNetwork(context: Context): Pair<Network, String>? {
            val cm = context.getSystemService(ConnectivityManager::class.java)
            for (n in cm.allNetworks) {
                val caps = cm.getNetworkCapabilities(n) ?: continue
                if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) ||
                    !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
                ) continue
                val lp = cm.getLinkProperties(n) ?: continue
                lp.linkAddresses.map { it.address }
                    .firstOrNull { it is Inet4Address && !it.isLoopbackAddress && !it.isLinkLocalAddress }
                    ?.let { return n to it.hostAddress!! }
            }
            return null
        }
    }
}
