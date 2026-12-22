package com.hisabbondhu.app.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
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
import com.hisabbondhu.app.data.prefs.BusinessProfile
import com.hisabbondhu.app.data.repo.TxDraft
import com.hisabbondhu.app.domain.ADVANCE
import com.hisabbondhu.app.domain.DayMeals
import com.hisabbondhu.app.domain.MemberInfo
import com.hisabbondhu.app.domain.PartyType
import com.hisabbondhu.app.domain.Split
import com.hisabbondhu.app.domain.TxType
import com.hisabbondhu.app.ui.nav.AppRoot
import com.hisabbondhu.app.ui.nav.StartState
import com.hisabbondhu.app.ui.screens.mess.MealEditor
import com.hisabbondhu.app.ui.screens.onboarding.BusinessSetupScreen
import com.hisabbondhu.app.ui.theme.HisabTheme
import com.hisabbondhu.app.util.Exporter
import com.hisabbondhu.app.util.MessPdf
import com.hisabbondhu.app.util.MessText
import java.io.File
import java.time.LocalDate
import java.time.YearMonth
import java.util.zip.ZipFile
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A mess on the real screens, run by its manager without the internet. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = TestHisabApp::class, sdk = [34], qualifiers = "bn-w411dp-h891dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MessScreenTest {
    @get:Rule val compose = createComposeRule()
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val c = (context as HisabApp).container
    private lateinit var view: View
    private val today = LocalDate.now(Dates.zone)

    private fun shot(name: String) = compose.runOnIdle {
        val root = view.rootView
        val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bitmap))
        save(bitmap, "screen-mess-$name")
    }

    private fun save(bitmap: Bitmap, name: String) =
        File("build/$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }

    private fun waitFor(text: String) = compose.waitUntilAtLeastOneExists(hasText(text, substring = true), 5_000)
    /** Lets the screen go on between two looks at the data. */
    private fun until(check: () -> Boolean) = compose.waitUntil(5_000) { compose.waitForIdle(); check() }
    private fun waitTag(tag: String) = compose.waitUntilAtLeastOneExists(hasTestTag(tag), 5_000)
    private fun tap(tag: String) { waitTag(tag); compose.onAllNodesWithTag(tag).onFirst().performClick() }
    private fun tab(route: String) = tap("tab_$route")

    private suspend fun member(name: String, rent: Long, joined: LocalDate, phone: String? = null): String {
        c.ledger.saveParty(null, PartyType.CUSTOMER, name, phone, null, null, 0, extra = MemberInfo(room = "২", rent = rent, joined = joined.toEpochDay()).toJson(null))
        return c.db.dao().allParties().first { it.name == name }.id
    }

    /** Last month and this one: bazar, rent, deposits, some meals off. */
    private fun mess(): Triple<String, String, String> = runBlocking {
        c.settings.saveAuth("u", "a@example.com", "করিম", "01711111111", false, "a", "r")
        c.auth.createBusiness(BusinessProfile("m1", "সবুজ মেস", "", "", "মিরপুর", "other", 100_000, updatedAt = 1, kind = "mess"))
        val start = today.minusMonths(1).withDayOfMonth(1)
        val manager = c.mess.view.first().me!!
        val p = c.ledger.getParty(manager)!!
        c.ledger.saveParty(manager, PartyType.CUSTOMER, p.name, p.phone, null, null, 0, extra = MemberInfo(rent = 300_000, joined = start.toEpochDay()).toJson(p.extra))
        val rahim = member("রহিম", 300_000, start, "01722222222")
        val sumon = member("সুমন", 250_000, start)
        suspend fun add(type: TxType, paisa: Long, day: LocalDate, party: String? = null, category: String? = null, payer: String? = null, split: Split? = null) =
            c.ledger.addTransaction(TxDraft(type, partyId = party, totalPaisa = paisa, paidPaisa = paisa, category = category, member = payer, split = split?.text, occurredAt = Dates.withDate(day)))
        add(TxType.PAYMENT_IN, 500_000, start, rahim)
        add(TxType.PAYMENT_IN, 400_000, start, sumon)
        add(TxType.PAYMENT_IN, 200_000, start, sumon, ADVANCE)
        add(TxType.EXPENSE, 350_000, start, category = "bazar", split = Split.Meal)
        add(TxType.EXPENSE, 850_000, start, category = "rent", split = Split.Seat)
        add(TxType.EXPENSE, 120_000, start, category = "bazar", payer = rahim, split = Split.Meal)
        add(TxType.EXPENSE, 60_000, today, category = "bazar", split = Split.Meal)
        c.mess.setMeals(sumon, listOf(start.toEpochDay(), today.toEpochDay()), DayMeals.OFF)
        Triple(manager, rahim, sumon)
    }

    private fun showApp() {
        compose.setContent {
            view = LocalView.current
            CompositionLocalProvider(LocalBengali provides true) { HisabTheme { AppRoot(c, StartState.Main) } }
        }
        waitTag("meal_rate")
    }

    @Test fun startsAMess() {
        compose.setContent {
            view = LocalView.current
            CompositionLocalProvider(LocalBengali provides true) { HisabTheme { BusinessSetupScreen() } }
        }
        compose.onNodeWithTag("kind_mess").performClick()
        shot("setup")
        compose.onNodeWithTag("setup_join").performClick()
        compose.onNodeWithTag("setup_name").assertDoesNotExist()
        compose.onNodeWithTag("setup_code").performScrollTo().performTextInput("ab12")
        shot("join")
        compose.onNodeWithText("নতুন মেস খুলব").performScrollTo().performClick()
        compose.onNodeWithTag("setup_name").performScrollTo().performTextInput("সবুজ মেস")
        compose.onNodeWithText("শুরু করুন", substring = true).performClick()
        until { runBlocking { c.settings.business.first()?.kind == "mess" } }
        // Two stores: "who I am" can arrive a moment before the list with that member in it.
        val v = runBlocking { withTimeout(5_000) { c.mess.view.first { it.person(it.me) != null } } }
        assertTrue(v.manager)
        assertEquals(v.me, v.members.single().id) // the manager is the first member
    }

    @Test fun managerWritesAndSeesTheAccounts() {
        val (_, rahim, _) = mess()
        showApp()
        shot("home")
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("কে দেবে, কে পাবে"))
        shot("home-2")
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("qa_bazar"))

        // Bazar that Rahim paid himself.
        val before = runBlocking { c.mess.view.first().current.of(rahim)!!.paidSelf }
        tap("qa_bazar")
        compose.onNodeWithTag("amount").performTextInput("250")
        compose.onNodeWithTag("pick_member").performClick()
        shot("bazar")
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("রহিম")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("রহিম").performClick()
        compose.waitForIdle()
        shot("bazar-paid")
        compose.onNodeWithTag("entry_save").performClick()
        waitTag("meal_rate")
        assertEquals(before + 25_000, runBlocking { c.mess.view.first().current.of(rahim)!!.paidSelf })

        tab("meals")
        waitTag("meal_1")
        shot("meals-day")
        compose.onAllNodesWithTag("meal_1").onFirst().performClick()
        val v = runBlocking { c.mess.view.first() }
        until { runBlocking { c.mess.view.first().let { it.book.mealsOn(it.members.first { m -> m.id == it.me }, it.today)!!.slots[1] == 0 } } }
        tap("meal_grid")
        waitFor("লাল মানে")
        shot("meals-month")

        tab("parties")
        waitTag("member_add")
        shot("members")
        compose.onNodeWithText("রহিম").performClick()
        waitTag("member_due")
        shot("member")
        compose.onNodeWithTag("member_due").assertExists()
        assertEquals(3, v.members.size)
    }

    @Test fun closesAMonth() {
        mess()
        showApp()
        tab("reports")
        waitFor("মাসের হিসাব")
        shot("month")
        compose.onNodeWithText("আগের", substring = true).assertDoesNotExist()
        compose.onNode(androidx.compose.ui.test.hasContentDescription("আগের")).performClick()
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("month_close"))
        compose.onNodeWithTag("month_close").performClick()
        compose.onAllNodes(hasText("মাসের হিসাব বন্ধ করুন")).let { it[it.fetchSemanticsNodes().lastIndex].performClick() }
        val last = YearMonth.from(today.minusMonths(1))
        until { runBlocking { c.mess.view.first().rules.isClosed(last) } }
        waitTag("month_open")
        shot("month-closed")
    }

    @Test fun aMemberSeesEverythingButChangesOnlyTheirOwnMeals() {
        val (_, rahim, _) = mess()
        runBlocking { c.settings.updateBook(c.settings.openFile()) { it.copy(role = "viewer", me = rahim) } }
        showApp()
        waitFor("আমার হিসাব")
        shot("member-home")
        tab("meals")
        waitTag("meal_1")
        shot("member-meals")
        tab("parties")
        waitFor("সুমন")
        compose.onNodeWithTag("member_add").assertDoesNotExist()
        tab("reports")
        waitFor("মাসের হিসাব")
        compose.onNodeWithTag("month_close").assertDoesNotExist()
        tab("more")
        waitTag("nav_mess_me")
        shot("member-more")
    }

    @Test fun boardAndItsReminders() {
        org.robolectric.Shadows.shadowOf(context as android.app.Application).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        val (manager, rahim, _) = mess()
        showApp()
        tab("more")
        tap("nav_mess_board")
        waitTag("notice_text")
        compose.onNodeWithTag("notice_text").performTextInput("শুক্রবার বিশেষ খাবার")
        compose.onNodeWithTag("notice_add").performClick()
        waitFor("আজ")
        compose.onNodeWithTag("list_text").performScrollTo().performTextInput("চাল ৫ কেজি, ডিম, তেল")
        compose.onNodeWithTag("list_add").performClick()
        waitTag("list_item")
        compose.onAllNodesWithTag("list_item").onFirst().performScrollTo().performClick()
        compose.onNodeWithTag("turns_fill").performScrollTo().performClick()
        until { runBlocking { c.mess.view.first().board.let { it.turns.size == 14 && it.toBuy.size == 2 && it.notices.size == 1 } } }
        shot("board")
        compose.onNode(androidx.compose.ui.test.hasContentDescription("পেছনে")).performClick()
        tab("home")
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("board_card"))
        shot("home-board")

        // The same book on Rahim's phone, with the turn tomorrow and rent due today.
        val nm = context.getSystemService(android.app.NotificationManager::class.java)
        fun told() = org.robolectric.Shadows.shadowOf(nm).allNotifications
            .map { it.extras.getCharSequence("android.title").toString() + "|" + it.extras.getCharSequence("android.text") }.also { nm.cancelAll() }
        runBlocking {
            c.book.setBoard { it.setTurn(today.toEpochDay() + 1, rahim, today.toEpochDay()).copy(rentDay = today.dayOfMonth.coerceAtMost(28)) }
            c.settings.updateBook(c.settings.openFile()) { it.copy(role = "viewer", me = rahim) }
            nm.cancelAll()
            com.hisabbondhu.app.sync.MessReminders.newNotices(context, c)
            assertTrue("শুক্রবার বিশেষ খাবার" in told().single())
            com.hisabbondhu.app.sync.MessReminders.newNotices(context, c)
            assertEquals(emptyList<String>(), told()) // once only
            androidx.work.testing.TestListenableWorkerBuilder<com.hisabbondhu.app.sync.MessEveningWorker>(context).build().doWork()
            assertTrue("ডিম, তেল" in told().single())
            c.settings.updateBook(c.settings.openFile()) { it.copy(me = manager) } // owes 7,787 with this month's rent
            androidx.work.testing.TestListenableWorkerBuilder<com.hisabbondhu.app.sync.MessEveningWorker>(context).build().doWork()
            assertEquals(emptyList<String>(), told())
            if (today.dayOfMonth <= 28) {
                androidx.work.testing.TestListenableWorkerBuilder<com.hisabbondhu.app.sync.ReminderWorker>(context).build().doWork()
                assertTrue("৳" in told().single())
            }
        }
    }

    @Test fun mealEditorForAWeekAway() {
        val (_, rahim, _) = mess()
        val v = runBlocking { c.mess.view.first() }
        var saved: Pair<List<Long>, DayMeals>? = null
        compose.setContent {
            view = LocalView.current
            CompositionLocalProvider(LocalBengali provides true) {
                HisabTheme { MealEditor(v, v.members.first { it.id == rahim }, v.today, false) { days, meals -> saved = days to meals } }
            }
        }
        compose.onNodeWithTag("meals_off").performClick()
        repeat(6) { compose.onNodeWithTag("days").performScrollTo().performClick() }
        shot("meal-editor")
        compose.onNodeWithTag("meals_save").performScrollTo().performClick()
        assertEquals((v.today..v.today + 6).toList() to DayMeals.OFF, saved)
    }

    @Test fun sharesTheMonth() = runBlocking {
        val (_, rahim, sumon) = mess()
        val v = c.mess.view.first()
        val month = v.months.first()
        // 4,700 of bazar and 8,500 of rent; the results add up to what was spent and not yet paid in.
        assertEquals(470_000L, month.mealPool)
        assertEquals(250_000L, month.of(sumon)!!.fixedCost)
        assertEquals(200_000L, month.of(sumon)!!.advance)
        assertTrue(kotlin.math.abs(1_320_000L - 900_000 - 120_000 - month.accounts.sumOf { it.due }) <= 3)
        val text = MessText.forMember(context, v.name, month, month.of(rahim)!!)
        assertTrue(text, "রহিম" in text && "সবুজ মেস" in text)
        assertTrue("সুমন" in MessText.forGroup(context, v.name, month))
        save(MessPdf.bitmap(context, v.name, month), "mess-month")
        save(MessPdf.bitmap(context, v.name, month, month.of(rahim)), "mess-member")
        val (from, to) = Dates.range(Dates.month())
        ZipFile(Exporter.xlsx(context, c, from, to)).use { zip ->
            val meals = zip.getInputStream(zip.getEntry("xl/worksheets/sheet3.xml")).reader().readText()
            assertTrue("রহিম" in meals)
        }
    }
}
