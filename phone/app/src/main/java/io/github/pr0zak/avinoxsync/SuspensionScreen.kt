package io.github.pr0zak.avinoxsync

import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SnackbarDuration
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.semantics.Role
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Straighten
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/*
 * Suspension setup for a FOX 36 Factory GRIP X2 fork
 * and FOX Float X Factory EVOL shock.
 *
 * The working setup (what the knobs are set to now) autosaves to the server.
 * Saved profiles only change when the rider presses "Save to profile", so the
 * screen can always show how far the knobs are from the chosen profile and
 * which way to turn them to get back.
 */

private val AirOrange = Color(0xFFEB6834)
private const val NO_PROFILE = "custom"

private data class Setup(
    val weightLbs: Int = 180,
    val style: String = "balanced",
    val wheel: String = "29",
    val forkPsi: Int = 94,
    val forkHsc: Int = 5,
    val forkLsc: Int = 10,
    val forkHsr: Int = 4,
    val forkLsr: Int = 6,
    val shockPsi: Int = 195,
    val shockLsc: Int = 5,
    val shockLsr: Int = 6,
    val shockLever: String = "OPEN",
)

private data class Profile(val name: String, val setup: Setup)

/** Every click adjuster on the bike. */
private enum class Adj(
    val short: String,
    val part: String,
    val max: Int,
    val hue: DialHue,
    val outWord: String,
    val inWord: String,
    val where: String,
    val what: String,
) {
    FORK_HSC("HSC", "outer ring", 8, DialHue.Blue, "softer", "firmer",
        "Top of the right fork leg · looking down from the saddle",
        "High-speed compression: square-edge hits, rocks and drops."),
    FORK_LSC("LSC", "inner knob", 16, DialHue.Black, "softer", "firmer",
        "Top of the right fork leg · looking down from the saddle",
        "Low-speed compression: brake dive and support in berms."),
    FORK_HSR("HSR", "outer ring", 8, DialHue.Red, "faster", "slower",
        "Bottom of the right fork leg · looking up from below",
        "High-speed rebound: how the fork recovers from deep hits."),
    FORK_LSR("LSR", "inner knob", 16, DialHue.Red, "faster", "slower",
        "Bottom of the right fork leg · looking up from below",
        "Low-speed rebound: tracking over chatter and roots."),
    SHOCK_LSC("LSC", "knob", 10, DialHue.Blue, "softer", "firmer",
        "Blue dial beside the climb switch on the shock",
        "Open-mode compression: pedal support and squat under motor torque."),
    SHOCK_LSR("LSR", "knob", 14, DialHue.Red, "faster", "slower",
        "Red knob on the shock eyelet",
        "Rebound: how fast the rear wheel comes back to the ground."),
}

/** The other knob of a concentric pair, if any. */
private fun Adj.partner(): Adj? = when (this) {
    Adj.FORK_HSC -> Adj.FORK_LSC
    Adj.FORK_LSC -> Adj.FORK_HSC
    Adj.FORK_HSR -> Adj.FORK_LSR
    Adj.FORK_LSR -> Adj.FORK_HSR
    else -> null
}

private fun Setup.get(a: Adj): Int = when (a) {
    Adj.FORK_HSC -> forkHsc; Adj.FORK_LSC -> forkLsc; Adj.FORK_HSR -> forkHsr; Adj.FORK_LSR -> forkLsr
    Adj.SHOCK_LSC -> shockLsc; Adj.SHOCK_LSR -> shockLsr
}

private fun Setup.with(a: Adj, v: Int): Setup {
    val x = v.coerceIn(0, a.max)
    return when (a) {
        Adj.FORK_HSC -> copy(forkHsc = x); Adj.FORK_LSC -> copy(forkLsc = x)
        Adj.FORK_HSR -> copy(forkHsr = x); Adj.FORK_LSR -> copy(forkLsr = x)
        Adj.SHOCK_LSC -> copy(shockLsc = x); Adj.SHOCK_LSR -> copy(shockLsr = x)
    }
}

private data class Change(val label: String, val from: Int, val to: Int, val unit: String)

/** Knob and air differences from a profile. The climb switch is a riding switch, so it is left out. */
private fun Setup.changesFrom(p: Setup): List<Change> = buildList {
    if (forkPsi != p.forkPsi) add(Change("Fork air", p.forkPsi, forkPsi, "psi"))
    Adj.entries.forEach { a ->
        if (get(a) != p.get(a)) add(Change((if (a.name.startsWith("FORK")) "Fork " else "Shock ") + a.short, p.get(a), get(a), "clicks"))
    }
    if (shockPsi != p.shockPsi) add(Change("Shock air", p.shockPsi, shockPsi, "psi"))
}

private data class WeightRow(val min: Int, val max: Int, val forkPsi: Int, val forkLsr: Int, val forkHsr: Int, val shockPsi: Int, val shockLsr: Int)

private val WEIGHT_TABLE = listOf(
    WeightRow(120, 130, 71, 9, 8, 135, 9),
    WeightRow(130, 140, 76, 8, 7, 145, 8),
    WeightRow(140, 150, 81, 7, 7, 155, 8),
    WeightRow(150, 160, 85, 7, 6, 165, 7),
    WeightRow(160, 170, 90, 7, 6, 175, 7),
    WeightRow(170, 180, 95, 7, 5, 185, 7),
    WeightRow(180, 190, 99, 6, 4, 195, 6),
    WeightRow(190, 200, 104, 5, 4, 205, 6),
    WeightRow(200, 210, 109, 4, 3, 215, 5),
    WeightRow(210, 220, 113, 3, 2, 225, 4),
    WeightRow(220, 230, 115, 3, 1, 235, 4),
    WeightRow(230, 240, 117, 2, 0, 245, 3),
    WeightRow(240, 260, 120, 1, 0, 260, 2),
)

/** Starting point from rider weight, riding style and wheel setup. */
private fun baseline(weight: Int, style: String, wheel: String): Setup {
    val row = WEIGHT_TABLE.firstOrNull { weight >= it.min && weight < it.max }
        ?: if (weight < 120) WEIGHT_TABLE.first() else WEIGHT_TABLE.last()
    var fPsi = row.forkPsi; var fHsc = 5; var fLsc = 10; var fHsr = row.forkHsr; var fLsr = row.forkLsr
    var sPsi = row.shockPsi; var sLsc = 5; var sLsr = row.shockLsr
    if (wheel == "mullet") sPsi += 5
    when (style) {
        "plush" -> { fPsi -= 4; sPsi -= 8; fLsc = (fLsc + 2).coerceAtMost(16); fHsc = (fHsc + 1).coerceAtMost(8); sLsc = (sLsc + 2).coerceAtMost(10) }
        "enduro" -> { fPsi += 4; sPsi += 8; fLsc = (fLsc - 2).coerceAtLeast(0); fHsc = (fHsc - 1).coerceAtLeast(0); sLsc = (sLsc - 2).coerceAtLeast(0) }
        "park" -> { fPsi += 7; sPsi += 15; fLsc = (fLsc - 3).coerceAtLeast(0); fHsc = (fHsc - 2).coerceAtLeast(0); fHsr = (fHsr - 1).coerceAtLeast(0); sLsr = (sLsr - 1).coerceAtLeast(0) }
    }
    return Setup(weight, style, wheel, fPsi, fHsc, fLsc, fHsr, fLsr, sPsi, sLsc, sLsr, "OPEN")
}

private val DEFAULT_PROFILES = listOf(
    Profile("Standard Trail (29\")", Setup()),
    Profile("Whistler Bike Park", Setup(style = "park", forkPsi = 101, forkHsc = 3, forkLsc = 7, forkHsr = 3, forkLsr = 5, shockPsi = 210, shockLsc = 3, shockLsr = 5)),
    Profile("Wet Roots & Mud", Setup(style = "plush", forkPsi = 90, forkHsc = 6, forkLsc = 12, forkHsr = 5, forkLsr = 7, shockPsi = 187, shockLsc = 7, shockLsr = 7)),
)

private data class Symptom(val id: String, val name: String, val summary: String, val remedy: String, val action: String, val apply: (Setup) -> Setup)

