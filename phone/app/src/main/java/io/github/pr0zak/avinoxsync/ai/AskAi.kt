package io.github.pr0zak.avinoxsync.ai

import android.content.Context
import io.github.pr0zak.avinoxsync.SecretStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import kotlin.math.roundToInt

/**
 * Ask AI on the phone: a port of backend/src/avinox/api/suspension_ai.py.
 * The rider's setup and wish go to Claude with the adjuster ranges; the
 * answer comes back as structured changes, each clamped to the adjuster's
 * real range here, so a bad suggestion can never set an impossible value.
 * The API key is kept in [SecretStore]; a daily cap limits spend.
 *
 * Plain HTTPS to the Messages API rather than Anthropic's Java SDK: the SDK
 * would more than double the APK (minify is off), for one request type.
 */
object AskAi {
    const val MODEL = "claude-opus-5-5"
    const val DAILY_LIMIT = 40

    data class Status(val enabled: Boolean, val hint: String?, val usedToday: Int, val dailyLimit: Int)
    data class Change(val setting: String, val label: String, val side: String, val key: String, val from: Int?, val to: Int, val unit: String, val why: String)
    data class Answer(val summary: String, val changes: List<Change>, val notes: List<String>)

    /** An error to show as is. */
    class Failure(message: String) : Exception(message)

    private class Spec(val label: String, val side: String, val key: String, val lo: Int, val hi: Int, val unit: String)

    private val SETTINGS = linkedMapOf(
        "fork_psi" to Spec("Fork air", "fork", "psi", 50, 130, "psi"),
        "fork_hsc" to Spec("Fork HSC", "fork", "hsc", 0, 8, "clicks"),
        "fork_lsc" to Spec("Fork LSC", "fork", "lsc", 0, 16, "clicks"),
        "fork_hsr" to Spec("Fork HSR", "fork", "hsr", 0, 8, "clicks"),
        "fork_lsr" to Spec("Fork LSR", "fork", "lsr", 0, 16, "clicks"),
        "shock_psi" to Spec("Shock air", "shock", "psi", 100, 320, "psi"),
        "shock_lsc" to Spec("Shock LSC", "shock", "lsc", 0, 10, "clicks"),
        "shock_lsr" to Spec("Shock LSR", "shock", "lsr", 0, 14, "clicks"),
    )

    private const val FORK_TRAVEL_MM = 160
    private const val SHOCK_STROKE_MM = 55

    private val SYSTEM_PROMPT = """You are a mountain-bike suspension tuner helping one rider set up their e-MTB. The rider describes how they want the bike to feel; you suggest a few concrete changes to the settings below and explain each in plain words.

The bike: a full-power e-MTB (DJI Avinox motor, up to 120 Nm in boost), 29" wheels stock (a 27.5" rear "mullet" is possible), 150 mm rear travel.

Fork: FOX 36 Factory GRIP X2, $FORK_TRAVEL_MM mm travel, air spring. Target sag 15-20%.
- fork_psi: air pressure, 50-130 psi, set in 1 psi steps.
- fork_hsc: high-speed compression, 0-8 clicks. Square-edge hits, rocks, drops.
- fork_lsc: low-speed compression, 0-16 clicks. Brake dive, support in berms and pumps.
- fork_hsr: high-speed rebound, 0-8 clicks. Recovery from deep hits.
- fork_lsr: low-speed rebound, 0-16 clicks. Tracking over chatter and roots.

Shock: FOX Float X Factory EVOL, 185x55 mm ($SHOCK_STROKE_MM mm stroke). Target sag 25-30%.
- shock_psi: air pressure, 100-320 psi, set in 5 psi steps.
- shock_lsc: open-mode compression, 0-10 clicks. Pedal support, squat under motor torque.
- shock_lsr: rebound, 0-14 clicks.
- The climb lever (OPEN/FIRM) is a riding switch; never change it.

Every click value is counted OUT from fully closed (clockwise). More clicks means softer compression or faster rebound; fewer clicks means firmer compression or slower rebound. Say "clockwise" (firmer/slower) or "counter-clockwise" (softer/faster) when you explain.

How to tune:
- Sag and air pressure come first. If a sag reading is outside the target, fix air before damping, and say so. If no sag reading is given, suggest the rider measure it.
- A sag reading is valid only at the pressure it was measured at. If the pressure has changed since, the reading is stale; say so.
- Keep changes small: 1-3 clicks or a few psi per setting, and at most 4 settings. One ride's test should be able to tell whether it worked.
- Keep the fork and shock balanced; if you change one end a lot, consider the other.
- If the request is something damping or air cannot fix (tire pressure, volume spacers, bar height, a service), put it in notes instead of forcing a change.
- If the request contradicts itself, explain the trade-off and pick the best compromise.
- Return only settings whose value actually changes, using the absolute new value.
"""

