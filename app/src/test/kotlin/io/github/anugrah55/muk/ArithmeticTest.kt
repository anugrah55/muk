package io.github.anugrah55.muk

import org.junit.Assert.*
import org.junit.Test

class ArithmeticTest {
    private val pkg = Arithmetic.PACKAGE
    private fun calculator(field: String): Screen {
        val ids = listOf("02", "03", "mul", "07", "equal")
        val keys = ids.mapIndexed { index, id ->
            Element(index + 2, "Button", "", "$pkg:id/calc_keypad_btn_$id",
                Box(0,0,30,30), clickable = true, owner = pkg)
        }
        return Screen(pkg,"",keys + Element(1,"EditText",field,"$pkg:id/calc_edt_formula",
            Box(30,30,150,100),owner=pkg),1080,2340)
    }
    private val task = "Calculate 23 times 7 in Calculator"
    private val plan = Arithmetic.parse(task)!!

    @Test fun splitAmountsAreCheckedAgainstTheActualDisplayedResult() {
        for (task in listOf("Split a dinner bill of 1260 equally between 3 people",
                "Divide ₹1,260 across three friends", "split our rent of 1260 among 3 of us",
                "Split the 1260 bill evenly by three")) {
            val share = Arithmetic.parse(task)!!
            assertEquals("1260/3",share.expression)
            assertEquals("420",share.answer)
            assertFalse(share.verified(calculator("Calculator input field 420")))
            assertTrue(share.verified(calculator("420 Calculation result")))
        }
        assertNull(Arithmetic.parse("Split 880 between 0 people"))
        assertNull(Arithmetic.parse("Split 1,2 between two friends"))
        assertNull(Arithmetic.parse("Split 100 between three people and pay them"))
    }

    @Test fun guardRequiresTheActualCalculatorAnswer() {
        val first = calculator("Calculator input field 2")
        assertNotNull(GoalCheck.unmet(task,first))
        assertFalse(plan.verified(first))
        assertFalse(plan.verified(calculator("Calculator input field 161")))
        assertFalse(plan.verified(calculator("Calculator input field 23 Times 7")))
        assertTrue(plan.verified(calculator("161 Calculation result")))
        assertNull(GoalCheck.unmet(task,calculator("161 Calculation result")))
    }

    @Test fun derivesOnlyNextKeysAndNeverClearsAnUnrelatedEntry() {
        assertEquals(listOf(2,3,4,5,6),plan.remaining(calculator("Calculator input field"))!!.map { it.id })
        assertEquals(listOf(5,6),plan.remaining(calculator("Calculator input field 23 Times"))!!.map { it.id })
        assertNull(plan.remaining(calculator("Calculator input field 240")))
        assertNull(plan.remaining(calculator("77 Calculation result")))
        assertNull(Arithmetic.parse("Calculate 2 divided by 0"))
        assertNull(Arithmetic.parse("Calculate 12/7"))
        assertEquals("3.5",Arithmetic.parse("Calculate 7/2")?.answer)
        assertEquals("63",Arithmetic.parse("Calculate 7 × 9")?.answer)
        assertEquals("-3",Arithmetic.parse("Compute 7 minus 10")?.answer)
        assertNull(Arithmetic.parse("calculate 5 plus 3 and then send a message"))
    }
}
