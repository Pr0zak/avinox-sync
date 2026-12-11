package io.github.pr0zak.avinoxsync.suspension

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The catalog-driven setup gives the PL Carbon Pro exactly what the fixed code did. */
class SetupTest {

    private val kit = Catalog.parse(File("../../web/suspension-catalog.json").readText()).kit(null)

    // ----- the code before the catalog, copied as it was -----
    private data class Old(val fPsi: Int, val fHsc: Int, val fLsc: Int, val fHsr: Int, val fLsr: Int, val sPsi: Int, val sLsc: Int, val sLsr: Int)
    private val table = listOf(
        listOf(120, 130, 71, 9, 8, 135, 9), listOf(130, 140, 76, 8, 7, 145, 8), listOf(140, 150, 81, 7, 7, 155, 8),
        listOf(150, 160, 85, 7, 6, 165, 7), listOf(160, 170, 90, 7, 6, 175, 7), listOf(170, 180, 95, 7, 5, 185, 7),
        listOf(180, 190, 99, 6, 4, 195, 6), listOf(190, 200, 104, 5, 4, 205, 6), listOf(200, 210, 109, 4, 3, 215, 5),
        listOf(210, 220, 113, 3, 2, 225, 4), listOf(220, 230, 115, 3, 1, 235, 4), listOf(230, 240, 117, 2, 0, 245, 3),
        listOf(240, 260, 120, 1, 0, 260, 2),
    )
    private fun oldBaseline(weight: Int, style: String, wheel: String): Old {
        val row = table.firstOrNull { weight >= it[0] && weight < it[1] } ?: if (weight < 120) table.first() else table.last()
        var fPsi = row[2]; var fHsc = 5; var fLsc = 10; var fHsr = row[4]; val fLsr = row[3]
        var sPsi = row[5]; var sLsc = 5; var sLsr = row[6]
        if (wheel == "mullet") sPsi += 5
        when (style) {
            "plush" -> { fPsi -= 4; sPsi -= 8; fLsc = (fLsc + 2).coerceAtMost(16); fHsc = (fHsc + 1).coerceAtMost(8); sLsc = (sLsc + 2).coerceAtMost(10) }
            "enduro" -> { fPsi += 4; sPsi += 8; fLsc = (fLsc - 2).coerceAtLeast(0); fHsc = (fHsc - 1).coerceAtLeast(0); sLsc = (sLsc - 2).coerceAtLeast(0) }
            "park" -> { fPsi += 7; sPsi += 15; fLsc = (fLsc - 3).coerceAtLeast(0); fHsc = (fHsc - 2).coerceAtLeast(0); fHsr = (fHsr - 1).coerceAtLeast(0); sLsr = (sLsr - 1).coerceAtLeast(0) }
        }
        return Old(fPsi, fHsc, fLsc, fHsr, fLsr, sPsi, sLsc, sLsr)
    }

    private fun Setup.old() = Old(forkPsi, get(kit.adj("fork_hsc")!!), get(kit.adj("fork_lsc")!!), get(kit.adj("fork_hsr")!!),
        get(kit.adj("fork_lsr")!!), shockPsi, get(kit.adj("shock_lsc")!!), get(kit.adj("shock_lsr")!!))

    @Test
    fun baseline_matches_the_old_code_for_every_weight_style_and_wheel() {
        for (w in 90..300) for (style in listOf("balanced", "plush", "enduro", "park")) for (wheel in listOf("29", "mullet")) {
            assertEquals("$w $style $wheel", oldBaseline(w, style, wheel), baseline(kit, w, style, wheel, null).old())
        }
    }

    @Test
    fun default_setup_is_the_old_default() {
        val d = defaultSetup(kit)
        assertEquals(Old(94, 5, 10, 4, 6, 195, 5, 6), d.old())
        assertEquals("OPEN", d.lever)
        assertEquals("pl-carbon-pro", d.bike)
    }

    @Test
    fun a_setup_saved_by_the_old_code_loads_the_same() {
        val old = JSONObject("""{"weight_lbs":205,"style":"park","wheel":"mullet",
            "fork":{"psi":101,"hsc":3,"lsc":7,"hsr":3,"lsr":5},"shock":{"psi":210,"lsc":3,"lsr":5,"lever":"FIRM"}}""")
        val s = parseSetup(old, kit)
        assertEquals(Old(101, 3, 7, 3, 5, 210, 3, 5), s.old())
        assertEquals(listOf(205, "park", "mullet", "FIRM"), listOf(s.weightLbs, s.style, s.wheel, s.lever))
        // and saves back in the same shape, plus the bike
        val back = s.toJson(kit)
        assertEquals("pl-carbon-pro", back.getString("bike"))
        for (k in listOf("psi", "hsc", "lsc", "hsr", "lsr")) assertEquals(old.getJSONObject("fork").getInt(k), back.getJSONObject("fork").getInt(k))
        for (k in listOf("psi", "lsc", "lsr")) assertEquals(old.getJSONObject("shock").getInt(k), back.getJSONObject("shock").getInt(k))
        assertEquals("FIRM", back.getJSONObject("shock").getString("lever"))
    }

