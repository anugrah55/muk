package io.github.anugrah55.muk

import org.junit.Assert.*
import org.junit.Test

class GuideTest {
    private val task = "Where do I turn off Instagram notifications?"
    private val pkg = "com.android.settings"
    private val title = Element(1,"TextView","Instagram","title",Box(0,0,50,10),owner=pkg)
    private val toggle = Element(7,"Switch","Allow notifications · Off","switch",Box(80,20,98,48),
        checked=false,owner=pkg)
    private val screen = Screen(pkg, "AppNotificationSettings", listOf(title, toggle),100,200)
    private val wrongAdvice = Act("highlight","id" to 1,"note" to "Tap it to disable notifications.")

    @Test fun localGuideNeedsTheCorrectSettingsControl() {
        assertEquals(7,Guide.direct(task,screen)?.id)
        assertTrue(Guide.direct(task,screen)!!["note"].contains("already off"))
        assertNull(Guide.direct(task,screen.copy(app="untrusted")))
        val brightness = "Where do I adjust brightness?"
        val slider = toggle.copy(viewId="brightness_seekbar",progress=Range(0f,100f,47f))
        val page = screen.copy(activity="Display",elements=listOf(slider))
        assertEquals("highlight", Guide.direct(brightness,page)?.tool)
        assertNull(Guide.direct(brightness,screen))
        assertNull(Guide.direct(brightness,page.copy(privateWindow=true)))
        assertNull(Guide.direct(brightness,page.copy(elements=listOf(slider,slider))))
        assertNull(Guide.direct("Where do I adjust brightness and volume?",page))
    }

    @Test fun correctsMisleadingAdviceAboutAnAlreadyDisabledSwitch() {
        assertNull(Guide.directions(task,screen))
        val fixed = Guide.verify(task,screen,wrongAdvice)
        assertEquals(7,fixed.id)
        assertTrue(fixed["note"].contains("already off"))
        assertFalse(fixed["note"].contains("Tap"))
        val on = screen.copy(elements=listOf(title,toggle.copy(label="Allow notifications · On",checked=true)))
        val updated = Guide.verify(task,on,wrongAdvice)
        assertTrue(updated["note"].startsWith("Tap Allow notifications"))
        assertNotEquals(screen.contentKey(),on.contentKey())
    }

    @Test fun sameIdOnADifferentAppSettingsPageIsNeverHighlighted() {
        val other = screen.copy(elements=listOf(title.copy(label="Weather"),toggle))
        val manual = Guide.verify(task,other,wrongAdvice)
        assertNotEquals(screen.contentKey(),other.contentKey())
        assertEquals("done",manual.tool)
        assertTrue(manual["summary"].contains("Instagram"))
        assertNull(Guide.directions("Where do I change the volume?",other))
    }

    @Test fun incompleteScreensNeverReturnAStoredExplanation() {
        val options = RunOptions(task,started=1L)
        val pattern = TaskPattern.create(options,screen,null)
        val report = RunReport(options).apply { status = "done" }
        val recording = Recording()
        recording.note(screen,Guide.verify(task,screen,wrongAdvice))
        recording.last = screen
        assertEquals(screen.contentKey(),recording.recipe(pattern,report)?.finalKey)
        recording.last = screen.copy(complete=false)
        assertNull(recording.recipe(pattern,report))
    }
}