private val SYMPTOMS = listOf(
    Symptom("brake_dive", "Fork dives under braking or in steep berms",
        "Fork LSC is not holding the front up.",
        "Turn the fork's inner LSC knob 2 clicks clockwise (firmer). It props the front up under braking without making square-edge hits harsh.",
        "Fork LSC 2 clicks firmer") { it.with(Adj.FORK_LSC, it.forkLsc - 2) },
    Symptom("harsh_hands", "Harsh hands and arm pump in rock gardens",
        "High-speed compression is too firm and spikes on sharp edges.",
        "Turn the fork's outer HSC ring 2 clicks counter-clockwise (softer). Also check the front tire is at 21–24 psi.",
        "Fork HSC 2 clicks softer") { it.with(Adj.FORK_HSC, it.forkHsc + 2) },
    Symptom("bucking", "Rear kicks up on jumps",
        "Shock rebound is too fast and kicks the rear up when unweighting.",
        "Turn the red shock rebound knob 2 clicks clockwise (slower).",
        "Shock LSR 2 clicks slower") { it.with(Adj.SHOCK_LSR, it.shockLsr - 2) },
    Symptom("packing_down", "Rear packs down and gets harsh over repeated bumps",
        "Rebound is too slow, so the shock cannot recover before the next hit.",
        "Turn the red shock rebound knob 2 clicks counter-clockwise (faster).",
        "Shock LSR 2 clicks faster") { it.with(Adj.SHOCK_LSR, it.shockLsr + 2) },
    Symptom("bottoming_out", "Harsh bottom-out on medium drops",
        "Not enough end-stroke support.",
        "If sag is right, turn the fork's outer HSC ring 1 click clockwise. For the Float X, add a 0.2 or 0.4 in³ volume spacer to the EVOL air sleeve.",
        "Fork HSC 1 click firmer") { it.with(Adj.FORK_HSC, it.forkHsc - 1) },
    Symptom("poor_traction", "Rear tire skips and loses grip on loose climbs",
        "The rear is too stiff to follow loose rock and roots.",
        "Turn the shock rebound knob and the shock LSC dial each 1 click counter-clockwise so the tire can trace the ground under motor torque.",
        "Shock LSR and LSC 1 click softer") { it.with(Adj.SHOCK_LSR, it.shockLsr + 1).with(Adj.SHOCK_LSC, it.shockLsc + 1) },
    Symptom("motor_squat", "Front wanders or lifts on steep climbs (120 Nm boost)",
        "Motor torque squats the rear suspension.",
        "Turn the blue shock LSC dial 2 clicks clockwise (firmer) to hold the seat angle without losing grip.",
        "Shock LSC 2 clicks firmer") { it.with(Adj.SHOCK_LSC, it.shockLsc - 2) },
)

// ---------- sag ----------

/** A measured sag, valid only at the air pressure it was taken at. */
private data class SagReading(val mm: Double, val psi: Int, val at: String)

private data class SagSpec(
    val label: String, val stroke: Int, val target: Double, val psiStep: Int, val lo: Int, val hi: Int,
    val mmStep: Double, val what: String, val how: String,
)

private val SAG_FORK = SagSpec("Fork", 160, 17.5, 1, 50, 130, 1.0, "stanchion",
    "Slide the O-ring down to the seal. Get on in riding position, standing with weight on the pedals, then step off gently without compressing it. Measure seal to O-ring.")
private val SAG_SHOCK = SagSpec("Shock", 55, 28.5, 5, 100, 320, 0.5, "shaft",
    "Climb switch OPEN. Slide the O-ring to the air-can seal, sit in riding position for a few seconds, step off gently. Measure seal to O-ring.")

private data class SagState(val pct: Double, val ok: Boolean, val stale: Boolean, val suggestPsi: Int, val measuredPsi: Int)

/*
 * Air springs sag roughly in inverse proportion to pressure, so scaling the
 * pressure by measured/target estimates the fix. The spring ramps up through
 * the stroke, so that overshoots: go half way, round to the pump step, and
 * measure again. Same rule as the web page.
 */
private fun sagState(spec: SagSpec, r: SagReading?, psiNow: Int): SagState? {
    if (r == null || r.mm <= 0) return null
    val pct = 100 * r.mm / spec.stroke
    val full = r.psi * pct / spec.target
    val half = r.psi + (full - r.psi) / 2
    val psi = (Math.round(half / spec.psiStep) * spec.psiStep).toInt().coerceIn(spec.lo, spec.hi)
    return SagState(pct, kotlin.math.abs(pct - spec.target) <= 1.5, r.psi != psiNow, psi, r.psi)
}

private fun Map<String, SagReading>.toJson(): JSONObject = JSONObject().apply {
    forEach { (k, r) -> put(k, JSONObject().put("mm", r.mm).put("psi", r.psi).put("at", r.at)) }
}

private fun parseSag(o: JSONObject?): Map<String, SagReading> {
    if (o == null) return emptyMap()
    return listOf("fork", "shock").mapNotNull { k ->
        val r = o.optJSONObject(k) ?: return@mapNotNull null
        val mm = r.optDouble("mm", 0.0)
        if (mm <= 0) null else k to SagReading(mm, r.optInt("psi", 0), r.optString("at", ""))
    }.toMap()
}

// ---------- Ask AI ----------

private data class AiChange(val setting: String, val label: String, val from: Int, val to: Int, val unit: String, val why: String)
private data class AiAnswer(val summary: String, val changes: List<AiChange>, val notes: List<String>)

private val AI_FEELS = listOf(
    "More support and pop on jumps", "Plusher over roots and chatter", "More rear traction on loose climbs",
    "Less brake dive on steeps", "Calmer at high speed in rough terrain",
)

private fun Setup.getSetting(k: String): Int? = when (k) {
    "fork_psi" -> forkPsi; "shock_psi" -> shockPsi
    else -> Adj.entries.firstOrNull { it.name.equals(k, ignoreCase = true) }?.let { get(it) }
}

private fun Setup.withSetting(k: String, v: Int): Setup = when (k) {
    "fork_psi" -> copy(forkPsi = v.coerceIn(SAG_FORK.lo, SAG_FORK.hi))
    "shock_psi" -> copy(shockPsi = v.coerceIn(SAG_SHOCK.lo, SAG_SHOCK.hi))
    else -> Adj.entries.firstOrNull { it.name.equals(k, ignoreCase = true) }?.let { with(it, v) } ?: this
}

/** "2 clicks clockwise (firmer)" or "add 5 psi". */
private fun turnWords(k: String, from: Int, to: Int): String {
    val d = to - from
    if (k.endsWith("psi")) return if (d > 0) "add $d psi" else "let out ${-d} psi"
    val a = Adj.entries.firstOrNull { it.name.equals(k, ignoreCase = true) } ?: return ""
    val n = kotlin.math.abs(d); val w = if (n == 1) "click" else "clicks"
    return if (d < 0) "$n $w clockwise (${a.inWord})" else "$n $w counter-clockwise (${a.outWord})"
}

/** Whether this phone has an Anthropic key for Ask AI; never the key itself. */
private data class AiKeyStatus(
    val enabled: Boolean, val source: String, val hint: String, val used: Int, val limit: Int,
    /** Counts saves, so a re-saved key with the same ending still closes the key field. */
    val saves: Int = 0,
)

private fun io.github.pr0zak.avinoxsync.ai.AskAi.Status.toKeyStatus() =
    AiKeyStatus(enabled, "settings", hint.orEmpty(), usedToday, dailyLimit)

private fun fetchAiStatus(context: android.content.Context): AiKeyStatus =
    io.github.pr0zak.avinoxsync.ai.AskAi.status(context).toKeyStatus()

/** Save [key] (checked with Anthropic first) or, with null, remove it. */
private suspend fun saveAiKey(context: android.content.Context, key: String?): Pair<AiKeyStatus?, String?> = try {
    io.github.pr0zak.avinoxsync.ai.AskAi.saveKey(context, key).toKeyStatus() to null
} catch (e: io.github.pr0zak.avinoxsync.ai.AskAi.Failure) {
    null to e.message
} catch (e: kotlinx.coroutines.CancellationException) {
    throw e
} catch (e: Exception) {
    // Not shown as is: an unexpected error's text could hold the key.
    AppLog.w("AvinoxSync", "Ask AI failed: ${e.javaClass.simpleName}")
    null to "Something went wrong (${e.javaClass.simpleName})."
}

/** Ask Claude from this phone; returns the answer or an error message. */
private suspend fun askAi(context: android.content.Context, feel: String, setup: JSONObject): Pair<AiAnswer?, String?> = try {
    val a = io.github.pr0zak.avinoxsync.ai.AskAi.ask(context, feel, setup)
    AiAnswer(a.summary, a.changes.map { AiChange(it.setting, it.label, it.from ?: 0, it.to, it.unit, it.why) }, a.notes) to null
} catch (e: io.github.pr0zak.avinoxsync.ai.AskAi.Failure) {
    null to e.message
} catch (e: kotlinx.coroutines.CancellationException) {
    throw e
} catch (e: Exception) {
    // Not shown as is: an unexpected error's text could hold the key.
    AppLog.w("AvinoxSync", "Ask AI failed: ${e.javaClass.simpleName}")
    null to "Something went wrong (${e.javaClass.simpleName})."
}

// ---------- JSON ----------

private fun Setup.toJson(): JSONObject = JSONObject().apply {
    put("weight_lbs", weightLbs); put("style", style); put("wheel", wheel)
    put("fork", JSONObject().apply { put("psi", forkPsi); put("hsc", forkHsc); put("lsc", forkLsc); put("hsr", forkHsr); put("lsr", forkLsr) })
    put("shock", JSONObject().apply { put("psi", shockPsi); put("lsc", shockLsc); put("lsr", shockLsr); put("lever", shockLever) })
}

