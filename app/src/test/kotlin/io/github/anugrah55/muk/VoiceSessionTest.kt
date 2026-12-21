package io.github.anugrah55.muk

import org.junit.Assert.*
import org.junit.Test

class VoiceSessionTest {
    @Test fun stopInvalidatesQueuedTurnsEvenAfterAnotherStart() {
        val s = VoiceSession()
        s.start(true,true)
        val t = s.ticket()
        assertTrue(s.valid(t))
        s.end()
        assertFalse(s.valid(t))
        s.start(true,true)
        assertFalse(s.valid(t))
    }
    @Test fun noFallbackReplayOrApprovalMayRearmTheMic() {
        val s = VoiceSession()
        s.start(false,true)
        assertFalse(s.active)
        s.start(true,false)
        assertFalse(s.active)
        s.start(true,true)
        assertTrue(s.canResume(true,false,"done",false))
        assertFalse(s.canResume(false,false,"done",false))
        assertFalse(s.canResume(true,true,"done",false))
        assertFalse(s.canResume(true,false,"done",true))
        for (reason in listOf("gate","cancelled","handoff","limit","running","loop","error"))
            assertFalse(s.canResume(true,false,reason,false))
    }
    @Test fun silenceIsNotAnErrorLoop() {
        val s = VoiceSession()
        s.start(true,true)
        repeat(60) { assertNotNull(s.retryDelay(4500)) }
        repeat(3) { assertNotNull(s.retryDelay(120)) }
        assertNull(s.retryDelay(100))
        s.heard()
        assertNotNull(s.retryDelay(200))
        s.end()
        assertNull(s.retryDelay(4000))
    }
    @Test fun droppedVerbMayOnlyOpenARecognisedSettingsPage() {
        for (text in listOf("sound setting","Sound settings.","Open sound setting")) {
            assertTrue("Open sound settings".equals(SpokenCommand.clean(text),true))
            assertEquals(Act("settings","page" to "sound"),FastPath.parse(SpokenCommand.clean(text)))
        }
        for (text in listOf("where are sound settings?", "sound", "turn on sound", "delete sound setting",
                "send sound setting to Jo", "security settings", "buy sound settings"))
            assertEquals(text,SpokenCommand.clean(text))
    }
    @Test fun unpromptedAnswersCannotBecomeNewTasks() {
        for (words in listOf("Yes!", "Confirm", "Yes confirm", "No", "Okay", "Thanks", "Hey Muk"))
            assertTrue(VoiceDecision.standalone(words))
        assertFalse(VoiceDecision.standalone("Send thanks to Lee"))
        assertFalse(VoiceDecision.standalone("Open Clock"))
    }
    @Test fun endSessionPhrasesAreWholeCommandsOnly() {
        for (words in listOf("Stop listening.", "Please stop listening", "That's all!", "Stop", "Muk stop"))
            assertTrue(VoiceDecision.stop(words))
        assertFalse(VoiceDecision.stop("Send stop to Pat"))
        assertFalse(VoiceDecision.stop("Open stopwatch"))
        assertNull(VoiceDecision.answer("Hey Muk"))
        assertNull(VoiceDecision.answer("yes then open maps"))
    }
}
