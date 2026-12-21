package com.hisabbondhu.app

import com.hisabbondhu.app.core.Dates
import com.hisabbondhu.app.core.Limits
import com.hisabbondhu.app.core.Money
import com.hisabbondhu.app.core.Qty
import com.hisabbondhu.app.data.local.PartyEntity
import com.hisabbondhu.app.data.repo.reversalId
import com.hisabbondhu.app.data.repo.toDto
import com.hisabbondhu.app.domain.Memo
import com.hisabbondhu.app.domain.PartyType
import com.hisabbondhu.app.util.ReviewPolicy
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class NumberInputTest {
    @Test fun whateverIsTypedCanAlwaysBeParsed() {
        assertEquals("12.50", Money.cleanInput("12.5.0"))
        assertEquals("1.25", Money.cleanInput("৳ 1.255"))
        assertEquals("১২৫০.৫", Money.cleanInput("১,২৫০.৫"))
        assertEquals("1234567890", Money.cleanInput("123456789012"))
        assertEquals("0.125", Qty.cleanInput("0.1259"))
        listOf("12.5.0", "৳ 1.255", "99999999999999", "১২৫০.৫", "-5").forEach { assertNotNull(it, Money.parseToPaisa(Money.cleanInput(it))) }
    }

    @Test fun hugeLineTotalNeverTurnsNegative() {
        val total = Qty.lineTotal(999_999_999_999, 999_999_999_999)
        assertTrue(total > Limits.MAX_PAISA)
        assertEquals(18_000L, Qty.lineTotal(1500, 12000))
        assertEquals(0L, Qty.lineTotal(0, 12000))
    }
}

class DayChangeTest {
    @Test fun todayMovesOnAfterMidnight() = runTest {
        val start = Dates.startOfDay(LocalDate.of(2026, 12, 20)) + 23 * 3_600_000L
        val days = Dates.today { start + currentTime }.take(2).toList()
        assertEquals(listOf(LocalDate.of(2026, 12, 20), LocalDate.of(2026, 12, 21)), days.map { Dates.localDate(it) })
        assertEquals(3_600_000L, currentTime)
    }

    @Test fun reminderTime() {
        val midnight = Dates.startOfDay(LocalDate.of(2026, 12, 20))
        val hour = 3_600_000L
        assertEquals(2 * hour, Dates.untilNext(9, midnight + 7 * hour))
        assertEquals(24 * hour, Dates.untilNext(9, midnight + 9 * hour))
        assertEquals(23 * hour, Dates.untilNext(9, midnight + 10 * hour))
    }
}

class MemoRulesTest {
    @Test fun paidMoneyFillsTheProductsInOrder() {
        assertEquals(listOf(100L, 50L, 0L), Memo.allocatePaid(listOf(100, 200, 300), 150))
        assertEquals(listOf(100L, 200L, 300L), Memo.allocatePaid(listOf(100, 200, 300), 600))
        assertEquals(listOf(0L, 0L), Memo.allocatePaid(listOf(100, 200), 0))
        // Too much stays visible on the last row, so validation can refuse it.
        assertEquals(listOf(100L, 250L), Memo.allocatePaid(listOf(100, 200), 350))
    }

    @Test fun reversalIdIsTheSameOnEveryPhone() {
        assertEquals(reversalId("a"), reversalId("a"))
        assertNotEquals(reversalId("a"), reversalId("b"))
    }
}

class SyncLimitsTest {
    @Test fun longTextIsCutToWhatTheServerAccepts() {
        val dto = PartyEntity("id", PartyType.CUSTOMER, "ক".repeat(500), "1".repeat(99), "a".repeat(999), "n".repeat(5000), 0, null, 1, 1, false, "d").toDto()
        assertEquals(listOf(120, 30, 300, 1000), listOf(dto.name.length, dto.phone!!.length, dto.address!!.length, dto.note!!.length))
    }
}

class ReviewPolicyTest {
    private val day = 24L * 3600 * 1000
    private fun ask(now: Long, last: Long, entries: Int) = ReviewPolicy.shouldAsk(now, installedAt = 0, lastAskedAt = last, entries = entries)

    @Test fun asksOnlyRealUsersAndRarely() {
        assertTrue(ask(3 * day, 0, 10))
        assertFalse(ask(3 * day, 0, 9))
        assertFalse(ask(2 * day, 0, 100))
        assertFalse(ask(62 * day, 3 * day, 100))
        assertTrue(ask(63 * day, 3 * day, 100))
    }
}
