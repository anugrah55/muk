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