    /** The answer's JSON schema (the server's AiAnswer model). */
    private val SCHEMA: Map<String, Any> = mapOf(
        "type" to "object",
        "additionalProperties" to false,
        "required" to listOf("summary", "changes", "notes"),
        "properties" to mapOf(
            "summary" to mapOf("type" to "string", "description" to "Two or three sentences on the plan."),
            "changes" to mapOf(
                "type" to "array",
                "items" to mapOf(
                    "type" to "object",
                    "additionalProperties" to false,
                    "required" to listOf("setting", "to", "why"),
                    "properties" to mapOf(
                        "setting" to mapOf("type" to "string", "enum" to SETTINGS.keys.toList()),
                        "to" to mapOf("type" to "integer", "description" to "The new absolute value (psi or clicks out)."),
                        "why" to mapOf("type" to "string", "description" to "One or two sentences: what the rider will feel."),
                    ),
                ),
            ),
            "notes" to mapOf(
                "type" to "array", "items" to mapOf("type" to "string"),
                "description" to "Checks or advice beyond the knobs; may be empty.",
            ),
        ),
    )

    fun status(context: Context): Status {
        val key = SecretStore(context).get(SecretStore.ANTHROPIC_KEY)
        return Status(!key.isNullOrEmpty(), key?.takeLast(4)?.let { "…$it" }, usedToday(context), DAILY_LIMIT)
    }

    /** Checks [key] with Anthropic, then keeps it; null removes the key. */
    suspend fun saveKey(context: Context, key: String?): Status = withContext(Dispatchers.IO) {
        val store = SecretStore(context)
        if (key == null) {
            store.put(SecretStore.ANTHROPIC_KEY, null)
            return@withContext status(context)
        }
        val k = key.trim()
        if (!SecretStore.isHeaderSafe(k)) throw Failure("The key is empty or contains spaces or other characters a key does not have.")
        if (k.length > 300) throw Failure("The key is too long.")
        val (code, _) = try {
            call("GET", "$API/v1/models?limit=1", k, null, 20_000)
        } catch (e: IOException) {
            throw Failure("Could not reach the Anthropic API.")
        }
        when (code) {
            200 -> Unit
            401, 403 -> throw Failure("Anthropic rejected this API key.")
            else -> throw Failure("Anthropic API error $code.")
        }
        store.put(SecretStore.ANTHROPIC_KEY, k)
        status(context)
    }

    /** Checks the saved key with Anthropic (GET /v1/models); a sentence saying what happened. */
    suspend fun testKey(context: Context): String = withContext(Dispatchers.IO) {
        val key = SecretStore(context).get(SecretStore.ANTHROPIC_KEY) ?: return@withContext "No key saved."
        val code = try {
            call("GET", "$API/v1/models?limit=1", key, null, 20_000).first
        } catch (e: IOException) {
            return@withContext "Could not reach the Anthropic API."
        }
        when (code) {
            200 -> "Anthropic accepted the key."
            401, 403 -> "Anthropic rejected the key."
            else -> "Anthropic API error $code."
        }
    }

