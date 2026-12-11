package io.github.pr0zak.avinoxsync

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * "Test" buttons for the settings that name an address or hold a key. Each
 * check makes one request that changes nothing on the other side, and
 * returns a sentence saying what happened.
 */
object ConnectionTest {
    data class Outcome(val ok: Boolean, val message: String)

    private fun conn(url: String): HttpURLConnection {
        val u = URL(url)
        require(u.protocol == "http" || u.protocol == "https")
        return (u.openConnection() as HttpURLConnection).apply {
            connectTimeout = 8_000
            readTimeout = 15_000
            instanceFollowRedirects = false
        }
    }

    private suspend fun address(url: String, probe: String): String? = Address.resolve(url, probe)?.takeIf { it.isNotEmpty() }

    /**
     * Health server: posts an empty ride to /integrations/avinox/push. It
     * checks the token before it reads the ride, so a good token gets
     * "missing ride" (HTTP 400) and nothing is stored.
     */
    suspend fun healthServer(url: String, token: String?): Outcome = withContext(Dispatchers.IO) {
        val base = address(url, "/") ?: return@withContext Outcome(false, "The address is not an http or https address.")
        if (token.isNullOrEmpty()) return@withContext Outcome(false, "No token entered or saved.")
        if (!SecretStore.isHeaderSafe(token)) return@withContext Outcome(false, "The token has spaces or other characters a token does not have.")
        try {
            val code = conn("$base/integrations/avinox/push").let { c ->
                try {
                    val body = "{}".toByteArray()
                    c.requestMethod = "POST"
                    c.doOutput = true
                    c.setRequestProperty("Content-Type", "application/json")
                    c.setRequestProperty("Authorization", "Bearer $token")
                    c.setFixedLengthStreamingMode(body.size)
                    c.outputStream.use { it.write(body) }
                    c.responseCode
                } finally { c.disconnect() }
            }
            when (code) {
                400, 422 -> Outcome(true, "Connected to the health server; the token works.")
                401, 403 -> Outcome(false, "The health server refused the token.")
                404 -> Outcome(false, "No Avinox endpoint at this address (HTTP 404).")
                else -> Outcome(false, "The health server answered HTTP $code.")
            }
        } catch (e: IOException) {
            Outcome(false, "Health server unreachable.")
        } catch (e: IllegalArgumentException) {
            Outcome(false, "The address is not valid.")
        }
    }
}
