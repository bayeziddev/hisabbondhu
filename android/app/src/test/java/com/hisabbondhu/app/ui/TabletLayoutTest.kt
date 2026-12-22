package com.hisabbondhu.app.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.hisabbondhu.app.HisabApp
import com.hisabbondhu.app.TestHisabApp
import com.hisabbondhu.app.data.prefs.BusinessProfile
import com.hisabbondhu.app.data.repo.TxDraft
import com.hisabbondhu.app.domain.PartyType
import com.hisabbondhu.app.domain.TxType
import com.hisabbondhu.app.ui.nav.AppRoot
import com.hisabbondhu.app.ui.nav.StartState
import com.hisabbondhu.app.ui.theme.HisabTheme
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Wide screens: tabs at the side, content in a column in the middle. Phones keep the bar at the bottom. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = TestHisabApp::class, sdk = [34], qualifiers = "bn-w1280dp-h800dp-land-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TabletLayoutTest {
    @get:Rule val compose = createComposeRule()
    private val c = (ApplicationProvider.getApplicationContext<Context>() as HisabApp).container
    private lateinit var view: View

    @Before fun data() = runBlocking {
        c.settings.clearAll()
        c.settings.saveBusiness(BusinessProfile("s1", "রহিম স্টোর", "", "", "", "other", 0, updatedAt = 1), dirty = false)
        c.ledger.saveParty(null, PartyType.CUSTOMER, "করিম", "01812345678", null, null, 0)
            .also { c.ledger.addTransaction(TxDraft(TxType.SALE, it, totalPaisa = 30_000, paidPaisa = 0)) }
        Unit
    }

    private fun show(start: StartState = StartState.Main) = compose.setContent {
        view = LocalView.current
        CompositionLocalProvider(LocalBengali provides true) { HisabTheme { AppRoot(c, start) } }
    }

    private fun shot(name: String) = compose.runOnIdle {
        val root = view.rootView
        val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bitmap))
        File("build/screen-$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun waitTag(tag: String) = compose.waitUntilAtLeastOneExists(hasTestTag(tag), 5_000)

    @Test fun tabletHasTabsAtTheSide() {
        show()
        waitTag("title_button")
        shot("tab-home")
        listOf("home", "parties", "products", "reports", "more").forEach { compose.onNodeWithTag("tab_$it").assertIsDisplayed() }
        val tab = compose.onNodeWithTag("tab_more").getUnclippedBoundsInRoot()
        assertTrue("$tab", tab.right < 120.dp)
        assertTrue(compose.onNodeWithTag("title_button").getUnclippedBoundsInRoot().left > 200.dp) // in the middle
        compose.onNodeWithTag("tab_parties").performClick()
        compose.waitForIdle()
        shot("tab-parties")
        compose.onNodeWithTag("tab_more").performClick()
        waitTag("nav_shared")
        val row = compose.onNodeWithTag("nav_shared").getUnclippedBoundsInRoot()
        assertTrue("$row", row.right - row.left <= 840.dp)
        shot("tab-more")
    }

    @Test fun formBeforeTheFirstBookIsNarrow() {
        show(StartState.Setup)
        waitTag("setup_name")
        val field = compose.onNodeWithTag("setup_name").getUnclippedBoundsInRoot()
        assertTrue("$field", field.right - field.left <= 600.dp && field.left > 300.dp)
        shot("tab-setup")
    }

    @Test @Config(qualifiers = "bn-w800dp-h360dp-land-mdpi")
    fun phoneOnItsSideReachesEveryTab() {
        show()
        waitTag("side_tabs")
        shot("tab-landscape")
        listOf("home", "parties", "products", "reports", "more").forEach { compose.onNodeWithTag("tab_$it").assertIsDisplayed() }
    }

    @Test @Config(qualifiers = "bn-w411dp-h891dp-port-mdpi")
    fun phoneKeepsTheBarAtTheBottom() {
        show()
        waitTag("tab_more")
        compose.onNodeWithTag("side_tabs").assertDoesNotExist()
        assertTrue(compose.onNodeWithTag("tab_more").getUnclippedBoundsInRoot().top > 700.dp)
    }
}