private fun parseSetup(o: JSONObject, d: Setup = Setup()): Setup {
    val f = o.optJSONObject("fork"); val s = o.optJSONObject("shock")
    return Setup(
        o.optInt("weight_lbs", d.weightLbs), o.optString("style", d.style), o.optString("wheel", d.wheel),
        f?.optInt("psi", d.forkPsi) ?: d.forkPsi, f?.optInt("hsc", d.forkHsc) ?: d.forkHsc, f?.optInt("lsc", d.forkLsc) ?: d.forkLsc,
        f?.optInt("hsr", d.forkHsr) ?: d.forkHsr, f?.optInt("lsr", d.forkLsr) ?: d.forkLsr,
        s?.optInt("psi", d.shockPsi) ?: d.shockPsi, s?.optInt("lsc", d.shockLsc) ?: d.shockLsc, s?.optInt("lsr", d.shockLsr) ?: d.shockLsr,
        s?.optString("lever", d.shockLever) ?: d.shockLever,
    )
}

/** What the Bike tab and Home show about the suspension, from /api/suspension. */
data class SuspensionSummary(
    /** Active profile name, or null when the setup is custom (no profile). */
    val profile: String?,
    /** Differences from that profile (0 = matches). */
    val changes: Int,
    val weightLbs: Int,
    val style: String,
    val wheel: String,
    val forkLsc: Int,
    val forkLscMax: Int,
)

/**
 * A setup that is safe to keep: fork and shock are objects, profiles (when present) is a list
 * of objects, and the whole is under 64 KB. Imports and the dashboard check this before saving,
 * so a bad file cannot leave a setup that fails on every start.
 */
fun isValidSuspension(o: JSONObject): Boolean {
    if (o.optJSONObject("fork") == null || o.optJSONObject("shock") == null) return false
    if (o.has("profiles")) {
        val a = o.optJSONArray("profiles") ?: return false
        if ((0 until a.length()).any { a.optJSONObject(it) == null }) return false
    }
    return o.toString().length <= 64 * 1024
}

/** The setup kept on this phone, summarized for Home and the Bike tab; null before the first save. */
suspend fun fetchSuspensionSummary(prefs: Prefs): SuspensionSummary? = withContext(Dispatchers.IO) {
    val obj = prefs.suspensionJson.takeIf { it.isNotBlank() }?.let { runCatching { JSONObject(it) }.getOrNull() }
        ?: return@withContext null
    val setup = parseSetup(obj)
    val arr = obj.optJSONArray("profiles")
    val profiles = (0 until (arr?.length() ?: 0)).mapNotNull { i ->
        val p = arr?.optJSONObject(i) ?: return@mapNotNull null
        Profile(p.optString("name", "Profile ${i + 1}"), parseSetup(p))
    }.ifEmpty { DEFAULT_PROFILES }
    val act = obj.optString("active_profile", "")
    val activeName = when {
        act.isBlank() -> profiles.first().name
        act == NO_PROFILE || act == "Working Setup" -> NO_PROFILE
        else -> act
    }
    val active = profiles.firstOrNull { it.name == activeName }
    SuspensionSummary(
        profile = active?.name,
        changes = active?.let { setup.changesFrom(it.setup).size } ?: 0,
        weightLbs = setup.weightLbs, style = styleName(setup.style),
        wheel = if (setup.wheel == "mullet") "Mullet" else "29\"",
        forkLsc = setup.forkLsc, forkLscMax = Adj.FORK_LSC.max,
    )
}