    /** Asks Claude for changes toward [feel], given [setup] (the screen's setup JSON with sag). */
    suspend fun ask(context: Context, feel: String, setup: JSONObject): Answer = withContext(Dispatchers.IO) {
        val key = SecretStore(context).get(SecretStore.ANTHROPIC_KEY)
            ?: throw Failure("Ask AI is off: no Anthropic API key.")
        val wish = feel.trim()
        if (wish.isEmpty()) throw Failure("No feel entered.")
        if (wish.length > 2000) throw Failure("Longer than 2000 characters.")
        // Check and count together, so parallel questions cannot pass the cap.
        val allowed = synchronized(this@AskAi) { if (usedToday(context) >= DAILY_LIMIT) false else { countUse(context); true } }
        if (!allowed) throw Failure("Daily Ask AI limit reached ($DAILY_LIMIT).")

        val body = JSONObject()
            .put("model", MODEL)
            .put("max_tokens", 16000)
            .put("system", SYSTEM_PROMPT)
            .put("messages", JSONArray().put(JSONObject()
                .put("role", "user")
                .put("content", "Current setup:\n${describe(setup)}\n\nThe feel I want:\n$wish")))
            .put("output_config", JSONObject()
                .put("effort", "medium")
                .put("format", JSONObject().put("type", "json_schema").put("schema", JSONObject(SCHEMA))))
            // A request the model declines is retried on a fallback model.
            .put("fallbacks", "default")
        val (code, text) = try {
            call("POST", "$API/v1/messages", key, body.toString(), 150_000, beta = "server-side-fallback-2026-07-01")
        } catch (e: IOException) {
            throw Failure("Could not reach the Anthropic API.")
        }
        when (code) {
            200 -> Unit
            401, 403 -> throw Failure("Anthropic rejected this API key.")
            429 -> throw Failure("Anthropic is rate limiting requests.")
            else -> throw Failure("Anthropic API error $code.")
        }
        val resp = runCatching { JSONObject(text) }.getOrNull() ?: throw Failure("No usable answer.")
        val stop = resp.optString("stop_reason")
        if (stop == "refusal") throw Failure("The model declined this request.")
        val blocks = resp.optJSONArray("content") ?: JSONArray()
        val answer = (0 until blocks.length()).mapNotNull { blocks.optJSONObject(it) }
            .filter { it.optString("type") == "text" }.joinToString("") { it.optString("text") }
        val o = runCatching { JSONObject(answer) }.getOrNull()
            ?: throw Failure("No usable answer (stop reason ${stop.ifEmpty { "none" }}).")
        val changes = o.optJSONArray("changes") ?: JSONArray()
        val notes = o.optJSONArray("notes") ?: JSONArray()
        Answer(
            o.optString("summary"),
            clean((0 until changes.length()).mapNotNull { changes.optJSONObject(it) }, setup),
            (0 until notes.length()).map { notes.optString(it) }.filter { it.isNotBlank() },
        )
    }

    private const val API = "https://api.anthropic.com"

