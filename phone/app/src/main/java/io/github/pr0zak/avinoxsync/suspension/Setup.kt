package io.github.pr0zak.avinoxsync.suspension

import org.json.JSONObject
import kotlin.math.abs

/** A bike with its fork and shock, resolved from the catalog. */
data class Kit(val bike: Bike, val fork: Part, val shock: Part) {
    /** Every click adjuster: the fork's, then the shock's. */
    val adjs: List<Adj> = fork.adjusters.map { Adj(true, it) } + shock.adjusters.map { Adj(false, it) }

    fun adj(key: String): Adj? = adjs.firstOrNull { it.key.equals(key, ignoreCase = true) }
    fun adj(fork: Boolean, id: String): Adj? = adjs.firstOrNull { it.fork == fork && it.a.id == id }
    fun part(fork: Boolean): Part = if (fork) this.fork else shock

    /** The other knob of a concentric pair, if any. */
    fun partner(a: Adj): Adj? = a.a.partner?.let { adj(a.fork, it) }

    /** The bike's own parts, with no swap. */
    val stock: Boolean get() = fork.id == bike.fork && shock.id == bike.shock

    /** Where this kit's setup is kept among the other bikes: the bike id, plus the parts when one is swapped. */
    val key: String get() = if (stock) bike.id else "${bike.id}|${fork.id}|${shock.id}"

    /** The same parts as the PL Carbon Pro, whose built-in profiles were written for them. */
    val stockFox: Boolean get() = fork.id == "fox36-factory-gripx2" && shock.id == "fox-floatx-factory"
}

/**
 * A bike with its stock parts, or with [forkId] / [shockId] fitted instead. An unknown or
 * missing bike is the catalog's first; an unknown part is the stock one.
 */
fun Catalog.kit(bikeId: String?, forkId: String? = null, shockId: String? = null): Kit {
    val b = bike(bikeId) ?: defaultBike
    return Kit(b, fork(forkId) ?: fork(b.fork)!!, shock(shockId) ?: shock(b.shock)!!)
}

/** The kit a saved setup (or one bike's entry in it) belongs to. */
fun Catalog.kitOf(o: JSONObject): Kit =
    kit(o.optString("bike").ifBlank { null }, o.optString("fork_part").ifBlank { null }, o.optString("shock_part").ifBlank { null })

/** One click adjuster on one part. [key] ("fork_hsc") is how Ask AI and the setup JSON name it. */
data class Adj(val fork: Boolean, val a: Adjuster) {
    val side: String get() = if (fork) "fork" else "shock"
    val key: String get() = "${side}_${a.id}"
    val label: String get() = "${if (fork) "Fork" else "Shock"} ${a.short}"
    val max: Int? get() = a.max
    /** Rebound knobs speed up when opened; compression knobs soften. */
    val rebound: Boolean get() = a.outWord == "faster"
}

/**
 * The rider's working setup: air and clicks by [Adj.key]. [lever] is the shock lever's
 * position and [forkLever] the fork's, when the part has one.
 */
