package io.github.anugrah55.muk

import org.junit.Assert.*
import org.junit.Test

class RecipientIndexTest {
    private val a = Recipient("Asha Mehta","+12025550101")
    private val b = Recipient("Asha Singh","+12025550102")
    private val c = Recipient("Sandeep","+12025550103")
    private val book = RecipientIndex(listOf(a,b,c,c))

    @Test fun nearMatchesAndFirstNamesNeverChooseARecipient() {
        assertEquals(c,book.exact("sandeep"))
        assertNull(book.exact("Sandip"))
        assertEquals(c,book.suggestions("Sandip").first())
        assertNull(book.exact("Asha"))
        assertEquals(setOf(a,b),book.suggestions("Asha").toSet())
        assertEquals(setOf(a,b),book.suggestions("Aasha").toSet())
        assertTrue(book.suggestions("unrelated").isEmpty())
        assertTrue(book.suggestions("").isEmpty())
        assertEquals(c,book.suggestions("unrelated",listOf("Sandeep")).first())
        assertEquals(listOf(c),book.suggestions("San"))
    }

    @Test fun neverSilentlyChoosesBetweenNumbersOrDeceptiveLabels() {
        val book = RecipientIndex(listOf(a,a.copy(number=b.number),Recipient("Sam\u202E",c.number)))
        assertNull(book.exact(a.name))
        assertEquals(2,book.suggestions(a.name).size)
        assertNull(book.exact("Sam\u202E"))
        assertTrue(book.suggestions("Sam").isEmpty())
    }

    @Test fun offlineHintListIsLimitedAndRejectsCodesOrAddresses() {
        assertEquals(listOf("Asha","Sandeep"),RecipientIndex.hints(" Asha\nasha\n\n123456\nuser@example.org\nSandeep\notp"))
        assertEquals(32,RecipientIndex.hints((1..55).joinToString("\n") { "a".repeat(it) }).size)
    }
}
