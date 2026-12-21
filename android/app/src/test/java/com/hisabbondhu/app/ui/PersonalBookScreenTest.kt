package com.hisabbondhu.app.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.hisabbondhu.app.HisabApp
import com.hisabbondhu.app.TestHisabApp
import com.hisabbondhu.app.core.Dates
import com.hisabbondhu.app.data.local.PeriodSummary
import com.hisabbondhu.app.data.prefs.BusinessProfile
import com.hisabbondhu.app.data.repo.TxDraft
import com.hisabbondhu.app.domain.BookConfig
import com.hisabbondhu.app.domain.BookKind
import com.hisabbondhu.app.domain.BookList
import com.hisabbondhu.app.domain.PartyType
import com.hisabbondhu.app.domain.TxType
import com.hisabbondhu.app.ui.nav.AppRoot
import com.hisabbondhu.app.ui.nav.StartState
import com.hisabbondhu.app.ui.screens.lists.NewItemDialog
import com.hisabbondhu.app.ui.screens.onboarding.BusinessSetupScreen
import com.hisabbondhu.app.ui.screens.reports.GroupTotal
import com.hisabbondhu.app.ui.screens.reports.PersonalReportUi
import com.hisabbondhu.app.ui.theme.HisabTheme
import com.hisabbondhu.app.util.Exporter
import com.hisabbondhu.app.util.PdfMonthReport
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** A personal book on the real screens: choosing it, spending with an own category, shop credit, lending and the report. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = TestHisabApp::class, sdk = [34], qualifiers = "bn-w411dp-h891dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PersonalBookScreenTest {
    @get:Rule val compose = createComposeRule()
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val c = (context as HisabApp).container

    private lateinit var view: View

    /** Kept in build/ so the screens can be looked at. */
    private fun shot(name: String) = compose.runOnIdle {
        val root = view.rootView
        val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bitmap))
        File("build/screen-$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun show(content: @Composable () -> Unit) = compose.setContent {
        view = LocalView.current
        CompositionLocalProvider(LocalBengali provides true) { HisabTheme(content = content) }
    }

    private fun waitFor(text: String) = compose.waitUntilAtLeastOneExists(hasText(text, substring = true), 5_000)

    private fun save() {
        compose.onNodeWithText("সংরক্ষণ করুন").performClick()
        waitFor("সংরক্ষিত")
        compose.onNodeWithText("শেষ").performClick()
        compose.waitUntilAtLeastOneExists(hasTestTag("qa_expense"), 5_000)
    }

    @Test fun setupAsksWhichBook() {
        show { BusinessSetupScreen() }
        compose.onNodeWithTag("kind_mess").assertIsNotEnabled()
        compose.onNodeWithText("মালিকের নাম", substring = true).assertExists()
        shot("setup-shop")
        compose.onNodeWithTag("kind_personal").performClick()
        compose.onNodeWithText("মালিকের নাম", substring = true).assertDoesNotExist()
        shot("setup-personal")
        compose.onNodeWithTag("setup_name").performTextInput("রিনা")
        compose.onNodeWithText("শুরু করুন", substring = true).performClick()
        compose.waitUntil(5_000) { runBlocking { c.settings.business.first()?.name == "রিনা" } }
        assertEquals("personal", runBlocking { c.settings.business.first()!!.kind })
    }

    @Test fun drawsTheMonthPdf() {
        val report = PersonalReportUi(
            month = java.time.YearMonth.of(2026, 12),
            summary = PeriodSummary.EMPTY.copy(income = 2_500_000, expenses = 950_000, purchases = 70_000),
            categories = (listOf("house_rent", "কোচিং", "bazar") + List(30) { "নিজের খাত $it" }).map { GroupTotal(it, 30_900) },
            members = listOf(GroupTotal(null, 870_000), GroupTotal("daughter", 150_000)),
            income = listOf(GroupTotal("salary", 2_500_000)),
            lastSpent = 90_000,
        )
        val pages = mutableListOf<Bitmap>()
        PdfMonthReport.draw(context, report, "রিনার খাতা") {
            Bitmap.createBitmap(PdfMonthReport.W * 2, PdfMonthReport.H * 2, Bitmap.Config.ARGB_8888)
                .also { it.eraseColor(android.graphics.Color.WHITE); pages += it }.let { Canvas(it).apply { scale(2f, 2f) } }
        }
        pages.forEachIndexed { i, page -> File("build/month-pdf-$i.png").outputStream().use { page.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        assertEquals(2, pages.size)
    }

    // On a big Robolectric screen Compose never gets idle with a text field in any dialog, so this one is small.
    @Config(application = TestHisabApp::class, sdk = [34], qualifiers = "w320dp-h470dp-mdpi")
    @Test fun addsAnOwnCategory() {
        runBlocking { c.settings.saveBusiness(BusinessProfile("b1", "Rina", "", "", "", "other", 0, updatedAt = 1, kind = "personal"), dirty = false) }
        var added: String? = null
        show { NewItemDialog(BookList.INCOME, onAdded = { added = it }, onDismiss = {}) }
        compose.onNodeWithTag("new_item_save").performClick()
        compose.waitForIdle()
        assertEquals(null, added) // no name
        compose.onNodeWithTag("new_item_name").performTextInput("tuition")
        compose.onNodeWithTag("new_item_save").performClick()
        compose.waitUntil(5_000) { added == "Tuition" }
        assertEquals(listOf("Tuition"), BookConfig.parse(runBlocking { c.settings.business.first()!!.config }).own(BookList.INCOME).map { it.name })
    }

    @Test fun aMonthInAPersonalBook() {
        lateinit var friend: String
        lateinit var shop: String
        runBlocking {
            c.settings.saveBusiness(
                BusinessProfile("b1", "রিনার খাতা", "", "", "", "other", 200_000, updatedAt = 1, kind = BookKind.PERSONAL.key),
                dirty = false,
            )
            friend = c.ledger.saveParty(null, PartyType.CUSTOMER, "সুমি", null, null, null, 0)
            shop = c.ledger.saveParty(null, PartyType.SUPPLIER, "মায়ের দোয়া স্টোর", null, null, null, 0)
            val lastMonth = Dates.range(Dates.month().minusMonths(1)).first
            c.ledger.addTransaction(TxDraft(TxType.EXPENSE, totalPaisa = 90_000, paidPaisa = 90_000, category = "bazar", occurredAt = lastMonth))
            c.ledger.addTransaction(TxDraft(TxType.CASH_IN, totalPaisa = 2_500_000, paidPaisa = 2_500_000, category = "salary"))
            c.ledger.addTransaction(TxDraft(TxType.EXPENSE, totalPaisa = 800_000, paidPaisa = 800_000, category = "house_rent"))
            c.ledger.addTransaction(TxDraft(TxType.PAYMENT_OUT, friend, totalPaisa = 100_000, paidPaisa = 100_000))
        }
        show { AppRoot(c, StartState.Main) }
        compose.waitUntilAtLeastOneExists(hasTestTag("qa_expense"), 5_000)
        compose.onNodeWithTag("tab_products").assertDoesNotExist()

        // An expense for the daughter in a new category
        compose.onNodeWithTag("qa_expense").performClick()
        compose.waitUntilAtLeastOneExists(hasTestTag("amount"), 5_000)
        compose.onNodeWithTag("amount").performTextInput("1500")
        compose.onNodeWithTag("add_expense").assertExists() // its dialog is tested above
        assertTrue(runBlocking { c.book.add(BookList.EXPENSE, "কোচিং", "school") })
        waitFor("কোচিং")
        compose.onNodeWithText("কোচিং").performScrollTo().performClick()
        compose.onNodeWithText("মেয়ে").performScrollTo().performClick()
        shot("expense")
        save()

        // Shopping on credit: never asks for a product, always needs a shop
        compose.onNodeWithTag("qa_shop_credit").performClick()
        compose.waitUntilAtLeastOneExists(hasTestTag("amount"), 5_000)
        compose.onNodeWithText("পণ্য বাছাই করুন").assertDoesNotExist()
        compose.onNodeWithTag("amount").performTextInput("700")
        compose.onNodeWithText("সংরক্ষণ করুন").performClick()
        waitFor("মানুষ বা দোকান বাছাই করুন")
        compose.onNodeWithText("কোন দোকান? বাছাই করুন").performClick()
        waitFor("মায়ের দোয়া স্টোর")
        compose.onNodeWithText("মায়ের দোয়া স্টোর").performClick()
        compose.onNodeWithText("খাবার ও বাজার").performScrollTo().performClick()
        shot("shop-credit")
        save()

        val rows = runBlocking { c.db.dao().allTx() }
        val coaching = rows.single { it.totalPaisa == 150_000L }
        assertEquals(Triple(TxType.EXPENSE, "কোচিং", "daughter"), Triple(coaching.type, coaching.category, coaching.member))
        val credit = rows.single { it.type == TxType.PURCHASE }
        assertEquals(Triple(70_000L, 0L, "bazar"), Triple(credit.totalPaisa, credit.paidPaisa, credit.category))
        assertEquals(listOf("কোচিং"), BookConfig.parse(runBlocking { c.settings.business.first()!!.config }).own(BookList.EXPENSE).map { it.name })

        waitFor("৳১০,২০০") // 8000 + 1500 + 700
        shot("home")
        compose.onNodeWithTag("tab_parties").performClick()
        waitFor("সুমি")
        shot("people")
        compose.onNodeWithText("সুমি").performClick()
        waitFor("ফেরতের তারিখ")
        shot("person")
        compose.onNodeWithText("টাকা পেলাম").assertExists()
        compose.onNodeWithContentDescription(context.getString(com.hisabbondhu.app.R.string.back)).performClick()

        compose.onNodeWithTag("tab_reports").performClick()
        waitFor("৳৯,৩০০ বেশি") // 10,200 against 900
        shot("report")
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("আয়ের উৎস"))
        shot("report-2")

        compose.onNodeWithTag("tab_more").performClick()
        compose.waitUntilAtLeastOneExists(hasTestTag("nav_lists"), 5_000)
        shot("more")
        compose.onNodeWithTag("nav_lists").performClick()
        waitFor("খাত ও পরিবার")
        shot("lists")

        val csv = runBlocking { Exporter.transactionsCsv(context, c, 0, Long.MAX_VALUE) }.readText()
        assertTrue(csv, csv.lineSequence().any { "কোচিং" in it && it.endsWith(",মেয়ে") })
    }
}
