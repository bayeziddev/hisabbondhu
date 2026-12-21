package com.hisabbondhu.app.data.repo

import com.hisabbondhu.app.data.prefs.SettingsStore
import com.hisabbondhu.app.domain.BookConfig
import com.hisabbondhu.app.domain.BookList

/** Changes the owner's own lists (categories, family members). They live in the book's profile and sync with it. */
class BookRepository(private val settings: SettingsStore, private val onLocalChange: () -> Unit) {

    /** false when the name is empty, already there, or the list is full. */
    suspend fun add(list: BookList, name: String, icon: String = BookConfig.OTHER): Boolean =
        edit { it.add(list, name, icon) }

    suspend fun remove(list: BookList, name: String) { edit { it.remove(list, name) } }

    suspend fun setHidden(list: BookList, key: String, hidden: Boolean) { edit { it.setHidden(list, key, hidden) } }

    private suspend fun edit(change: (BookConfig) -> BookConfig?): Boolean {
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
