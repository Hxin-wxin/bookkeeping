package com.yoga.bookkeeping.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MoneyTest {
    @Test
    fun parsesCommonMoneyFormatsExactly() {
        assertEquals(1200L, Money.parseToCents("12"))
        assertEquals(1205L, Money.parseToCents("¥12.05"))
        assertEquals(123450L, Money.parseToCents("1,234.50元"))
        assertEquals("1234.50", Money.plain(123450L))
    }

    @Test
    fun rejectsInvalidOrNonPositiveAmounts() {
        assertNull(Money.parseToCents("0"))
        assertNull(Money.parseToCents("-1"))
        assertNull(Money.parseToCents("1.234"))
        assertNull(Money.parseToCents("abc"))
    }
}
