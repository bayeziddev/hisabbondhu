package com.hisabbondhu.app.domain

import com.hisabbondhu.app.core.newId
import java.time.LocalDate
import kotlinx.serialization.Serializable

/** Who does the shopping on a day (counted since 1970). */
@Serializable
data class BazarTurn(val day: Long, val member: String)

@Serializable
data class ShoppingItem(val id: String, val text: String, val done: Boolean = false)

@Serializable
data class MessNotice(val id: String, val text: String, val at: Long)

/**
 * What the manager tells the mess besides the accounts: notices, the shopping list, whose turn it is to shop, and until when rent is paid.
 * Part of the book's own settings, so everyone gets it with the next sync. The limits keep those settings below what the server takes.
 */
@Serializable
data class MessBoard(
    val notices: List<MessNotice> = emptyList(),
    val list: List<ShoppingItem> = emptyList(),
    val turns: List<BazarTurn> = emptyList(),
    /** Day of the month rent is due, 0 = no reminder. */
    val rentDay: Int = 0,
) {
    /** null when it is empty. The oldest go when there are too many. */
    fun addNotice(text: String, now: Long): MessBoard? {
        val clean = text.trim().take(MAX_NOTICE)
        if (clean.isEmpty()) return null
        return copy(notices = (listOf(MessNotice(newId().take(8), clean, now)) + notices).take(MAX_NOTICES))
    }

    fun removeNotice(id: String) = copy(notices = notices.filter { it.id != id })

    /** Several things may be written at once, one per line or with commas. null when there is nothing to add or no room. */
    fun addItems(text: String): MessBoard? {
        val new = text.split('\n', ',', '،').map { it.trim().take(MAX_ITEM) }.filter { it.isNotEmpty() }
        if (new.isEmpty() || list.size + new.size > MAX_ITEMS) return null
        return copy(list = list + new.map { ShoppingItem(newId().take(8), it) })
    }

    fun setDone(id: String, done: Boolean) = copy(list = list.map { if (it.id == id) it.copy(done = done) else it })

    fun removeItem(id: String) = copy(list = list.filter { it.id != id })

    fun clearDone() = copy(list = list.filter { !it.done })

    val toBuy: List<ShoppingItem> get() = list.filter { !it.done }

    fun turnOn(day: Long): String? = turns.firstOrNull { it.day == day }?.member

    /** [member] null takes the turn away. Days that are over are dropped. */
    fun setTurn(day: Long, member: String?, today: Long): MessBoard =
        copy(turns = (turns.filter { it.day >= today && it.day != day } + listOfNotNull(member?.let { BazarTurn(day, it) })).sortedBy { it.day })

    /** Gives every free day of the coming [TURN_DAYS] to the next in line, going on after whoever has the last turn before it. */
    fun fillTurns(members: List<MessMember>, today: Long): MessBoard {
        var board = this
        val order = members.map { it.id }
        if (order.isEmpty()) return this
        var last = turns.filter { it.day < today }.maxByOrNull { it.day }?.member
        for (day in today until today + TURN_DAYS) {
            val now = board.turnOn(day)
            if (now != null) { last = now; continue }
            val start = order.indexOf(last) + 1
            val next = order.indices.map { members[(start + it) % order.size] }.firstOrNull { it.presentOn(day) } ?: continue
            board = board.setTurn(day, next.id, today)
            last = next.id
        }
        return board
    }

    /** The day before rent is due, and the day itself. */
    fun remindRentOn(today: LocalDate): Boolean {
        if (rentDay !in 1..28) return false
        return today.dayOfMonth == rentDay || today.plusDays(1).dayOfMonth == rentDay
    }

    companion object {
        const val MAX_NOTICES = 10
        const val MAX_NOTICE = 200
        const val MAX_ITEMS = 40
        const val MAX_ITEM = 40
        const val TURN_DAYS = 14
    }
}

/**
 * What this member still has to pay, with this month's rent even when the manager has not written it yet.
 * Nothing when the deposits already cover it.
 */
fun MemberAccount.toPayWithRent(today: Long): Long {
    val written = fixed.any { it.category == "rent" }
    val rent = if (written || !member.presentOn(today)) 0 else member.info.rent
    return (due + rent).coerceAtLeast(0)
}
