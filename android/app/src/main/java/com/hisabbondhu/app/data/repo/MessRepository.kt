package com.hisabbondhu.app.data.repo

import com.hisabbondhu.app.core.Dates
import com.hisabbondhu.app.core.newId
import com.hisabbondhu.app.data.local.AppDatabase
import com.hisabbondhu.app.data.local.MealEntity
import com.hisabbondhu.app.data.local.PartyEntity
import com.hisabbondhu.app.data.local.TxEntity
import com.hisabbondhu.app.data.prefs.AuthState
import com.hisabbondhu.app.data.prefs.BookSlot
import com.hisabbondhu.app.data.prefs.SettingsStore
import com.hisabbondhu.app.data.remote.HisabApi
import com.hisabbondhu.app.data.remote.dto.ApproveRequest
import com.hisabbondhu.app.data.remote.dto.MessCodeRequest
import com.hisabbondhu.app.data.remote.dto.MessState
import com.hisabbondhu.app.data.remote.dto.MyDayDto
import com.hisabbondhu.app.data.remote.dto.MyMealsRequest
import com.hisabbondhu.app.data.remote.dto.PhonePrivateRequest
import com.hisabbondhu.app.data.remote.dto.ProposalDto
import com.hisabbondhu.app.data.remote.dto.ReportRequest
import com.hisabbondhu.app.data.remote.dto.RoleRequest
import com.hisabbondhu.app.domain.BookConfig
import com.hisabbondhu.app.domain.BookRole
import com.hisabbondhu.app.domain.DayMeals
import com.hisabbondhu.app.domain.MemberInfo
import com.hisabbondhu.app.domain.MessBoard
import com.hisabbondhu.app.domain.MessBook
import com.hisabbondhu.app.domain.MessMember
import com.hisabbondhu.app.domain.MessMonth
import com.hisabbondhu.app.domain.MessRules
import com.hisabbondhu.app.domain.MessTx
import com.hisabbondhu.app.domain.PartyType
import com.hisabbondhu.app.domain.Split
import com.hisabbondhu.app.domain.SyncState
import java.io.IOException
import java.time.YearMonth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/** Everything the mess screens show, worked out on the phone from the synced book. */
data class MessView(
    val name: String,
    val role: BookRole,
    /** The member this account is. */
    val me: String?,
    val rules: MessRules,
    val board: MessBoard,
    val people: List<PartyEntity>,
    val members: List<MessMember>,
    val book: MessBook,
    /** Oldest first; the last one is the running month. */
    val months: List<MessMonth>,
    /** Days since 1970. */
    val today: Long,
) {
    val current: MessMonth get() = months.last()
    val manager: Boolean get() = role == BookRole.OWNER
    val canWrite: Boolean get() = role != BookRole.MEMBER

    fun month(month: YearMonth): MessMonth? = months.firstOrNull { it.month == month }
    fun person(id: String?): PartyEntity? = people.firstOrNull { it.id == id }

    /** In the mess today, or still to come. */
    val active: List<MessMember> get() = members.filter { (it.info.left ?: Long.MAX_VALUE) >= today }

    /** Whether this account may change [member]'s meals of [day]; a member only their own, before the cutoff. */
    fun canChangeMeals(member: MessMember, day: Long, now: Long = Dates.now()): Boolean = when {
        !member.presentOn(day) || rules.isClosed(rules.monthOf(day)) -> false
        manager -> true
        else -> member.id == me && day >= rules.firstOpenDay(now)
    }
}

fun TxEntity.toMessTx() = MessTx(
    type = type, partyId = partyId, paisa = totalPaisa, category = category, payer = member,
    split = if (split == null) Split.default(category) else Split.of(split),
    day = Dates.localDate(occurredAt).toEpochDay(),
)

fun PartyEntity.toMember() = MessMember(id, name, MemberInfo.parse(extra), openingBalancePaisa)

