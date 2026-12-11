package io.github.pr0zak.avinoxsync.ai

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

/** The clamping rules of the server's _clean(), which keep suggestions inside each adjuster's range. */
class AskAiTest {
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
            setup,
        )
        assertEquals(listOf("fork_lsc" to 16, "fork_hsc" to 0, "shock_psi" to 205), out.map { it.setting to it.to })
        assertEquals(8, out[0].from)
        assertEquals("Fork LSC", out[0].label)
    }
}
