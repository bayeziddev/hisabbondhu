package com.hisabbondhu.app.data.repo

import android.os.Build
import com.hisabbondhu.app.core.Dates
import com.hisabbondhu.app.core.newId
import com.hisabbondhu.app.data.local.BookDatabases
import com.hisabbondhu.app.data.prefs.BookSlot
import com.hisabbondhu.app.data.prefs.BusinessProfile
import com.hisabbondhu.app.data.prefs.SettingsStore
import com.hisabbondhu.app.data.prefs.SyncCursors
import com.hisabbondhu.app.data.remote.Network
import com.hisabbondhu.app.data.remote.dto.OtpRequest
import com.hisabbondhu.app.data.remote.dto.OtpRequestResponse
import com.hisabbondhu.app.data.remote.dto.ProfileRequest
import com.hisabbondhu.app.data.remote.dto.RefreshRequest
import com.hisabbondhu.app.data.remote.dto.VerifyOtpRequest
import com.hisabbondhu.app.domain.BookKind
import com.hisabbondhu.app.sync.SyncScheduler

/**
 * Every shop has its own account (email + one-time code). After the first login the app keeps
 * working fully offline; the session refreshes itself whenever the phone is online.
 */
class AuthRepository(
    private val databases: BookDatabases,
    private val settings: SettingsStore,
    private val network: Network,
    private val scheduler: SyncScheduler,
    private val syncEngine: SyncEngine,
    private val onWipe: () -> Unit = {},
) {
    suspend fun requestOtp(email: String): OtpRequestResponse =
        network.api.requestOtp(OtpRequest(email.trim().lowercase()))

    /** Verifies the emailed code. Restores the account's business (and its data) if it already exists. */
    suspend fun verifyOtp(email: String, code: String) {
        val res = network.api.verifyOtp(
            VerifyOtpRequest(
                email = email.trim().lowercase(),
                code = code,
                deviceId = settings.deviceId(),
                deviceName = "${Build.MANUFACTURER} ${Build.MODEL}".trim().take(60),
            ),
        )
        // A different account on this phone must never see or merge the previous shop's data.
        val owner = settings.dataOwner()
        if (owner != null && owner != res.user.id) wipeLocal()

        settings.saveAuth(
            userId = res.user.id, email = res.user.email, name = res.user.name, phone = res.user.phone,
            optIn = res.user.marketingOptIn, access = res.accessToken, refresh = res.refreshToken,
        )
        network.onTokensChanged(res.accessToken)

        val remote = runCatching { network.api.businesses().businesses }.getOrNull().orEmpty()
        syncEngine.withoutSync {
            val books = settings.allBooks()
            val old = books.firstOrNull()
            // Unlinked offline entries made before this login are merged into the account's first book, never into a mess.
            val first = if (old == null) remote.firstOrNull() else remote.firstOrNull { it.kind != BookKind.MESS.key && old.profile.kind != BookKind.MESS.key }
            if (first != null && books.none { it.linked }) {
                if (old == null) {
                    settings.addBook(first.toSlot(BookSlot.MAIN_FILE), open = true)
                } else {
                    if (old.profile.id != first.id) databases[old.file].dao().markAllPending()
                    settings.updateBook(old.file) { it.copy(profile = first.toProfile(), linked = true, dirty = false) }
                }
                settings.setOnboardingDone()
            }
            syncEngine.addMissing(remote)
            if (settings.allBooks().isNotEmpty()) settings.setOnboardingDone() // somebody else's mess is a book too
            settings.allBooks().forEach { book -> settings.updateBook(book.file) { it.copy(cursors = SyncCursors()) } }
        }
        scheduler.schedulePeriodic() // a logout cancelled it
        scheduler.requestSync(delaySeconds = 0)
    }

    /** Name + Bangladeshi mobile number are required for every account (used for support and leads). */
    suspend fun updateProfile(name: String, phone: String, marketingOptIn: Boolean) {
        val res = network.api.updateProfile(ProfileRequest(name.trim(), phone, marketingOptIn))
        settings.saveProfile(res.user.name, res.user.phone, res.user.marketingOptIn)
    }

    /** Creates the first book on the phone; the sync that follows gives it to the account (later if offline). */
    suspend fun createBusiness(profile: BusinessProfile) {
        settings.saveBusiness(profile, dirty = true)
        if (profile.kind == BookKind.MESS.key) {
            val file = settings.openFile()
            MessRepository.addManager(databases[file], settings, file, settings.currentAuth())
        }
        settings.setOnboardingDone()
        scheduler.requestSync(delaySeconds = 0)
    }

    fun newBusiness(name: String, owner: String, phone: String, address: String, type: String, openingCash: Long) =
        BusinessProfile(newId(), name, owner, phone, address, type, openingCash, Dates.now())

    suspend fun pendingCount(): Int = settings.allBooks().sumOf { databases[it.file].dao().pendingCounts().total }

    /** Forgotten app-lock PIN: the email code is needed again. The entries stay on the phone, as when a session ends. */
    suspend fun signInAgain() {
        val refresh = settings.currentAuth().refreshToken
        settings.clearLockAndSession()
        if (refresh != null) runCatching { network.api.logout(RefreshRequest(refresh)) }
    }

    /** Logs out and removes this account's books from the phone (the cloud copy stays safe). */
    suspend fun logout() {
        val refresh = settings.currentAuth().refreshToken
        if (refresh != null) runCatching { network.api.logout(RefreshRequest(refresh)) }
        wipeLocal()
    }

    /** Permanently deletes the account, all cloud data and everything on this phone. */
    suspend fun deleteAccountAndData() {
        if (settings.currentAuth().loggedIn) network.api.deleteAccount()
        wipeLocal()
    }

    private suspend fun wipeLocal() {
        scheduler.cancelAll()
        // Waits for a sync that is still running, so it cannot write the old shop's data back after the wipe.
        syncEngine.withoutSync {
            (settings.allBooks().map { it.file } + BookSlot.MAIN_FILE).distinct().forEach { databases.clear(it) }
            settings.clearAll(keepLanguage = true)
            network.onTokensChanged(null)
            onWipe()
        }
    }
}
