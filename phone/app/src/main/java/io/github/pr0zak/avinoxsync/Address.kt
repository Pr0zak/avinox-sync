package io.github.pr0zak.avinoxsync

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/**
 * Health-server addresses typed without http:// or https://. The app tries
 * https:// first and keeps it when the server answers over it; otherwise
 * it uses http://, which is what home servers on the LAN usually speak.
 */
object Address {
    /**
     * [input] with a scheme: "https://host:port" (trailing "/" removed).
     * Returns "" for an empty input, and null for a scheme other than http or https.
     */
    suspend fun resolve(input: String, probePath: String = "/"): String? = withContext(Dispatchers.IO) {
        val a = input.trim().trimEnd('/')
        if (a.isEmpty()) return@withContext ""
        if (a.contains("://")) {
            return@withContext a.takeIf { it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true) }
        }
        if (answers("https://$a$probePath")) "https://$a" else "http://$a"
    }

    /** True when anything answers over HTTP(S) at [url] (any status code). */
    private fun answers(url: String): Boolean = runCatching {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 3_000
        c.readTimeout = 3_000
        c.instanceFollowRedirects = false
        try { c.responseCode > 0 } finally { c.disconnect() }
    }.getOrDefault(false)
}
