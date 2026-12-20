package io.github.anugrah55.muk

import org.junit.Test
import org.junit.Assert.*
import java.time.Instant
import java.util.concurrent.Executors

class QuotaTest {
    private var time = Instant.parse("2026-12-20T07:59:59Z").toEpochMilli()
    private val local = object : BudgetStorage {
        val data = mutableMapOf<String,String>()
        override fun get(key: String) = data[key]
        override fun set(key: String, data: String) { this.data[key] = data }
    }
    private val quota = Quota(local) { time }
    private val groq = Catalog.defaults[0]
    private val google = Catalog.defaults[1]
    private val router = Catalog.defaults[2]

    @Test fun rollingMinutePersistsAcrossKeyAndModelChanges() {
        repeat(10) { assertNotNull(quota.reserve(groq, 10)) }
        assertNull(Quota(local) { time }.reserve(groq.copy(model="other"), 10))
        assertEquals(10, quota.today(groq))
        time += 60000L
        assertNotNull(quota.reserve(groq, 10))
        assertNotNull(quota.reserve(google, 10))
    }
    @Test fun limitAcrossMidnight() {
        val p = google.copy(rpd=1)
        assertNotNull(quota.reserve(p, 10))
        assertNull(quota.reserve(p, 10))
        time += 2000
        assertEquals(0, quota.today(p))
        assertNotNull(quota.reserve(p, 10))
    }
    @Test fun routerUsesUtcMidnightButKeepsTheRollingMinute() {
        time = Instant.parse("2026-12-20T23:59:59Z").toEpochMilli()
        val p = router.copy(rpd=1,rpm=1)
        assertNotNull(quota.reserve(p,20))
        time += 2000L
        assertEquals(0, quota.today(p))
        assertEquals(1, quota.inLastMinute(p))
        assertNull(quota.reserve(p,20))
        time += 60000L
        assertNotNull(quota.reserve(p,20))
    }

    @Test fun cooldownAndTokenPressureAreIndependent() {
        val reservation = quota.reserve(groq, 7000)!!
        assertNull(quota.reserve(groq, 1001))
        quota.finish(reservation, 400, 5000)
        assertNull(quota.reserve(groq, 5))
        time += 5001
        assertNotNull(quota.reserve(groq, 7000))
    }
    @Test fun reasonsDistinguishTokenWindowDayAndCooldown() {
        val r = quota.reserve(groq,7500)!!
        assertTrue(quota.blocked(groq,1000)!!.contains("Minute token"))
        assertTrue(quota.blocked(groq.copy(rpd=1),10)!!.contains("Daily request"))
        quota.finish(r,20,2000)
        assertTrue(quota.blocked(groq,1)!!.contains("provider asked"))
        time += 2001
        assertNull(quota.blocked(groq,1))
        val duplicate = groq.copy(id="extra",custom=true,base="https://api.groq.com./v1")
        assertFalse(duplicate.valid())
        assertFalse(google.copy(custom=true,id="custom").valid())
    }

    @Test fun reservationsAreAtomic() {
        val pool = Executors.newFixedThreadPool(4)
        try {
            val requests = (1..50).map { pool.submit<Boolean> { quota.reserve(groq, 5) != null } }
            assertEquals(10, requests.count { it.get() })
        } finally { pool.shutdownNow() }
    }
    @Test fun routesAndFreeIdentifiers() {
        assertEquals(groq, Routing.candidates(Catalog.defaults, false, false).first())
        assertEquals(google, Routing.candidates(Catalog.defaults, true, false).first())
        assertFalse(google in Routing.candidates(Catalog.defaults, false, true))
        assertFalse(router.copy(model="unpriced").valid())
        assertFalse(router.copy(base="http://example.org/v1").valid())
        assertTrue(router.copy(model="host/model:free").valid())
        assertFalse(groq.copy(base="https://key@fake.test/v1").valid())
    }
}
