package io.github.anugrah55.muk

import org.junit.Assert.*
import org.junit.Test

class SpokenCommandTest {
    @Test fun rewritesOnlyRecognizedSpeechSearchOrAppPhrases() {
        val spoken = "Open YouTube and search for lo five study music"
        assertEquals("lo-fi study music",FastPath.parse(SpokenCommand.clean(spoken))?.get("query"))
        assertEquals("lo five study music",FastPath.parse(spoken)?.get("query"))
        assertEquals("Open WhatsApp", SpokenCommand.clean("Open what's up"))
        listOf("Send Ted 'lo five music' on WhatsApp", "Search YouTube for low five prices",
            "Open YouTube and search for 'lo five study music'", "pay five", "yes", "no").forEach {
            assertEquals(it, SpokenCommand.clean(it))
        }
    }

    @Test fun avoidsGuessingWhenTheBeginningOfAQuestionIsLost() {
        assertTrue(SpokenCommand.needsReview("I just brightness", false, null))
        assertTrue(SpokenCommand.needsReview("open settings", true, null))
        assertTrue(SpokenCommand.needsReview("Set brightness to 10%", false, 0.3f))
        assertFalse(SpokenCommand.needsReview("Where do I adjust brightness?",true,null))
        assertFalse(SpokenCommand.needsReview("Turn on dark mode",false,-1f))
        assertFalse(SpokenCommand.needsReview("Open Settings",false,null))
    }
}
