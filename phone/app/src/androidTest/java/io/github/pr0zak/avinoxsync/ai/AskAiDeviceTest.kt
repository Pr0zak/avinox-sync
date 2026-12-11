package io.github.pr0zak.avinoxsync.ai

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.pr0zak.avinoxsync.SecretStore
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

/** On the phone: the key store, and that a made-up key is refused by Anthropic (needs internet). */
@RunWith(AndroidJUnit4::class)
class AskAiDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun secret_store_round_trip() {
        val s = SecretStore(context)
        s.put("test_secret", "abc-123")
        assertEquals("abc-123", s.get("test_secret"))
        // Not stored in clear text.
        val raw = context.getSharedPreferences("avinox_secrets", 0).getString("test_secret", null)!!
        assertFalse(raw.contains("abc-123"))
        s.put("test_secret", null)
        assertNull(s.get("test_secret"))
    }

    @Test fun a_made_up_key_is_rejected_and_not_kept() = runTest {
        val before = SecretStore(context).get(SecretStore.ANTHROPIC_KEY)
        val msg = try {
            AskAi.saveKey(context, "sk-ant-api03-not-a-real-key-0000000000")
            "saved"
        } catch (e: AskAi.Failure) {
            e.message
        }
        assertEquals("Anthropic rejected this API key.", msg)
        assertEquals(before, SecretStore(context).get(SecretStore.ANTHROPIC_KEY))
    }

    @Test fun ask_without_a_key_says_so() = runTest {
        val before = SecretStore(context).get(SecretStore.ANTHROPIC_KEY)
        SecretStore(context).put(SecretStore.ANTHROPIC_KEY, null)
        try {
            val msg = try { AskAi.ask(context, "more support", JSONObject()); "asked" } catch (e: AskAi.Failure) { e.message }
            assertEquals("Ask AI is off: no Anthropic API key.", msg)
        } finally {
            SecretStore(context).put(SecretStore.ANTHROPIC_KEY, before)
        }
    }
}
