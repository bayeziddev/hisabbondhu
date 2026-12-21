package com.hisabbondhu.app.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.hisabbondhu.app.HisabApp
import com.hisabbondhu.app.MainActivity
import com.hisabbondhu.app.R
import com.hisabbondhu.app.TestHisabApp
import com.hisabbondhu.app.data.prefs.BookSlot
import com.hisabbondhu.app.data.prefs.BusinessProfile
import com.hisabbondhu.app.data.repo.TxDraft
import com.hisabbondhu.app.domain.TxType
import com.hisabbondhu.app.ui.nav.AppRoot
import com.hisabbondhu.app.ui.nav.StartState
import com.hisabbondhu.app.ui.screens.books.BookList
import com.hisabbondhu.app.ui.theme.HisabTheme
import com.hisabbondhu.app.widget.QuickEntryWidget
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Making a second book, and going back and forth between a shop and a personal book. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = TestHisabApp::class, sdk = [34], qualifiers = "bn-w411dp-h891dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BooksScreenTest {
    @get:Rule val compose = createComposeRule()
    private val c = ApplicationProvider.getApplicationContext<HisabApp>().container
    private lateinit var view: View

    @Before fun clean() = runBlocking {
        c.settings.clearAll()
        c.settings.saveBusiness(BusinessProfile("s1", "রহিম স্টোর", "", "", "", "other", 0, updatedAt = 1), dirty = false)
    }

    private fun shot(name: String) = compose.runOnIdle {
        val root = view.rootView
        val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bitmap))
        File("build/screen-$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun waitTag(tag: String) = compose.waitUntilAtLeastOneExists(hasTestTag(tag), 5_000)
    private fun waitText(text: String) = compose.waitUntilAtLeastOneExists(hasText(text, substring = true), 5_000)

    @Test fun secondBookOpensAndTheFirstIsStillThere() {
        runBlocking { c.ledger.addTransaction(TxDraft(TxType.SALE, totalPaisa = 77_700, paidPaisa = 77_700)) }
        compose.setContent {
            view = LocalView.current
            CompositionLocalProvider(LocalBengali provides true) { HisabTheme { AppRoot(c, StartState.Main) } }
        }
        waitTag("tab_products")
        waitText("৭৭৭")
        shot("home-books")
        compose.onNodeWithTag("title_button").performClick()
        waitTag("book_new")
        compose.onNodeWithTag("book_new").performClick()
        waitTag("kind_personal")
        shot("book-new")
        compose.onNodeWithTag("kind_personal").performClick()
        compose.onNodeWithTag("setup_name").performTextInput("নিজের খরচ")
        compose.onNodeWithTag("setup_save").performClick()

        waitText("নিজের খরচ")
        waitTag("tab_home")
        compose.onNodeWithTag("tab_products").assertDoesNotExist() // a personal book has no stock
        assertEquals(0, runBlocking { c.db.dao().allTx() }.size)
        runBlocking { c.ledger.addTransaction(TxDraft(TxType.EXPENSE, totalPaisa = 5_500, paidPaisa = 5_500)) }

        compose.onNodeWithTag("title_button").performClick()
        waitTag("book_s1")
        compose.onNodeWithTag("book_s1").performClick()
        waitTag("tab_products")
        waitText("৭৭৭")
        assertEquals(listOf(77_700L), runBlocking { c.db.dao().allTx() }.map { it.totalPaisa })
    }

    @Test fun widgetFollowsTheBookAndOpensANewEntry() {
        val app = ApplicationProvider.getApplicationContext<HisabApp>()
        val parent = android.widget.FrameLayout(app)
        fun widget() = runBlocking { QuickEntryWidget.views(app) }.apply(app, parent)
        fun View.label(id: Int) = findViewById<android.widget.TextView>(id).text.toString()
        assertEquals("বিক্রি", widget().label(R.id.widget_second_text))
        runBlocking { c.books.add(BusinessProfile("p1", "নিজের খরচ", "", "", "", "other", 0, 1, kind = "personal")) }
        val views = widget()
        assertEquals(listOf("নিজের খরচ", "খরচ", "আয়"), listOf(R.id.widget_title, R.id.widget_expense_text, R.id.widget_second_text).map { views.label(it) })
        val d = app.resources.displayMetrics.density
        views.measure(View.MeasureSpec.makeMeasureSpec((250 * d).toInt(), View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec((90 * d).toInt(), View.MeasureSpec.EXACTLY))
        views.layout(0, 0, views.measuredWidth, views.measuredHeight)
        val bitmap = Bitmap.createBitmap(views.width, views.height, Bitmap.Config.ARGB_8888)
        views.draw(Canvas(bitmap))
        File("build/screen-widget.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }

        views.findViewById<View>(R.id.widget_expense).performClick()
        val intent = shadowOf(app).nextStartedActivity
        assertEquals(TxType.EXPENSE.name, intent.getStringExtra(MainActivity.EXTRA_NEW_ENTRY))

        c.entryToOpen.value = TxType.EXPENSE // what MainActivity does with it
        compose.setContent { CompositionLocalProvider(LocalBengali provides true) { HisabTheme { AppRoot(c, StartState.Main) } } }
        waitText("সংরক্ষণ করুন")
        assertEquals(null, c.entryToOpen.value)
    }

    @Test fun listOfBooks() {
        compose.setContent {
            view = LocalView.current
            CompositionLocalProvider(LocalBengali provides true) {
                HisabTheme {
                    BookList(
                        listOf(
                            BookSlot(BusinessProfile("s1", "রহিম স্টোর", "", "", "", "other", 0, 1)),
                            BookSlot(BusinessProfile("p1", "নিজের খরচ", "", "", "", "other", 0, 1, kind = "personal"), "b.db"),
                        ),
                        "b.db", {}, {},
                    )
                }
            }
        }
        compose.onNodeWithTag("book_p1").assertExists()
        shot("books")
    }
}
