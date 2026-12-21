package com.hisabbondhu.app

import com.hisabbondhu.app.core.Dates
import com.hisabbondhu.app.domain.ADVANCE
import com.hisabbondhu.app.domain.BookConfig
import com.hisabbondhu.app.domain.DayMeals
import com.hisabbondhu.app.domain.MealPlan
import com.hisabbondhu.app.domain.MemberInfo
import com.hisabbondhu.app.domain.MessBook
import com.hisabbondhu.app.domain.MessMember
import com.hisabbondhu.app.domain.MessRules
import com.hisabbondhu.app.domain.MessTx
import com.hisabbondhu.app.domain.Split
import com.hisabbondhu.app.domain.TxType
import java.time.LocalDate
import java.time.YearMonth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MessBookTest {
    private val nov = YearMonth.of(2026, 11) // 30 days
    private fun day(d: Int, m: YearMonth = nov) = m.atDay(d).toEpochDay()
    private val end = day(1, nov.plusMonths(2))

    private fun member(id: String, rent: Long = 0, joined: Long? = 0, left: Long? = null) = MessMember(id, id, MemberInfo(rent = rent, joined = joined, left = left))
    private fun cost(paisa: Long, category: String, split: Split, payer: String? = null, d: Int = 5, m: YearMonth = nov) =
        MessTx(TxType.EXPENSE, null, paisa, category, payer, split, day(d, m))
    private fun deposit(id: String, paisa: Long, category: String? = null, d: Int = 3) = MessTx(TxType.PAYMENT_IN, id, paisa, category, null, Split.Equal, day(d))

    /** One meal a day counts 1; [eaten] of 30 days, the rest off. */
    private fun eats(eaten: Map<String, Int>) = eaten.flatMap { (id, n) -> (n + 1..30).map { (id to day(it)) to DayMeals.OFF } }.toMap()
    private val oneMeal = MessRules(plans = listOf(MealPlan(weights = listOf(0, 1000, 0))))

    @Test
    fun `the example of the roadmap`() {
        // Six members, shopping 27,000 for 540 meals: 50 a meal. Rahim ate 70 and paid 5,000 + 2,000 of shopping.
        val rules = MessRules(plans = listOf(MealPlan(weights = listOf(500, 1000, 1000)))) // 75 meals in 30 days
        val ids = listOf("rahim", "b", "c", "d", "e", "f")
        val off = buildMap {
            (1..5).forEach { put("rahim" to day(it), DayMeals(slots = listOf(1000, 0, 1000))) } // 75 − 5 = 70
            // The others have 470 together: 5 × 75 + 95 guest meals.
            put("b" to day(1), DayMeals(guests = listOf(0, 50, 45)))
        }
        val book = MessBook(
            rules, ids.map { member(it, rent = 300_000) },
            listOf(
                cost(2_500_000, "bazar", Split.Meal), cost(200_000, "bazar", Split.Meal, payer = "rahim"),
                cost(1_800_000, "rent", Split.Seat), cost(180_000, "electricity", Split.Equal), cost(120_000, "internet", Split.Equal),
                cost(300_000, "cook", Split.Equal), deposit("rahim", 500_000),
            ),
            off, openingCash = 0, today = end,
        )
        val month = book.months(nov).single()
        assertEquals(540_000L, month.meals)
        assertEquals(5_000L, month.rate)
        val rahim = month.of("rahim")!!
        assertEquals(350_000L, rahim.mealCost)
        assertEquals(mapOf("rent" to 300_000L, "electricity" to 30_000L, "internet" to 20_000L, "cook" to 50_000L), rahim.fixed.associate { it.category to it.paisa })
        assertEquals(750_000L, rahim.cost)
        assertEquals(50_000L, rahim.due)
    }

    @Test
    fun `every paisa is shared and the cash adds up`() {
        val book = MessBook(
            oneMeal, listOf(member("a"), member("b"), member("c")),
            listOf(cost(10_000, "bazar", Split.Meal), cost(10_001, "gas", Split.Equal), cost(777, "bazar", Split.Meal, payer = "b"), deposit("a", 50_000)),
            eats(mapOf("a" to 7, "b" to 11, "c" to 13)), openingCash = 100, today = end,
        )
        val m = book.months(nov).single()
        assertEquals(m.mealPool, m.accounts.sumOf { it.mealCost })
        assertEquals(10_001L, m.accounts.sumOf { it.fixedCost })
        assertEquals(100L + 50_000 - 10_000 - 10_001, m.cash) // b's shopping was not paid from the mess money
        // What members still owe plus the cash is what was spent beyond the deposits: nothing gets lost.
        assertEquals(100L - m.cash, m.accounts.sumOf { it.due })
    }

    @Test
    fun `a member who comes or goes in the middle pays for the days`() {
        val book = MessBook(
            oneMeal, listOf(member("a"), member("b", joined = day(16)), member("c", left = day(15))),
            listOf(cost(60_000, "electricity", Split.Equal), cost(30_000, "ac", Split.Only(listOf("a", "b"))), cost(60_000, "bazar", Split.Meal)),
            emptyMap(), 0, end,
        )
        val m = book.months(nov).single()
        assertEquals(listOf(30_000L, 15_000L, 15_000L), m.accounts.map { it.fixed.first { c -> c.category == "electricity" }.paisa })
        assertEquals(15_000L, m.of("b")!!.fixed.first { it.category == "ac" }.paisa)
        assertNull(m.of("c")!!.fixed.firstOrNull { it.category == "ac" })
        assertEquals(listOf(30_000L, 15_000L, 15_000L), m.accounts.map { it.meals })
        // The month after, c is not there any more.
        val dec = book.months(nov.plusMonths(1)).last()
        assertEquals(0L, dec.of("c")!!.meals)
        assertEquals(m.of("c")!!.due, dec.of("c")!!.due)
    }

    @Test
    fun `what is left over goes into the next month`() {
        val dec = nov.plusMonths(1)
        val book = MessBook(
            oneMeal, listOf(member("a"), MessMember("b", "b", MemberInfo(joined = 0), openingPaisa = 1_000)),
            listOf(cost(6_000, "bazar", Split.Meal), cost(6_200, "bazar", Split.Meal, m = dec), deposit("a", 5_000), deposit("b", 9_000, ADVANCE)),
            emptyMap(), 0, day(31, dec),
        )
        val (n, d) = book.months(dec)
        assertEquals(-2_000L, n.of("a")!!.due)
        assertEquals(4_000L, n.of("b")!!.due) // the security money pays for nothing …
        assertEquals(9_000L, n.of("b")!!.advance)
        assertEquals(8_000L, n.cash) // … but the manager holds it
        assertEquals(1_100L, d.of("a")!!.due)
        assertEquals(-2_000L, d.of("a")!!.brought)
        assertEquals(7_100L, d.of("b")!!.due)
    }

    @Test
    fun `the running month counts meals up to today only`() {
        val book = MessBook(oneMeal, listOf(member("a"), member("b")), listOf(cost(4_000, "bazar", Split.Meal)), mapOf(("a" to day(2)) to DayMeals(listOf(1000, 500, 0), listOf(0, 2, 0))), 0, day(2))
        val m = book.months(nov).single()
        assertEquals(1_000L + 2_500 + 2_000, m.meals)
        assertEquals(listOf(1_000L + 1_000, 2_000L + 500 + 1_000, 1_000L + 1_000), book.platesOn(day(2)).let { listOf(it[2], it[1], it[0] - 0) }.map { if (it == 1000L) 2000L else it })
    }

    @Test
    fun `no meals or no seat rents yet - shared by days`() {
        val book = MessBook(oneMeal, listOf(member("a"), member("b")), listOf(cost(1_001, "bazar", Split.Meal, d = 1), cost(500, "rent", Split.Seat)), eats(mapOf("a" to 0, "b" to 0)), 0, end)
        val m = book.months(nov).single()
        assertEquals(0L, m.rate)
        assertEquals(listOf(501L, 500L), m.accounts.map { it.mealCost })
        assertEquals(listOf(250L, 250L), m.accounts.map { it.fixedCost })
    }

    @Test
    fun `sharing works for taken back costs and large sums`() {
        assertEquals(-100L, MessBook.allocate(-100, listOf(1, 1, 1)).sum())
        assertEquals(1_000_000_000_000L, MessBook.allocate(1_000_000_000_000L, listOf(3_100_000_000L, 3_100_000_001L)).sum())
        assertEquals(listOf(0L, 0L), MessBook.allocate(5, listOf(0, 0)))
    }

    @Test
    fun `month start, closing and cutoff`() {
        val rules = MessRules(monthStart = 5, closed = "2026-10", cutoff = 22)
        assertEquals(YearMonth.of(2026, 10), rules.monthOf(day(4)))
        assertEquals(nov, rules.monthOf(day(5)))
        assertEquals(day(5), rules.days(nov).first)
        assertEquals(day(4, nov.plusMonths(1)), rules.days(nov).last)
        assertTrue(rules.isClosed(YearMonth.of(2026, 9)) && !rules.isClosed(nov))
        assertEquals(Dates.startOfDay(LocalDate.of(2026, 11, 5)), rules.openFrom())
        val noon = Dates.startOfDay(LocalDate.of(2026, 11, 10))
        assertEquals(day(11), rules.firstOpenDay(noon + 21 * 3_600_000))
        assertEquals(day(12), rules.firstOpenDay(noon + 22 * 3_600_000))
    }

    @Test
    fun `a new meal rule leaves the days before alone`() {
        val rules = MessRules().withWeights(listOf(0, 1000, 1000), day(10)).withWeights(listOf(1000, 1000, 1000), day(10))
        assertEquals(listOf(500, 1000, 1000), rules.weightsOn(day(9)))
        assertEquals(listOf(1000, 1000, 1000), rules.weightsOn(day(10)))
        assertEquals(2, rules.plans.size)
        assertEquals(rules, BookConfig.parse(BookConfig(mess = rules).toJson(null)).mess)
    }

    @Test
    fun `member details keep what a newer app wrote`() {
        val raw = """{"room":"2A","rent":5,"left":9,"later":"x"}"""
        val back = MemberInfo.parse(raw).copy(left = null).toJson(raw)
        assertTrue(back.contains("\"later\":\"x\""))
        assertFalse(back.contains("left"))
        assertEquals(MemberInfo(), MemberInfo.parse("broken"))
        listOf(Split.Meal, Split.Equal, Split.Seat, Split.Only(listOf("a-1", "b-2"))).forEach { assertEquals(it, Split.of(it.text)) }
    }
}
