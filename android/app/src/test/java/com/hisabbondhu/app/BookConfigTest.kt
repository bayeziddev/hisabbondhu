package com.hisabbondhu.app

import com.hisabbondhu.app.data.local.SpendTotal
import com.hisabbondhu.app.core.Limits
import com.hisabbondhu.app.domain.BillItem
import com.hisabbondhu.app.domain.BookConfig
import com.hisabbondhu.app.domain.BookKind
import com.hisabbondhu.app.domain.BookList
import com.hisabbondhu.app.domain.BudgetUse
import com.hisabbondhu.app.ui.screens.reports.byCategory
import com.hisabbondhu.app.ui.screens.reports.byMember
import com.hisabbondhu.app.ui.screens.reports.percentOf
import java.time.LocalDate
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BookConfigTest {
    @Test fun ownNamesComeBeforeOtherAndHiddenOnesGo() {
        val config = BookConfig().add(BookList.EXPENSE, " tuition ", "school")!!.setHidden(BookList.EXPENSE, "fun", true)
        val choices = config.choices(BookKind.PERSONAL, BookList.EXPENSE)
        assertEquals(listOf("Tuition", "other"), choices.takeLast(2))
        assertFalse("fun" in choices)
        assertTrue("fun" in config.setHidden(BookList.EXPENSE, "fun", false).choices(BookKind.PERSONAL, BookList.EXPENSE))
        assertFalse("Tuition" in config.remove(BookList.EXPENSE, "Tuition").choices(BookKind.PERSONAL, BookList.EXPENSE))
        assertFalse("Tuition" in config.choices(BookKind.PERSONAL, BookList.INCOME))
    }

    @Test fun badNamesAreRefused() {
        val config = BookConfig().add(BookList.MEMBER, "করিম", "other")!!
        assertNull(config.add(BookList.MEMBER, "করিম ", "other"))
        assertNull(config.add(BookList.MEMBER, "  ", "other"))
        var full: BookConfig = BookConfig()
        repeat(BookConfig.MAX_ITEMS) { full = full.add(BookList.EXPENSE, "Name $it", "other")!! }
        assertNull(full.add(BookList.EXPENSE, "One more", "other"))
        // The server takes at most 20,000 characters, with everything filled to the top.
        BookList.entries.forEach { list -> repeat(BookConfig.MAX_ITEMS) { i -> full = full.add(list, "ক".repeat(BookConfig.MAX_NAME - 2) + i, "clothes") ?: full } }
        full = full.setBudget(null, Limits.MAX_PAISA)
        full.choices(BookKind.PERSONAL, BookList.EXPENSE).forEach { full = full.setBudget(it, Limits.MAX_PAISA) }
        repeat(BillItem.MAX) { full = full.saveBill(BillItem(UUID.randomUUID().toString(), "খ".repeat(BookConfig.MAX_NAME), Limits.MAX_PAISA, "ক".repeat(28), 31, "2026-12"))!! }
        assertNull(full.saveBill(BillItem("one-more", "Rent")))
        assertTrue("${full.toJson(null).length}", full.toJson(null).length <= 20_000)
    }

    @Test fun settingsOfANewerAppAreKeptAndBrokenOnesIgnored() {
        val json = BookConfig().add(BookList.EXPENSE, "Pet", "pet")!!.toJson("""{"later":{"bazar":500000}}""")
        assertTrue(json, "\"bazar\":500000" in json)
        assertNotNull(BookConfig.parse(json).own(BookList.EXPENSE).single { it.name == "Pet" && it.icon == "pet" })
        assertEquals(BookConfig(), BookConfig.parse("not json"))
        assertEquals(BookConfig(), BookConfig.parse(null))
    }

    @Test fun budgetsWarnAt80And100Percent() {
        var config = BookConfig().add(BookList.EXPENSE, "Pet", "pet")!!
            .setBudget("bazar", 100_000).setBudget("fun", 50_000).setBudget("Pet", 10).setBudget("other", 1_000).setBudget(null, 1_000_000)
        val spent = mapOf("bazar" to 79_999L, "fun" to 60_000L, "gift" to 5L, null to 400L, "other" to 400L)
        val use = config.budgetUse(spent)
        assertEquals(listOf(null, "fun", "other", "bazar", "Pet"), use.map { it.key })
        assertEquals(listOf(14, 120, 80, 79, 0), use.map { it.percent })
        assertEquals(
            listOf(BudgetUse.Level.OK, BudgetUse.Level.OVER, BudgetUse.Level.NEAR, BudgetUse.Level.OK, BudgetUse.Level.OK),
            use.map { it.level },
        )
        assertEquals(BudgetUse.Level.OVER, BudgetUse("fun", 50_000, 50_000).level)
        assertEquals(0, BudgetUse("fun", -5, 100).percent) // a reversal of last month's entry
        config = config.remove(BookList.EXPENSE, "Pet").setBudget("fun", 0).setBudget(null, 0)
        assertEquals(setOf("bazar", "other"), config.budget.keys)
        assertEquals(config, BookConfig.parse(config.toJson("""{"budget":{"fun":1},"budgetTotal":7}""")))
    }

    @Test fun billsComeBackEveryMonth() {
        val today = LocalDate.of(2027, 1, 30)
        assertEquals("2027-01", BillItem.firstMonth(31, today))
        assertEquals("2027-01", BillItem.firstMonth(30, today))
        assertEquals("2027-02", BillItem.firstMonth(5, today))
        assertEquals("2027-02", BillItem.firstMonth(30, LocalDate.of(2027, 2, 28))) // February has no 30th

        val rent = BillItem("a", "Rent", day = 31, next = "2027-01")
        assertEquals(1, rent.daysLeft(today))
        assertEquals(LocalDate.of(2027, 2, 28), rent.done().dueDate)
        assertEquals(LocalDate.of(2027, 3, 31), rent.done().done().dueDate)
        // Not paid: still late in the next month, but no notification for ever.
        assertEquals(-4, rent.daysLeft(LocalDate.of(2027, 2, 4)))
        assertEquals(listOf(false, true, true, true, false), listOf(29, 30, 31, 34, 35).map { rent.remindOn(LocalDate.of(2027, 1, 1).plusDays(it - 1L)) })

        val config = BookConfig().saveBill(rent)!!.saveBill(BillItem("b", "Wifi", next = "2027-01"))!!
        assertNull(config.saveBill(BillItem("c", "  ")))
        assertEquals("2027-02", config.billDone("a").bills.first { it.id == "a" }.next)
        assertEquals(listOf("House rent", "Wifi"), config.saveBill(rent.copy(name = " House rent "))!!.bills.map { it.name })
        assertEquals(listOf("b"), config.removeBill("a").bills.map { it.id })
    }

    @Test fun reportGroups() {
        val rows = listOf(SpendTotal("bazar", "self", 300), SpendTotal("bazar", null, 200), SpendTotal("fun", "son", 900), SpendTotal("gift", "son", 0))
        assertEquals(listOf("fun" to 900L, "bazar" to 500L), rows.byCategory().map { it.key to it.amount })
        assertEquals(listOf("son" to 900L, "self" to 300L, null to 200L), rows.byMember().map { it.key to it.amount })
        assertEquals(listOf(33, 0, 0, 100), listOf(percentOf(1, 3), percentOf(5, 0), percentOf(-5, 100), percentOf(200, 100)))
    }
}
