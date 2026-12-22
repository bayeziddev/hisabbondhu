package com.hisabbondhu.app.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.hisabbondhu.app.core.Dates
import com.hisabbondhu.app.core.newId
import com.hisabbondhu.app.data.remote.AppJson
import com.hisabbondhu.app.data.remote.TokenStore
import com.hisabbondhu.app.domain.BookKind
import com.hisabbondhu.app.domain.BookRole
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "hisab_settings")

@Serializable
data class BusinessProfile(
    val id: String,
    val name: String,
    val ownerName: String,
    val phone: String,
    val address: String,
    val type: String,
    val openingCashPaisa: Long,
    val updatedAt: Long,
    /** [BookKind.key]: shop, personal or mess. */
    val kind: String = BookKind.SHOP.key,
    /** [com.hisabbondhu.app.domain.BookConfig] as JSON; null = nothing changed yet. */
    val config: String? = null,
)

data class AuthState(
    val userId: String? = null,
    val email: String? = null,
    val name: String? = null,
    val phone: String? = null,
    val marketingOptIn: Boolean = false,
    val accessToken: String? = null,
    val refreshToken: String? = null,
) {
    val loggedIn: Boolean get() = !refreshToken.isNullOrBlank()
    /** Every account must have a name and a mobile number. */
    val profileComplete: Boolean get() = !name.isNullOrBlank() && !phone.isNullOrBlank()
}

data class SyncInfo(
    val lastSyncAt: Long? = null,
    val lastError: String? = null,
)

/** App lock of this phone. [pin] is a salted hash (null = lock off). */
data class LockSettings(val pin: String? = null, val biometric: Boolean = false, val fails: Int = 0, val waitUntil: Long = 0) {
    val on: Boolean get() = pin != null
}

@Serializable
data class SyncCursors(val parties: Long = 0, val products: Long = 0, val transactions: Long = 0, val meals: Long = 0)

/** One book on this phone. Its entries are in a database file of their own, so two books can never mix. */
@Serializable
data class BookSlot(
    val profile: BusinessProfile,
    /** Name of the database file. It never changes, not even when the server gives the book another id. */
    val file: String = MAIN_FILE,
    val addedAt: Long = 0,
    /** The server knows this book. */
    val linked: Boolean = false,
    /** The profile was changed here and not sent yet. */
    val dirty: Boolean = false,
    val cursors: SyncCursors = SyncCursors(),
    /** [com.hisabbondhu.app.domain.BookRole.key]. Own books: owner; a mess somebody else manages: viewer or cashier. */
    val role: String = BookRole.OWNER.key,
    /** Mess: the member (party) this account is. */
    val me: String? = null,
) {
    val own: Boolean get() = role == BookRole.OWNER.key

    companion object {
        /** The first book, and the only one before version 1.2. */
        const val MAIN_FILE = "hisabbondhu.db"
        fun fileFor(bookId: String) = "hisabbondhu-$bookId.db"
    }
}

class SettingsStore(private val context: Context) : TokenStore {
    private object K {
        val onboardingDone = booleanPreferencesKey("onboarding_done")
        val languageChosen = booleanPreferencesKey("language_chosen")
        val deviceId = stringPreferencesKey("device_id")

        val bizId = stringPreferencesKey("biz_id")
        val bizName = stringPreferencesKey("biz_name")
        val bizOwner = stringPreferencesKey("biz_owner")
        val bizPhone = stringPreferencesKey("biz_phone")
        val bizAddress = stringPreferencesKey("biz_address")
        val bizType = stringPreferencesKey("biz_type")
        val bizOpeningCash = longPreferencesKey("biz_opening_cash")
        val bizKind = stringPreferencesKey("biz_kind")
        val bizConfig = stringPreferencesKey("biz_config")
        val bizUpdatedAt = longPreferencesKey("biz_updated_at")
        val bizDirty = booleanPreferencesKey("biz_dirty")
        val bizLinked = booleanPreferencesKey("biz_linked")
        val bizFile = stringPreferencesKey("biz_file")
        val bizAddedAt = longPreferencesKey("biz_added_at")
        val bizRole = stringPreferencesKey("biz_role")
        val bizMe = stringPreferencesKey("biz_me")

