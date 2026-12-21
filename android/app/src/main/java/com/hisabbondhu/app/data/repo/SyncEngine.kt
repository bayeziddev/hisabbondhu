package com.hisabbondhu.app.data.repo

import androidx.room.withTransaction
import com.hisabbondhu.app.core.Dates
import com.hisabbondhu.app.core.newId
import com.hisabbondhu.app.data.local.BookDatabases
import com.hisabbondhu.app.data.prefs.BookSlot
import com.hisabbondhu.app.data.prefs.BusinessProfile
import com.hisabbondhu.app.data.prefs.SettingsStore
import com.hisabbondhu.app.data.prefs.SyncCursors
import com.hisabbondhu.app.data.remote.HisabApi
import com.hisabbondhu.app.data.remote.SessionExpiredException
import com.hisabbondhu.app.data.remote.apiErrorCode
import com.hisabbondhu.app.data.remote.dto.BusinessDto
import com.hisabbondhu.app.data.remote.dto.Cursors
import com.hisabbondhu.app.data.remote.dto.PullRequest
import com.hisabbondhu.app.data.remote.dto.PullResponse
import com.hisabbondhu.app.data.remote.dto.PushRequest
import com.hisabbondhu.app.domain.BookKind
import com.hisabbondhu.app.domain.BookRole
import com.hisabbondhu.app.domain.SyncState
import java.io.IOException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import retrofit2.HttpException

sealed interface SyncOutcome {
    data object Success : SyncOutcome
    data object NotLoggedIn : SyncOutcome
    data class Failure(val code: String, val retryable: Boolean) : SyncOutcome
}

/**
 * Two-way sync of every book on the phone: push PENDING rows (idempotent upserts keyed by UUID), then pull everything
 * newer than our per-table cursor. Transactions are append-only so merging never conflicts;
 * parties/products use last-write-wins on `updatedAt`.
 */