    @Test
    fun missing_values_fall_back_to_the_defaults() {
        val s = parseSetup(JSONObject("""{"fork":{"psi":90},"shock":{}}"""), kit)
        assertEquals(Old(90, 5, 10, 4, 6, 195, 5, 6), s.old())
    }

    @Test
    fun clicks_are_kept_inside_the_adjuster_range() {
        val d = defaultSetup(kit)
        val hsc = kit.adj("fork_hsc")!!
        assertEquals(8, d.with(hsc, 12).get(hsc))
        assertEquals(0, d.with(hsc, -3).get(hsc))
        assertEquals(130, d.withSetting(kit, "fork_psi", 500).forkPsi)
    }

    @Test
    fun symptoms_change_the_same_dials_as_before() {
        val d = defaultSetup(kit)
        fun s(id: String) = SYMPTOMS.first { it.id == id }
        assertTrue(SYMPTOMS.all { it.fits(kit) })
        assertEquals(8, s("brake_dive").apply(kit, d).get(kit.adj("fork_lsc")!!))
        assertEquals(7, s("harsh_hands").apply(kit, d).get(kit.adj("fork_hsc")!!))
        assertEquals(4, s("bucking").apply(kit, d).get(kit.adj("shock_lsr")!!))
        assertEquals(8, s("packing_down").apply(kit, d).get(kit.adj("shock_lsr")!!))
        assertEquals(4, s("bottoming_out").apply(kit, d).get(kit.adj("fork_hsc")!!))
        s("poor_traction").apply(kit, d).let { assertEquals(7, it.get(kit.adj("shock_lsr")!!)); assertEquals(6, it.get(kit.adj("shock_lsc")!!)) }
        assertEquals(3, s("motor_squat").apply(kit, d).get(kit.adj("shock_lsc")!!))
        assertEquals(
            "Turn the fork's inner LSC knob 2 clicks clockwise (firmer). It props the front up under braking without making square-edge hits harsh.",
            s("brake_dive").remedy(kit),
        )
        assertEquals("Fork LSC 2 clicks firmer", s("brake_dive").action(kit))
        assertTrue(s("bottoming_out").remedy(kit).endsWith("volume spacer to the EVOL air sleeve."))
    }

    @Test
    fun changes_list_air_and_each_dial() {
        val d = defaultSetup(kit)
        val c = d.withSetting(kit, "fork_psi", 99).withSetting(kit, "shock_lsr", 4).changesFrom(kit, d)
        assertEquals(listOf(Change("Fork air", 94, 99, "psi"), Change("Shock LSR", 6, 4, "clicks")), c)
    }
}

/** The other builds: starting points from Amflow's shock tables and FOX's charts. */
class OtherBikesTest {
    private val cat = Catalog.parse(java.io.File("../../web/suspension-catalog.json").readText())
    private fun k(id: String) = cat.kit(id)
    private fun Setup.v(kit: Kit, key: String) = get(kit.adj(key)!!)

    @Test
    fun every_bike_has_a_valid_default_setup() {
        for (b in cat.bikes) {
            val kit = cat.kit(b.id)
            val d = defaultSetup(kit)
            assertEquals(b.id, d.bike)
            assertEquals(b.wheels.first(), d.wheel)
            for (a in kit.adjs) a.max?.let { m -> assertTrue("${b.id} ${a.key}", d.get(a) in Setup.UNSET..m) }
            for (fork in listOf(true, false)) {
                val s = kit.part(fork).sag
                assertTrue("${b.id} psi", d.psi(fork) in s.psiLo..s.psiHi)
            }
        }
    }

    @Test
    fun pl_carbon_starts_from_amflow_and_fox() {
        val kit = k("pl-carbon")
        val s = baseline(kit, 180, "balanced", "29", null)
        assertEquals(99, s.forkPsi)              // FOX 36 E-Bike+ column, 180-190 lb
        assertEquals(7, s.v(kit, "fork_lsr"))    // FOX GRIP rebound, 180-190 lb
        assertEquals("OPEN", s.forkLever)
        assertEquals(160, s.shockPsi)            // Amflow PL Carbon table, 80 kg (180 lb = 81.6 kg)
        assertEquals(7, s.v(kit, "shock_lsr"))   // FOX FLOAT rebound at 160-180 psi
    }