private sealed interface SheetKind {
    data class Dial(val adj: Adj) : SheetKind
    data class Air(val fork: Boolean) : SheetKind
    data object Rider : SheetKind
    data object Profiles : SheetKind
    data object Diagnose : SheetKind
    data class Sag(val fork: Boolean) : SheetKind
    data object Ask : SheetKind
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SuspensionScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { Prefs(context) }
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }

    var setup by remember { mutableStateOf(Setup()) }
    var profiles by remember { mutableStateOf(DEFAULT_PROFILES) }
    var activeName by remember { mutableStateOf(DEFAULT_PROFILES.first().name) }
    var loaded by remember { mutableStateOf(false) }
    var sheet by remember { mutableStateOf<SheetKind?>(null) }
    var showCompare by remember { mutableStateOf(false) }
    var newNameDialog by remember { mutableStateOf(false) }
    var confirmLoad by remember { mutableStateOf<Profile?>(null) }
    var sag by remember { mutableStateOf<Map<String, SagReading>>(emptyMap()) }
    var aiFeel by remember { mutableStateOf("") }
    var aiBusy by remember { mutableStateOf(false) }
    var aiAnswer by remember { mutableStateOf<AiAnswer?>(null) }
    var aiError by remember { mutableStateOf<String?>(null) }
    var aiKey by remember { mutableStateOf<AiKeyStatus?>(null) }
    var keyBusy by remember { mutableStateOf(false) }
    var keyError by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(sheet == SheetKind.Ask) {
        if (sheet == SheetKind.Ask) aiKey = fetchAiStatus(context)
    }

    val active = profiles.firstOrNull { it.name == activeName }
    val changes = active?.let { setup.changesFrom(it.setup) } ?: emptyList()

    fun applyJson(obj: JSONObject) {
        setup = parseSetup(obj)
        sag = parseSag(obj.optJSONObject("sag"))
        val arr = obj.optJSONArray("profiles")
        val read = (0 until (arr?.length() ?: 0)).mapNotNull { i ->
            val p = arr?.optJSONObject(i) ?: return@mapNotNull null
            Profile(p.optString("name", "Profile ${i + 1}"), parseSetup(p))
        }
        if (read.isNotEmpty()) profiles = read
        val act = obj.optString("active_profile", "")
        activeName = when {
            act.isBlank() -> profiles.first().name
            act == NO_PROFILE || act == "Working Setup" -> NO_PROFILE
            else -> act
        }
    }

    // Load the setup kept on this phone (the defaults until the first change).
    LaunchedEffect(Unit) {
        prefs.suspensionJson.takeIf { it.isNotBlank() }
            ?.let { runCatching { JSONObject(it) }.getOrNull() }
            ?.let { applyJson(it) }
        loaded = true
    }

    fun payload(): String = setup.toJson().apply {
        put("active_profile", if (active != null) activeName else NO_PROFILE)
        put("sag", sag.toJson())
        put("profiles", JSONArray().apply { profiles.forEach { p -> put(p.setup.toJson().put("name", p.name)) } })
    }.toString()

    // Autosave on the phone shortly after the last change.
    LaunchedEffect(setup, profiles, activeName, sag) {
        if (!loaded) return@LaunchedEffect
        delay(700)
        val body = payload()
        if (body == prefs.suspensionJson) return@LaunchedEffect
        prefs.suspensionJson = body
    }

    fun saveToProfile(name: String) {
        val idx = profiles.indexOfFirst { it.name.equals(name, ignoreCase = true) }
        val entry = Profile(if (idx >= 0) profiles[idx].name else name, setup)
        profiles = if (idx >= 0) profiles.toMutableList().apply { set(idx, entry) } else profiles + entry
        activeName = entry.name
        scope.launch { snackbar.showSnackbar("Saved to \"${entry.name}\"") }
    }

    fun loadProfile(p: Profile) {
        setup = p.setup.copy(shockLever = setup.shockLever)
        activeName = p.name
        sheet = null
    }

    val c = Avx.c
    Scaffold(
        topBar = {
            Bar("Suspension", "FOX 36 GRIP X2 fork · Float X shock · clicks out from closed", onBack) {
                ProfilePill(active?.name, changes.size) { sheet = SheetKind.Profiles }
                Spacer(Modifier.width(8.dp))
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
        containerColor = c.app,
    ) { pad ->
        Column(
            Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Match status: which profile, and how far the knobs are from it.
            MatchBanner(active?.name, changes) { sheet = SheetKind.Profiles }

            // Fork
            Panel {
                PartHead("Fork", "FOX 36 Factory GRIP X2 · 160 mm · sag 17.5% (1.10\")")
                ViewNote("Top of the fork legs, looking down from the saddle")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DialTile(Modifier.weight(1f), "Left · air", badge = delta(setup.forkPsi, active?.setup?.forkPsi, "psi"), onClick = { sheet = SheetKind.Air(true) }) {
                        AirCap(Modifier.size(104.dp))
                        ValueLine(listOf(Triple("Air", "${setup.forkPsi}", "psi")), changed = setOf("Air").filter { active != null && setup.forkPsi != active.setup.forkPsi })
                    }
                    DialTile(Modifier.weight(1f), "Right · compression", badge = pairBadge(setup, active?.setup, Adj.FORK_HSC, Adj.FORK_LSC), onClick = { sheet = SheetKind.Dial(Adj.FORK_LSC) }) {
                        ConcentricDial(setup.forkHsc, 8, setup.forkLsc, 16, DialHue.Blue, Modifier.size(104.dp), innerHue = DialHue.Black, numbers = false,
                            outerProfile = active?.setup?.forkHsc, innerProfile = active?.setup?.forkLsc)
                        ValueLine(listOf(Triple("HSC", "${setup.forkHsc}", "/8"), Triple("LSC", "${setup.forkLsc}", "/16")), changed = changedNames(setup, active?.setup, Adj.FORK_HSC, Adj.FORK_LSC))
                    }
                }
                ViewNote("Bottom of the right leg, looking up from below")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DialTile(Modifier.weight(1f), "Rebound", badge = pairBadge(setup, active?.setup, Adj.FORK_HSR, Adj.FORK_LSR), onClick = { sheet = SheetKind.Dial(Adj.FORK_LSR) }) {
                        ConcentricDial(setup.forkHsr, 8, setup.forkLsr, 16, DialHue.Red, Modifier.size(104.dp), numbers = false,
                            outerProfile = active?.setup?.forkHsr, innerProfile = active?.setup?.forkLsr)
                        ValueLine(listOf(Triple("HSR", "${setup.forkHsr}", "/8"), Triple("LSR", "${setup.forkLsr}", "/16")), changed = changedNames(setup, active?.setup, Adj.FORK_HSR, Adj.FORK_LSR))
                    }
                    Column(
                        Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).border(1.dp, c.line, RoundedCornerShape(14.dp)).padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        listOf("Outer ring = high speed", "Inner knob = low speed", "0 = turned fully clockwise", "Count clicks out ↺").forEach {
                            Text(it, fontSize = 11.5.sp, color = c.ink2)
                        }
                    }
                }
            }

            // Shock
            Panel {
                PartHead("Shock", "FOX Float X Factory EVOL · 185×55 · sag 28.5% (0.62\")")
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DialTile(Modifier.weight(1f), "Air", badge = delta(setup.shockPsi, active?.setup?.shockPsi, "psi"), onClick = { sheet = SheetKind.Air(false) }) {
                        Box(Modifier.height(64.dp), contentAlignment = Alignment.Center) {
                            Num("${setup.shockPsi}", 36, unit = "psi",
                                color = if (active != null && setup.shockPsi != active.setup.shockPsi) c.warn else c.ink)
                        }
                        Lbl("Climb switch", Modifier.padding(bottom = 4.dp))
                        LeverSwitch(setup.shockLever) { setup = setup.copy(shockLever = it) }
                    }
                    DialTile(Modifier.weight(1f), "Dials", badge = pairBadge(setup, active?.setup, Adj.SHOCK_LSC, Adj.SHOCK_LSR), onClick = null) {
                        Row {
                            listOf(Adj.SHOCK_LSC, Adj.SHOCK_LSR).forEach { a ->
                                Column(
                                    Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable { sheet = SheetKind.Dial(a) },
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    AdjusterDial(setup.get(a), a.max, a.hue, Modifier.size(70.dp), profile = active?.setup?.get(a), numbers = false)
                                    ValueLine(listOf(Triple(a.short, "${setup.get(a)}", "/${a.max}")), changed = changedNames(setup, active?.setup, a))
                                }
                            }
                        }
                    }
                }
            }

            // Sag
            Panel {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Straighten, null, tint = c.accent, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(10.dp))
                    Text("Sag", style = AvxType.num(19, FontWeight.Bold), color = c.ink, modifier = Modifier.weight(1f))
                    Text("Set air first, then damping", fontSize = 12.sp, color = c.ink2)
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(true, false).forEach { fork ->
                        val spec = if (fork) SAG_FORK else SAG_SHOCK
                        val st = sagState(spec, sag[if (fork) "fork" else "shock"], if (fork) setup.forkPsi else setup.shockPsi)
                        DialTile(Modifier.weight(1f), spec.label, badge = null, onClick = { sheet = SheetKind.Sag(fork) }) {
                            if (st == null) {
                                Text("—", style = AvxType.num(26), color = c.mute)
                                Text("Tap to measure", fontSize = 11.5.sp, color = c.ink2)
                            } else {
                                Num("%.1f".format(st.pct), 26, unit = "%", color = if (st.ok && !st.stale) c.accent else c.warn)
                                Text(
                                    when {
                                        st.stale -> "Air changed: measure again"
                                        st.ok -> "On target (${spec.target}%)"
                                        else -> "About ${st.suggestPsi} psi"
                                    },
                                    fontSize = 11.5.sp, color = c.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }

            // Rider and bike
            val base = baseline(setup.weightLbs, setup.style, setup.wheel)
            Panel(Modifier.clickable(onClickLabel = "Edit rider and bike") { sheet = SheetKind.Rider }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Rider and bike", style = AvxType.num(19, FontWeight.Bold), color = c.ink, modifier = Modifier.weight(1f))
                    Num("${setup.weightLbs}", 20, unit = "lb")
                }
                Text("${styleName(setup.style)} · ${if (setup.wheel == "mullet") "27.5\" mullet" else "29\" (stock)"}", fontSize = 13.sp, color = c.ink2)
                Spacer(Modifier.height(8.dp))
                Lbl("Suggested start")
                Text(
                    "Fork ${base.forkPsi} psi · ${base.forkHsc}/${base.forkLsc}/${base.forkHsr}/${base.forkLsr}   Shock ${base.shockPsi} psi · ${base.shockLsc}/${base.shockLsr}",
                    style = AvxType.mono, color = c.ink2, modifier = Modifier.padding(top = 2.dp),
                )
                Text("Edit →", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = c.accent, modifier = Modifier.padding(top = 8.dp))
            }

            // Diagnose
            Panel(Modifier.clickable(onClickLabel = "Diagnose") { sheet = SheetKind.Diagnose }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Build, null, tint = c.accent, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Symptoms", style = AvxType.num(19, FontWeight.Bold), color = c.ink)
                        Text("Pick the symptom to get a dial change.", fontSize = 12.sp, color = c.ink2)
                        Text("Diagnose →", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = c.accent, modifier = Modifier.padding(top = 6.dp))
                    }
                }
            }

            // Ask AI
            Panel(Modifier.clickable(onClickLabel = "Ask AI") { sheet = SheetKind.Ask }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.AutoAwesome, null, tint = c.accent, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Ask AI", style = AvxType.num(19, FontWeight.Bold), color = c.ink)
                        Text(
                            aiAnswer?.summary ?: "Describe how the bike should feel; get suggested dial changes.",
                            fontSize = 12.sp, color = c.ink2, maxLines = 2, overflow = TextOverflow.Ellipsis,
                        )
                        Text(if (aiAnswer != null) "See suggestions →" else "Ask →", fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                            color = c.accent, modifier = Modifier.padding(top = 6.dp))
                    }
                }
            }

            Text(
                if (loaded) "Saved on this phone on each change" else "Loading…",
                style = AvxType.mono, color = c.mute,
                modifier = Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 16.dp), textAlign = TextAlign.Center,
            )
        }
    }

    // ---------- sheets ----------
    val current = sheet
    if (current != null) {
        val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { sheet = null },
            sheetState = state,
            containerColor = Avx.c.panel,
        ) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp).padding(bottom = 18.dp).navigationBarsPadding()) {
                when (current) {
                    is SheetKind.Dial -> DialSheet(current.adj, setup, active, onSwitch = { sheet = SheetKind.Dial(it) },
                        onChange = { a, v -> setup = setup.with(a, v) }, onDone = { sheet = null })
                    is SheetKind.Air -> AirSheet(current.fork, setup, active, onChange = { setup = it }, onDone = { sheet = null })
                    SheetKind.Rider -> RiderSheet(setup, onChange = { setup = it }, onDone = { sheet = null })
                    SheetKind.Profiles -> ProfileSheet(
                        profiles, activeName, changes,
                        onLoad = { p -> if (changes.isNotEmpty() && p.name != activeName) confirmLoad = p else loadProfile(p) },
                        onSave = { active?.let { saveToProfile(it.name) } },
                        onSaveNew = { newNameDialog = true },
                        onDelete = { p ->
                            profiles = profiles.filterNot { it.name == p.name }
                            if (activeName == p.name) activeName = NO_PROFILE
                        },
                        onDetach = { activeName = NO_PROFILE },
                        onCompare = { showCompare = true },
                    )
                    is SheetKind.Sag -> SagSheet(
                        current.fork, setup, sag[if (current.fork) "fork" else "shock"],
                        onReading = { r ->
                            val k = if (current.fork) "fork" else "shock"
                            sag = if (r == null) sag - k else sag + (k to r)
                        },
                        onSetPsi = { setup = it },
                        onSwitch = { sheet = SheetKind.Sag(it) },
                        onDone = { sheet = null },
                    )
                    SheetKind.Ask -> AskSheet(
                        setup, aiFeel, aiBusy, aiAnswer, aiError,
                        enabled = true,
                        keyStatus = aiKey, keyBusy = keyBusy, keyError = keyError,
                        onKey = { key ->
                            keyBusy = true; keyError = null
                            scope.launch {
                                val (st, err) = saveAiKey(context, key)
                                if (st != null) aiKey = st.copy(saves = (aiKey?.saves ?: 0) + 1)
                                keyError = err; keyBusy = false
                            }
                        },
                        onFeel = { aiFeel = it },
                        onAsk = {
                            aiBusy = true; aiError = null; aiAnswer = null
                            val body = setup.toJson().apply {
                                put("active_profile", if (active != null) activeName else NO_PROFILE)
                                put("sag", sag.toJson())
                            }
                            scope.launch {
                                val (a, err) = askAi(context, aiFeel.trim(), body)
                                aiAnswer = a; aiError = err; aiBusy = false
                                aiKey = fetchAiStatus(context).copy(saves = aiKey?.saves ?: 0) // the day's question count
                            }
                        },
                        onApply = { list ->
                            val before = setup
                            setup = list.fold(setup) { acc, ch -> acc.withSetting(ch.setting, ch.to) }
                            scope.launch {
                                val r = snackbar.showSnackbar("Applied ${list.size} ${if (list.size == 1) "change" else "changes"}", actionLabel = "Undo", duration = SnackbarDuration.Long)
                                if (r == SnackbarResult.ActionPerformed) setup = before
                            }
                        },
                        onClear = { aiAnswer = null; aiError = null },
                    )
                    SheetKind.Diagnose -> DiagnoseSheet { s ->
                        val before = setup
                        setup = s.apply(setup)
                        sheet = null
                        scope.launch {
                            val r = snackbar.showSnackbar("Applied: ${s.action}", actionLabel = "Undo", duration = SnackbarDuration.Long)
                            if (r == SnackbarResult.ActionPerformed) setup = before
                        }
                    }
                }
            }
        }
    }

    if (newNameDialog) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { newNameDialog = false },
            title = { Text("Save as new profile") },
            text = { OutlinedTextField(name, { name = it }, singleLine = true, placeholder = { Text("e.g. Moab slickrock") }) },
            confirmButton = { Button(onClick = { if (name.isNotBlank()) { saveToProfile(name.trim()); newNameDialog = false; sheet = null } }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { newNameDialog = false }) { Text("Cancel") } },
        )
    }

    confirmLoad?.let { p ->
        AlertDialog(
            onDismissRequest = { confirmLoad = null },
            title = { Text("Load \"${p.name}\"?") },
            text = { Text("${changes.size} unsaved ${if (changes.size == 1) "change" else "changes"} to \"$activeName\" will be lost.") },
            confirmButton = { Button(onClick = { loadProfile(p); confirmLoad = null }) { Text("Load") } },
            dismissButton = { TextButton(onClick = { confirmLoad = null }) { Text("Cancel") } },
        )
    }

    if (showCompare) CompareDialog(setup, profiles) { showCompare = false }
}

