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

    @Test fun onlyRepairsBrightnessQuestionsAndNeverGuessesAnAlarm() {
        assertEquals("where do I adjust brightness",SpokenCommand.clean("where do I just brightness"))
        assertEquals(Mode.GUIDE,Guard.mode(SpokenCommand.clean("Where can I just my brightness?")))
        val draft = "Send where do I just brightness to John on WhatsApp"
        assertEquals(draft,SpokenCommand.clean(draft))
        for (s in listOf("Set an alarm the second the em tomorrow", "Set an alarm for 6:30 and tomorrow",
                "set an alarm for 6:30 tomorrow","set a timer"))
            assertTrue(s,SpokenCommand.needsReview(s,false,null))
        for (s in listOf("Set an alarm for 6:30 a.m. tomorrow", "Set an alarm for 6:30 tomorrow morning",
                "Set an alarm for tomorrow at 6:30 in the morning")) {
            assertFalse(s,SpokenCommand.needsReview(s,false,null))
            assertEquals("6",FastPath.parse(s)?.get("hour"))
            assertEquals("true",FastPath.parse(s)?.get("tomorrow"))
        }
    }

    @Test fun clearPillSpeechDoesNotOpenTheComposer() {
        val names = VoiceNames.parse("Sam = Sam Rao")
        fun route(text: String, review: Boolean = false) = SpokenCommand.route(text,false,0f,review,names)
        listOf("Open Calculator", "Set an alarm for 6:30 am tomorrow", "open display settings then go home",
            "what is on my screen", "send hi to Sam","send hi to Sam on WhatsApp",
            "Where do I turn off Instagram notifications?", "turn on dark mode").forEach {
            assertEquals(it,SpokenCommand.Route.RUN,route(it))
        }
        assertEquals(SpokenCommand.Route.STOP,route("stop",true))
        assertEquals(SpokenCommand.Route.EDIT,route("Open Calculator",true))
        assertEquals(SpokenCommand.Route.REPEAT,route("Send item"))
        assertEquals(SpokenCommand.Route.REPEAT,route("Set an alarm for 6:30 and tomorrow"))
        assertEquals(SpokenCommand.Route.REPEAT,route("Set brightness"))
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
