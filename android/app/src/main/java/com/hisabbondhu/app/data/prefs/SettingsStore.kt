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
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "hisab_settings")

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

data class SyncCursors(val parties: Long = 0, val products: Long = 0, val transactions: Long = 0)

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

    suspend fun isBusinessDirty(): Boolean = data.first()[K.bizDirty] ?: false

    suspend fun clearBusinessDirty(updatedAt: Long) {
        context.dataStore.edit { if ((it[K.bizUpdatedAt] ?: 0L) == updatedAt) it[K.bizDirty] = false }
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

    suspend fun isBusinessLinked(): Boolean = data.first()[K.bizLinked] ?: false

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

    suspend fun cursors(): SyncCursors {
        val p = data.first()
        return SyncCursors(p[K.cursorParties] ?: 0, p[K.cursorProducts] ?: 0, p[K.cursorTx] ?: 0)
    }

    suspend fun saveCursors(c: SyncCursors) {
        context.dataStore.edit {
            it[K.cursorParties] = c.parties
            it[K.cursorProducts] = c.products
            it[K.cursorTx] = c.transactions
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
