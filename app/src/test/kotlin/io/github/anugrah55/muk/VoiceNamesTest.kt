package io.github.anugrah55.muk

import org.junit.Assert.*
import org.junit.Test

class VoiceNamesTest {
    private val names = VoiceNames.parse("  Sam = Samuel Rao \nAni = Anika \n")
    private fun parse(task:String) = FastPath.parse(task,names = names)

    @Test fun privateNamesWorkWithAndWithoutTheDestination() {
        val expected = Act("whatsapp","contact" to "Samuel Rao","message" to "hi")
        assertEquals(expected,parse("Send hi to Sam on WhatsApp"))
        assertEquals(expected,parse("send hi to sam"))
        assertEquals(expected,parse("Send SAM saying hi"))
        assertEquals("Anika",parse("Send hi to Ani")?.get("contact"))
        assertEquals("Sam",parse("Send Sam to Ani")?.get("message"))
        assertNull(parse("Send hi to someone else"))
        assertNull(parse("Send hi to Sam on Telegram"))
        assertEquals(listOf("Sam","Ani"),names.hints)
        assertEquals("Samuel Rao", VoiceNames.parse(names.text).exact("sam"))
    }

    @Test fun misspellingsNeverSilentlyChooseTheNumberOrChangeTheDraft() {
        val names = VoiceNames.parse("Sandeep = Sandeep Gupta")
        val t = "Send hi to Sandip"
        assertEquals("Sandip", FastPath.parse(t,names = names)?.get("contact"))
        assertEquals(listOf("Sandeep Gupta"), names.nearby("Sandip"))
        assertNull(names.exact("Sandip"))
        assertEquals(emptyList<String>(),names.nearby("Sandeep Gupta"))
        assertEquals("Sandeep",FastPath.parse("Send Sandeep to Asha on WhatsApp",names=names)?.get("message"))
        val screen = Screen("x","",emptyList(),900,1900)
        val a = FastPath.parse("Send hi to Sandeep",names=names)!!
        assertEquals(Verdict.CONFIRM,Guard.evaluate(a,screen,Mode.ACT,"Send hi to Sandeep").verdict)
        assertEquals(Verdict.HANDOFF,Guard.evaluate(Act("whatsapp","contact" to a["contact"],"message" to "789654"),
            screen,Mode.ACT,"Send to Sandeep").verdict)
    }

    @Test fun rejectMalformedOrAmbiguousAliases() {
        assertTrue(VoiceNames.parse("").empty)
        listOf("Sam=Bob\nsam=Gus","Sam\n","Sam = ","Sam = 1234","A=B=C","OTP = One",
            "Sam = Pan\u202Eel").forEach { line ->
            assertThrows(IllegalArgumentException::class.java) { VoiceNames.parse(line) }
        }
    }
}
