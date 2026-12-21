package com.hisabbondhu.app.ui

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.testing.TestListenableWorkerBuilder
import com.hisabbondhu.app.HisabApp
import com.hisabbondhu.app.TestHisabApp
import com.hisabbondhu.app.core.Dates
import com.hisabbondhu.app.data.prefs.BusinessProfile
import com.hisabbondhu.app.data.repo.TxDraft
import com.hisabbondhu.app.domain.BillItem
import com.hisabbondhu.app.domain.BookConfig
import com.hisabbondhu.app.domain.TxType
import com.hisabbondhu.app.sync.ReminderWorker
import com.hisabbondhu.app.ui.nav.AppRoot
import com.hisabbondhu.app.ui.nav.StartState
import com.hisabbondhu.app.ui.screens.more.RestoreDialog
import com.hisabbondhu.app.ui.screens.more.RestoreViewModel
import com.hisabbondhu.app.ui.screens.plan.BudgetDialog
import com.hisabbondhu.app.ui.theme.HisabTheme
import java.io.File
import java.time.YearMonth
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Monthly budget and monthly bills: warning after an entry, paying a bill, the reminder. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = TestHisabApp::class, sdk = [34], qualifiers = "bn-w411dp-h891dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PlanScreensTest {
    @get:Rule val compose = createComposeRule()
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val c = (context as HisabApp).container
    private val today = Dates.localDate(Dates.now())
    private val month = YearMonth.from(today)

    private lateinit var view: View

    @Before fun clean() = runBlocking {
        c.settings.clearAll()
        shadowOf(context as Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
    }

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

    private suspend fun book(kind: String, config: BookConfig = BookConfig()) = c.settings.saveBusiness(
        BusinessProfile("b1", "রিনার খাতা", "", "", "", "other", 0, updatedAt = 1, kind = kind, config = config.toJson(null)), dirty = false,
    )

    private fun config() = BookConfig.parse(runBlocking { c.settings.business.first()!!.config })

    @Test fun payingABillWarnsAboutTheBudgetAndMovesTheBill() {
        runBlocking {
            book(
                "personal",
                BookConfig().setBudget(null, 3_000_000).setBudget("house_rent", 1_000_000).setBudget("bazar", 500_000)
                    .saveBill(BillItem("rent", "বাসা ভাড়া", 900_000, "house_rent", today.dayOfMonth, month.toString()))!!,
            )
            c.ledger.addTransaction(TxDraft(TxType.EXPENSE, totalPaisa = 120_000, paidPaisa = 120_000, category = "bazar"))
        }
        show { AppRoot(c, StartState.Main) }
        compose.waitUntilAtLeastOneExists(hasTestTag("pay_bill"), 5_000)
        shot("home-plan")
        compose.onNodeWithTag("pay_bill").performClick()
        compose.waitUntilAtLeastOneExists(hasText("9000"), 5_000)
        compose.onNodeWithText("সংরক্ষণ করুন").performClick()
        compose.waitUntilAtLeastOneExists(hasTestTag("budget_alert"), 5_000) // 90% of the rent budget; all spending is only at 34%
        waitFor("৯০%")
        compose.onNodeWithText("শেষ").performClick()
        compose.waitUntilDoesNotExist(hasTestTag("home_bills"), 5_000)
        assertEquals(month.plusMonths(1).toString(), config().bills.single().next)
        assertEquals("house_rent", runBlocking { c.db.dao().allTx() }.single { it.totalPaisa == 900_000L }.category)

        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("home_budget"))
        shot("home-budget")
        compose.onNodeWithTag("tab_more").performClick()
        compose.waitUntilAtLeastOneExists(hasTestTag("nav_budget"), 5_000)
        shot("more-plan")
        compose.onNodeWithTag("nav_budget").performClick()
        compose.waitUntilAtLeastOneExists(hasTestTag("budget_house_rent"), 5_000)
        waitFor("৯০%")
        shot("budget")
    }

    @Test fun aShopAddsAMonthlyBill() {
        runBlocking { book("shop") }
        show { AppRoot(c, StartState.Main) }
        compose.waitUntilAtLeastOneExists(hasTestTag("tab_more"), 5_000)
        compose.onNodeWithTag("tab_more").performClick()
        compose.waitUntilAtLeastOneExists(hasTestTag("nav_bills"), 5_000)
        compose.onNodeWithTag("nav_budget").assertDoesNotExist()
        compose.onNodeWithTag("nav_bills").performClick()
        compose.waitUntilAtLeastOneExists(hasTestTag("bill_add"), 5_000)
        compose.onNodeWithTag("bill_add").performClick()
        compose.waitUntilAtLeastOneExists(hasTestTag("bill_name"), 5_000)
        compose.onNodeWithText("সংরক্ষণ করুন").performScrollTo().performClick()
        assertTrue(config().bills.isEmpty()) // no name, no day
        compose.onNodeWithTag("bill_name").performTextInput("দোকান ভাড়া")
        compose.onNodeWithTag("bill_day").performTextInput("৩১")
        shot("bill-edit")
        compose.onNodeWithText("সংরক্ষণ করুন").performScrollTo().performClick()
        compose.waitUntilAtLeastOneExists(hasText("এবার লাগবে না"), 5_000)
        shot("bills")
        val bill = config().bills.single()
        assertEquals(listOf("দোকান ভাড়া", 31, month.toString(), 0L), listOf(bill.name, bill.day, bill.next, bill.amountPaisa))
        compose.onNodeWithText("এবার লাগবে না").performClick()
        compose.onNodeWithText("বাদ দিন").performClick()
        compose.waitUntil(5_000) { config().bills.single().next == month.plusMonths(1).toString() }
        assertTrue(runBlocking { c.db.dao().allTx() }.isEmpty())
    }

    @Test fun restoringABackupShowsWhatItWouldAdd() {
        val json = runBlocking {
            book("personal")
            c.ledger.addTransaction(TxDraft(TxType.EXPENSE, totalPaisa = 900, paidPaisa = 900))
            c.backup.encode(c.backup.create()).replace("\"id\":\"b1\"", "\"id\":\"b2\"").replace(Regex("(?<=\"transactions\":\\[\\{\"id\":\")."), "x")
        }
        val vm = RestoreViewModel(c)
        show { RestoreDialog(vm.state, onRestore = { vm.restore(it) }, onClose = vm::close) }
        vm.open { json.byteInputStream() }
        waitFor("যোগ হবে: ১টি হিসাব")
        compose.onNodeWithText("অন্য একটি খাতার", substring = true).assertExists()
        shot("restore")
        compose.onNodeWithTag("restore_confirm").performClick()
        waitFor("১টি হিসাব যোগ হয়েছে")
        compose.onNodeWithText("ঠিক আছে").performClick()
        vm.open { "photo".byteInputStream() }
        waitFor("ব্যাকআপ ফাইল নয়")
    }

    // On a big Robolectric screen Compose never gets idle with a text field in any dialog, so this one is small.
    @Config(application = TestHisabApp::class, sdk = [34], qualifiers = "w320dp-h470dp-mdpi")
    @Test fun budgetDialogReadsBengaliDigits() {
        var saved = -1L
        show { BudgetDialog("Food", 0, onSave = { saved = it }, onDismiss = {}) }
        compose.onNodeWithTag("budget_amount").performTextInput("৫০০০")
        compose.onNodeWithTag("budget_save").performClick()
        compose.waitForIdle()
        assertEquals(500_000L, saved)
    }

    @Test fun remindsOfBillsWithoutAmountsWhenLocked() {
        val nm = context.getSystemService(NotificationManager::class.java)
        val remind = {
            nm.cancelAll()
            val result = runBlocking { TestListenableWorkerBuilder<ReminderWorker>(context).build().doWork() }
            assertEquals(ListenableWorker.Result.success(), result)
            shadowOf(nm).allNotifications.map { it.extras.getCharSequence("android.title").toString() + "|" + it.extras.getCharSequence("android.text") }
        }
        val rent = BillItem("rent", "বাসা ভাড়া", 900_000, "house_rent", today.dayOfMonth, month.toString())
        runBlocking { book("personal", BookConfig().saveBill(rent.copy(next = month.plusMonths(2).toString()))!!) }
        assertEquals(emptyList<String>(), remind())
        runBlocking { book("personal", BookConfig().saveBill(rent)!!) }
        val open = remind().single()
        assertTrue(open, "বাসা ভাড়া" in open && "৯,০০০" in open)
        runBlocking { c.appLock.setPin("1234") }
        val locked = remind().single()
        assertTrue(locked, "বাসা ভাড়া" !in locked && "৯,০০০" !in locked)
    }
}
