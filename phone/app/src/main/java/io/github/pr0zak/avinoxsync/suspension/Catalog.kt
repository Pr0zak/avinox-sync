package io.github.pr0zak.avinoxsync.suspension

import android.content.Context
import org.json.JSONObject

/**
 * The bikes, forks and shocks the Suspension screen knows, from
 * `web/suspension-catalog.json` (the dashboard reads the same file).
 *
 * Click counts are clicks out from fully closed. An adjuster's [Adjuster.max]
 * is null when the maker does not publish how many clicks it has; a part's
 * [Part.chart] is empty when there is no sourced pressure chart.
 */
data class Catalog(val bikes: List<Bike>, val forks: List<Part>, val shocks: List<Part>) {

    fun bike(id: String?): Bike? = bikes.firstOrNull { it.id == id }
    fun fork(id: String?): Part? = forks.firstOrNull { it.id == id }
    fun shock(id: String?): Part? = shocks.firstOrNull { it.id == id }

    /** The bike setups saved before the catalog existed belong to this build. */
    val defaultBike: Bike get() = bikes.first()

    companion object {
        const val ASSET = "web/suspension-catalog.json"

        @Volatile private var cached: Catalog? = null

        fun load(context: Context): Catalog = cached ?: parse(
            context.assets.open(ASSET).use { it.readBytes().decodeToString() },
        ).also { cached = it }

        fun parse(text: String): Catalog {
            val o = JSONObject(text)
            val bikes = o.getJSONArray("bikes").let { a -> (0 until a.length()).map { Bike.parse(a.getJSONObject(it)) } }
            val forks = o.getJSONArray("forks").let { a -> (0 until a.length()).map { Part.parse(a.getJSONObject(it), fork = true) } }
            val shocks = o.getJSONArray("shocks").let { a -> (0 until a.length()).map { Part.parse(a.getJSONObject(it), fork = false) } }
            val c = Catalog(bikes, forks, shocks)
            require(bikes.isNotEmpty()) { "catalog has no bikes" }
            for (b in bikes) {
                require(c.fork(b.fork) != null) { "${b.id}: unknown fork ${b.fork}" }
                require(c.shock(b.shock) != null) { "${b.id}: unknown shock ${b.shock}" }
            }
            return c
        }
    }
}

data class Bike(
    val id: String,
    val name: String,
    val fork: String,
    val shock: String,
    val rearTravelMm: Int?,
    val shockSize: String?,
    /** Rear wheel setups; the first is how the bike is sold. */
    val wheels: List<String>,
    /** "full": every setting sourced; "partial": some are not published. */
    val status: String,
    /** What is not published, for a partial build. */
    val missing: String?,
    /** Amflow's starting shock pressure by total weight: (kg, psi); the nearest row is used. Empty when Amflow gives none. */
    val shockPsiKg: List<Pair<Int, Int>>,
    /** What Amflow and owners report about fitting a swap part, by part id. */
    val fitNotes: Map<String, String>,
) {
    companion object {
        fun parse(o: JSONObject) = Bike(
            id = o.getString("id"),
            name = o.getString("name"),
            fork = o.getString("fork"),
            shock = o.getString("shock"),
            rearTravelMm = o.optInt("rear_travel_mm", 0).takeIf { it > 0 },
            shockSize = o.optString("shock_size").ifBlank { null },
            wheels = o.optJSONArray("wheels")?.let { a -> (0 until a.length()).map { a.getString(it) } } ?: listOf("29"),
            status = o.optString("status", "partial"),
            missing = o.optString("missing").ifBlank { null },
            fitNotes = o.optJSONObject("fit_notes")?.let { d -> d.keys().asSequence().associateWith { d.getString(it) } } ?: emptyMap(),
            shockPsiKg = o.optJSONArray("shock_psi_kg")?.let { a -> (0 until a.length()).map { a.getJSONArray(it).let { r -> r.getInt(0) to r.getInt(1) } } } ?: emptyList(),
        )
    }
}

