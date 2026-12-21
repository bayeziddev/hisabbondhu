package com.hisabbondhu.app

import com.hisabbondhu.app.domain.BillItem
import com.hisabbondhu.app.domain.BookConfig
import com.hisabbondhu.app.domain.BookItem
import com.hisabbondhu.app.domain.CostShare
import com.hisabbondhu.app.domain.MealPlan
import com.hisabbondhu.app.domain.MemberAccount
import com.hisabbondhu.app.domain.MemberInfo
import com.hisabbondhu.app.domain.MessBoard
import com.hisabbondhu.app.domain.MessMember
import com.hisabbondhu.app.domain.MessRules
import com.hisabbondhu.app.domain.toPayWithRent
import java.time.LocalDate
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Notices, shopping list, turns and the rent reminder of a mess. */
class MessBoardTest {
    private val today = 20_000L
    private fun member(id: String, left: Long? = null, rent: Long = 0) = MessMember(id, id, MemberInfo(joined = 0, left = left, rent = rent), 0)

    @Test fun turnsGoRoundAndKeepWhatWasSet() {
        val people = listOf(member("a"), member("b", left = today + 3), member("c"))
        val board = MessBoard().setTurn(today + 1, "c", today).fillTurns(people, today)
        // c was set by hand; b goes after four days and gets no turn any more.
        assertEquals("acabcacacacaca", (today until today + 14).joinToString("") { board.turnOn(it)!! })
        assertEquals(board, board.fillTurns(people, today))
        // A week later the line goes on after the last one, and the days that are over are gone.
        val later = board.setTurn(today + 20, null, today + 7)
        assertEquals(today + 7, later.turns.first().day)
        assertNull(later.setTurn(today + 8, null, today + 7).turnOn(today + 8))
        assertEquals(emptyList<Any>(), MessBoard().fillTurns(emptyList(), today).turns)
    }

    @Test fun listTakesSeveralThingsAtOnce() {
        val board = MessBoard().addItems("চাল ৫ কেজি, ডিম\n তেল ,")!!
        assertEquals(listOf("চাল ৫ কেজি", "ডিম", "তেল"), board.toBuy.map { it.text })
        val bought = board.setDone(board.list[1].id, true)
        assertEquals(2, bought.toBuy.size)
        assertEquals(2, bought.clearDone().list.size)
        assertNull(board.addItems(" , \n"))
        assertNull(board.addItems(List(MessBoard.MAX_ITEMS) { "x" }.joinToString()))
        assertNull(board.addNotice("  ", 1))
    }

    @Test fun aFullBoardStillFitsOnTheServer() {
        var board = MessBoard(rentDay = 5).addItems(List(MessBoard.MAX_ITEMS) { "ক".repeat(60) }.joinToString())!!
        repeat(MessBoard.MAX_NOTICES + 3) { board = board.addNotice("খ".repeat(400), 1_800_000_000_000 + it)!! }
        assertEquals(MessBoard.MAX_NOTICES, board.notices.size)
        board = board.fillTurns(List(50) { member(UUID.randomUUID().toString()) }, today)
        val config = BookConfig(
            expense = List(BookConfig.MAX_ITEMS) { BookItem("গ".repeat(BookConfig.MAX_NAME), "electricity") },
            bills = List(BillItem.MAX) { BillItem(UUID.randomUUID().toString(), "ঘ".repeat(30), 1_000_000, "electricity", 28, "2026-12", split = "equal") },
            mess = MessRules(plans = List(MessRules.MAX_PLANS) { MealPlan(today + it, listOf(500, 1000, 1000)) }, closed = "2026-11"),
            board = board,
        )
        val size = config.toJson(null).length
        assertTrue("$size", size <= 20_000)
    }

    @Test fun remindsOfRentTheDayBeforeAndOnTheDay() {
        val board = MessBoard(rentDay = 1)
        assertTrue(board.remindRentOn(LocalDate.of(2026, 11, 30)))
        assertTrue(board.remindRentOn(LocalDate.of(2026, 12, 1)))
        assertEquals(false, board.remindRentOn(LocalDate.of(2026, 12, 2)))
        assertEquals(false, MessBoard().remindRentOn(LocalDate.of(2026, 12, 1)))
    }

    @Test fun rentCountsBeforeTheManagerWritesItButNotTwice() {
        fun account(fixed: List<CostShare>, deposit: Long) = MemberAccount(member("a", rent = 3000), 0, 0, 0, fixed, deposit, 0, 0)
        assertEquals(3000, account(emptyList(), 0).toPayWithRent(today))
        assertEquals(3000, account(listOf(CostShare("rent", 3000)), 0).toPayWithRent(today))
        assertEquals(0, account(emptyList(), 3500).toPayWithRent(today))
    }
}
