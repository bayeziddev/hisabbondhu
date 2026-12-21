package com.hisabbondhu.app.data.repo

import com.hisabbondhu.app.core.Dates
import com.hisabbondhu.app.data.local.BookDatabases
import com.hisabbondhu.app.data.prefs.BookSlot
import com.hisabbondhu.app.data.prefs.BusinessProfile
import com.hisabbondhu.app.data.prefs.SettingsStore
import com.hisabbondhu.app.data.remote.HisabApi
import com.hisabbondhu.app.data.remote.apiErrorCode
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import retrofit2.HttpException

/** The books of this account: a shop, a personal book … Adding and opening work offline. */
class BooksRepository(
    private val databases: BookDatabases,
    private val settings: SettingsStore,
    private val api: HisabApi,
    private val syncEngine: SyncEngine,
    private val onLocalChange: () -> Unit,
) {
    val all = settings.books

    // The screen that asks for it goes away with the old book, so these must not be cancelled halfway.
    suspend fun open(file: String) = withContext(NonCancellable) { settings.switchTo(file) }

    /** Makes a book and opens it. */
    suspend fun add(profile: BusinessProfile) = withContext(NonCancellable) {
        settings.addBook(BookSlot(profile, BookSlot.fileFor(profile.id), Dates.now()), open = true)
        onLocalChange()
    }

    /** Deletes a book here and on the server. Needs the internet unless the server never had it. */
    suspend fun delete(file: String) = withContext(NonCancellable) {
        syncEngine.withoutSync {
            val slot = settings.book(file) ?: return@withoutSync
            if (slot.linked) {
                try {
                    api.deleteBusiness(slot.profile.id)
                } catch (e: HttpException) {
                    if (e.apiErrorCode() != "business_not_found") throw e
                }
            }
            if (settings.removeBook(file)) databases.clear(file)
        }
    }

    companion object {
        /** Same as MAX_BOOKS on the server. */
        const val MAX = 10
    }
}