data class Sag(
    val targetPct: Double,
    val strokeMm: Int,
    val psiStep: Int,
    val psiLo: Int,
    val psiHi: Int,
    val mmStep: Double,
    val what: String,
    val how: String,
)

data class Lever(val label: String, val positions: List<String>)

data class Adjuster(
    /** The adjuster's role on its part: hsc, lsc, hsr, lsr, … Also its key in the saved setup. */
    val id: String,
    val short: String,
    /** How advice names it, e.g. "inner LSC knob". */
    val name: String,
    val part: String,
    val max: Int?,
    val hue: String,
    val outWord: String,
    val inWord: String,
    /** The other knob of a concentric pair, if any. */
    val partner: String?,
    /** The maker's starting click, when it gives one. */
    val start: Int?,
    val where: String,
    val what: String,
)

/** One tile on the phone screen: "air", "pair" (of = one knob of the pair), "dials" (of = single knobs) or "legend". */
data class Tile(val type: String, val of: List<String>, val label: String)

/** A row of tiles, with an optional note on where to look. */
data class LayoutRow(val note: String?, val tiles: List<Tile>)

/** FOX's starting clicks for an air pressure from [lo] (inclusive) to [hi] psi. */
data class PsiRow(val lo: Int, val hi: Int, val clicks: Map<String, Int>)

/** One row of a pressure chart: rider weight from [min] (inclusive) to [max] lb, and the values to start from. */
data class ChartRow(val min: Int, val max: Int, val psi: Int, val clicks: Map<String, Int>)