        /** The books that are not open, as JSON. The open one is in the biz_ and cursor_ keys. */
        val otherBooks = stringPreferencesKey("other_books")

        val userId = stringPreferencesKey("auth_user_id")
        val userEmail = stringPreferencesKey("auth_email")
        val userName = stringPreferencesKey("auth_name")
        val userPhone = stringPreferencesKey("auth_phone")
        val userOptIn = booleanPreferencesKey("auth_marketing")
        val dataOwner = stringPreferencesKey("data_owner_user_id")
        val accessToken = stringPreferencesKey("auth_access")
        val refreshToken = stringPreferencesKey("auth_refresh")

        val lastSyncAt = longPreferencesKey("sync_last_at")
        val lastSyncError = stringPreferencesKey("sync_last_error")
        val cursorParties = longPreferencesKey("cursor_parties")
        val cursorProducts = longPreferencesKey("cursor_products")
        val cursorTx = longPreferencesKey("cursor_tx")
        val cursorMeals = longPreferencesKey("cursor_meals")

        val lockPin = stringPreferencesKey("lock_pin")
        val lockBiometric = booleanPreferencesKey("lock_biometric")
        val lockFails = intPreferencesKey("lock_fails")
        val lockWaitUntil = longPreferencesKey("lock_wait_until")

        val usageEnabled = booleanPreferencesKey("usage_enabled")
        val usageCounts = stringPreferencesKey("usage_counts")
        val usageActiveDay = stringPreferencesKey("usage_active_day")
        val usageSentDay = stringPreferencesKey("usage_sent_day")

        val remindersEnabled = booleanPreferencesKey("reminders_enabled")
        val reviewAskedAt = longPreferencesKey("review_asked_at")
        val messageSignature = stringPreferencesKey("message_signature")
        val referralFromInstall = stringPreferencesKey("referral_from_install")
        val referralRetry = stringPreferencesKey("referral_retry")
        val messFromInstall = stringPreferencesKey("mess_from_install")
        val khataFromInstall = stringPreferencesKey("khata_from_install")
        val messWaiting = booleanPreferencesKey("mess_waiting")
        val noticesSeen = longPreferencesKey("notices_seen")
        val installReferrerChecked = booleanPreferencesKey("install_referrer_checked")
    }

    private val data = context.dataStore.data

    val onboardingDone: Flow<Boolean> = data.map { it[K.onboardingDone] ?: false }.distinctUntilChanged()
    val languageChosen: Flow<Boolean> = data.map { it[K.languageChosen] ?: false }.distinctUntilChanged()

    val business: Flow<BusinessProfile?> = data.map(::readBusiness).distinctUntilChanged()

    private fun readBusiness(p: Preferences): BusinessProfile? {
        val id = p[K.bizId] ?: return null
        return BusinessProfile(
            id = id,
            name = p[K.bizName].orEmpty(),
            ownerName = p[K.bizOwner].orEmpty(),
            phone = p[K.bizPhone].orEmpty(),
            address = p[K.bizAddress].orEmpty(),
            type = p[K.bizType] ?: "general_store",
            openingCashPaisa = p[K.bizOpeningCash] ?: 0L,
            updatedAt = p[K.bizUpdatedAt] ?: 0L,
            kind = p[K.bizKind] ?: BookKind.SHOP.key,
            config = p[K.bizConfig],
        )
    }

    /** Every book on this phone, the oldest first. */
    val books: Flow<List<BookSlot>> = data.map(::readBooks).distinctUntilChanged()

    /** The open book; null before the first one is made. */
    val openBook: Flow<BookSlot?> = data.map(::readOpen).distinctUntilChanged()