data class Setup(
    val bike: String,
    val weightLbs: Int = 180,
    val style: String = "balanced",
    val wheel: String = "29",
    val forkPsi: Int,
    val shockPsi: Int,
    val clicks: Map<String, Int>,
    val lever: String? = null,
    val forkLever: String? = null,
) {
    fun lever(fork: Boolean): String? = if (fork) forkLever else lever
    fun withLever(fork: Boolean, v: String): Setup = if (fork) copy(forkLever = v) else copy(lever = v)

    /** Clicks out; [UNSET] when no source gives a starting value and the rider has not set it. */
    fun get(a: Adj): Int = clicks[a.key] ?: UNSET

    /** The value as shown: "—" while unset. */
    fun shown(a: Adj): String = get(a).let { if (it < 0) "—" else "$it" }
    fun psi(fork: Boolean): Int = if (fork) forkPsi else shockPsi

    /** [a] set to [v], kept between 0 and the adjuster's clicks (or 99 when the maker does not say). */
    fun with(a: Adj, v: Int): Setup = copy(clicks = clicks + (a.key to v.coerceIn(0, a.max ?: 99)))

    companion object {
        /** A dial with no known value. Saved as -1. */
        const val UNSET = -1
    }

    fun withPsi(kit: Kit, fork: Boolean, v: Int): Setup {
        val s = kit.part(fork).sag
        val x = v.coerceIn(s.psiLo, s.psiHi)
        return if (fork) copy(forkPsi = x) else copy(shockPsi = x)
    }

    /** "fork_psi", "shock_psi" or an adjuster key. */
    fun getSetting(kit: Kit, k: String): Int? = when (k) {
        "fork_psi" -> forkPsi
        "shock_psi" -> shockPsi
        else -> kit.adj(k)?.let { get(it) }
    }

    fun withSetting(kit: Kit, k: String, v: Int): Setup = when (k) {
        "fork_psi" -> withPsi(kit, true, v)
        "shock_psi" -> withPsi(kit, false, v)
        else -> kit.adj(k)?.let { with(it, v) } ?: this
    }

    /** The values that are the same kind of thing in both setups, in screen order. */
    fun changesFrom(kit: Kit, p: Setup): List<Change> = buildList {
        if (forkPsi != p.forkPsi) add(Change("Fork air", p.forkPsi, forkPsi, "psi"))
        kit.adjs.filter { it.fork }.forEach { a -> if (get(a) != p.get(a)) add(Change(a.label, p.get(a), get(a), "clicks")) }
        kit.adjs.filter { !it.fork }.forEach { a -> if (get(a) != p.get(a)) add(Change(a.label, p.get(a), get(a), "clicks")) }
        if (shockPsi != p.shockPsi) add(Change("Shock air", p.shockPsi, shockPsi, "psi"))
    }

    fun toJson(kit: Kit): JSONObject = JSONObject().apply {
        put("bike", bike)
        if (kit.fork.id != kit.bike.fork) put("fork_part", kit.fork.id)
        if (kit.shock.id != kit.bike.shock) put("shock_part", kit.shock.id)
        put("weight_lbs", weightLbs); put("style", style); put("wheel", wheel)
        for (fork in listOf(true, false)) {
            val o = JSONObject().put("psi", psi(fork))
            kit.adjs.filter { it.fork == fork }.forEach { o.put(it.a.id, get(it)) }
            lever(fork)?.let { o.put("lever", it) }
            put(if (fork) "fork" else "shock", o)
        }
    }
}

data class Change(val label: String, val from: Int, val to: Int, val unit: String)

/** A new setup for [kit]: the parts' catalog defaults, or the baseline for 180 lb where they give none. */
fun defaultSetup(kit: Kit): Setup {
    val base = baseline(kit, 180, "balanced", kit.bike.wheels.first(), null)
    val clicks = kit.adjs.associate { a -> a.key to (kit.part(a.fork).default[a.a.id] ?: base.get(a)) }
    return base.copy(
        forkPsi = kit.fork.default["psi"] ?: base.forkPsi,
        shockPsi = kit.shock.default["psi"] ?: base.shockPsi,
        clicks = clicks,
    )
}

/**
 * Reads a saved setup (or profile) for [kit]. Values that are missing come from [d];
 * the JSON shape is the one the app has always saved (`fork: {psi, hsc, …}`, `shock: {psi, lsc, lsr, lever}`).
 */
