package com.hisabbondhu.app.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.hisabbondhu.app.HisabApp
import com.hisabbondhu.app.TestHisabApp
import com.hisabbondhu.app.data.prefs.BusinessProfile
import com.hisabbondhu.app.data.repo.BackupException
import com.hisabbondhu.app.data.repo.RestorePlan
import com.hisabbondhu.app.data.repo.TxDraft
import com.hisabbondhu.app.domain.BookConfig
import com.hisabbondhu.app.domain.PartyType
import com.hisabbondhu.app.domain.PayMethod
import com.hisabbondhu.app.domain.SyncState
import com.hisabbondhu.app.domain.TxType
import com.hisabbondhu.app.util.Exporter
import com.hisabbondhu.app.util.Xlsx
import java.io.File
import java.util.zip.ZipFile
import javax.xml.parsers.DocumentBuilderFactory
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Backup file out and back in, and the Excel file. */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestHisabApp::class, sdk = [34], qualifiers = "bn")
class BackupTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val c = (context as HisabApp).container
    private val dao = c.db.dao()

    @Before fun clean() = newPhone("shop")

    /** An empty phone with a new book of this kind. */
    private fun newPhone(kind: String, id: String = "book-0001") = runBlocking {
        c.settings.clearAll()
        java.util.concurrent.Executors.newSingleThreadExecutor().submit { c.db.clearAllTables() }.get()
        c.settings.saveBusiness(BusinessProfile(id, "নতুন", "", "", "", "other", 0, updatedAt = 1, kind = kind), dirty = false)
    }

    private fun read(json: String): RestorePlan = runBlocking { c.backup.read(json.byteInputStream()) }

    private fun refused(json: String) =
        assertThrows(BackupException::class.java) { read(json) }.reason

    @Test fun everythingComesBackOnAnEmptyPhone() = runBlocking {
        c.settings.updateBusiness { it.copy(openingCashPaisa = 50_000, config = BookConfig().setBudget("rent", 5).toJson(null)) }
        val karim = c.ledger.saveParty(null, PartyType.CUSTOMER, "করিম", "017", null, null, 7_000)
        val rice = c.ledger.saveProduct(null, "চাল", null, null, null, "kg", 5_000, 6_000, 10_000, 0)
        c.ledger.addTransaction(TxDraft(TxType.SALE, karim, rice, 2_000, 6_000, 0, 12_000, 2_000, PayMethod.BKASH, note = "নোট"))
        val wrong = c.ledger.addTransaction(TxDraft(TxType.EXPENSE, totalPaisa = 900, paidPaisa = 900, category = "rent"))
        c.ledger.reverseTransaction(wrong.id)
        val rows = dao.allTx().map { it.copy(syncState = SyncState.PENDING) }.sortedBy { it.id }
        val json = Exporter.fullBackupJson(context, c).readText()

        assertTrue(read(json).nothingNew) // same phone: nothing to add

        newPhone("personal", "book-0002")
        val plan = read(json)
        assertTrue(plan.bookIsEmpty && plan.otherBook)
        assertEquals(listOf(1, 1, 3, 0), listOf(plan.parties.size, plan.products.size, plan.transactions.size, plan.skipped))
        c.backup.restore(plan.file)

        assertEquals(rows, dao.allTx().sortedBy { it.id }) // and waiting to be backed up online
        assertEquals(17_000L, c.ledger.partyWithBalance(karim)!!.receivablePaisa)
        assertEquals(8_000L, c.ledger.product(rice).first()!!.stockMilli)
        val book = c.settings.currentBusiness()!!
        assertEquals(listOf("book-0002", "shop", 50_000L), listOf(book.id, book.kind, book.openingCashPaisa))
        assertEquals(5L, BookConfig.parse(book.config).budget["rent"])
        assertTrue(c.backup.restore(plan.file).nothingNew) // twice adds nothing
        assertEquals(3, dao.allTx().size)
    }

    @Test fun restoringKeepsNewerChangesAndBringsBackDeletedNames() = runBlocking {
        val karim = c.ledger.saveParty(null, PartyType.CUSTOMER, "করিম", null, null, null, 0)
        val rahim = c.ledger.saveParty(null, PartyType.CUSTOMER, "রহিম", null, null, null, 0)
        val json = Exporter.fullBackupJson(context, c).readText()
        c.ledger.saveParty(karim, PartyType.CUSTOMER, "করিম ভাই", null, null, null, 0)
        c.ledger.deleteParty(rahim)
        c.ledger.addTransaction(TxDraft(TxType.EXPENSE, totalPaisa = 900, paidPaisa = 900))

        val plan = c.backup.restore(read(json).file)
        assertFalse(plan.bookIsEmpty || plan.otherBook)
        assertEquals(listOf("রহিম"), plan.parties.map { it.name })
        assertEquals(setOf("করিম ভাই", "রহিম"), c.ledger.allParties().first().map { it.party.name }.toSet())
        assertEquals(1, dao.allTx().size)
    }

    @Test fun wrongFilesAreRefusedAndDamagedRowsLeftOut() = runBlocking {
        assertEquals(BackupException.Reason.NOT_A_BACKUP, refused("hello"))
        assertEquals(BackupException.Reason.NOT_A_BACKUP, refused("{}"))
        c.ledger.addTransaction(TxDraft(TxType.EXPENSE, totalPaisa = 900, paidPaisa = 900))
        c.ledger.addTransaction(TxDraft(TxType.EXPENSE, totalPaisa = 800, paidPaisa = 800))
        val json = Exporter.fullBackupJson(context, c).readText()
        assertEquals(BackupException.Reason.NOT_A_BACKUP, refused(json.replace("hisabbondhu-backup", "other")))
        assertEquals(BackupException.Reason.NEWER_APP, refused(json.replace("\"version\":1", "\"version\":2")))

        newPhone("shop")
        val plan = read(json.replace("\"total_paisa\":800", "\"total_paisa\":-800"))
        assertEquals(1 to 1, plan.transactions.size to plan.skipped)

        newPhone("personal")
        c.ledger.addTransaction(TxDraft(TxType.EXPENSE, totalPaisa = 1, paidPaisa = 1))
        assertEquals(BackupException.Reason.OTHER_KIND, refused(json))
    }

    @Test fun writesAnExcelFile() = runBlocking {
        val odd = "=1+1 <&\"> \u0001😀"
        val karim = c.ledger.saveParty(null, PartyType.CUSTOMER, odd, "01700000000", null, null, 0)
        val rice = c.ledger.saveProduct(null, "চাল", null, null, null, "kg", 5_000, 6_050, 10_000, 0)
        c.ledger.addTransaction(TxDraft(TxType.SALE, karim, rice, 2_500, 6_050, 0, 15_125, 5_000, occurredAt = 1_767_225_600_000)) // 1 Jan 2026, 6:00 in Dhaka
        val file = Exporter.xlsx(context, c, 0, Long.MAX_VALUE)
        file.copyTo(File("build/test.xlsx"), overwrite = true)
        ZipFile(file).use { zip ->
            zip.entries().asSequence().forEach { DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(zip.getInputStream(it)) } // every part is good XML
            val sheet = zip.getInputStream(zip.getEntry("xl/worksheets/sheet1.xml")).reader().readText()
            assertTrue(sheet, listOf("<v>46023.25000000</v>", "<v>151.25</v>", "<v>2.500</v>", "<v>101.25</v>", "=1+1 &lt;&amp;&quot;&gt; 😀").all { it in sheet })
            assertEquals(3, zip.entries().asSequence().count { "worksheets/" in it.name })
        }
        assertEquals(listOf("A", "Z", "AA", "AB"), listOf(0, 25, 26, 27).map { Xlsx.column(it) })
    }
}