    suspend fun allBooks(): List<BookSlot> = books.first()

    suspend fun book(file: String): BookSlot? = allBooks().firstOrNull { it.file == file }

    suspend fun openFile(): String = data.first()[K.bizFile] ?: BookSlot.MAIN_FILE

    private fun readOpen(p: Preferences): BookSlot? = readBusiness(p)?.let {
        BookSlot(
            profile = it,
            file = p[K.bizFile] ?: BookSlot.MAIN_FILE,
            addedAt = p[K.bizAddedAt] ?: 0,
            linked = p[K.bizLinked] ?: false,
            dirty = p[K.bizDirty] ?: false,
            cursors = SyncCursors(p[K.cursorParties] ?: 0, p[K.cursorProducts] ?: 0, p[K.cursorTx] ?: 0, p[K.cursorMeals] ?: 0),
            role = p[K.bizRole] ?: BookRole.OWNER.key,
            me = p[K.bizMe],
        )
    }

    private fun readOthers(p: Preferences): List<BookSlot> =
        p[K.otherBooks]?.let { runCatching { AppJson.decodeFromString<List<BookSlot>>(it) }.getOrNull() }.orEmpty()

    private fun readBooks(p: Preferences): List<BookSlot> = (listOfNotNull(readOpen(p)) + readOthers(p)).sortedBy { it.addedAt }

    private fun MutablePreferences.writeOpen(slot: BookSlot) {
        writeBusiness(slot.profile, slot.dirty)
        this[K.bizFile] = slot.file
        this[K.bizAddedAt] = slot.addedAt
        this[K.bizLinked] = slot.linked
        this[K.cursorParties] = slot.cursors.parties
        this[K.cursorProducts] = slot.cursors.products
        this[K.cursorTx] = slot.cursors.transactions
        this[K.cursorMeals] = slot.cursors.meals
        this[K.bizRole] = slot.role
        if (slot.me == null) remove(K.bizMe) else this[K.bizMe] = slot.me
    }

    private fun MutablePreferences.writeOthers(slots: List<BookSlot>) {
        if (slots.isEmpty()) remove(K.otherBooks) else this[K.otherBooks] = AppJson.encodeToString(slots)
    }

    /** Changes one book, open or not, in one step. */
    suspend fun updateBook(file: String, change: (BookSlot) -> BookSlot) {
        context.dataStore.edit { p ->
            val open = readOpen(p)
            if (open?.file == file) p.writeOpen(change(open))
            else p.writeOthers(readOthers(p).map { if (it.file == file) change(it) else it })
        }
    }

    suspend fun switchTo(file: String) {
        context.dataStore.edit { p ->
            val others = readOthers(p)
            val next = others.firstOrNull { it.file == file } ?: return@edit
            p.writeOthers(others - next + listOfNotNull(readOpen(p)))
            p.writeOpen(next)
        }
    }

    /** A book that is already here (same id) is left alone. */
    suspend fun addBook(slot: BookSlot, open: Boolean) {
        context.dataStore.edit { p ->
            val books = readBooks(p)
            if (books.any { it.profile.id == slot.profile.id || it.file == slot.file }) return@edit
            val new = slot.copy(addedAt = maxOf(slot.addedAt, (books.maxOfOrNull { it.addedAt } ?: 0) + 1))
            val old = readOpen(p)
            if (open || old == null) {
                p.writeOthers(readOthers(p) + listOfNotNull(old))
                p.writeOpen(new)
            } else {
                p.writeOthers(readOthers(p) + new)
            }
        }
    }

    /** Takes a book off this phone; if it was open, the oldest other one opens. The last one stays (false). */
    suspend fun removeBook(file: String): Boolean {
        var removed = false
        context.dataStore.edit { p ->
            val books = readBooks(p)
            if (books.size < 2 || books.none { it.file == file }) return@edit
            val left = books.filter { it.file != file }
            val open = left.firstOrNull { it.file == readOpen(p)?.file } ?: left.first()
            p.writeOthers(left - open)
            p.writeOpen(open)
            removed = true
        }
        return removed
    }

