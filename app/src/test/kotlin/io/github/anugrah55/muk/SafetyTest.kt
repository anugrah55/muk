package io.github.anugrah55.muk

import org.junit.Assert.*
import org.junit.Test

class SafetyTest {
    private fun screen(label: String = "Next", packageName: String = "a.reader", view: String = "target",
                       context: String = "") = Screen(packageName, "", listOf(
        Element(1, "Button", label, view, Box(5,10,15,20), clickable = true, context = context)
    ), 100, 150)
    private val tap = Act("tap", "id" to 1)
    private fun risk(s: Screen, a: Act = tap) = Guard.evaluate(a, s, Mode.ACT, "Test").verdict

    @Test fun labelsIdsAncestorsAndAppsCanAllGate() {
        listOf("Send", "post now", "Pay ₹450", "BUY NOW", "Delete permanently", "Uninstall", "install",
            "share", "change security settings", "Manage account", "Place call", "Allow", "Reset", "भेजें").forEach {
            assertEquals(it, Verdict.CONFIRM, risk(screen(it)))
        }
        assertEquals(Verdict.CONFIRM, risk(screen(view="app:id/btn_send")))
        assertEquals(Verdict.CONFIRM, risk(screen(view="app:id/payNow")))
        assertEquals(Verdict.CONFIRM, risk(screen(context="Delete message")))
        assertEquals(Verdict.CONFIRM, risk(screen(packageName="com.whatsapp")))
        assertEquals(Verdict.CONFIRM, risk(screen(packageName="org.bank.app")))
    }
    @Test fun outwardShortcutsAndImeAreGated() {
        val s = screen("message", "com.whatsapp")
        assertEquals(Verdict.CONFIRM, risk(s, Act("submit", "id" to 1)))
        assertEquals(Verdict.CONFIRM, risk(s, Act("dial", "number" to "5550123")))
        assertEquals(Verdict.CONFIRM, risk(s, Act("whatsapp", "contact" to "A", "message" to "Hi")))
        assertEquals(Verdict.CONFIRM, risk(s, Act("tap_xy", "x" to 45, "y" to 60)))
        assertEquals(Verdict.HANDOFF, risk(s, Act("whatsapp", "contact" to "A", "message" to "OTP 123456")))
    }
    @Test fun guidanceCanOnlyRead() {
        for (tool in Tools.formats.keys - Tools.readOnly) for (mode in listOf(Mode.GUIDE, Mode.READ)) {
            assertEquals(tool, Verdict.HANDOFF, Guard.evaluate(Act(tool), screen(), mode, "").verdict)
        }
    }
    @Test fun sameScreenAndActionStopsBeforeThirdExecution() {
        val repeat = Repetition()
        assertFalse(repeat.repeated(screen(), tap))
        assertFalse(repeat.repeated(screen(), tap))
        assertFalse(repeat.repeated(screen("Other"), tap))
        assertTrue(repeat.repeated(screen(), tap))
    }
}
