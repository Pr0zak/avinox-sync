package io.github.pr0zak.avinoxsync.ai

import io.github.pr0zak.avinoxsync.suspension.Catalog
import io.github.pr0zak.avinoxsync.suspension.kit
import org.json.JSONObject
import org.junit.Assert.assertTrue
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

/** The clamping rules that keep suggestions inside each adjuster's range. */
class AskAiTest {
    private val kit = Catalog.parse(File("../../web/suspension-catalog.json").readText()).kit(null)
    private val setup = JSONObject("""{"fork":{"psi":90,"hsc":4,"lsc":8,"hsr":4,"lsr":8},"shock":{"psi":200,"lsc":5,"lsr":7}}""")

    private fun ch(setting: String, to: Any) = JSONObject().put("setting", setting).put("to", to).put("why", "w")

    @Test fun clamps_rounds_and_drops_no_ops() {
        val out = AskAi.clean(
            listOf(
                ch("fork_lsc", 40),        // above 16 → 16
                ch("fork_hsc", -3),        // below 0 → 0
                ch("shock_psi", 203),      // 5 psi steps → 205
                ch("shock_psi", 207),      // a repeat: the last one wins → 205 (207/5=41.4)
                ch("fork_psi", 90),        // unchanged → dropped
                ch("shock_lever", 1),      // not a setting → dropped
                ch("shock_lsr", "x"),      // not a number → dropped
            ),
            setup, kit,
        )
        assertEquals(listOf("fork_lsc" to 16, "fork_hsc" to 0, "shock_psi" to 205), out.map { it.setting to it.to })
        assertEquals(8, out[0].from)
        assertEquals("Fork LSC", out[0].label)
    }

    @Test fun prompt_names_the_bikes_parts_and_ranges() {
        val p = AskAi.systemPrompt(kit)
        assertTrue(p.contains("Fork: FOX 36 Factory GRIP X2, 160 mm travel"))
        assertTrue(p.contains("- fork_lsc: 0-16 clicks."))
        assertTrue(p.contains("- shock_psi: air pressure, 100-320 psi, set in 5 psi steps."))
        assertTrue(p.contains("- shock_lsr: 0-14 clicks."))
        assertTrue(p.contains("shock's climb switch (OPEN/FIRM) is set while riding"))
    }
}
