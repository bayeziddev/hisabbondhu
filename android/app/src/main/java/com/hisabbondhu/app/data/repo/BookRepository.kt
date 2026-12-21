package com.hisabbondhu.app.data.repo

import com.hisabbondhu.app.data.prefs.SettingsStore
import com.hisabbondhu.app.domain.BillItem
import com.hisabbondhu.app.domain.BookConfig
import com.hisabbondhu.app.domain.BookList
import com.hisabbondhu.app.domain.MessBoard
import com.hisabbondhu.app.domain.MessRules
import kotlinx.coroutines.flow.first

/** Changes the owner's own lists (categories, family members), budgets and monthly bills. They live in the book's profile and sync with it. */
class BookRepository(private val settings: SettingsStore, private val onLocalChange: () -> Unit) {

    /** false when the name is empty, already there, or the list is full. */
    suspend fun add(list: BookList, name: String, icon: String = BookConfig.OTHER): Boolean =
        edit { it.add(list, name, icon) }

    suspend fun remove(list: BookList, name: String) { edit { it.remove(list, name) } }

    suspend fun setHidden(list: BookList, key: String, hidden: Boolean) { edit { it.setHidden(list, key, hidden) } }

    suspend fun setMess(change: (MessRules) -> MessRules) { edit { it.copy(mess = change(it.mess)) } }

    /** false when [change] had nothing to write or there is no room. */
    suspend fun setBoard(change: (MessBoard) -> MessBoard?): Boolean = edit { config -> change(config.board)?.let { config.copy(board = it) } }

    suspend fun setBudget(key: String?, paisa: Long) { edit { it.setBudget(key, paisa) } }

    /** false when it has no name or there are too many. */
    suspend fun saveBill(bill: BillItem): Boolean = edit { it.saveBill(bill) }

    suspend fun removeBill(id: String) { edit { it.removeBill(id) } }

    /** Written as an expense, or skipped: the reminder moves to the month after. */
    suspend fun billDone(id: String) { edit { it.billDone(id) } }

    private suspend fun edit(change: (BookConfig) -> BookConfig?): Boolean {
        if (settings.openBook.first()?.own != true) return false // only the manager changes the rules of a mess
        var done = false
        settings.updateBusiness { biz ->
            val next = change(BookConfig.parse(biz.config))
            done = next != null
            next?.let { biz.copy(config = it.toJson(biz.config)) }
        }
        if (done) onLocalChange()
        return done
    }
}
