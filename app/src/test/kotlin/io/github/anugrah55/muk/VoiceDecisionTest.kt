package io.github.anugrah55.muk

import org.junit.Assert.*
import org.junit.Test

class VoiceDecisionTest {
    @Test fun neverTreatsAnAmbiguousAnswerAsConsent() {
        assertTrue(VoiceDecision.answer("Yes.") == true)
        assertTrue(VoiceDecision.answer("No!") == false)
        listOf("yesterday", "yes but wait", "do not confirm", "yes no", "keep going", "yeah", "").forEach {
            assertNull(it, VoiceDecision.answer(it))
        }
    }
}
