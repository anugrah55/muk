package io.github.anugrah55.muk

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDateTime

class FastPathTest {
    private fun parse(task: String, hints: String = "") = FastPath.parse(task, hints)?.let(Tools::checked)

    @Test fun searchAndSettingsStayLocal() {
        assertEquals(Act("youtube", "query" to "lo-fi study music"), parse("Open YouTube and search for lo-fi study music"))
        assertEquals(Act("play_store", "query" to "calendar"), parse("Find calendar on the Play Store"))
        assertEquals(Act("maps", "query" to "a museum"), parse("Find a museum on maps"))
        assertEquals(Act("settings", "page" to "wifi"), parse("Open Wi-Fi settings"))
        assertEquals(Act("settings", "page" to "app_notifications", "app" to "Instagram"), parse("Open Instagram notification settings"))
        assertEquals(Act("open_app", "name" to "calculator"), parse("Open the calculator app."))
        assertEquals(Act("timer", "seconds" to 600), parse("Start a 10-minute timer"))
    }

    @Test fun ambiguousAndMultistepDoNotLoseInstructions() {
        assertNull(parse("Set an alarm for 7"))
        assertNull(parse("Set an alarm for 8:61 am tomorrow"))
        assertNull(parse("Open Settings and turn on dark mode"))
        assertNull(parse("Search for maps on the Play Store and install"))
        assertNull(parse("Where do I turn off Instagram notifications?"))
        assertNull(parse("What's on my screen?"))
        assertNull(parse("Send Mum 'OTP 123456' on WhatsApp"))
        assertNull(parse("Send Mum 'hello'"))
    }

    @Test fun privateMessageUsesExactFieldsAndAlwaysGates() {
        val msg = Act("whatsapp", "contact" to "Mummy", "message" to "running 10 min late")
        assertEquals(msg, parse("Send Mummy 'running 10 min late' on WhatsApp"))
        assertEquals(msg, parse("Send Mom “running 10 min late”", "Use WhatsApp for messages. Mom is saved as Mummy."))
        assertEquals(Verdict.CONFIRM, Guard.evaluate(msg, Screen("a", "", emptyList(),100,100), Mode.ACT, "Send").verdict)
    }

    @Test fun conversationalDraftsKeepTheirLiteralRecipientAndNeedReview() {
        val simple = Act("whatsapp","contact" to "Asha","message" to "hi")
        for (phrase in listOf("send hi to Asha on WhatsApp","Send 'hi' to Asha using Whats App",
            "Send Asha hi via WhatsApp","Send Asha saying hi on WhatsApp",
            "Send a WhatsApp message to Asha saying hi", "WhatsApp Asha: hi")) {
            assertEquals(phrase,simple,parse(phrase))
            assertEquals(Verdict.CONFIRM, Guard.evaluate(simple, Screen("a","",emptyList(),10,10),Mode.ACT,phrase).verdict)
        }
        assertEquals(Act("whatsapp","contact" to "Asha Rao","message" to "Come to the club"),
            parse("Send Come to the club to Asha Rao on WhatsApp"))
        assertEquals(Act("whatsapp","contact" to "Sam Jones","message" to "I'm late"),
            parse("Send Sam Jones saying I'm late on WhatsApp"))
        assertNull(parse("Send a message to Asha on WhatsApp"))
        assertNull(parse("Send a photo on WhatsApp"))
        assertNull(parse("Send hi to Sam then pay him on WhatsApp"))
        assertNull(parse("Send hi to Asha"))
        assertNull(parse("Send hi to Sam on Telegram"))
        assertTrue(MessageCommand.requested("Please send a message to Asha on WhatsApp"))
    }

    @Test fun tomorrowMustBeADateAndNeverAWeekdayRepeat() {
        val alarm = parse("Set an alarm for 6:30 am tomorrow")!!
        val before = LocalDateTime.of(2026,12,21,1,5)
        val after = before.withHour(14)
        val target = before.plusDays(1).withHour(6).withMinute(30)
        assertEquals(AlarmTarget(target,true), AlarmTarget.forTask(alarm, before))
        assertEquals(AlarmTarget(target,false), AlarmTarget.forTask(alarm, after))
        assertEquals(0,parse("Set an alarm for 12:20 AM")!!.num("hour"))
        assertEquals(12,parse("Set an alarm for 12:00 p.m.")!!.num("hour"))
        assertEquals(18,parse("Set an alarm tomorrow at 6:30 pm")!!.num("hour"))
        assertEquals(Verdict.HANDOFF, Guard.evaluate(alarm.copy(args=alarm.args + ("tomorrow" to "false")),
            Screen("a","",emptyList(),100,100), Mode.ACT, "Set an alarm for 6:30 am tomorrow").verdict)
    }
}