fun parseSetup(o: JSONObject, kit: Kit, d: Setup = defaultSetup(kit)): Setup {
    val f = o.optJSONObject("fork"); val s = o.optJSONObject("shock")
    val clicks = kit.adjs.associate { a ->
        val src = if (a.fork) f else s
        a.key to (if (src != null && src.has(a.a.id) && !src.isNull(a.a.id)) src.optInt(a.a.id, d.get(a)) else d.get(a))
    }
    return Setup(
        bike = kit.bike.id,
        weightLbs = o.optInt("weight_lbs", d.weightLbs),
        style = o.optString("style", d.style),
        wheel = o.optString("wheel", d.wheel).takeIf { it in kit.bike.wheels } ?: d.wheel,
        forkPsi = f?.optInt("psi", d.forkPsi) ?: d.forkPsi,
        shockPsi = s?.optInt("psi", d.shockPsi) ?: d.shockPsi,
        clicks = clicks,
        lever = kit.shock.lever?.let { l -> s?.optString("lever", d.lever ?: l.positions.first())?.takeIf { it in l.positions } ?: d.lever ?: l.positions.first() },
        forkLever = kit.fork.lever?.let { l -> f?.optString("lever", d.forkLever ?: l.positions.first())?.takeIf { it in l.positions } ?: d.forkLever ?: l.positions.first() },
    )
}

/**
 * Starting point from rider weight, riding style and wheel setup.
 *
 * Air: Amflow's shock table for the bike (nearest weight), else the part's chart,
 * else FOX's rule of weight in lb as psi, else the catalog default. Clicks: the
 * chart's row, FOX's table by air pressure, the maker's start, the default, or as
 * in [current]. Then the riding style's offsets, and 5 psi more in the shock for
 * a mullet on a bike sold with 29" wheels.
 */
fun baseline(kit: Kit, weight: Int, style: String, wheel: String, current: Setup?): Setup {
    fun side(fork: Boolean) = if (fork) "fork" else "shock"
    fun psiFor(fork: Boolean): Int {
        val part = kit.part(fork)
        if (!fork && kit.bike.shockPsiKg.isNotEmpty()) {
            val kg = weight / 2.20462
            return kit.bike.shockPsiKg.minByOrNull { kotlin.math.abs(it.first - kg) }!!.second
        }
        part.chartRow(weight)?.let { return it.psi }
        if (part.psiRule == "weight") return weight
        return part.default["psi"] ?: current?.psi(fork) ?: part.sag.psiLo
    }
    val psi = mapOf(true to psiFor(true), false to psiFor(false))
    val clicks = mutableMapOf<String, Int>()
    for (fork in listOf(true, false)) {
        val part = kit.part(fork)
        val row = part.chartRow(weight)
        val byPsi = part.byPsi(psi.getValue(fork))
        for (a in part.adjusters) {
            val key = "${side(fork)}_${a.id}"
            val v = row?.clicks?.get(a.id) ?: byPsi?.get(a.id) ?: a.start ?: part.default[a.id] ?: current?.clicks?.get(key)
            if (v != null) clicks[key] = v
        }
    }
    var fPsi = psi.getValue(true)
    var sPsi = psi.getValue(false)
    fun bump(fork: Boolean, id: String, d: Int) {
        val a = kit.adj(fork, id) ?: return
        val v = clicks[a.key]?.takeIf { it >= 0 } ?: return
        clicks[a.key] = (v + d).coerceIn(0, a.max ?: 99)
    }
    if (wheel == "mullet" && kit.bike.wheels.first() != "mullet") sPsi += 5
    when (style) {
        "plush" -> { fPsi -= 4; sPsi -= 8; bump(true, "lsc", 2); bump(true, "hsc", 1); bump(false, "lsc", 2) }
        "enduro" -> { fPsi += 4; sPsi += 8; bump(true, "lsc", -2); bump(true, "hsc", -1); bump(false, "lsc", -2) }
        "park" -> { fPsi += 7; sPsi += 15; bump(true, "lsc", -3); bump(true, "hsc", -2); bump(true, "hsr", -1); bump(false, "lsr", -1) }
    }
    return Setup(
        bike = kit.bike.id, weightLbs = weight, style = style, wheel = wheel,
        forkPsi = fPsi, shockPsi = sPsi,
        clicks = kit.adjs.associate { a -> a.key to (clicks[a.key] ?: current?.get(a) ?: Setup.UNSET) },
        lever = kit.shock.lever?.positions?.first(),
        forkLever = kit.fork.lever?.positions?.first(),
    )
}

// ---------- Diagnose ----------

/** One dial change: [delta] in clicks out (negative = clockwise, firmer or slower). */
data class Step(val fork: Boolean, val id: String, val delta: Int)