    val auth: Flow<AuthState> = data.map { p ->
        AuthState(
            userId = p[K.userId],
            email = p[K.userEmail],
            name = p[K.userName],
            phone = p[K.userPhone],
            marketingOptIn = p[K.userOptIn] ?: false,
            accessToken = p[K.accessToken],
            refreshToken = p[K.refreshToken],
        )
    }.distinctUntilChanged()

    val syncInfo: Flow<SyncInfo> = data.map { SyncInfo(it[K.lastSyncAt], it[K.lastSyncError]) }.distinctUntilChanged()

    val remindersEnabled: Flow<Boolean> = data.map { it[K.remindersEnabled] ?: true }.distinctUntilChanged()

    /** Sending anonymous usage totals and crash reports (see UsageStats). */
    val usageEnabled: Flow<Boolean> = data.map { it[K.usageEnabled] ?: true }.distinctUntilChanged()

    suspend fun setUsageEnabled(on: Boolean) = context.dataStore.edit { it[K.usageEnabled] = on }

    suspend fun usage(): Map<String, Int> = readUsage(data.first())

    suspend fun addUsage(counts: Map<String, Int>) = context.dataStore.edit { it.changeUsage(counts, 1) }

    suspend fun usageSentDay(): String? = data.first()[K.usageSentDay]

    /** Takes away what was sent; something counted meanwhile stays for the next time. */
    suspend fun usageSent(counts: Map<String, Int>, day: String) = context.dataStore.edit {
        it.changeUsage(counts, -1)
        it[K.usageSentDay] = day
    }

    suspend fun clearUsage() = context.dataStore.edit { it.remove(K.usageCounts) }

    /** true the first time it is asked on [day]. */
    suspend fun markActiveDay(day: String): Boolean {
        var first = false
        context.dataStore.edit {
            first = it[K.usageActiveDay] != day
            it[K.usageActiveDay] = day
        }
        return first
    }

    private fun readUsage(p: Preferences): Map<String, Int> =
        p[K.usageCounts]?.let { runCatching { AppJson.decodeFromString<Map<String, Int>>(it) }.getOrNull() }.orEmpty()

    private fun MutablePreferences.changeUsage(counts: Map<String, Int>, sign: Int) {
        val all = readUsage(this).toMutableMap()
        counts.forEach { (name, n) -> all[name] = (all[name] ?: 0) + n * sign }
        this[K.usageCounts] = AppJson.encodeToString(all.filterValues { it > 0 })
    }

    val lock: Flow<LockSettings> = data.map {
        LockSettings(it[K.lockPin], it[K.lockBiometric] ?: false, it[K.lockFails] ?: 0, it[K.lockWaitUntil] ?: 0L)
    }.distinctUntilChanged()

    suspend fun setLockPin(hash: String) = context.dataStore.edit {
        it[K.lockPin] = hash
        it.remove(K.lockFails); it.remove(K.lockWaitUntil)
    }

    suspend fun setLockBiometric(on: Boolean) = context.dataStore.edit { it[K.lockBiometric] = on }

    suspend fun setLockTries(fails: Int, waitUntil: Long) = context.dataStore.edit {
        it[K.lockFails] = fails
        it[K.lockWaitUntil] = waitUntil
    }

    suspend fun clearLock() = context.dataStore.edit { it.removeLock() }

    /** Forgotten PIN: the lock and the session go in one step, so the app is never open without either. Data stays. */
    suspend fun clearLockAndSession() = context.dataStore.edit {
        it.removeLock()
        it.remove(K.accessToken); it.remove(K.refreshToken)
        it.remove(K.lastSyncError)
    }

    private fun MutablePreferences.removeLock() {
        remove(K.lockPin); remove(K.lockBiometric); remove(K.lockFails); remove(K.lockWaitUntil)
    }

