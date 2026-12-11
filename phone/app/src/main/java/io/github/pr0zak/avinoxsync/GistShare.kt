package io.github.pr0zak.avinoxsync

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Upload the cleaned log as a secret gist on the user's own GitHub account.
 * Sign-in is GitHub's device flow (the app shows a code, the user enters it
 * at github.com/login/device): no client secret in the app, only the OAuth
 * App's public client ID, and the token asks for the "gist" scope only. The
 * token is kept in [SecretStore]. A secret gist is unlisted, not private:
 * anyone with its link can read it.
 */
object GistShare {
    val configured: Boolean get() = BuildConfig.GITHUB_CLIENT_ID.isNotBlank()

    fun signedIn(context: Context) = SecretStore(context).get(SecretStore.GITHUB_TOKEN) != null

    fun signOut(context: Context) = SecretStore(context).put(SecretStore.GITHUB_TOKEN, null)

    data class DeviceCode(val deviceCode: String, val userCode: String, val verifyUrl: String, val intervalS: Int, val expiresS: Int)

    class Failure(message: String) : Exception(message)

    /** Step 1: a code for the user to enter on GitHub. */
    suspend fun start(): DeviceCode = withContext(Dispatchers.IO) {
        if (!configured) throw Failure("GitHub sign-in is not set up in this build.")
        val o = post("https://github.com/login/device/code", mapOf("client_id" to BuildConfig.GITHUB_CLIENT_ID, "scope" to "gist"))
        val uri = o.optString("verification_uri")
        if (!uri.startsWith("https://github.com/")) throw Failure("GitHub did not return a sign-in page.")
        DeviceCode(o.getString("device_code"), o.getString("user_code"), uri, o.optInt("interval", 5), o.optInt("expires_in", 900))
    }

    /** Step 2: wait until the user approves (or declines, or the code runs out); keeps the token. */
    suspend fun finish(context: Context, code: DeviceCode) = withContext(Dispatchers.IO) {
        var interval = code.intervalS.coerceAtLeast(5)
        val until = System.currentTimeMillis() + code.expiresS * 1000L
        while (System.currentTimeMillis() < until) {
            delay(interval * 1000L)
            val o = post("https://github.com/login/oauth/access_token", mapOf(
                "client_id" to BuildConfig.GITHUB_CLIENT_ID,
                "device_code" to code.deviceCode,
                "grant_type" to "urn:ietf:params:oauth:grant-type:device_code",
            ))
            val token = o.optString("access_token")
            if (token.isNotEmpty()) {
                if (!SecretStore.isHeaderSafe(token)) throw Failure("GitHub returned an unexpected token.")
                SecretStore(context).put(SecretStore.GITHUB_TOKEN, token)
                return@withContext
            }
            when (o.optString("error")) {
                "authorization_pending" -> Unit
                "slow_down" -> interval += 5
                "access_denied" -> throw Failure("Sign-in was declined on GitHub.")
                "expired_token" -> throw Failure("The code ran out; start again.")
                else -> throw Failure("GitHub sign-in failed.")
            }
        }
        throw Failure("The code ran out; start again.")
    }

    /** Creates a secret gist with [text]; returns its link. */
    suspend fun upload(context: Context, text: String): String = withContext(Dispatchers.IO) {
        val token = SecretStore(context).get(SecretStore.GITHUB_TOKEN) ?: throw Failure("Not signed in to GitHub.")
        val body = JSONObject()
            .put("description", "Avinox Sync log")
            .put("public", false)
            .put("files", JSONObject().put("avinox-sync-log.txt", JSONObject().put("content", text)))
            .toString().toByteArray()
        val c = URL("https://api.github.com/gists").openConnection() as HttpURLConnection
        try {
            c.requestMethod = "POST"
            c.doOutput = true
            c.instanceFollowRedirects = false
            c.connectTimeout = 10_000
            c.readTimeout = 30_000
            c.setRequestProperty("Accept", "application/vnd.github+json")
            c.setRequestProperty("Authorization", "Bearer $token")
            c.setRequestProperty("Content-Type", "application/json")
            c.setFixedLengthStreamingMode(body.size)
            c.outputStream.use { it.write(body) }
            when (val code = c.responseCode) {
                201 -> {
                    val url = JSONObject(c.inputStream.bufferedReader().use { it.readText() }).optString("html_url")
                    if (!url.startsWith("https://gist.github.com/")) throw Failure("GitHub did not return a gist link.")
                    url
                }
                401 -> { signOut(context); throw Failure("GitHub no longer accepts the sign-in; sign in again.") }
                403, 429 -> throw Failure("GitHub refused the upload (HTTP $code).")
                else -> throw Failure("GitHub answered HTTP $code.")
            }
        } catch (e: IOException) {
            throw Failure("Could not reach GitHub.")
        } finally {
            c.disconnect()
        }
    }

    private fun post(url: String, form: Map<String, String>): JSONObject {
        val body = form.entries.joinToString("&") { "${it.key}=${URLEncoder.encode(it.value, "UTF-8")}" }.toByteArray()
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.requestMethod = "POST"
            c.doOutput = true
            c.instanceFollowRedirects = false
            c.connectTimeout = 10_000
            c.readTimeout = 20_000
            c.setRequestProperty("Accept", "application/json")
            c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            c.setFixedLengthStreamingMode(body.size)
            c.outputStream.use { it.write(body) }
            val code = c.responseCode
            val text = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
            return runCatching { JSONObject(text) }.getOrNull() ?: throw Failure("GitHub answered HTTP $code.")
        } catch (e: IOException) {
            throw Failure("Could not reach GitHub.")
        } finally {
            c.disconnect()
        }
    }
}