class Symptom(
    val id: String,
    val name: String,
    val summary: String,
    val steps: List<Step>,
    private val text: (Kit, (Step) -> String) -> String,
) {
    /** Shown only when the bike has every adjuster the fix turns, and each has a known value in [setup]. */
    fun fits(kit: Kit, setup: Setup? = null): Boolean = steps.all { st ->
        val a = kit.adj(st.fork, st.id) ?: return@all false
        setup == null || setup.get(a) >= 0
    }

    fun remedy(kit: Kit): String = text(kit) { s -> turn(kit, s) }

    /** "Fork LSC 2 clicks firmer". */
    fun action(kit: Kit): String = steps.joinToString(", ") { s ->
        val a = kit.adj(s.fork, s.id)!!
        val n = abs(s.delta)
        "${a.label} $n ${if (n == 1) "click" else "clicks"} ${if (s.delta < 0) a.a.inWord else a.a.outWord}"
    }

    /** Turns each dial; a dial with no known value is left as it is. */
    fun apply(kit: Kit, setup: Setup): Setup = steps.fold(setup) { acc, s ->
        val a = kit.adj(s.fork, s.id)!!
        if (acc.get(a) < 0) acc else acc.with(a, acc.get(a) + s.delta)
    }

    companion object {
        /** "the fork's inner LSC knob 2 clicks clockwise (firmer)". */
        fun turn(kit: Kit, s: Step): String {
            val a = kit.adj(s.fork, s.id)!!
            val n = abs(s.delta)
            val dir = if (s.delta < 0) "clockwise (${a.a.inWord})" else "counter-clockwise (${a.a.outWord})"
            return "the ${a.side}'s ${a.a.name} $n ${if (n == 1) "click" else "clicks"} $dir"
        }
    }
}

val SYMPTOMS = listOf(
    Symptom("brake_dive", "Fork dives under braking or in steep berms",
        "Fork LSC is not holding the front up.", listOf(Step(true, "lsc", -2))) { _, t ->
        "Turn ${t(Step(true, "lsc", -2))}. It props the front up under braking without making square-edge hits harsh."
    },
    Symptom("harsh_hands", "Harsh hands and arm pump in rock gardens",
        "High-speed compression is too firm and spikes on sharp edges.", listOf(Step(true, "hsc", 2))) { _, t ->
        "Turn ${t(Step(true, "hsc", 2))}. Also check the front tire is at 21–24 psi."
    },
    Symptom("bucking", "Rear kicks up on jumps",
        "Shock rebound is too fast and kicks the rear up when unweighting.", listOf(Step(false, "lsr", -2))) { _, t ->
        "Turn ${t(Step(false, "lsr", -2))}."
    },
    Symptom("packing_down", "Rear packs down and gets harsh over repeated bumps",
        "Rebound is too slow, so the shock cannot recover before the next hit.", listOf(Step(false, "lsr", 2))) { _, t ->
        "Turn ${t(Step(false, "lsr", 2))}."
    },
    Symptom("bottoming_out", "Harsh bottom-out on medium drops",
        "Not enough end-stroke support.", listOf(Step(true, "hsc", -1))) { kit, t ->
        "If sag is right, turn ${t(Step(true, "hsc", -1))}." + (kit.shock.tips["bottoming"]?.let { " $it" } ?: "")
    },
    Symptom("poor_traction", "Rear tire skips and loses grip on loose climbs",
        "The rear is too stiff to follow loose rock and roots.", listOf(Step(false, "lsr", 1), Step(false, "lsc", 1))) { _, t ->
        "Turn ${t(Step(false, "lsr", 1))} and ${t(Step(false, "lsc", 1))}, so the tire can trace the ground under motor torque."
    },
    Symptom("motor_squat", "Front wanders or lifts on steep climbs (120 Nm boost)",
        "Motor torque squats the rear suspension.", listOf(Step(false, "lsc", -2))) { _, t ->
        "Turn ${t(Step(false, "lsc", -2))} to hold the seat angle without losing grip."
    },
)