    /** One request; returns the status and the body (the error body on failure). */
    private fun call(method: String, url: String, key: String, body: String?, timeoutMs: Int, beta: String? = null): Pair<Int, String> {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.requestMethod = method
        conn.instanceFollowRedirects = false // the key goes to api.anthropic.com only
        conn.connectTimeout = 15_000
        conn.readTimeout = timeoutMs
        conn.setRequestProperty("x-api-key", key)
        conn.setRequestProperty("anthropic-version", "2026-10-21")
        beta?.let { conn.setRequestProperty("anthropic-beta", it) }
        try {
            if (body != null) {
                val bytes = body.toByteArray()
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json")
                conn.setFixedLengthStreamingMode(bytes.size)
                conn.outputStream.use { it.write(bytes) }
            }
            val code = conn.responseCode
            val text = (if (code in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
            return code to text
        } finally {
            conn.disconnect()
        }
    }

    /** Clamp each change to its adjuster's range (shock air in 5 psi steps); drop no-ops and repeats. */
    internal fun clean(changes: List<JSONObject>, setup: JSONObject): List<Change> {
        val out = LinkedHashMap<String, Change>()
        for (c in changes) {
            val name = c.optString("setting")
            val spec = SETTINGS[name] ?: continue
            if (!c.has("to")) continue
            val cur = setup.optJSONObject(spec.side)?.let { if (it.has(spec.key) && !it.isNull(spec.key)) it.optInt(spec.key) else null }
            val raw = c.optDouble("to")
            if (raw.isNaN()) continue
            var to = raw.toInt().coerceIn(spec.lo, spec.hi)
            // to / 5 never ends in .5 for a whole number, so this matches Python's round().
            if (name == "shock_psi") to = (to / 5.0).roundToInt() * 5
            if (cur == to) continue
            out[name] = Change(name, spec.label, spec.side, spec.key, cur, to, spec.unit, c.optString("why").take(600))
        }
        return out.values.toList()
    }

    private fun describe(setup: JSONObject): String {
        val f = setup.optJSONObject("fork") ?: JSONObject()
        val s = setup.optJSONObject("shock") ?: JSONObject()
        // Every value is cut short: the setup may come from the dashboard, and only
        // numbers and short words belong here.
        fun v(o: JSONObject, k: String): String = if (o.has(k) && !o.isNull(k)) o.get(k).toString().take(24) else "None"
        val wheel = if (setup.optString("wheel") == "mullet") "27.5 in mullet" else "29 in"
        val lines = mutableListOf(
            "Rider weight with gear: ${v(setup, "weight_lbs")} lb. Riding style: ${v(setup, "style")}. Rear wheel: $wheel.",
            "Fork now: ${v(f, "psi")} psi, HSC ${v(f, "hsc")}/8, LSC ${v(f, "lsc")}/16, HSR ${v(f, "hsr")}/8, LSR ${v(f, "lsr")}/16.",
            "Shock now: ${v(s, "psi")} psi, LSC ${v(s, "lsc")}/10, LSR ${v(s, "lsr")}/14, climb lever ${if (s.has("lever") && !s.isNull("lever")) s.getString("lever") else "OPEN"}.",
        )
        val sag = setup.optJSONObject("sag") ?: JSONObject()
        for ((side, stroke, label) in listOf(Triple("fork", FORK_TRAVEL_MM, "Fork"), Triple("shock", SHOCK_STROKE_MM, "Shock"))) {
            val r = sag.optJSONObject(side) ?: JSONObject()
            val mm = r.optDouble("mm")
            if (mm.isNaN() || mm <= 0) { lines += "$label sag: not measured."; continue }
            val pct = 100 * mm / stroke
            val atPsi = if (r.has("psi") && !r.isNull("psi")) r.get("psi").toString() else "None"
            val nowPsi = (if (side == "fork") f else s).let { if (it.has("psi") && !it.isNull("psi")) it.get("psi").toString() else null }
            val stale = atPsi != "None" && nowPsi != null && atPsi != nowPsi
            val mmText = if (mm == Math.floor(mm)) mm.toLong().toString() else mm.toString()
            lines += "$label sag: $mmText mm of $stroke mm = ${"%.1f".format(java.util.Locale.ROOT, pct)}%, measured at $atPsi psi" +
                (r.optString("at").take(32).takeIf { it.isNotBlank() && it != "null" }?.let { " on $it" } ?: "") +
                (if (stale) " (stale: air is now $nowPsi psi)." else ".")
        }
        val profile = if (setup.isNull("active_profile")) "" else setup.optString("active_profile")
        if (profile.isNotBlank() && profile != "custom") lines += "Started from the saved profile \"${profile.take(60)}\"."
        return lines.joinToString("\n")
    }

    private fun usedToday(context: Context): Int {
        val sp = context.getSharedPreferences("avinox_sync", Context.MODE_PRIVATE)
        return if (sp.getString("ai_used_day", "") == LocalDate.now().toString()) sp.getInt("ai_used", 0) else 0
    }

    private fun countUse(context: Context) {
        val sp = context.getSharedPreferences("avinox_sync", Context.MODE_PRIVATE)
        val today = LocalDate.now().toString()
        val n = if (sp.getString("ai_used_day", "") == today) sp.getInt("ai_used", 0) else 0
        sp.edit().putString("ai_used_day", today).putInt("ai_used", n + 1).commit()
    }
}
