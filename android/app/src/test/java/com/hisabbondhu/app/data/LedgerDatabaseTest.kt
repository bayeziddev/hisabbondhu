package com.hisabbondhu.app.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.hisabbondhu.app.HisabApp
import com.hisabbondhu.app.TestHisabApp
import com.hisabbondhu.app.data.local.AppDatabase
import com.hisabbondhu.app.data.repo.LedgerRepository
import com.hisabbondhu.app.data.repo.LedgerValidationException
import com.hisabbondhu.app.data.repo.TxDraft
import com.hisabbondhu.app.domain.PartyType
import com.hisabbondhu.app.domain.SyncState
import com.hisabbondhu.app.domain.TxType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** The real Room database: products sold together, cancelling, and the upgrade from version 1. */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestHisabApp::class, sdk = [34])
class LedgerDatabaseTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var db: AppDatabase
    private lateinit var ledger: LedgerRepository

    @Before fun open() {
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        ledger = LedgerRepository(db, (context as HisabApp).container.settings) {}
    }

    @After fun close() = db.close()

    private suspend fun product(name: String, stock: Long) =
        ledger.saveProduct(null, name, null, null, null, "kg", 5_000, 6_000, stock, 0)

    private fun sale(party: String?, product: String, qty: Long, total: Long, paid: Long) =
        TxDraft(TxType.SALE, party, product, qty, 6_000, 0, total, paid)

    private suspend fun stock(id: String) = ledger.product(id).first()!!.stockMilli

    @Test fun memoUpdatesStockCashAndDueAndCancelsAsOne() = runBlocking {
        val rice = product("Rice", 10_000)
        val sugar = product("Sugar", 5_000)
        val karim = ledger.saveParty(null, PartyType.CUSTOMER, "Karim", null, null, null, 0)
        val rows = ledger.addMemo(listOf(sale(karim, rice, 2_000, 12_000, 12_000), sale(karim, sugar, 1_000, 6_000, 3_000)))

        assertEquals(1, rows.map { it.memoId }.distinct().size)
        assertEquals(8_000L, stock(rice))
        assertEquals(4_000L, stock(sugar))
        assertEquals(3_000L, ledger.partyWithBalance(karim)!!.receivablePaisa)
        val summary = ledger.summary(0, Long.MAX_VALUE).first()
        assertEquals(18_000L, summary.sales)
        assertEquals(1, summary.txCount)
        assertEquals(1, db.dao().entryCount())
        // Opening either product shows the whole memo, in the order it was typed.
        assertEquals(listOf("Rice", "Sugar"), ledger.entry(rows[1].id).first().map { it.productName })

        ledger.reverseTransaction(rows[1].id)
        assertEquals(10_000L, stock(rice))
        assertEquals(5_000L, stock(sugar))
        assertEquals(0L, ledger.partyWithBalance(karim)!!.receivablePaisa)
        assertEquals(0L, ledger.summary(0, Long.MAX_VALUE).first().sales)
        assertTrue(ledger.entry(rows[0].id).first().all { it.isReversed })
        assertThrows(LedgerValidationException::class.java) { runBlocking { ledger.reverseTransaction(rows[0].id) } }
        Unit
    }

    @Test fun oneBadProductSavesNothing() = runBlocking {
        val rice = product("Rice", 10_000)
        val sugar = product("Sugar", 5_000)
        val e = assertThrows(LedgerValidationException::class.java) {
            runBlocking { ledger.addMemo(listOf(sale(null, rice, 1_000, 6_000, 6_000), sale(null, sugar, 1_000, 6_000, 0))) }
        }
        assertEquals(LedgerValidationException.Reason.PARTY_REQUIRED, e.reason)
        assertEquals(0, db.dao().allTx().size)
    }

    @Test fun singleEntryHasNoMemoAndHugeAmountIsRefused() = runBlocking {
        assertEquals(null, ledger.addTransaction(TxDraft(TxType.SALE, totalPaisa = 100, paidPaisa = 100)).memoId)
        val e = assertThrows(LedgerValidationException::class.java) {
            runBlocking { ledger.addTransaction(TxDraft(TxType.SALE, totalPaisa = 2_000_000_000_000, paidPaisa = 0)) }
        }
        assertEquals(LedgerValidationException.Reason.AMOUNT_TOO_LARGE, e.reason)
    }

    @Test fun refusedRowsAreCountedAndSentAgain() = runBlocking {
        val tx = ledger.addTransaction(TxDraft(TxType.SALE, totalPaisa = 100, paidPaisa = 100))
        db.dao().setTxState(listOf(tx.id), SyncState.REJECTED)
        assertEquals(1, db.dao().pendingCounts().rejected)
        db.dao().requeueRejected()
        assertEquals(listOf(tx.id), db.dao().pendingTx(10).map { it.id })
    }

    @Test fun version1DatabaseKeepsItsDataAfterTheUpdate() = runBlocking {
        val name = "upgrade-test.db"
        val file = context.getDatabasePath(name).apply { parentFile!!.mkdirs() }
        val schema = Json.parseToJsonElement(
            File("schemas/com.hisabbondhu.app.data.local.AppDatabase/1.json").readText(),
        ).jsonObject["database"]!!.jsonObject
        SQLiteDatabase.openOrCreateDatabase(file, null).use { old ->
            schema["entities"]!!.jsonArray.map { it.jsonObject }.forEach { e ->
                val table = e["tableName"]!!.jsonPrimitive.content
                fun run(sql: String) = old.execSQL(sql.replace("\${TABLE_NAME}", table))
                run(e["createSql"]!!.jsonPrimitive.content)
                e["indices"]!!.jsonArray.forEach { run(it.jsonObject["createSql"]!!.jsonPrimitive.content) }
            }
            schema["setupQueries"]!!.jsonArray.forEach { old.execSQL(it.jsonPrimitive.content) }
            old.execSQL(
                "INSERT INTO transactions (id, type, qtyMilli, ratePaisa, unitCostPaisa, discountPaisa, totalPaisa, paidPaisa, method, " +
                    "occurredAt, createdAt, deviceId, syncState) VALUES ('t1', 'SALE', 0, 0, 0, 0, 500, 500, 'CASH', 1, 1, 'd', 'SYNCED')",
            )
            old.version = 1
        }
        // Room compares the migrated tables with version 2 and throws if anything differs.
        val upgraded = Room.databaseBuilder(context, AppDatabase::class.java, name).addMigrations(AppDatabase.MIGRATION_1_2).build()
        try {
            val tx = upgraded.dao().allTx().single()
            assertEquals("t1" to 500L, tx.id to tx.totalPaisa)
            assertEquals(null, tx.memoId)
        } finally {
            upgraded.close()
        }
    }
}
