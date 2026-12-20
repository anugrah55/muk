package io.github.anugrah55.muk

import org.junit.Assert.*
import org.junit.Test
import org.json.JSONObject

class RecipeTest {
    private val s = Screen("test.reader","A",listOf(
        Element(12,"CheckBox","Show hints","test.reader:id/hints", Box(100,200,300,400),
            clickable=true, checked=false, owner="test.reader")
    ),1080,2340)
    private val tap = Act("tap","id" to 12)
    private fun options(t: String, hints: String = "") = RunOptions(t, started = 123L, preferences = hints)
    @Test fun usesFreshElementAndEnforcesCheckboxPrecondition() {
        val before = SavedStep.remember(s,tap)!!
        val serialized = before.json().toString()
        assertFalse(serialized.contains("100,200"))
        assertFalse(serialized.contains("bounds"))
        assertFalse(serialized.contains("\"id\":12"))
        val saved = SavedStep.parse(JSONObject(serialized))
        val changed = s.elements.single().copy(id=2, bounds = Box(5,20,25,60))
        assertEquals(tap.retarget(2),saved.resolve(s.copy(elements = listOf(changed))))
        assertNull(saved.resolve(s.copy(elements = listOf(changed.copy(checked=true)))))
        assertNull(saved.resolve(s.copy(elements = listOf(changed.copy(label="Delete")))))
        assertNull(saved.resolve(s.copy(elements = listOf(changed,changed.copy(id=1)))))
        assertNull(saved.resolve(s.copy(app="another.app")))
        assertNull(saved.resolve(s.copy(privateWindow=true)))
        assertNull(SavedStep.remember(s,Act("tap_xy","x" to 120,"y" to 220)))
        assertNull(SavedStep.remember(s,Act("swipe","x1" to 120,"y1" to 1,"x2" to 230,"y2" to 22)))
    }

    @Test fun slotRecipesContainNoContactOrDraftAndStillGate() {
        val one = options("Send Alice 'at 3' on WhatsApp")
        val two = options("Send Bob 'at 4' on WhatsApp")
        val pattern = TaskPattern.create(one,s,FastPath.parse(one.task))
        val encoded = Recipe(pattern, emptyList()).json().toString()
        assertFalse(encoded.contains("Alice"))
        assertFalse(encoded.contains("at 3"))
        val fresh = FastPath.parse(two.task)
        assertEquals(pattern.id,TaskPattern.create(two,s,fresh).id)
        val bound = Recipe.parse(JSONObject(encoded)).bind(fresh)!!
        assertEquals("Bob",bound["contact"])
        assertEquals("at 4",bound["message"])
        assertEquals(Verdict.CONFIRM,Guard.evaluate(bound,s,Mode.ACT,two.task).verdict)
    }

    @Test fun identityTracksAppPreferencesAndVisibleState() {
        val a = options("Turn on  Show hints")
        val initial = TaskPattern.create(a,s,null)
        assertEquals(initial.id,TaskPattern.create(options(" turn ON show HINTS. "),s,null).id)
        assertNotEquals(initial.id,TaskPattern.create(a,s.copy(app = "different"),null).id)
        assertNotEquals(initial.id,TaskPattern.create(a.copy(preferences="Ask before changing"),s,null).id)
        assertNotEquals(s.contentKey(),s.copy(elements=listOf(s.elements.first().copy(checked=true))).contentKey())
        assertEquals(s.contentKey(),s.copy(elements=listOf(s.elements.first().copy(id=3,bounds=Box(1,2,3,4)))).contentKey())
    }

    @Test fun directSearchUsesANewQuery() {
        val first = options("Search for lo-fi on YouTube")
        val later = options("Find rain on YouTube")
        val firstKey = TaskPattern.create(first,s,FastPath.parse(first.task))
        assertEquals(firstKey.id,TaskPattern.create(later,s,FastPath.parse(later.task)).id)
        val recipe = Recipe(firstKey,emptyList())
        assertEquals("rain",recipe.bind(FastPath.parse(later.task))!!["query"])
        assertNull(recipe.bind(FastPath.parse("Open Settings")))
    }
}