    @Test
    fun px_carbon_pro_uses_amflow_pressure_and_no_mullet_bump() {
        val kit = k("px-carbon-pro")
        val s = baseline(kit, 180, "balanced", "mullet", null)
        assertEquals(178, s.shockPsi)            // Amflow PX table, 80 kg; sold as a mullet, so no +5
        assertEquals(99, s.forkPsi)
    }

    @Test
    fun px_carbon_shock_starts_at_weight_in_psi() {
        val kit = k("px-carbon")
        val s = baseline(kit, 180, "balanced", "mullet", null)
        assertEquals(180, s.shockPsi)            // FOX: weight in lb as psi
        assertEquals(6, s.v(kit, "shock_lsr"))   // FLOAT X rebound at 180-200 psi
    }

    @Test
    fun pr_carbon_rhythm_rebound_has_no_made_up_start() {
        val kit = k("pr-carbon")
        val s = baseline(kit, 180, "balanced", "mullet", null)
        assertEquals(Setup.UNSET, s.v(kit, "shock_lsr"))
        assertEquals("—", s.shown(kit.adj("shock_lsr")!!))
        assertEquals(7, s.v(kit, "fork_lsr"))    // FOX AWL HD rebound, 180-190 lb
        // Diagnose leaves an unknown dial alone
        val out = SYMPTOMS.first { it.id == "bucking" }.apply(kit, s)
        assertEquals(Setup.UNSET, out.v(kit, "shock_lsr"))
    }

    @Test
    fun symptoms_only_show_for_dials_the_bike_has() {
        val ids = SYMPTOMS.filter { it.fits(k("pl-carbon")) }.map { it.id }
        assertEquals(listOf("bucking", "packing_down"), ids)
    }

    @Test
    fun fork_lever_saves_and_loads() {
        val kit = k("pl-carbon")
        val s = defaultSetup(kit).withLever(true, "FIRM")
        val back = parseSetup(s.toJson(kit), kit)
        assertEquals("FIRM", back.forkLever)
        assertEquals("pl-carbon", back.bike)
    }
}

/** A different fork or shock fitted. */
class SwapTest {
    private val cat = Catalog.parse(java.io.File("../../web/suspension-catalog.json").readText())

    @Test
    fun a_fitted_part_replaces_the_stock_one_and_is_saved() {
        val kit = cat.kit("pl-carbon-pro", "fox38-factory-gripx2-2026", null)
        assertEquals("fox38-factory-gripx2-2026", kit.fork.id)
        assertEquals("fox-floatx-factory", kit.shock.id)
        assertEquals("pl-carbon-pro|fox38-factory-gripx2-2026|fox-floatx-factory", kit.key)
        val json = defaultSetup(kit).toJson(kit)
        assertEquals("fox38-factory-gripx2-2026", json.getString("fork_part"))
        assertTrue(!json.has("shock_part"))
        assertEquals(kit.key, cat.kitOf(json).key)
        assertEquals("pl-carbon-pro", cat.kit("pl-carbon-pro").key)
    }

    @Test
    fun fox38_starts_from_its_own_chart() {
        val kit = cat.kit("pl-carbon-pro", "fox38-factory-gripx2-2026", null)
        val s = baseline(kit, 180, "balanced", "29", null)
        assertEquals(106, s.forkPsi)                       // 38 E-Bike+ column, 180-190 lb
        assertEquals(18, kit.adj("fork_lsc")!!.max)
        assertEquals(10, s.get(kit.adj("fork_lsc")!!))
        val k27 = cat.kit("pl-carbon-pro", "fox38-factory-gripx2-2027", null)
        assertEquals(80, baseline(k27, 180, "balanced", "29", null).forkPsi)  // 2027 chart
    }

    @Test
    fun float_x2_starts_from_fox_table_by_pressure() {
        val kit = cat.kit("px-carbon-pro", null, "fox-floatx2-2026")
        val s = baseline(kit, 180, "balanced", "mullet", null)
        assertEquals(178, s.shockPsi)                       // Amflow PX table still sets the air
        fun v(k: String) = s.get(kit.adj(k)!!)
        assertEquals(listOf(9, 5, 9, 4), listOf(v("shock_lsr"), v("shock_hsr"), v("shock_lsc"), v("shock_hsc")))  // 160-180 psi row
        assertTrue(SYMPTOMS.all { it.fits(kit) })
    }

    @Test
    fun an_unknown_part_id_falls_back_to_stock() {
        assertEquals("fox36-factory-gripx2", cat.kit("pl-carbon-pro", "nope", null).fork.id)
    }
}