private fun styleName(s: String) = when (s) { "plush" -> "Plush"; "enduro" -> "Enduro"; "park" -> "Park"; else -> "Balanced" }

private fun delta(now: Int, profile: Int?, unit: String): String? =
    if (profile == null || now == profile) null else "${if (now > profile) "+" else ""}${now - profile} $unit"

private fun changedNames(s: Setup, p: Setup?, vararg adj: Adj): List<String> =
    if (p == null) emptyList() else adj.filter { s.get(it) != p.get(it) }.map { it.short }

private fun pairBadge(s: Setup, p: Setup?, vararg adj: Adj): String? {
    if (p == null) return null
    val diff = adj.filter { s.get(it) != p.get(it) }
    return when (diff.size) {
        0 -> null
        1 -> diff[0].let { a -> val d = s.get(a) - p.get(a); "${a.short} ${if (d > 0) "+" else ""}$d" }
        else -> "${diff.size} changed"
    }
}

@Composable
private fun ProfilePill(name: String?, changes: Int, onClick: () -> Unit) {
    val c = Avx.c
    val (bg, fg) = when {
        name == null -> c.panel2 to c.ink2
        changes > 0 -> c.warn.copy(alpha = 0.14f) to c.warn
        else -> c.accentSoft to c.accent
    }
    Row(
        Modifier.minimumInteractiveComponentSize().clip(RoundedCornerShape(50)).background(bg).clickable(onClickLabel = "Setup profiles", role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            (name ?: "No profile").let { if (it.length > 16) it.take(15) + "…" else it } + " ▾",
            color = fg, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
        )
    }
}

/** Whether the knobs match the active profile, as a chip and one line. */
@Composable
private fun MatchBanner(profile: String?, changes: List<Change>, onClick: () -> Unit) {
    val c = Avx.c
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(onClickLabel = "Setup profiles", onClick = onClick)
            .padding(horizontal = 2.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when {
            profile == null -> Chip("Custom", c.ink2, c.panel2)
            changes.isEmpty() -> Chip("Matches", c.accent, c.accentSoft)
            else -> Chip("${changes.size} changed", c.warn, c.warn.copy(alpha = 0.14f))
        }
        Spacer(Modifier.width(10.dp))
        Text(
            when {
                profile == null -> "No profile picked: the dials are saved as they are"
                changes.isEmpty() -> "Every dial matches \"$profile\""
                else -> changes.joinToString(" · ") { "${it.label} ${it.from}→${it.to}" }
            },
            fontSize = 12.sp, color = c.ink2, maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun PartHead(title: String, spec: String) {
    Row(verticalAlignment = Alignment.Bottom) {
        Text(title, style = AvxType.num(21, FontWeight.Bold), color = Avx.c.ink)
        Spacer(Modifier.width(8.dp))
        Text(spec, fontSize = 11.sp, color = Avx.c.mute, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(bottom = 3.dp))
    }
}

@Composable
private fun ViewNote(text: String) {
    Row(Modifier.padding(top = 8.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Filled.Visibility, null, Modifier.size(13.dp), tint = Avx.c.mute)
        Spacer(Modifier.width(5.dp))
        Text(text, fontSize = 11.5.sp, color = Avx.c.mute)
    }
}

@Composable
private fun DialTile(modifier: Modifier, label: String, badge: String?, onClick: (() -> Unit)?, content: @Composable ColumnScope.() -> Unit) {
    val c = Avx.c
    Box(
        modifier.clip(RoundedCornerShape(14.dp)).background(c.panel2).border(1.dp, c.line, RoundedCornerShape(14.dp))
            .let { if (onClick != null) it.clickable(onClick = onClick) else it },
    ) {
        Column(Modifier.fillMaxWidth().padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Lbl(label, Modifier.fillMaxWidth().padding(start = 4.dp, bottom = 2.dp))
            content()
        }
        if (badge != null) {
            Text(badge, color = c.warn, style = AvxType.mono, fontSize = 11.sp,
                modifier = Modifier.align(Alignment.TopEnd).padding(6.dp).clip(RoundedCornerShape(6.dp))
                    .background(c.warn.copy(alpha = 0.14f)).padding(horizontal = 6.dp, vertical = 2.dp))
        }
    }
}

@Composable
private fun ValueLine(items: List<Triple<String, String, String>>, changed: List<String>) {
    val c = Avx.c
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Bottom) {
        items.forEach { (name, v, unit) ->
            Row(verticalAlignment = Alignment.Bottom) {
                Text("$name ", style = AvxType.mono, fontSize = 11.5.sp, color = c.mute, modifier = Modifier.padding(bottom = 2.dp))
                Text(v, style = AvxType.num(18), color = if (name in changed) c.warn else c.ink)
                Text(unit, fontSize = 11.sp, color = c.ink2, modifier = Modifier.padding(bottom = 2.dp))
            }
        }
    }
}

@Composable
private fun LeverSwitch(value: String, onChange: (String) -> Unit) {
    val c = Avx.c
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(c.app).border(1.dp, c.line, RoundedCornerShape(10.dp)).padding(3.dp)) {
        listOf("OPEN" to c.accent, "FIRM" to c.warn).forEach { (v, col) ->
            val on = value == v
            Box(
                Modifier.weight(1f).clip(RoundedCornerShape(8.dp)).background(if (on) col else Color.Transparent)
                    .selectable(selected = on, role = Role.RadioButton) { onChange(v) }.padding(vertical = 13.dp),
                contentAlignment = Alignment.Center,
            ) { Text(v, style = AvxType.mono, fontSize = 11.5.sp, color = if (!on) c.ink2 else if (v == "OPEN") c.accentInk else Color(0xFF14181C)) }
        }
    }
}

@Composable
private fun Segmented(options: List<Pair<String, String>>, selected: String, onSelect: (String) -> Unit) {
    val c = Avx.c
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(c.panel2).border(1.dp, c.line, RoundedCornerShape(12.dp)).padding(3.dp)) {
        options.forEach { (k, label) ->
            val on = k == selected
            Box(
                Modifier.weight(1f).clip(RoundedCornerShape(9.dp)).background(if (on) c.ink else Color.Transparent)
                    .clickable { onSelect(k) }.padding(vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) { Text(label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = if (on) c.app else c.ink2, maxLines = 1) }
        }
    }
}

@Composable
private fun StepButton(top: String, bottom: String, modifier: Modifier, onClick: () -> Unit) {
    val c = Avx.c
    Column(
        modifier.clip(RoundedCornerShape(14.dp)).background(c.panel2).border(1.dp, c.line, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick).padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(top, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = c.ink)
        Text(bottom, fontSize = 11.sp, color = c.mute)
    }
}

/** The "how far to turn" box. */
@Composable
private fun TurnHint(text: String, ok: Boolean) {
    val c = Avx.c
    val col = if (ok) c.accent else c.warn
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(col.copy(alpha = 0.12f))
            .border(1.dp, col.copy(alpha = 0.35f), RoundedCornerShape(14.dp)).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(if (ok) "✓" else "↻", fontSize = 20.sp, color = col)
        Spacer(Modifier.width(10.dp))
        Text(text, fontSize = 13.sp, color = c.ink)
    }
}

/** A sheet's title. */
@Composable
private fun SheetTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, style = AvxType.num(24, FontWeight.Bold), color = Avx.c.ink, modifier = modifier)
}

