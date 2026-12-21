package com.hisabbondhu.app

import android.app.Application
import com.hisabbondhu.app.data.local.AppDatabase
import com.hisabbondhu.app.data.local.BookDatabases
import com.hisabbondhu.app.data.local.TxRow
import com.hisabbondhu.app.data.prefs.SettingsStore
import com.hisabbondhu.app.data.remote.Network
import com.hisabbondhu.app.data.repo.AppLock
import com.hisabbondhu.app.data.repo.AuthRepository
import com.hisabbondhu.app.data.repo.BackupRepository
import com.hisabbondhu.app.data.repo.BookRepository
import com.hisabbondhu.app.data.repo.BooksRepository
import com.hisabbondhu.app.data.repo.LedgerRepository
import com.hisabbondhu.app.data.repo.MessRepository
import com.hisabbondhu.app.data.repo.ReferralRepository
import com.hisabbondhu.app.data.repo.SharedRepository
import com.hisabbondhu.app.data.repo.SyncEngine
import com.hisabbondhu.app.data.repo.UsageStats
import com.hisabbondhu.app.domain.TxType
import com.hisabbondhu.app.sync.ConnectivityObserver
import com.hisabbondhu.app.sync.SyncScheduler
import com.hisabbondhu.app.util.ReceiptData
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

/** Simple manual dependency container — fast startup, no reflection, easy to read. */
class AppContainer(app: Application) {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val settings = SettingsStore(app)
    private val databases = BookDatabases(app)
    val scheduler = SyncScheduler(app)
    val network = Network(settings)
    val connectivity = ConnectivityObserver(app)

    @Volatile
    private var loggedIn = false

    /** A new entry asked for from outside (home screen widget); the main screen opens it once it is shown. */
    val entryToOpen = MutableStateFlow<TxType?>(null)

    private val onLocalChange = { if (loggedIn) scheduler.requestSync() }

    /** Database, ledger and backup of one book. Screens keep the ones they started with, so a late save stays in its own book. */
    inner class OpenBook(val file: String) {
        val db: AppDatabase = databases[file]
        val ledger = LedgerRepository(db, settings, file, onLocalChange)
        val backup = BackupRepository(db, settings, file, onLocalChange)
        val mess by lazy { MessRepository(db, settings, file, network.api, syncEngine, onLocalChange) }
    }

    @Volatile
    private var shown: OpenBook? = null

    /** The main screen calls this before it shows a book. */
    @Synchronized
    fun show(file: String): OpenBook = shown?.takeIf { it.file == file } ?: OpenBook(file).also { shown = it }

    /** The book on the screen. */
    fun show(): OpenBook = shown ?: show(runBlocking { settings.openFile() })
    val db: AppDatabase get() = show().db
    val ledger: LedgerRepository get() = show().ledger
    val backup: BackupRepository get() = show().backup
    val mess: MessRepository get() = show().mess

    fun database(file: String): AppDatabase = databases[file]
    fun backupOf(file: String) = BackupRepository(databases[file], settings, file, onLocalChange)

    val book = BookRepository(settings, onLocalChange)
    val appLock = AppLock(settings)
    val usage = UsageStats(settings, { network.api.usage(it) }, appScope, File(app.filesDir, "crash.txt"))
    val syncEngine = SyncEngine(databases, settings, network.api)
    val books = BooksRepository(databases, settings, network.api, syncEngine, onLocalChange)
    val shared = SharedRepository(network.api, settings, syncEngine, File(app.cacheDir, "shared"))
    val auth = AuthRepository(databases, settings, network, scheduler, syncEngine, onWipe = shared::clear)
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
        appScope.launch { runCatching { databases.removeUnused { settings.allBooks().map { it.file }.toSet() } } }
        appScope.launch { settings.auth.collect { loggedIn = it.loggedIn } }
        // A referral code entered while offline is sent once the user is signed in and online.
        appScope.launch {
            settings.auth.first { it.loggedIn }
            delay(5_000)
            runCatching { referral.applyRetryIfAny() }
        }
    }
}