class SyncEngine(
    private val databases: BookDatabases,
    private val settings: SettingsStore,
    private val api: HisabApi,
) {
    private val mutex = Mutex()
    @Volatile private var listedAt = 0L

    suspend fun syncOnce(): SyncOutcome {
        return mutex.withLock { syncLocked() }
    }

    /** Runs [block] while no sync is active, so a running sync can never write into data that is being wiped. */
    suspend fun <T> withoutSync(block: suspend () -> T): T = mutex.withLock { block() }

    /** Books made or deleted on another phone. Asked now and then, and when the list of books is opened. */
    suspend fun refreshBooks() {
        mutex.withLock { if (settings.currentAuth().loggedIn && settings.allBooks().isNotEmpty()) refreshLocked() }
    }

    private suspend fun syncLocked(): SyncOutcome {
        val auth = settings.currentAuth()
        if (!auth.loggedIn) return SyncOutcome.NotLoggedIn
        if (settings.allBooks().isEmpty()) return SyncOutcome.NotLoggedIn
        var refused: HttpException? = null
        return try {
            val done = mutableSetOf<String>()
            var listed = Dates.now() - listedAt < LIST_EVERY_MS && !settings.messWaiting()
            while (true) {
                val next = settings.allBooks().firstOrNull { it.file !in done }
                if (next != null) {
                    done += next.file
                    // A book the server refuses must not keep the other books from syncing.
                    try {
                        BookSync(next.file).run()
                    } catch (e: HttpException) {
                        // Deleted, or this account has another place in the mess now.
                        if (e.apiErrorCode() == "business_not_found" || e.apiErrorCode() == "forbidden") listed = false
                        if (settings.allBooks().size == 1) throw e
                        refused = refused ?: e
                    }
                } else if (!listed) {
                    listed = true
                    refreshLocked()
                    // Emptied because this account is no longer the manager: fill it again now.
                    done.removeAll(settings.allBooks().filter { !it.own && it.linked && it.cursors == SyncCursors() }.map { it.file }.toSet())
                } else break
            }
            // Deleted on another phone, and gone here too by now: not an error.
            if (refused?.apiErrorCode() == "business_not_found" && settings.allBooks().all { it.linked }) refused = null
            if (refused?.apiErrorCode() == "forbidden" && settings.allBooks().any { !it.own }) refused = null
            refused?.let { throw it }
            settings.setSyncResult(Dates.now(), null)
            SyncOutcome.Success
        } catch (e: SessionExpiredException) {
            settings.setSyncResult(null, "session_expired")
            SyncOutcome.Failure("session_expired", retryable = false)
        } catch (e: HttpException) {
            val code = e.apiErrorCode() ?: "http_${e.code()}"
            settings.setSyncResult(null, code)
            SyncOutcome.Failure(code, retryable = e.code() >= 500 || e.code() == 429)
        } catch (e: IOException) {
            settings.setSyncResult(null, "network")
            SyncOutcome.Failure("network", retryable = true)
        }
    }

    private suspend fun refreshLocked() {
        val remote = api.businesses().businesses
        listedAt = Dates.now()
        addMissing(remote)
        if (settings.messWaiting() && api.myJoinRequests().requests.isEmpty()) settings.setMessWaiting(false)
        val ids = remote.map { it.id }.toSet()
        // An account without any book: only believed for a mess of somebody else, never to empty the phone.
        if (ids.isEmpty()) return settings.allBooks().filter { it.linked && !it.own }.forEach { forgetLocked(it.file) }
        remote.forEach { dto ->
            val slot = settings.allBooks().firstOrNull { it.profile.id == dto.id && it.linked }
            if (slot != null) setRole(slot.file, dto.role, dto.partyId)
        }
        settings.allBooks().filter { it.linked && it.profile.id !in ids }.forEach {
            forgetLocked(it.file)
        }
    }

    /** Takes a book off this phone (its mess was left). */
    suspend fun forget(file: String) = mutex.withLock { forgetLocked(file) }

    private suspend fun forgetLocked(file: String) {
        val slot = settings.book(file) ?: return
        // There is always a book to show: whoever only had somebody else's mess starts a personal one.
        if (settings.allBooks().size == 1 && !slot.own) {
            val profile = BusinessProfile(
                id = newId(), name = settings.currentAuth().name.orEmpty().ifBlank { slot.profile.name }, ownerName = "", phone = "", address = "",
                type = "other", openingCashPaisa = 0, updatedAt = Dates.now(), kind = BookKind.PERSONAL.key,
            )
            settings.addBook(BookSlot(profile, BookSlot.fileFor(profile.id), Dates.now(), dirty = true), open = true)
        }
        if (settings.removeBook(file)) databases.clear(file)
    }

    /** The manager gave this account another place in the mess. True when the book was emptied and has to be pulled again. */
    private suspend fun setRole(file: String, role: String?, me: String?): Boolean {
        val old = settings.book(file) ?: return false
        if (role == null || (role == old.role && me == old.me)) return false
        if (BookRole.of(role) != BookRole.OWNER && old.own) {
            // No longer the manager: what was not sent yet would be refused for ever. Start again from the shared book.
            databases.clear(file)
            settings.updateBook(file) { it.copy(role = role, me = me, dirty = false, cursors = SyncCursors()) }
            return true
        }
        settings.updateBook(file) { it.copy(role = role, me = me) }
        return false
    }

    /** Books of the account that this phone does not have yet. */
    suspend fun addMissing(remote: List<BusinessDto>) {
        val here = settings.allBooks().map { it.profile.id }.toSet()
        remote.filter { it.id !in here }.forEach {
            settings.addBook(it.toSlot(BookSlot.fileFor(it.id)), open = false)
        }
    }

    private inner class BookSync(private val file: String) {
        private val db = databases[file]
        private val dao = db.dao()

        private suspend fun slot(): BookSlot? = settings.book(file)

        suspend fun run() {
            ensureLinked()
            val role = BookRole.of(slot()?.role)
            if (role == BookRole.OWNER) pushProfileIfDirty()
            val businessId = slot()?.profile?.id ?: return
            if (role != BookRole.MEMBER) push(businessId)
            pull(businessId)
        }

        /** A book made while offline is attached to the account on the first successful sync. */
        private suspend fun ensureLinked() {
            val local = slot() ?: return
            if (local.linked) return
            // The first book goes through `link`, which gives back the account's own book if it already has one.
            // A mess is never merged into another book.
            val dto = local.profile.toDto().copy(ownerParty = local.me)
            val first = settings.allBooks().none { it.linked && it.own } && local.profile.kind != BookKind.MESS.key
            val server = if (first) api.linkBusiness(dto) else api.createBusiness(dto)
            if (server.id != local.profile.id) dao.markAllPending()
            settings.updateBook(file) {
                if (server.id == it.profile.id) it.copy(linked = true)
                else it.copy(profile = server.toProfile(), linked = true, dirty = false)
            }
        }

        private suspend fun pushProfileIfDirty() {
            val local = slot() ?: return
            if (!local.dirty) return
            val res = api.updateBusiness(local.profile.id, local.profile.toDto())
            settings.updateBook(file) {
                when {
                    it.profile.updatedAt != local.profile.updatedAt -> it // changed again meanwhile: sent next time
                    res.updatedAt > it.profile.updatedAt -> it.copy(profile = res.toProfile(), dirty = false)
                    else -> it.copy(dirty = false)
                }
            }
        }

        private suspend fun push(businessId: String) {
            val deviceId = settings.deviceId()
            dao.requeueRejected() // refused before; a newer app or server may accept them now
            repeat(MAX_PUSH_ROUNDS) {
                val parties = dao.pendingParties(PUSH_BATCH)
                val products = dao.pendingProducts(PUSH_BATCH)
                val txs = dao.pendingTx(PUSH_BATCH)
                val meals = dao.pendingMeals(PUSH_BATCH)
                if (parties.isEmpty() && products.isEmpty() && txs.isEmpty() && meals.isEmpty()) return

                val res = api.push(
                    businessId = businessId,
                    idempotencyKey = newId(),
                    body = PushRequest(
                        deviceId = deviceId,
                        parties = parties.map { it.toDto() },
                        products = products.map { it.toDto() },
                        transactions = txs.map { it.toDto() },
                        meals = meals.map { it.toDto() },
                    ),
                )
                val rejected = res.rejected.groupBy({ it.entity }, { it.id }).mapValues { it.value.toSet() }
                db.withTransaction {
                    parties.forEach {
                        val state = if (it.id in rejected["parties"].orEmpty()) SyncState.REJECTED else SyncState.SYNCED
                        dao.setPartyState(it.id, it.updatedAt, state)
                    }
                    products.forEach {
                        val state = if (it.id in rejected["products"].orEmpty()) SyncState.REJECTED else SyncState.SYNCED
                        dao.setProductState(it.id, it.updatedAt, state)
                    }
                    meals.forEach {
                        val state = if ("${it.partyId}:${it.day}" in rejected["meals"].orEmpty()) SyncState.REJECTED else SyncState.SYNCED
                        dao.setMealState(it.partyId, it.day, it.updatedAt, state)
                    }
                    val rejectedTx = rejected["transactions"].orEmpty()
                    val (bad, good) = txs.map { it.id }.partition { it in rejectedTx }
                    if (good.isNotEmpty()) dao.setTxState(good, SyncState.SYNCED)
                    if (bad.isNotEmpty()) dao.setTxState(bad, SyncState.REJECTED)
                }
                if (listOf(parties, products, txs, meals).all { it.size < PUSH_BATCH }) return
            }
        }

        private suspend fun pull(businessId: String) {
            var cursors = slot()?.cursors ?: return
            repeat(MAX_PULL_ROUNDS) {
                val res = api.pull(
                    businessId,
                    PullRequest(Cursors(cursors.parties, cursors.products, cursors.transactions, cursors.meals), PULL_LIMIT),
                )
                apply(res)
                cursors = SyncCursors(res.cursors.parties, res.cursors.products, res.cursors.transactions, res.cursors.meals)
                settings.updateBook(file) { it.copy(cursors = cursors) }
                if (!res.hasMore) {
                    // The second time the role is the same, so this ends.
                    if (setRole(file, res.role, res.partyId)) pull(businessId)
                    return
                }
            }
        }

        private suspend fun apply(res: PullResponse) {
            res.business?.let { remote ->
                settings.updateBook(file) {
                    if (remote.updatedAt > it.profile.updatedAt && !it.dirty) it.copy(profile = remote.toProfile()) else it
                }
            }
            db.withTransaction {
                if (res.parties.isNotEmpty()) {
                    val local = dao.partiesByIds(res.parties.map { it.id }).associateBy { it.id }
                    val incoming = res.parties.mapNotNull { dto ->
                        val l = local[dto.id]
                        val newer = l == null || dto.updatedAt > l.updatedAt ||
                            (dto.updatedAt == l.updatedAt && l.syncState != SyncState.PENDING)
                        if (newer) dto.toEntityOrNull() else null
                    }
                    if (incoming.isNotEmpty()) dao.upsertParties(incoming)
                }
                if (res.products.isNotEmpty()) {
                    val local = dao.productsByIds(res.products.map { it.id }).associateBy { it.id }
                    val incoming = res.products.filter { dto ->
                        val l = local[dto.id]
                        l == null || dto.updatedAt > l.updatedAt ||
                            (dto.updatedAt == l.updatedAt && l.syncState != SyncState.PENDING)
                    }.map { it.toEntity() }
                    if (incoming.isNotEmpty()) dao.upsertProducts(incoming)
                }
                if (res.transactions.isNotEmpty()) {
                    dao.insertTxIgnore(res.transactions.mapNotNull { it.toEntityOrNull() })
                }
                if (res.meals.isNotEmpty()) {
                    val local = dao.allMeals().associateBy { it.partyId to it.day }
                    dao.upsertMeals(
                        res.meals.filter { dto ->
                            val l = local[dto.partyId to dto.day]
                            l == null || dto.updatedAt > l.updatedAt || (dto.updatedAt == l.updatedAt && l.syncState != SyncState.PENDING)
                        }.map { it.toEntity() },
                    )
                }
            }
        }

    }

    companion object {
        private const val LIST_EVERY_MS = 6 * 60 * 60 * 1000L
        private const val PUSH_BATCH = 200
        private const val PULL_LIMIT = 500
        private const val MAX_PUSH_ROUNDS = 50
        private const val MAX_PULL_ROUNDS = 200
    }
}