/** Primary (mint) and secondary (outlined) sheet buttons. */
@Composable
private fun SheetButtons(secondary: String, secondaryEnabled: Boolean, onSecondary: () -> Unit, primary: String, onPrimary: () -> Unit) {
    val c = Avx.c
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedButton(onClick = onSecondary, enabled = secondaryEnabled, modifier = Modifier.weight(1f).height(48.dp),
            shape = RoundedCornerShape(14.dp), border = androidx.compose.foundation.BorderStroke(1.dp, c.line)) {
            Text(secondary, color = if (secondaryEnabled) c.ink else c.mute)
        }
        Button(onClick = onPrimary, modifier = Modifier.weight(1f).height(48.dp), shape = RoundedCornerShape(14.dp)) { Text(primary, fontWeight = FontWeight.SemiBold) }
    }
}

@Composable
private fun DialSheet(adj: Adj, setup: Setup, active: Profile?, onSwitch: (Adj) -> Unit, onChange: (Adj, Int) -> Unit, onDone: () -> Unit) {
    val v = setup.get(adj)
    val pv = active?.setup?.get(adj)
    val partner = adj.partner()
    val isFork = adj.name.startsWith("FORK")
    Text(
        when (adj) {
            Adj.FORK_HSC, Adj.FORK_LSC -> "Fork compression"
            Adj.FORK_HSR, Adj.FORK_LSR -> "Fork rebound"
            Adj.SHOCK_LSC -> "Shock compression (LSC)"
            Adj.SHOCK_LSR -> "Shock rebound (LSR)"
        },
        style = AvxType.num(24, FontWeight.Bold), color = Avx.c.ink,
    )
    Text(adj.where, fontSize = 12.5.sp, color = Avx.c.ink2)
    if (partner != null) {
        Spacer(Modifier.height(10.dp))
        val outer = if (adj.part == "outer ring") adj else partner
        val inner = if (adj.part == "inner knob") adj else partner
        Segmented(listOf(outer.name to "${outer.short} · outer ring", inner.name to "${inner.short} · inner knob"), adj.name) { onSwitch(Adj.valueOf(it)) }
    }
    // The bottom of the dial square is empty (the gap in the sweep), so let it overhang the text below.
    Box(Modifier.fillMaxWidth().height(266.dp).padding(top = 4.dp), contentAlignment = Alignment.TopCenter) {
        if (partner != null && isFork) {
            val outer = if (adj.part == "outer ring") adj else partner
            val inner = if (adj.part == "inner knob") adj else partner
            ConcentricDial(
                setup.get(outer), outer.max, setup.get(inner), inner.max, outer.hue, Modifier.wrapContentHeight(Alignment.Top, unbounded = true).size(300.dp),
                outerProfile = active?.setup?.get(outer), innerProfile = active?.setup?.get(inner), innerHue = inner.hue,
                focus = if (adj == outer) DialFocus.Outer else DialFocus.Inner, arrows = adj.outWord to adj.inWord,
                labelColor = Avx.c.ink2,
            ) { onChange(adj, it) }
        } else {
            AdjusterDial(v, adj.max, adj.hue, Modifier.wrapContentHeight(Alignment.Top, unbounded = true).size(300.dp), profile = pv, every = 2, arrows = adj.outWord to adj.inWord, labelColor = Avx.c.ink2) { onChange(adj, it) }
        }
    }
    Text(adj.what, fontSize = 12.5.sp, color = Avx.c.ink2, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
    Spacer(Modifier.height(10.dp))
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        StepButton("↻ 1 click in", adj.inWord, Modifier.weight(1f)) { onChange(adj, v - 1) }
        Column(Modifier.width(84.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("$v", style = AvxType.num(48, FontWeight.Bold), color = Avx.c.ink)
            Lbl("of ${adj.max} out")
        }
        StepButton("1 click out ↺", adj.outWord, Modifier.weight(1f)) { onChange(adj, v + 1) }
    }
    Spacer(Modifier.height(12.dp))
    if (active == null || pv == null) {
        TurnHint("Clockwise ↻ turns it in (${adj.inWord}). Counter-clockwise ↺ turns it out (${adj.outWord}).", ok = false)
    } else if (v == pv) {
        TurnHint("Matches \"${active.name}\".", ok = true)
    } else {
        val n = kotlin.math.abs(v - pv)
        val dir = if (pv < v) "clockwise" else "counter-clockwise"
        TurnHint("To match \"${active.name}\", turn the ${adj.part} $n ${if (n == 1) "click" else "clicks"} $dir to $pv.", ok = false)
    }
    Spacer(Modifier.height(12.dp))
    SheetButtons(if (pv != null) "Reset to $pv" else "Reset", pv != null && pv != v, { pv?.let { onChange(adj, it) } }, "Done", onDone)
}

@Composable
private fun AirSheet(fork: Boolean, setup: Setup, active: Profile?, onChange: (Setup) -> Unit, onDone: () -> Unit) {
    val v = if (fork) setup.forkPsi else setup.shockPsi
    val pv = active?.setup?.let { if (fork) it.forkPsi else it.shockPsi }
    val step = if (fork) 1 else 5
    val (lo, hi) = if (fork) 50 to 130 else 100 to 320
    fun set(x: Int) { val c = x.coerceIn(lo, hi); onChange(if (fork) setup.copy(forkPsi = c) else setup.copy(shockPsi = c)) }
    SheetTitle(if (fork) "Fork air" else "Shock air")
    Text(
        if (fork) "Schrader valve under the orange cap, top of the left leg" else "Schrader valve on the EVOL air can",
        fontSize = 12.5.sp, color = Avx.c.ink2,
    )
    Spacer(Modifier.height(18.dp))
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        StepButton("− $step", "softer", Modifier.weight(1f)) { set(v - step) }
        Column(Modifier.width(120.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("$v", style = AvxType.num(56, FontWeight.Bold), color = AirOrange)
            Lbl("psi")
        }
        StepButton("+ $step", "firmer", Modifier.weight(1f)) { set(v + step) }
    }
    Spacer(Modifier.height(14.dp))
    Text(
        if (fork) "Target sag 17.5%, about 1.10\" (28 mm) of stanchion." else "Target sag 28.5%, about 0.62\" of shaft.",
        fontSize = 13.sp, color = Avx.c.ink,
    )
    Text(
        "After adding air, compress it about 25% of travel 10 times to equalize the chambers, then check again.",
        fontSize = 12.5.sp, color = Avx.c.ink2,
    )
    Spacer(Modifier.height(12.dp))
    when {
        active == null || pv == null -> {}
        v == pv -> TurnHint("Matches \"${active.name}\".", ok = true)
        else -> TurnHint("To match \"${active.name}\", ${if (pv > v) "add" else "let out"} ${kotlin.math.abs(pv - v)} psi to reach $pv.", ok = false)
    }
    Spacer(Modifier.height(12.dp))
    SheetButtons(if (pv != null) "Reset to $pv" else "Reset", pv != null && pv != v, { pv?.let { set(it) } }, "Done", onDone)
}

@Composable
private fun RiderSheet(setup: Setup, onChange: (Setup) -> Unit, onDone: () -> Unit) {
    val base = baseline(setup.weightLbs, setup.style, setup.wheel)
    SheetTitle("Rider and bike")
    Spacer(Modifier.height(12.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Weight with gear", color = Avx.c.ink2, modifier = Modifier.weight(1f))
        Num("${setup.weightLbs}", 24, unit = "lb", color = Avx.c.accent)
    }
    Slider(
        setup.weightLbs.toFloat(), { onChange(setup.copy(weightLbs = it.toInt())) }, valueRange = 120f..260f, steps = 139,
        colors = androidx.compose.material3.SliderDefaults.colors(
            thumbColor = Avx.c.accent, activeTrackColor = Avx.c.accent, inactiveTrackColor = Avx.c.panel2,
            activeTickColor = Color.Transparent, inactiveTickColor = Color.Transparent,
        ),
    )
    Lbl("Riding style")
    Spacer(Modifier.height(6.dp))
    Segmented(listOf("balanced" to "Balanced", "plush" to "Plush", "enduro" to "Enduro", "park" to "Park"), setup.style) { onChange(setup.copy(style = it)) }
    Spacer(Modifier.height(10.dp))
    Lbl("Rear wheel")
    Spacer(Modifier.height(6.dp))
    Segmented(listOf("29" to "29\" (stock)", "mullet" to "27.5\" mullet"), setup.wheel) { onChange(setup.copy(wheel = it)) }
    if (setup.wheel == "mullet") {
        Text("Also set the wheel size in Avinox Ride.", fontSize = 12.5.sp, color = Avx.c.warn, modifier = Modifier.padding(top = 6.dp))
    }
    Spacer(Modifier.height(14.dp))
    Lbl("Suggested start")
    Text(
        "Fork ${base.forkPsi} psi · HSC ${base.forkHsc} · LSC ${base.forkLsc} · HSR ${base.forkHsr} · LSR ${base.forkLsr}\n" +
            "Shock ${base.shockPsi} psi · LSC ${base.shockLsc} · LSR ${base.shockLsr}",
        style = AvxType.mono, color = Avx.c.ink2, modifier = Modifier.padding(top = 2.dp),
    )
    Spacer(Modifier.height(12.dp))
    SheetButtons("Set dials to this", true, { onChange(base.copy(shockLever = setup.shockLever)); onDone() }, "Done", onDone)
}

@Composable
private fun ProfileSheet(
    profiles: List<Profile>,
    activeName: String,
    changes: List<Change>,
    onLoad: (Profile) -> Unit,
    onSave: () -> Unit,
    onSaveNew: () -> Unit,
    onDelete: (Profile) -> Unit,
    onDetach: () -> Unit,
    onCompare: () -> Unit,
) {
    var confirmDelete by remember { mutableStateOf<Profile?>(null) }
    val hasActive = profiles.any { it.name == activeName }
    Row(verticalAlignment = Alignment.CenterVertically) {
        SheetTitle("Setup profiles", Modifier.weight(1f))
        TextButton(onClick = onCompare) { Text("Compare") }
    }
    if (hasActive && changes.isNotEmpty()) {
        Spacer(Modifier.height(6.dp))
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Avx.c.warn.copy(alpha = 0.12f)).border(1.dp, Avx.c.warn.copy(alpha = 0.35f), RoundedCornerShape(14.dp)).padding(12.dp)) {
            Text("${changes.size} unsaved ${if (changes.size == 1) "change" else "changes"} from \"$activeName\"", fontWeight = FontWeight.Bold, color = Avx.c.warn)
            changes.forEach { c ->
                Text("${c.label}: ${c.from} → ${c.to}${if (c.unit == "psi") " psi" else ""}", style = AvxType.mono, color = Avx.c.ink)
            }
            Spacer(Modifier.height(8.dp))
            Button(onClick = onSave, modifier = Modifier.fillMaxWidth()) { Text("Save to \"$activeName\"") }
        }
    }
    Spacer(Modifier.height(10.dp))
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        profiles.forEach { p ->
            val on = p.name == activeName
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                    .background(if (on) Avx.c.accentSoft else Avx.c.panel2)
                    .border(1.dp, if (on) Avx.c.accent.copy(alpha = 0.5f) else Avx.c.line, RoundedCornerShape(12.dp))
                    .clickable { onLoad(p) }.padding(start = 14.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(p.name, fontWeight = FontWeight.SemiBold, color = if (on) Avx.c.accent else Avx.c.ink)
                    Text(
                        "Fork ${p.setup.forkPsi} psi · ${p.setup.forkHsc}/${p.setup.forkLsc}/${p.setup.forkHsr}/${p.setup.forkLsr}  ·  Shock ${p.setup.shockPsi} psi · ${p.setup.shockLsc}/${p.setup.shockLsr}",
                        style = AvxType.mono, fontSize = 11.sp, color = Avx.c.ink2,
                    )
                }
                if (on) Icon(Icons.Filled.CheckCircle, null, tint = Avx.c.accent, modifier = Modifier.size(20.dp))
                IconButton(onClick = { confirmDelete = p }) { Icon(Icons.Filled.Delete, "Delete ${p.name}", tint = Avx.c.mute, modifier = Modifier.size(18.dp)) }
            }
        }
    }
    Spacer(Modifier.height(10.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedButton(onClick = onSaveNew, modifier = Modifier.weight(1f).height(46.dp)) { Text("Save as new…") }
        OutlinedButton(onClick = onDetach, enabled = hasActive, modifier = Modifier.weight(1f).height(46.dp)) { Text("No profile") }
    }
    Text("Fork values read HSC/LSC/HSR/LSR, shock LSC/LSR, in clicks out.", fontSize = 11.5.sp,
        color = Avx.c.mute, modifier = Modifier.padding(top = 8.dp))

    confirmDelete?.let { p ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("Delete \"${p.name}\"?") },
            text = { Text("Deletes the profile on the phone and on the dashboard.") },
            confirmButton = { Button(onClick = { onDelete(p); confirmDelete = null }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun DiagnoseSheet(onApply: (Symptom) -> Unit) {
    var picked by remember { mutableStateOf<Symptom?>(null) }
    SheetTitle("What does it feel like?")
    Spacer(Modifier.height(10.dp))
    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SYMPTOMS.forEach { s ->
            val on = picked?.id == s.id
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                    .background(if (on) Avx.c.accentSoft else Avx.c.panel2)
                    .border(1.dp, if (on) Avx.c.accent.copy(alpha = 0.5f) else Avx.c.line, RoundedCornerShape(12.dp))
                    .clickable { picked = if (on) null else s }.padding(12.dp),
            ) {
                Text(s.name, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
                    color = Avx.c.ink)
                if (on) {
                    Spacer(Modifier.height(4.dp))
                    Text(s.summary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Avx.c.ink)
                    Text(s.remedy, fontSize = 13.sp, color = Avx.c.ink2)
                    Spacer(Modifier.height(8.dp))
                    Button(onClick = { onApply(s) }, contentPadding = PaddingValues(horizontal = 14.dp), shape = RoundedCornerShape(12.dp)) { Text("Apply: ${s.action}") }
                }
            }
        }
    }
}

@Composable
private fun CompareDialog(current: Setup, profiles: List<Profile>, onDismiss: () -> Unit) {
    val options = listOf(Profile("Current dials", current)) + profiles
    var a by remember { mutableStateOf(0) }
    var b by remember { mutableStateOf(if (options.size > 1) 1 else 0) }
    val pa = options[a.coerceIn(0, options.lastIndex)].setup
    val pb = options[b.coerceIn(0, options.lastIndex)].setup
    val rows = listOf(
        Triple("Fork air", pa.forkPsi, pb.forkPsi), Triple("Fork HSC", pa.forkHsc, pb.forkHsc), Triple("Fork LSC", pa.forkLsc, pb.forkLsc),
        Triple("Fork HSR", pa.forkHsr, pb.forkHsr), Triple("Fork LSR", pa.forkLsr, pb.forkLsr),
        Triple("Shock air", pa.shockPsi, pb.shockPsi), Triple("Shock LSC", pa.shockLsc, pb.shockLsc), Triple("Shock LSR", pa.shockLsr, pb.shockLsr),
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Compare setups") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(a to { i: Int -> a = i }, b to { i: Int -> b = i }).forEachIndexed { k, (idx, set) ->
                        Column(Modifier.weight(1f)) {
                            Text(if (k == 0) "A (tap to change)" else "B (tap to change)", style = AvxType.label, color = Avx.c.mute)
                            Text(options[idx].name, maxLines = 1, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(Avx.c.panel2)
                                    .clickable { set((idx + 1) % options.size) }.padding(8.dp))
                        }
                    }
                }
                rows.forEach { (label, va, vb) ->
                    val psi = label.endsWith("air")
                    val d = vb - va
                    val word = when {
                        d == 0 -> "same"
                        psi -> if (d > 0) "+$d psi" else "$d psi"
                        else -> if (label.endsWith("HSR") || label.endsWith("LSR")) { if (d > 0) "$d faster" else "${-d} slower" } else if (d > 0) "$d softer" else "${-d} firmer"
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(label, Modifier.weight(1.2f), style = MaterialTheme.typography.bodySmall)
                        Text("$va", Modifier.weight(0.6f), style = AvxType.num(15))
                        Text("$vb", Modifier.weight(0.6f), style = AvxType.num(15))
                        Text(word, Modifier.weight(1f), textAlign = TextAlign.End, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                            color = if (d == 0) Avx.c.mute else Avx.c.warn)
                    }
                }
                Text("Clicks are counted out from closed, so more clicks is softer or faster.", fontSize = 11.5.sp, color = Avx.c.mute)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

@Composable
private fun SagSheet(
    fork: Boolean, setup: Setup, reading: SagReading?,
    onReading: (SagReading?) -> Unit, onSetPsi: (Setup) -> Unit, onSwitch: (Boolean) -> Unit, onDone: () -> Unit,
) {
    val c = Avx.c
    val spec = if (fork) SAG_FORK else SAG_SHOCK
    val psiNow = if (fork) setup.forkPsi else setup.shockPsi
    val targetMm = spec.stroke * spec.target / 100
    val st = sagState(spec, reading, psiNow)
    fun record(mm: Double) {
        val v = (Math.round(mm / spec.mmStep) * spec.mmStep).coerceIn(0.0, spec.stroke.toDouble())
        onReading(if (v <= 0) null else SagReading(v, psiNow, java.time.LocalDate.now().toString()))
    }
    SheetTitle("Sag")
    Text("Target ${spec.target}% = ${"%.1f".format(targetMm)} mm (${"%.2f".format(targetMm / 25.4)}\") of ${spec.what}", fontSize = 12.5.sp, color = c.ink2)
    Spacer(Modifier.height(10.dp))
    Segmented(listOf("fork" to "Fork", "shock" to "Shock"), if (fork) "fork" else "shock") { onSwitch(it == "fork") }
    Spacer(Modifier.height(16.dp))
    val mm = reading?.mm
    val stepLbl = if (spec.mmStep < 1) "0.5" else "1"
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        StepButton("− $stepLbl mm", "less", Modifier.weight(1f)) { record((mm ?: targetMm) - spec.mmStep) }
        Column(Modifier.width(120.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(if (mm == null) "—" else if (spec.mmStep < 1) "%.1f".format(mm) else "%.0f".format(mm),
                style = AvxType.num(48, FontWeight.Bold), color = if (st == null) c.mute else if (st.ok && !st.stale) c.accent else c.warn)
            Lbl(if (st == null) "mm measured" else "mm · ${"%.1f".format(st.pct)}%")
        }
        StepButton("+ $stepLbl mm", "more", Modifier.weight(1f)) { record((mm ?: targetMm) + spec.mmStep) }
    }
    if (reading != null) {
        Text("${"%.2f".format(reading.mm / 25.4)}\" · measured at ${reading.psi} psi${if (reading.at.isNotBlank()) " · ${reading.at}" else ""}",
            style = AvxType.mono, fontSize = 11.sp, color = c.mute, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
    }
    Spacer(Modifier.height(12.dp))
    when {
        st == null -> TurnHint("Enter the measured reading with − and +. Starts at the target.", ok = false)
        st.stale -> TurnHint("Measured at ${st.measuredPsi} psi; the air is now $psiNow psi.", ok = false)
        st.ok -> TurnHint("${"%.1f".format(st.pct)}% is on target.", ok = true)
        else -> TurnHint(
            "${if (st.pct > spec.target) "Sag above target" else "Sag below target"}. About ${st.suggestPsi} psi " +
                "(${if (st.suggestPsi > psiNow) "+" else "−"}${kotlin.math.abs(st.suggestPsi - psiNow)}).",
            ok = false,
        )
    }
    Spacer(Modifier.height(8.dp))
    Text(spec.how, fontSize = 12.5.sp, color = c.ink2)
    Spacer(Modifier.height(12.dp))
    val canSet = st != null && !st.ok && !st.stale && st.suggestPsi != psiNow
    if (canSet) {
        SheetButtons("Clear", true, { onReading(null) }, "Set ${st!!.suggestPsi} psi") {
            onSetPsi(if (fork) setup.copy(forkPsi = st.suggestPsi) else setup.copy(shockPsi = st.suggestPsi))
        }
    } else {
        SheetButtons("Clear", reading != null, { onReading(null) }, "Done", onDone)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AskSheet(
    setup: Setup, feel: String, busy: Boolean, answer: AiAnswer?, error: String?, enabled: Boolean,
    keyStatus: AiKeyStatus?, keyBusy: Boolean, keyError: String?, onKey: (String?) -> Unit,
    onFeel: (String) -> Unit, onAsk: () -> Unit, onApply: (List<AiChange>) -> Unit, onClear: () -> Unit,
) {
    val c = Avx.c
    Column(Modifier.verticalScroll(rememberScrollState())) {
        SheetTitle("Ask AI")
        Text("How the bike should feel. Dials, sag readings and weight are sent with it.", fontSize = 12.5.sp, color = c.ink2)
        Spacer(Modifier.height(10.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            AI_FEELS.forEach { f ->
                Text(f, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = if (feel == f) c.accentInk else c.ink,
                    modifier = Modifier.clip(RoundedCornerShape(50)).background(if (feel == f) c.accent else c.panel2)
                        .border(1.dp, c.line, RoundedCornerShape(50)).clickable { onFeel(f) }.padding(horizontal = 11.dp, vertical = 6.dp))
            }
        }
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            feel, onFeel, modifier = Modifier.fillMaxWidth(), minLines = 3, maxLines = 6,
            placeholder = { Text("e.g. The rear feels dead on jumps; I want more pop but keep it grippy on roots.") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
        )
        Spacer(Modifier.height(10.dp))
        val keyOff = keyStatus?.enabled == false
        Button(onClick = onAsk, enabled = enabled && !keyOff && !busy && feel.isNotBlank(), modifier = Modifier.fillMaxWidth().height(48.dp), shape = RoundedCornerShape(14.dp)) {
            if (busy) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(10.dp))
                Text("Thinking…")
            } else Text("Ask AI", fontWeight = FontWeight.SemiBold)
        }
        if (keyOff) Text("Ask AI is off: no API key.", fontSize = 12.5.sp, color = c.ink2, modifier = Modifier.padding(top = 6.dp))
        error?.let { Text(it, fontSize = 13.sp, color = c.warn, modifier = Modifier.padding(top = 10.dp)) }
        answer?.let { a ->
            val live = a.changes.filter { setup.getSetting(it.setting) != it.to }
            Spacer(Modifier.height(12.dp))
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(c.panel2).border(1.dp, c.line, RoundedCornerShape(14.dp)).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(a.summary, fontSize = 13.5.sp, color = c.ink)
                if (a.changes.isEmpty()) Text("No dial changes suggested.", fontSize = 12.5.sp, color = c.ink2)
                a.changes.forEach { ch ->
                    val done = setup.getSetting(ch.setting) == ch.to
                    Column(Modifier.fillMaxWidth()) {
                        Row(verticalAlignment = Alignment.Bottom) {
                            Text(ch.label, fontWeight = FontWeight.Bold, color = if (done) c.mute else c.ink)
                            Spacer(Modifier.width(8.dp))
                            Text("${ch.from} → ${ch.to}${if (ch.unit == "psi") " psi" else ""}", style = AvxType.num(15), color = if (done) c.mute else c.warn)
                        }
                        Text(if (done) "applied" else turnWords(ch.setting, ch.from, ch.to), style = AvxType.mono, fontSize = 11.sp, color = c.ink2)
                        Text(ch.why, fontSize = 12.5.sp, color = c.ink2)
                    }
                }
                a.notes.forEach { n -> Text("• $n", fontSize = 12.5.sp, color = c.ink2) }
            }
            Spacer(Modifier.height(12.dp))
            if (live.isNotEmpty()) {
                SheetButtons("Clear", true, onClear, "Apply ${live.size}") { onApply(live) }
                Text("Applies to the dials here.", fontSize = 11.5.sp, color = c.mute, modifier = Modifier.padding(top = 8.dp))
            } else {
                OutlinedButton(onClick = onClear, modifier = Modifier.fillMaxWidth().height(48.dp), shape = RoundedCornerShape(14.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, c.line)) {
                    Text("Clear", color = c.ink)
                }
            }
        }
        if (enabled && keyStatus != null) {
            Spacer(Modifier.height(16.dp))
            AiKeySection(keyStatus, keyBusy, keyError, onKey)
        }
    }
}

/** Which Anthropic key this phone uses, or a field to add one. */
@Composable
private fun AiKeySection(st: AiKeyStatus, busy: Boolean, error: String?, onKey: (String?) -> Unit) {
    val c = Avx.c
    var editing by remember { mutableStateOf(false) }
    var confirmRemove by remember { mutableStateOf(false) }
    var key by remember { mutableStateOf("") }
    var testing by remember { mutableStateOf(false) }
    var testNote by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    // A saved key closes the field.
    LaunchedEffect(st.enabled, st.saves) { if (st.enabled) { editing = false; key = "" } }
    Column(Modifier.fillMaxWidth().border(1.dp, c.line, RoundedCornerShape(14.dp)).padding(12.dp)) {
        if (st.enabled && !editing) {
            Text("API key ${st.hint}", fontSize = 13.sp, color = c.ink)
            Text("${st.used} of ${st.limit} questions today", fontSize = 12.sp, color = c.ink2)
            Row {
                TextButton(enabled = !testing, onClick = {
                    testing = true
                    testNote = null
                    scope.launch {
                        testNote = io.github.pr0zak.avinoxsync.ai.AskAi.testKey(context)
                        testing = false
                    }
                }) { Text(if (testing) "Testing…" else "Test") }
                TextButton(onClick = { editing = true }) { Text("Change") }
                if (st.source == "settings") TextButton(onClick = { confirmRemove = true }, enabled = !busy) { Text("Remove") }
            }
        } else {
            Text("Anthropic API key (platform.claude.com → API Keys). Kept encrypted on this phone; each question is billed to it.",
                fontSize = 12.sp, color = c.ink2)
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                key, { key = it.trim() }, modifier = Modifier.fillMaxWidth(), singleLine = true,
                placeholder = { Text("sk-ant-…") },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
            )
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = { onKey(key) }, enabled = !busy && key.isNotBlank(), shape = RoundedCornerShape(14.dp)) {
                    if (busy) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text("Checking…")
                    } else Text("Save key", fontWeight = FontWeight.SemiBold)
                }
                if (editing) TextButton(onClick = { editing = false; key = "" }) { Text("Cancel") }
            }
        }
        testNote?.let { Text(it, fontSize = 13.sp, color = if (it.startsWith("Anthropic accepted")) c.good else c.warn, modifier = Modifier.padding(top = 4.dp)) }
        error?.let { Text(it, fontSize = 13.sp, color = c.warn, modifier = Modifier.padding(top = 8.dp)) }
    }
    if (confirmRemove) AlertDialog(
        onDismissRequest = { confirmRemove = false },
        title = { Text("Remove the API key?") },
        text = { Text("Ask AI turns off until a key is added again.") },
        confirmButton = { TextButton(onClick = { confirmRemove = false; onKey(null) }) { Text("Remove") } },
        dismissButton = { TextButton(onClick = { confirmRemove = false }) { Text("Cancel") } },
    )
}
