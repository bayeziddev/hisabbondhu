package com.hisabbondhu.app.data.repo

import com.hisabbondhu.app.core.Dates
import com.hisabbondhu.app.data.local.BookDatabases
import com.hisabbondhu.app.data.prefs.BookSlot
import com.hisabbondhu.app.data.prefs.BusinessProfile
import com.hisabbondhu.app.data.prefs.SettingsStore
import com.hisabbondhu.app.data.remote.HisabApi
import com.hisabbondhu.app.data.remote.apiErrorCode
import com.hisabbondhu.app.data.remote.dto.CodeRequest
import com.hisabbondhu.app.data.remote.dto.JoinRequestDto
import com.hisabbondhu.app.domain.BookKind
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
        val file = BookSlot.fileFor(profile.id)
        // A mess gets its manager as the first member before anything can sync it.
        settings.addBook(BookSlot(profile, file, Dates.now()), open = false)
        if (profile.kind == BookKind.MESS.key) MessRepository.addManager(databases[file], settings, file, settings.currentAuth())
        settings.switchTo(file)
        onLocalChange()
    }

    /** Asks the manager of a mess to be let in; gives the name of the mess. */
    suspend fun join(code: String): String {
        val name = api.joinMess(CodeRequest(code)).name
        settings.setMessWaiting(true)
        settings.setMessFromInstall(null)
        return name
    }

    /** Messes whose manager has not answered yet. */
    suspend fun joinRequests(): List<JoinRequestDto> = api.myJoinRequests().requests

    suspend fun cancelJoin(id: String) { api.removeJoinRequest(id) }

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
