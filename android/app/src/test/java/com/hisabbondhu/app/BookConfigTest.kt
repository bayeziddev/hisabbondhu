package com.hisabbondhu.app

import com.hisabbondhu.app.data.local.SpendTotal
import com.hisabbondhu.app.domain.BookConfig
import com.hisabbondhu.app.domain.BookKind
import com.hisabbondhu.app.domain.BookList
import com.hisabbondhu.app.ui.screens.reports.byCategory
import com.hisabbondhu.app.ui.screens.reports.byMember
import com.hisabbondhu.app.ui.screens.reports.percentOf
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
        // The server takes at most 8000 characters.
        BookList.entries.forEach { list -> repeat(BookConfig.MAX_ITEMS) { i -> full = full.add(list, "ক".repeat(BookConfig.MAX_NAME - 2) + i, "clothes") ?: full } }
        assertTrue(full.toJson(null).length <= 8_000)
    }

    @Test fun settingsOfANewerAppAreKeptAndBrokenOnesIgnored() {
        val json = BookConfig().add(BookList.EXPENSE, "Pet", "pet")!!.toJson("""{"budget":{"bazar":500000}}""")
        assertTrue(json, "\"bazar\":500000" in json)
        assertNotNull(BookConfig.parse(json).own(BookList.EXPENSE).single { it.name == "Pet" && it.icon == "pet" })
        assertEquals(BookConfig(), BookConfig.parse("not json"))
        assertEquals(BookConfig(), BookConfig.parse(null))
    }

    @Test fun reportGroups() {
        val rows = listOf(SpendTotal("bazar", "self", 300), SpendTotal("bazar", null, 200), SpendTotal("fun", "son", 900), SpendTotal("gift", "son", 0))
        assertEquals(listOf("fun" to 900L, "bazar" to 500L), rows.byCategory().map { it.key to it.amount })
        assertEquals(listOf("son" to 900L, "self" to 300L, null to 200L), rows.byMember().map { it.key to it.amount })
        assertEquals(listOf(33, 0, 0, 100), listOf(percentOf(1, 3), percentOf(5, 0), percentOf(-5, 100), percentOf(200, 100)))
    }
}