    suspend fun setLanguageChosen() = context.dataStore.edit { it[K.languageChosen] = true }

    suspend fun setOnboardingDone() = context.dataStore.edit { it[K.onboardingDone] = true }

    suspend fun setRemindersEnabled(enabled: Boolean) = context.dataStore.edit { it[K.remindersEnabled] = enabled }

    /** When the Play review prompt was last requested (0 = never). */
    suspend fun reviewAskedAt(): Long = data.first()[K.reviewAskedAt] ?: 0L

    suspend fun setReviewAskedAt(at: Long) = context.dataStore.edit { it[K.reviewAskedAt] = at }

    suspend fun deviceId(): String {
        data.first()[K.deviceId]?.let { return it }
        val id = newId()
        context.dataStore.edit { if (it[K.deviceId] == null) it[K.deviceId] = id }
        return data.first()[K.deviceId] ?: id
    }

    suspend fun currentBusiness(): BusinessProfile? = business.first()

    suspend fun saveBusiness(profile: BusinessProfile, dirty: Boolean) {
        context.dataStore.edit { it.writeBusiness(profile, dirty) }
    }

    /** Changes the profile in one step (two quick changes cannot overwrite each other). [change] returns null to keep it. */
    suspend fun updateBusiness(change: (BusinessProfile) -> BusinessProfile?) {
        context.dataStore.edit { p ->
            val old = readBusiness(p) ?: return@edit
            val new = change(old) ?: return@edit
            p.writeBusiness(new.copy(updatedAt = maxOf(Dates.now(), old.updatedAt + 1)), dirty = true)
        }
    }

    private fun MutablePreferences.writeBusiness(profile: BusinessProfile, dirty: Boolean) {
        this[K.bizId] = profile.id
        this[K.bizName] = profile.name
        this[K.bizOwner] = profile.ownerName
        this[K.bizPhone] = profile.phone
        this[K.bizAddress] = profile.address
        this[K.bizType] = profile.type
        this[K.bizOpeningCash] = profile.openingCashPaisa
        this[K.bizKind] = profile.kind
        if (profile.config == null) remove(K.bizConfig) else this[K.bizConfig] = profile.config
        this[K.bizUpdatedAt] = profile.updatedAt
        this[K.bizDirty] = dirty
    }

    suspend fun currentAuth(): AuthState = auth.first()

    suspend fun saveAuth(
        userId: String, email: String, name: String?, phone: String?, optIn: Boolean,
        access: String, refresh: String,
    ) {
        context.dataStore.edit {
            it[K.userId] = userId
            it[K.userEmail] = email
            if (name.isNullOrBlank()) it.remove(K.userName) else it[K.userName] = name
            if (phone.isNullOrBlank()) it.remove(K.userPhone) else it[K.userPhone] = phone
            it[K.userOptIn] = optIn
            it[K.accessToken] = access
            it[K.refreshToken] = refresh
            it[K.dataOwner] = userId
        }
    }

    suspend fun saveProfile(name: String?, phone: String?, optIn: Boolean) {
        context.dataStore.edit {
            if (name.isNullOrBlank()) it.remove(K.userName) else it[K.userName] = name
            if (phone.isNullOrBlank()) it.remove(K.userPhone) else it[K.userPhone] = phone
            it[K.userOptIn] = optIn
        }
    }

    /** The account that owns the data currently on this phone (survives session expiry). */
    suspend fun dataOwner(): String? = data.first()[K.dataOwner]

    suspend fun setBusinessLinked(linked: Boolean) = context.dataStore.edit { it[K.bizLinked] = linked }

    override suspend fun tokens(): Pair<String?, String>? = currentAuth().let { a -> a.refreshToken?.let { a.accessToken to it } }

