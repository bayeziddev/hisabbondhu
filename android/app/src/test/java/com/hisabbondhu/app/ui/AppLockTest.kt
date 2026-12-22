package com.hisabbondhu.app.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.hisabbondhu.app.HisabApp
import com.hisabbondhu.app.TestHisabApp
import com.hisabbondhu.app.data.prefs.BusinessProfile
import com.hisabbondhu.app.data.prefs.LockSettings
import com.hisabbondhu.app.data.repo.AppLock
import com.hisabbondhu.app.data.repo.AppLock.Result
import com.hisabbondhu.app.ui.nav.LockedAppRoot
import com.hisabbondhu.app.ui.nav.StartState
import com.hisabbondhu.app.ui.theme.HisabTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = TestHisabApp::class, sdk = [34], qualifiers = "bn-w411dp-h891dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AppLockTest {
    @get:Rule val compose = createComposeRule()
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val c = (context as HisabApp).container
    private lateinit var view: View

    @Before fun clean() = runBlocking<Unit> { c.settings.clearAll() }

    private fun shot(name: String) = compose.runOnIdle {
        val root = view.rootView
        val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bitmap))
        File("build/screen-$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun pin(digits: String) = digits.forEach { compose.onNodeWithTag("pin_$it").performClick() }
    private fun waitTag(tag: String) = compose.waitUntilAtLeastOneExists(hasTestTag(tag), 5_000)
    private fun waitText(text: String) = compose.waitUntilAtLeastOneExists(hasText(text, substring = true), 5_000)

    @Test fun wrongPinsHaveToWaitLongerAndLonger() = runBlocking {
        var clock = 1_800_000_000_000L
        val lock = AppLock(c.settings, uptime = { clock }, now = { clock })
        lock.setPin("2580")
        val stored = c.settings.lock.first().pin!!
        // Only a salt and a hash, and another salt each time. (Not "does not contain 2580": random hex sometimes does.)
        assertTrue(stored, stored.matches(Regex("[0-9a-f]{32}:[0-9a-f]{40}")))
        lock.setPin("2580")
        assertNotEquals(stored, c.settings.lock.first().pin)
        assertEquals(Result.Right, lock.check("2580"))
        assertEquals((4 downTo 1).map { Result.Wrong(it) }, List(4) { lock.check("1111") })
        assertEquals(Result.Wait(30), lock.check("1111"))
        assertEquals("even the right PIN waits", Result.Wait(30), lock.check("2580"))
        clock += 30_000
        assertEquals(Result.Wait(60), lock.check("1111"))
        clock -= 100_000_000 // phone clock set back: never locked out for longer than five minutes
        assertEquals(Result.Wait(300), lock.check("2580"))
        clock += 300_000
        assertEquals(Result.Right, lock.check("2580"))
        assertEquals(Result.Wrong(4), lock.check("0000"))
        assertEquals(300_000L, AppLock.waitAfter(500))
    }

    @Test fun locksAfterThirtySecondsAway() = runBlocking {
        var clock = 0L
        val lock = AppLock(c.settings, uptime = { clock }, now = { clock })
        assertFalse("a fresh start is locked", lock.unlocked)
        lock.setPin("1234")
        assertTrue(lock.unlocked)
        lock.onAppHidden(); clock += 29_000; lock.onAppShown()
        assertTrue(lock.unlocked)
        lock.onAppHidden(); clock += 30_000; lock.onAppShown()
        assertFalse(lock.unlocked)
    }

    @Test fun setLockUnlockAndForget() {
        runBlocking {
            c.settings.saveAuth("u1", "a@b.c", "Rina", "01700000000", false, "access", "refresh")
            c.settings.saveBusiness(BusinessProfile("b1", "রিনার খাতা", "", "", "", "other", 0, 1, kind = "personal"), dirty = false)
        }
        compose.setContent {
            view = LocalView.current
            val lock by c.settings.lock.collectAsState(LockSettings())
            CompositionLocalProvider(LocalBengali provides true) {
                HisabTheme { LockedAppRoot(c, StartState.Main, lock) }
            }
        }
        waitTag("tab_more")
        compose.onNodeWithTag("tab_more").performClick()
        waitTag("nav_shared")
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("nav_lock"))
        compose.onNodeWithTag("nav_lock").performClick()
        waitTag("lock_on")
        compose.onNodeWithTag("lock_on").performClick()
        pin("2580"); waitText("একই PIN আবার দিন"); pin("2581")
        waitText("দুইবার একই PIN হয়নি")
        pin("2580"); waitText("একই PIN আবার দিন"); pin("2580")
        waitTag("lock_off")
        shot("lock-settings")

        lockNow()
        waitTag("lock_screen")
        compose.onNodeWithTag("lock_off").assertDoesNotExist()
        pin("1111"); waitText("আর ৪ বার")
        shot("lock-screen")
        pin("2580")
        waitTag("lock_off") // the same screen as before

        lockNow()
        waitTag("lock_screen")
        compose.onNodeWithText("PIN ভুলে গেছেন?").performScrollTo().performClick()
        compose.onNodeWithText("আবার লগইন করুন").performClick()
        compose.waitUntil(5_000) { runBlocking { !c.settings.lock.first().on } }
        runBlocking {
            assertNull(c.settings.currentAuth().refreshToken)
            assertEquals("the account that owns the data is still known", "u1", c.settings.dataOwner())
            assertEquals("b1", c.settings.currentBusiness()?.id)
        }
    }

    @Test fun halfWrittenEntryIsStillThereAfterUnlocking() {
        runBlocking {
            c.settings.saveBusiness(BusinessProfile("b1", "রিনার খাতা", "", "", "", "other", 0, 1, kind = "personal"), dirty = false)
            c.appLock.setPin("2580")
        }
        compose.setContent {
            view = LocalView.current
            val lock by c.settings.lock.collectAsState(LockSettings())
            CompositionLocalProvider(LocalBengali provides true) {
                HisabTheme { LockedAppRoot(c, StartState.Main, lock) }
            }
        }
        waitTag("qa_expense")
        compose.onNodeWithTag("qa_expense").performClick()
        waitText("সংরক্ষণ করুন")
        compose.onNodeWithTag("amount").performTextInput("345")
        lockNow()
        waitTag("lock_screen")
        pin("2580")
        waitTag("amount")
        compose.onNodeWithTag("amount").assert(hasText("345", substring = true).or(hasText("৩৪৫", substring = true)))
    }

    /** What a long time in the background does. */
    private fun lockNow() = compose.runOnUiThread { c.appLock.lock() }
}