data class Part(
    val id: String,
    val fork: Boolean,
    val name: String,
    val short: String,
    val travelMm: Int?,
    val sag: Sag,
    val airLabel: String,
    /** Where the air valve is. */
    val airWhere: String,
    val lever: Lever?,
    val adjusters: List<Adjuster>,
    val chart: List<ChartRow>,
    /** Air ("psi") and clicks for a new setup; empty when the catalog gives none. */
    val default: Map<String, Int>,
    /** The tiles on the phone screen; empty means laid out from the adjusters. */
    val layout: List<LayoutRow>,
    /** Extra advice by symptom id, e.g. "bottoming". */
    val tips: Map<String, String>,
    /** Starting clicks by air pressure (FOX's shock tables). */
    val reboundByPsi: List<PsiRow>,
    /** "weight": FOX's starting pressure is the rider's weight in lb as psi. */
    val psiRule: String?,
    /** A part riders fit in place of the stock one. */
    val swap: Boolean,
) {
    /** The starting clicks for an air pressure, if the part has such a table. */
    fun byPsi(psi: Int): Map<String, Int>? = reboundByPsi.firstOrNull { psi >= it.lo && psi < it.hi }?.clicks

    fun adjuster(id: String): Adjuster? = adjusters.firstOrNull { it.id == id }

    /** The chart row for a rider weight; below or above the chart, its first or last row. Null without a chart. */
    fun chartRow(weightLbs: Int): ChartRow? =
        chart.firstOrNull { weightLbs >= it.min && weightLbs < it.max }
            ?: if (chart.isEmpty()) null else if (weightLbs < chart.first().min) chart.first() else chart.last()

    companion object {
        fun parse(o: JSONObject, fork: Boolean): Part {
            val s = o.getJSONObject("sag")
            val adj = o.getJSONArray("adjusters").let { a ->
                (0 until a.length()).map { i ->
                    val j = a.getJSONObject(i)
                    Adjuster(
                        id = j.getString("id"), short = j.getString("short"), name = j.optString("name").ifBlank { j.getString("short") },
                        part = j.optString("part", "knob"),
                        max = if (j.isNull("max") || !j.has("max")) null else j.getInt("max"),
                        hue = j.optString("hue", "black"), outWord = j.getString("out"), inWord = j.getString("in"),
                        partner = j.optString("partner").ifBlank { null },
                        start = if (j.has("start") && !j.isNull("start")) j.getInt("start") else null,
                        where = j.optString("where"), what = j.optString("what"),
                    )
                }
            }
            val chart = o.optJSONArray("chart")?.let { a ->
                (0 until a.length()).map { i ->
                    val r = a.getJSONObject(i)
                    val clicks = r.keys().asSequence().filter { it !in setOf("min", "max", "psi") }.associateWith { r.getInt(it) }
                    ChartRow(r.getInt("min"), r.getInt("max"), r.getInt("psi"), clicks)
                }
            } ?: emptyList()
            val ids = adj.map { it.id }
            val layout = o.optJSONArray("layout")?.let { a ->
                (0 until a.length()).map { i ->
                    val r = a.getJSONObject(i)
                    val tiles = r.getJSONArray("tiles").let { t ->
                        (0 until t.length()).map { k ->
                            val x = t.getJSONObject(k)
                            val of = when (val v = x.opt("of")) {
                                is String -> listOf(v)
                                is org.json.JSONArray -> (0 until v.length()).map { v.getString(it) }
                                else -> emptyList()
                            }
                            require(of.all { it in ids }) { "${o.optString("id")}: layout names an unknown adjuster" }
                            Tile(x.getString("type"), of, x.optString("label"))
                        }
                    }
                    LayoutRow(r.optString("note").ifBlank { null }, tiles)
                }
            } ?: emptyList()
            val default = o.optJSONObject("default")?.let { d -> d.keys().asSequence().associateWith { d.getInt(it) } } ?: emptyMap()
            require(default.keys.all { it == "psi" || it in ids }) { "${o.optString("id")}: default names an unknown adjuster" }
            val tips = o.optJSONObject("tips")?.let { d -> d.keys().asSequence().associateWith { d.getString(it) } } ?: emptyMap()
            val byPsi = o.optJSONArray("rebound_by_psi")?.let { a ->
                (0 until a.length()).map { i ->
                    val r = a.getJSONObject(i)
                    PsiRow(r.getInt("lo"), r.getInt("hi"), r.keys().asSequence().filter { it != "lo" && it != "hi" }.associateWith { r.getInt(it) })
                }
            } ?: emptyList()
            require(byPsi.all { r -> r.clicks.keys.all { it in ids } }) { "${o.optString("id")}: rebound_by_psi names an unknown adjuster" }
            require(ids.size == ids.toSet().size) { "${o.optString("id")}: adjuster ids repeat" }
            for (a in adj) require(a.partner == null || a.partner in ids) { "${o.optString("id")}: ${a.id} partner ${a.partner} missing" }
            for (r in chart) require(r.clicks.keys.all { it in ids }) { "${o.optString("id")}: chart names an unknown adjuster" }
            return Part(
                id = o.getString("id"), fork = fork, name = o.getString("name"), short = o.optString("short").ifBlank { o.getString("name") },
                travelMm = o.optInt("travel_mm", 0).takeIf { it > 0 },
                sag = Sag(s.getDouble("target_pct"), s.getInt("stroke_mm"), s.getInt("psi_step"), s.getInt("psi_lo"), s.getInt("psi_hi"),
                    s.getDouble("mm_step"), s.getString("what"), s.getString("how")),
                airLabel = o.optString("air_label", "Air"),
                airWhere = o.optString("air_where").ifBlank { "Air valve" },
                lever = o.optJSONObject("lever")?.let { l ->
                    Lever(l.getString("label"), l.getJSONArray("positions").let { a -> (0 until a.length()).map { a.getString(it) } })
                },
                adjusters = adj,
                chart = chart,
                default = default,
                layout = layout,
                tips = tips,
                reboundByPsi = byPsi,
                psiRule = o.optString("psi_rule").ifBlank { null },
                swap = o.optBoolean("swap", false),
            )
        }
    }
}