    /** false when the user signed out (or into another account) while the refresh was on its way. */
    override suspend fun replaceTokens(oldRefresh: String, access: String, refresh: String): Boolean {
        var replaced = false
        context.dataStore.edit {
            replaced = it[K.refreshToken] == oldRefresh
            if (replaced) {
                it[K.accessToken] = access
                it[K.refreshToken] = refresh
            }
        }
        return replaced
    }

    /** Session ended (expired or revoked). Local data stays; logging in again with the same account resumes it. */
    override suspend fun endSession(oldRefresh: String) {
        context.dataStore.edit {
            if (it[K.refreshToken] != oldRefresh) return@edit
            it.remove(K.accessToken); it.remove(K.refreshToken)
            it.remove(K.lastSyncError)
        }
    }

    suspend fun setSyncResult(at: Long?, error: String?) {
        context.dataStore.edit {
            if (at != null) it[K.lastSyncAt] = at
            if (error == null) it.remove(K.lastSyncError) else it[K.lastSyncError] = error
        }
    }

    /** Code from the Play Store link this app was installed with (pre-fills the profile step). */
    suspend fun referralFromInstall(): String? = data.first()[K.referralFromInstall]

    suspend fun setReferralFromInstall(code: String) = context.dataStore.edit { it[K.referralFromInstall] = code }

    /** Mess code from an invitation link; forgotten once it is used or put away. */
    val messFromInstall: Flow<String?> = data.map { it[K.messFromInstall] }.distinctUntilChanged()

    suspend fun setMessFromInstall(code: String?) = context.dataStore.edit {
        if (code == null) it.remove(K.messFromInstall) else it[K.messFromInstall] = code
    }

    /** Code for a connected ledger from an invitation link; forgotten once it is offered. */
    val khataFromInstall: Flow<String?> = data.map { it[K.khataFromInstall] }.distinctUntilChanged()

    suspend fun setKhataFromInstall(code: String?) = context.dataStore.edit {
        if (code == null) it.remove(K.khataFromInstall) else it[K.khataFromInstall] = code
    }

    /** Asked to join a mess and not let in yet: every sync looks whether the mess is there now. */
    /** Time of the newest mess notice this phone has told about. */
    suspend fun noticesSeen(): Long = data.first()[K.noticesSeen] ?: 0

    suspend fun setNoticesSeen(at: Long) = context.dataStore.edit { it[K.noticesSeen] = at }

    suspend fun messWaiting(): Boolean = data.first()[K.messWaiting] ?: false

    suspend fun setMessWaiting(waiting: Boolean) = context.dataStore.edit { it[K.messWaiting] = waiting }

    /** A code the user entered while offline; applied once the phone is online. */
    suspend fun referralRetry(): String? = data.first()[K.referralRetry]

    suspend fun setReferralRetry(code: String?) = context.dataStore.edit {
        if (code == null) it.remove(K.referralRetry) else it[K.referralRetry] = code
    }

    suspend fun installReferrerChecked(): Boolean = data.first()[K.installReferrerChecked] ?: false

    suspend fun setInstallReferrerChecked() = context.dataStore.edit { it[K.installReferrerChecked] = true }

    /**
     * Wipes everything (logout / delete). Keeps the chosen language so the user isn't asked again,
     * and the fact that the install referrer was already read (it is only meaningful once per install).
     */
    suspend fun clearAll(keepLanguage: Boolean = true) {
        context.dataStore.edit { prefs ->
            val lang = prefs[K.languageChosen]
            val referrerRead = prefs[K.installReferrerChecked]
            val reviewAsked = prefs[K.reviewAskedAt]
            val usageOn = prefs[K.usageEnabled]
            prefs.clear()
            if (keepLanguage && lang != null) prefs[K.languageChosen] = lang
            if (referrerRead != null) prefs[K.installReferrerChecked] = referrerRead
            if (usageOn != null) prefs[K.usageEnabled] = usageOn
            if (reviewAsked != null) prefs[K.reviewAskedAt] = reviewAsked
        }
    }
}
