package com.hisabbondhu.app

import android.app.Application
import com.hisabbondhu.app.data.local.AppDatabase
import com.hisabbondhu.app.data.local.TxRow
import com.hisabbondhu.app.data.prefs.SettingsStore
import com.hisabbondhu.app.data.remote.Network
import com.hisabbondhu.app.data.repo.AppLock
import com.hisabbondhu.app.data.repo.AuthRepository
import com.hisabbondhu.app.data.repo.BackupRepository
import com.hisabbondhu.app.data.repo.BookRepository
import com.hisabbondhu.app.data.repo.LedgerRepository
import com.hisabbondhu.app.data.repo.ReferralRepository
import com.hisabbondhu.app.data.repo.SyncEngine
import com.hisabbondhu.app.data.repo.UsageStats
import com.hisabbondhu.app.sync.ConnectivityObserver
import com.hisabbondhu.app.sync.SyncScheduler
import com.hisabbondhu.app.util.ReceiptData
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Simple manual dependency container — fast startup, no reflection, easy to read. */
class AppContainer(app: Application) {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val settings = SettingsStore(app)
    val db: AppDatabase = AppDatabase.build(app)
    val scheduler = SyncScheduler(app)
    val network = Network(settings)
    val connectivity = ConnectivityObserver(app)

    @Volatile
    private var loggedIn = false

    val ledger = LedgerRepository(db, settings) { if (loggedIn) scheduler.requestSync() }
    val book = BookRepository(settings) { if (loggedIn) scheduler.requestSync() }
    val backup = BackupRepository(db, settings) { if (loggedIn) scheduler.requestSync() }
    val appLock = AppLock(settings)
    val usage = UsageStats(settings, { network.api.usage(it) }, appScope, File(app.filesDir, "crash.txt"))
    val syncEngine = SyncEngine(db, settings, network)
    val auth = AuthRepository(db, settings, network, scheduler, syncEngine)
    val referral = ReferralRepository(network, settings)

    /** Reads the Play install referrer once per install (the profile step waits briefly for it). */
    val installReferrerCapture: Job = appScope.launch { runCatching { referral.captureInstallReferrer(app) } }

    /** Everything printed on the receipt of a saved sale. */
    suspend fun receiptData(rows: List<TxRow>): ReceiptData {
        val shop = settings.currentBusiness()
        return ReceiptData(
            rows = rows,
            shopName = shop?.name.orEmpty(),
            shopPhone = shop?.phone.orEmpty(),
            shopAddress = shop?.address.orEmpty(),
            balancePaisa = rows.first().tx.partyId?.let { ledger.partyWithBalance(it)?.receivablePaisa },
        )
    }

    init {
        appScope.launch { settings.auth.collect { loggedIn = it.loggedIn } }
        // A referral code entered while offline is sent once the user is signed in and online.
        appScope.launch {
            settings.auth.first { it.loggedIn }
            delay(5_000)
            runCatching { referral.applyRetryIfAny() }
        }
    }
}
