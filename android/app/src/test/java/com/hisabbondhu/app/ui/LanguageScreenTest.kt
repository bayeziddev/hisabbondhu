package com.hisabbondhu.app.ui

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.hisabbondhu.app.HisabApp
import com.hisabbondhu.app.TestHisabApp
import com.hisabbondhu.app.data.prefs.BusinessProfile
import com.hisabbondhu.app.ui.screens.onboarding.LanguageScreen
import com.hisabbondhu.app.ui.theme.HisabTheme
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = TestHisabApp::class, sdk = [34], qualifiers = "en-w411dp-h891dp")
class LanguageScreenTest {
    @get:Rule val compose = createComposeRule()

    private val c = (ApplicationProvider.getApplicationContext<Context>() as HisabApp).container

    /** An English phone, Bangla chosen: the screen goes away as soon as the choice is saved, the language must still change. */
    @Test fun choiceIsAppliedAlthoughTheScreenGoesAway() {
        var shown by mutableStateOf(true)
        var applied: String? = null
        compose.setContent { HisabTheme { if (shown) LanguageScreen(applyLanguage = { applied = it }) } }
        compose.onNodeWithTag("lang_start").performScrollTo()
        // Something else is being saved, so the choice has to wait its turn; meanwhile the screen goes.
        val file = runBlocking {
            c.settings.saveBusiness(BusinessProfile("s1", "Shop", "", "", "", "other", 0, updatedAt = 1), dirty = false)
            c.settings.openFile()
        }
        val busy = CountDownLatch(1)
        val go = CountDownLatch(1)
        c.appScope.launch { c.settings.updateBook(file) { busy.countDown(); go.await(5, TimeUnit.SECONDS); it } }
        busy.await(5, TimeUnit.SECONDS)
        compose.onNodeWithTag("lang_start").performClick()
        compose.runOnUiThread { shown = false }
        compose.waitForIdle()
        go.countDown()
        compose.waitUntil(5_000) { applied == "bn" && runBlocking { c.settings.languageChosen.first() } }
    }
}