/** A mess: reading works offline; what the manager writes too. A member's own changes go straight to the server. */
class MessRepository(
    private val db: AppDatabase,
    private val settings: SettingsStore,
    private val file: String,
    private val api: HisabApi,
    private val syncEngine: SyncEngine,
    private val onLocalChange: () -> Unit,
) {
    private val dao = db.dao()

    private val slot: Flow<BookSlot> = settings.books.map { books -> books.firstOrNull { it.file == file } }.filterNotNull()

    val view: Flow<MessView> = combine(
        slot, dao.observeMembers(), dao.observeAllTx(), dao.observeMeals(), Dates.today(),
    ) { slot, people, txs, meals, start -> build(slot, people, txs, meals, Dates.localDate(start).toEpochDay()) }.flowOn(Dispatchers.Default)

    private val _state = MutableStateFlow<MessState?>(null)

    /** Code, requests, proposals and roles; null until the server has been asked. */
    val state: StateFlow<MessState?> = _state

    private suspend fun book(): BookSlot = checkNotNull(settings.book(file))
    private suspend fun id(): String = book().profile.id

    suspend fun refresh() {
        if (!book().linked) syncEngine.syncOnce()
        _state.value = api.mess(id())
    }

    // ---- Written offline by the manager ----

    /** The same for each of [days]. The manager's changes are saved here and sent later; a member's need the internet. */
    suspend fun setMeals(party: String, days: List<Long>, meals: DayMeals) {
        val book = book()
        val rules = BookConfig.parse(book.profile.config).mess
        if (days.any { rules.isClosed(rules.monthOf(it)) }) throw LedgerValidationException(LedgerValidationException.Reason.MONTH_CLOSED)
        val device = settings.deviceId()
        if (!book.own) {
            api.setMyMeals(book.profile.id, MyMealsRequest(device, days.map { MyDayDto(it, meals.slotsText(), meals.guestsText()) }))
        }
        val old = dao.allMeals().filter { it.partyId == party }.associateBy { it.day }
        dao.upsertMeals(
            days.map { day ->
                MealEntity(
                    partyId = party, day = day, slots = meals.slotsText(), guests = meals.guestsText(), author = book.me,
                    updatedAt = maxOf(Dates.now(), (old[day]?.updatedAt ?: 0) + 1), deviceId = device,
                    syncState = if (book.own) SyncState.PENDING else SyncState.SYNCED,
                )
            },
        )
        onLocalChange()
    }

    // ---- Needs the internet ----

    private suspend fun change(block: suspend (id: String) -> Unit) {
        block(id())
        syncEngine.syncOnce()
        runCatching { refresh() }
    }

    suspend fun setCodeOpen(open: Boolean) = change { api.messCode(it, MessCodeRequest(open)) }
    suspend fun approve(request: String, party: String?) = change { api.approveJoin(request, ApproveRequest(party)) }
    suspend fun refuse(request: String) = change { api.removeJoinRequest(request) }
    suspend fun setRole(party: String, role: BookRole) {
        // Once somebody else is the manager this phone may not send any more, so everything written here goes first.
        if (role == BookRole.OWNER) {
            syncEngine.syncOnce()
            if (dao.pendingCounts().total > 0 || book().dirty) throw IOException("not everything has been sent")
        }
        change { api.setMessRole(it, party, RoleRequest(role.key)) }
    }
    suspend fun removeMember(party: String) = change { api.removeMessMember(it, party) }
    suspend fun setPhonePrivate(private: Boolean) = change { api.messPhonePrivate(it, PhonePrivateRequest(private)) }
    suspend fun propose(proposal: ProposalDto) = change { api.propose(it, proposal) }
    suspend fun approveProposal(proposal: ProposalDto) {
        if (proposal.occurredAt < BookConfig.parse(book().profile.config).mess.openFrom()) {
            throw LedgerValidationException(LedgerValidationException.Reason.MONTH_CLOSED)
        }
        change { api.approveProposal(it, proposal.id) }
    }
    suspend fun removeProposal(proposal: String) = change { api.removeProposal(it, proposal) }
    suspend fun report(message: String) { api.reportMess(id(), ReportRequest(message)) }

    /** The member goes; the mess disappears from this phone. */
    suspend fun leave() = withContext(NonCancellable) {
        val book = book()
        api.removeMessMember(book.profile.id, checkNotNull(book.me))
        syncEngine.forget(file)
    }

    companion object {
        /** The accounts of a book as they are now, for reminders. */
        suspend fun load(db: AppDatabase, slot: BookSlot): MessView {
            val dao = db.dao()
            return build(slot, dao.observeMembers().first(), dao.allTx(), dao.allMeals(), Dates.localDate(Dates.now()).toEpochDay())
        }

        /** The manager is a member too. Written before the first sync, which tells the server who it is. */
        suspend fun addManager(db: AppDatabase, settings: SettingsStore, file: String, auth: AuthState) {
            val now = Dates.now()
            val me = PartyEntity(
                id = newId(), type = PartyType.CUSTOMER, name = auth.name?.ifBlank { null } ?: "—", phone = auth.phone, address = null, note = null,
                openingBalancePaisa = 0, reminderAt = null, createdAt = now, updatedAt = now, deviceId = settings.deviceId(),
                extra = MemberInfo(joined = Dates.localDate(now).toEpochDay()).toJson(null),
            )
            db.dao().upsertParty(me)
            settings.updateBook(file) { it.copy(me = me.id) }
        }

        fun build(slot: BookSlot, people: List<PartyEntity>, txs: List<TxEntity>, meals: List<MealEntity>, today: Long): MessView {
            val config = BookConfig.parse(slot.profile.config)
            val rules = config.mess
            val members = people.map { it.toMember() }
            val book = MessBook(
                rules, members, txs.map { it.toMessTx() },
                meals.associate { (it.partyId to it.day) to DayMeals.of(it.slots, it.guests) },
                slot.profile.openingCashPaisa, today,
            )
            return MessView(
                slot.profile.name, BookRole.of(slot.role), slot.me, rules, config.board, people, members, book, book.months(rules.monthOf(today)), today,
            )
        }
    }
}
