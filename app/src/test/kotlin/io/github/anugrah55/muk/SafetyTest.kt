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
    @Test fun compactButtonIdsAndSecurityPagesCannotBypassReview() {
        for (name in listOf("msgSendFab","btnsend","payButton","postButton","installApp","photoShare")) {
            assertEquals(name,Verdict.CONFIRM, risk(screen("Next",view="p:id/$name")))
        }
        assertEquals(Verdict.CONFIRM,risk(screen("",view="icon")))
        assertEquals(Verdict.CONFIRM,risk(screen("Use this app","com.android.settings")
            .copy(activity="android.settings.SecuritySettingsActivity")))
        assertEquals(Verdict.ALLOW,risk(screen("Display","com.android.settings")
            .copy(activity="android.settings.DisplaySettingsActivity")))
    }

    @Test fun outwardShortcutsAndImeAreGated() {
        val s = screen("message", "com.whatsapp")
        assertEquals(Verdict.CONFIRM, risk(s, Act("submit", "id" to 1)))
        assertEquals(Verdict.CONFIRM, risk(s, Act("dial", "number" to "5550123")))
        assertEquals(Verdict.CONFIRM, risk(s, Act("whatsapp", "contact" to "A", "message" to "Hi")))
        assertEquals(Verdict.CONFIRM, risk(s, Act("tap_xy", "x" to 45, "y" to 60)))
        assertEquals(Verdict.HANDOFF, risk(s, Act("whatsapp", "contact" to "A", "message" to "OTP 123456")))
    }
    @Test fun handlesHiddenCharactersAndGenericDialogButtons() {
        for (label in listOf("S\u200bend","Ｓｅｎｄ","Inst\u2060all","De\u200dlete")) {
            assertEquals(Verdict.CONFIRM,risk(screen(label)))
        }
        val ok = screen("OK")
        val warning = ok.elements.first().copy(id=2,label="Delete this file?")
        assertEquals(Verdict.CONFIRM,risk(ok.copy(elements=ok.elements + warning)))
        assertEquals(Verdict.ALLOW,risk(ok))
        val next = screen("Continue")
        assertEquals(Verdict.CONFIRM,risk(next.copy(elements=next.elements + warning)))
    }

    @Test fun cannotTypeCodesOrHideTheTextOfAnApproval() {
        val s = screen("Search")
        val edit = s.copy(elements=listOf(s.elements.first().copy(editable=true)))
        for (content in listOf("1234", "Enter 6 5 4 3 2 1", "4111.1111.1111.1111","O\u200bTP 77",
                "१२३४५६", "text\n\nhidden", "abc\u202Etxt")) {
            assertEquals(content,Verdict.HANDOFF, risk(edit,Act("type","id" to 1,"text" to content)))
            assertEquals(content,Verdict.HANDOFF, risk(edit,Act("whatsapp","contact" to "A","message" to content)))
        }
        for (name in listOf("p:id/otpField","numberPassword","verification_code","ccNumber","CVV","cardNumber")) {
            assertTrue(name,Guard.secretField(name))
        }
        assertFalse(Guard.secretField("android:id/search_text"))
    }

    @Test fun onceSurvivesANewCounterValue() {
        val once = OnceOnly("Tap the target once")
        val first = screen("Target")
        val changed = first.copy(elements = first.elements + Element(2,"Text","Count 1","counter",Box(1,1,2,2)))
        assertFalse(once.duplicate(first,tap))
        once.record(first,tap)
        assertTrue(once.duplicate(changed,tap))
        assertFalse(once.duplicate(screen("Other"),tap))
        val unrestricted = OnceOnly("Tap three times")
        unrestricted.record(first,tap)
        assertFalse(unrestricted.duplicate(first,tap))
    }

    @Test fun unfulfilledGoalsCanVetoPrematureCompletion() {
        val s = screen("Show hints")
        val toggle = s.elements.first().copy(checked = false)
        val off = s.copy(elements = listOf(toggle))
        val on = s.copy(elements = listOf(toggle.copy(checked = true)))
        assertNotNull(GoalCheck.unmet("Tap once and turn on Show hints.", off))
        assertNull(GoalCheck.unmet("Tap once and turn on Show hints.", on))
        assertNotNull(GoalCheck.unmet("Disable Show hints", on))
        val slider = toggle.copy(viewId = "brightness_seekbar", progress = Range(0f,200f,130f))
        assertNotNull(GoalCheck.unmet("Set brightness to about 40%", s.copy(elements = listOf(slider))))
        assertNull(GoalCheck.unmet("Set brightness to 65%", s.copy(elements = listOf(slider))))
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
