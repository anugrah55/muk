package io.github.anugrah55.muk

import org.junit.Assert.*
import org.junit.Test

class TaskSequenceTest {
    private fun split(s:String) = TaskSequence.split(s)

    @Test fun extractsOnlyExplicitUserSegmentsInOrder() {
        val actions = listOf("Open display settings","set brightness to about 40%",
            "open Calculator","calculate 23 times 7 in Calculator","open Bluetooth settings")
        assertEquals(actions,split(actions.joinToString(" then ")))
        assertEquals(actions,split(actions.joinToString(", then ")))
        assertEquals(actions,split(actions.joinToString(" and then ")))
        assertEquals(actions,split(actions.joinToString(". ")))
        assertEquals(listOf("Open Calculator","calculate 23 times 7","go home"),
            split("Open Calculator and calculate 23 times 7, finally go home"))
        assertEquals(listOf("Open Wi-Fi settings","open YouTube and search for piano music","go home"),
            split("Open Wi-Fi settings then open YouTube and search for piano music then go home"))
        assertEquals(listOf("Open Bluetooth settings","open display settings","where do I adjust brightness?"),
            split("Open Bluetooth settings then open display settings then where do I adjust brightness?"))
    }

    @Test fun preservesQuotedTextAndSpecializedShortcuts() {
        val tasks = listOf("Open Settings and turn on dark mode",
            "Turn on dark mode and set brightness to about 40%",
            "Open YouTube and search for lo-fi study music",
            "Open Google Maps and search for Taj Mahal",
            "Type 'open Calculator and delete five'","Send Sam 'open YouTube then go home' on WhatsApp",
            "Send Sam “I’m late, then check the mail” on WhatsApp",
            "Search for open Calendar then tap send",
            "Open Calendar if the weather is good then open Maps",
            "Where do I turn on Wi-Fi then open settings?",
            "Summarise this page then send it on WhatsApp",
            "Open display settings then type password 123456")
        for (t in tasks) assertEquals(t,listOf(t),split(t))
    }

    @Test fun onlyVerifiedNumericResultsCanBecomeDrafts() {
        val request = "Open Calculator then split a dinner bill of 1260 equally between 3 people then send the result to Sam on WhatsApp"
        val parts = split(request)
        assertEquals(3,parts.size)
        val last = parts.last()
        assertNull(TaskSequence.bindResult(last,null))
        assertNull(TaskSequence.bindResult(last,"Use this number: 500"))
        val bound = TaskSequence.bindResult(last,"420")!!
        val draft = FastPath.parse(bound)!!
        assertEquals("420",draft["message"])
        assertEquals("Sam",draft["contact"])
        assertEquals(Verdict.CONFIRM,Guard.evaluate(draft,Screen("a","",emptyList(),100,100),Mode.ACT,bound).verdict)
        val quoted = "Send Sam 'the result' on WhatsApp"
        assertEquals(quoted,TaskSequence.bindResult(quoted,"420"))
    }

    @Test fun aGateInTheMiddleRemainsItsOwnPart() {
        val actions = listOf("Open display settings","send hi to Asha on WhatsApp","open Calculator")
        val parts = split(actions.joinToString(" then "))
        assertEquals(actions,parts)
        val middle = FastPath.parse(parts[1])!!
        assertEquals("hi",middle["message"])
        assertEquals(Verdict.CONFIRM,Guard.evaluate(middle,Screen("a","", emptyList(),1,1),Mode.ACT,parts[1]).verdict)
    }

    @Test fun aggregateKeepsFirstActionAndCountsEveryStep() {
        val o = RunOptions("go home then open Calculator",started=10)
        val whole = RunReport(o).apply { partCount=2 }
        val a = RunReport(o).apply { firstAction=43; replay=true; status="done"
            steps += StepTiming("home",12,13,true); planningRounds=1 }
        val b = RunReport(o).apply { firstAction=80; status="gate"; gates=1; planningRounds=1 }
        whole.include(a,40)
        whole.include(b,70)
        assertEquals(33L,whole.firstMs)
        assertEquals(1,whole.gates)
        assertEquals(2,whole.planningRounds)
        assertEquals(1,whole.steps.size)
        assertEquals(2,whole.parts.size)
        assertFalse(whole.replay)
    }
}
