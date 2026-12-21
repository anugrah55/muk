package io.github.anugrah55.muk

import org.junit.Assert.*
import org.junit.Test

class GoalCheckTest {
    private val task = "Turn on dark mode and set brightness to about 40%"
    private val pkg = "com.android.settings"
    private fun display(selected: String, percent: Float) = Screen(pkg,"Display",listOf(
        Element(2,"RadioButton",selected,"item2",Box(3,3,4,4),enabled=false,owner=pkg),
        Element(5,"SeekBar","Brightness","brightness_seekbar",Box(10,10,20,20),
            progress=Range(0f,200f,percent*2f),owner=pkg)
    ),1080,2340)

    @Test fun onlyExactDisplayRequestsChooseValidatedLocalControls() {
        val s = display("Dark selected", 85f)
        val initial = s.copy(app="com.example",activity="")
        assertEquals(Act("settings","page" to "display"), GoalCheck.direct(task,initial,true))
        assertNull(GoalCheck.direct(task,initial,false))
        assertEquals(Act("set_value","id" to 5,"value" to 40), GoalCheck.direct(task,s,false))
        assertNull(GoalCheck.direct(task,display("Dark selected",42f),false))
        assertNull(GoalCheck.direct(task+" and text someone",s,true))
        assertNull(GoalCheck.direct("Set brightness to 150%",s,true))
        assertNull(GoalCheck.direct("Where do I adjust brightness?",s,true))
        assertNull(GoalCheck.direct(task,s.copy(privateWindow=true),true))
        assertNull(GoalCheck.direct(task,s.copy(elements=s.elements+s.elements.last()),false))
        assertNull(GoalCheck.direct(task,s.copy(elements=s.elements.map { it.copy(owner="other") }),false))
        assertNull(GoalCheck.direct(task,s.copy(elements=s.elements.map { it.copy(enabled=false) }),false))
        assertNull(GoalCheck.direct(task,display("Dark selected",Float.NaN),false))
        val theme = s.elements.first().copy(clickable=true, label="Dark not selected")
        assertEquals("ask_user",GoalCheck.direct(task,s.copy(elements=listOf(theme)),false)?.tool)
        val enabled = s.copy(elements=listOf(theme.copy(enabled=true)))
        assertEquals(Act("tap","id" to 2), GoalCheck.direct(task,enabled,false))
    }

    @Test fun explanationsAndMissingControlsDoNotProveThatAnActionHappened() {
        val launch = listOf(StepTiming("open_app",100,100,true))
        assertNotNull(GoalCheck.unproven("Open Calculator then split a bill", "To split the bill, type 200 / 2",launch))
        assertNotNull(GoalCheck.unproven("Dismiss the app promotion", "No app promotion is visible",emptyList()))
        assertNull(GoalCheck.unproven("What is on screen?","A page",emptyList()))
        assertNull(GoalCheck.unproven("Open Calculator","Calculator is open",launch))
        assertNotNull(GoalCheck.unproven("Tap the button","Done",launch+StepTiming("tap",0,0,false)))
    }

    @Test fun noExtraModelCallWhenBothControlsProveSuccess() {
        assertNotNull(GoalCheck.verified(task,display("Dark selected",40f)))
        assertNull(GoalCheck.verified(task,display("Light selected",40f)))
        assertNotNull(GoalCheck.unmet(task,display("Light selected",40f)))
        assertNull(GoalCheck.unmet(task,display("Dark selected",40f)))
        assertNull(GoalCheck.verified(task,display("Dark selected",85f)))
        assertNull(GoalCheck.verified(task+" and change sound",display("Dark selected",40f)))
        assertNull(GoalCheck.verified(task,display("Dark selected",40f).copy(app="another.app")))
        assertNull(GoalCheck.verified(task,display("Dark selected",40f).copy(privateWindow=true)))
    }
}
