package io.github.anugrah55.muk

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ToolContractTest {
    private val screen = Screen("com.example", "A", listOf(
        Element(1, "Button", "Continue", "go", Box(0,0,2,2), true),
        Element(2, "ImageButton", "", "sendButton", Box(0,0,2,2), true),
        Element(3, "EditText", "", "pin_code", Box(0,0,2,2), editable = true)
    ), 100, 200)

    @Test fun rejectsBadParameters() {
        listOf(
            """{"tool":"noop"}""", """{"tool":"tap","id":0}""", """{"tool":"home","x":1}""",
            """{"tool":"wait","ms":50000}""", """{"tool":"tap_xy","x":1001,"y":0}""",
            """{"tool":"settings","page":"app_notifications"}""", """{"tool":"alarm","hour":24,"minute":0}""",
            """{"tool":"swipe","x1":0}""", """{"tool":"type","id":2,"text":123}"""
        ).forEach { assertTrue(it, runCatching { Tools.parse(JSONObject(it)) }.isFailure) }
        assertEquals(Tools.formats.size, Tools.schema().getJSONArray("oneOf").length())
    }
    @Test fun acceptsWellFormedArguments() {
        val a = Act("scroll", "id" to "screen", "dir" to "up")
        assertEquals(a, Tools.parse(a.json()))
        assertEquals(1, Tools.parse(JSONObject("""{"tool":"tap","id":1}""")).id)
    }
    @Test fun privateFieldsAndGuideAreNeverWritable() {
        val tap = Act("tap", "id" to 1)
        val type = Act("type", "id" to 3, "text" to "623493")
        assertEquals(Verdict.HANDOFF, Guard.evaluate(tap, screen, Mode.GUIDE, "").verdict)
        assertEquals(Verdict.HANDOFF, Guard.evaluate(type, screen, Mode.ACT, "").verdict)
        assertEquals(Verdict.HANDOFF, Guard.evaluate(Act("home"), screen, Mode.READ, "").verdict)
        assertEquals(Verdict.CONFIRM, Guard.evaluate(Act("tap","id" to 2), screen, Mode.ACT, "").verdict)
        assertEquals(Verdict.ALLOW, Guard.evaluate(tap, screen, Mode.ACT, "").verdict)
        assertEquals(Mode.GUIDE, Guard.mode("Where do I turn off Instagram notifications?"))
        assertEquals(Mode.READ, Guard.mode("What's on my screen?"))
    }
    @Test fun redactsBeforeSerializing() {
        assertEquals("[private]", Redact.safe("My OTP is 923845"))
        assertEquals("[private]", Redact.safe("0000 1111 2222 3333"))
        assertEquals("6:30 wake up", Redact.safe("6:30  wake up"))
    }
}
