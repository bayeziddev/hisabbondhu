package com.hisabbondhu.app.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.test.core.app.ApplicationProvider
import com.hisabbondhu.app.HisabApp
import com.hisabbondhu.app.TestHisabApp
import com.hisabbondhu.app.data.local.TxEntity
import com.hisabbondhu.app.data.local.TxRow
import com.hisabbondhu.app.domain.PayMethod
import com.hisabbondhu.app.domain.TxType
import com.hisabbondhu.app.ui.screens.tx.TxDetailScreen
import com.hisabbondhu.app.ui.screens.tx.TxEntryScreen
import com.hisabbondhu.app.ui.theme.HisabTheme
import com.hisabbondhu.app.util.PdfReceipt
import com.hisabbondhu.app.util.ReceiptData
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
import kotlin.math.ceil

/** Sells two products together on the real screens, then opens the saved memo; draws the receipt. */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestHisabApp::class, sdk = [34], qualifiers = "bn-w411dp-h891dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MemoScreenTest {
    @get:Rule val compose = createComposeRule()
    private val context: Context = ApplicationProvider.getApplicationContext()

    @OptIn(ExperimentalTestApi::class)
    @Test fun sellsTwoProductsTogether() {
        val c = (context as HisabApp).container
        runBlocking {
            c.ledger.saveProduct(null, "চিনি", null, null, null, "kg", 12_000, 13_500, 8_000, 0)
            c.ledger.saveProduct(null, "সাবান", null, null, null, "pcs", 3_800, 4_500, 60_000, 0)
        }
        lateinit var nav: NavHostController
        compose.setContent {
            CompositionLocalProvider(LocalBengali provides true) {
                HisabTheme {
                    nav = rememberNavController()
                    NavHost(nav, startDestination = "txNew/{type}") {
                        composable("txNew/{type}", arguments = listOf(androidx.navigation.navArgument("type") { defaultValue = "SALE" })) { TxEntryScreen(nav) }
                        composable("tx/{id}") { TxDetailScreen(nav) }
                    }
                }
            }
        }
        compose.onNodeWithText("পণ্য বাছাই করুন").performClick()
        compose.waitUntilAtLeastOneExists(hasText("চিনি"), 5_000)
        compose.onNodeWithText("চিনি").performClick()
        compose.onNodeWithTag("add_line").performScrollTo().performClick()
        compose.waitUntilAtLeastOneExists(hasText("সাবান"), 5_000)
        compose.onNodeWithText("সাবান").performClick()
        compose.waitUntilAtLeastOneExists(hasText("৳১৮০"), 5_000) // 135 + 45
        compose.onNodeWithText("সংরক্ষণ করুন").performClick()
        compose.waitUntilAtLeastOneExists(hasText("২টি পণ্য"), 5_000)

        val rows = runBlocking { c.db.dao().allTx() }
        assertEquals(listOf(13_500L, 4_500L), rows.sortedBy { it.createdAt }.map { it.totalPaisa })
        assertEquals(1, rows.map { it.memoId }.distinct().size)
        assertTrue(compose.onAllNodesWithText("রসিদ (PDF)").fetchSemanticsNodes().isNotEmpty())

        // The saved memo opens with both products, and cancelling warns that both go.
        compose.runOnUiThread { nav.navigate("tx/${rows.first().id}") { popUpTo(0) } }
        compose.waitUntilAtLeastOneExists(hasText("চিনি", substring = true), 5_000)
        compose.onNodeWithText("সাবান", substring = true).assertExists()
        compose.onNodeWithText("হিসাব বাতিল").performClick()
        compose.onNodeWithText("২টি পণ্যই", substring = true).assertExists()
    }

    @Test fun drawsReceipt() {
        fun row(name: String, unit: String, qty: Long, rate: Long, discount: Long, total: Long, paid: Long) = TxRow(
            TxEntity("t$name", TxType.SALE, "p", name, qty, rate, 0, discount, total, paid, PayMethod.CASH, null, null, 1_797_840_000_000, 1, "d", null, memoId = "3f2a9c10-0000"),
            "করিম ভাই", "01811223344", name, unit, false,
        )
        val data = ReceiptData(
            listOf(
                row("মিনিকেট চাল", "kg", 5_000, 6_800, 0, 34_000, 34_000),
                row("চিনি", "kg", 2_000, 13_500, 1_000, 26_000, 6_000),
            ),
            "রহিম জেনারেল স্টোর", "01712345678", "স্টেশন রোড, টাঙ্গাইল", 70_000,
        )
        val height = ceil(PdfReceipt.render(context, data, null)).toInt()
        val bitmap = Bitmap.createBitmap(PdfReceipt.WIDTH * 2, height * 2, Bitmap.Config.ARGB_8888)
        PdfReceipt.render(context, data, Canvas(bitmap).apply { scale(2f, 2f) })
        // Kept in build/ so the drawn receipt can be looked at.
        File("build/receipt-test.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue("height $height", height in 300..700)
    }
}
