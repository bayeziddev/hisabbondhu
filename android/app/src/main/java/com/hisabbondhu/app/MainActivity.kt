package com.hisabbondhu.app

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hisabbondhu.app.data.prefs.LockSettings
import com.hisabbondhu.app.domain.TxType
import com.hisabbondhu.app.ui.LocalBengali
import com.hisabbondhu.app.ui.nav.LockedAppRoot
import com.hisabbondhu.app.ui.nav.StartState
import com.hisabbondhu.app.ui.theme.HisabTheme
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

@OptIn(ExperimentalComposeUiApi::class)
class MainActivity : AppCompatActivity() {

    @Volatile private var ready = false

    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        splash.setKeepOnScreenCondition { !ready }

        val container = (application as HisabApp).container
        if (savedInstanceState == null) follow(intent)
        val startFlow = combine(
            container.settings.languageChosen,
            container.settings.auth,
            container.settings.onboardingDone,
        ) { lang, auth, done ->
            when {
                !lang -> StartState.Language
                !auth.loggedIn -> StartState.Auth
                !auth.profileComplete -> StartState.Profile
                !done -> StartState.Setup
                else -> StartState.Main
            }
        }

        setContent {
            val bengali = LocalConfiguration.current.locales[0].language == "bn"
            val start by startFlow.collectAsStateWithLifecycle<StartState?>(initialValue = null)
            val lock by container.settings.lock.collectAsStateWithLifecycle<LockSettings?>(initialValue = null)
            LaunchedEffect(start, lock) { if (start != null && lock != null) ready = true }
            LaunchedEffect(lock?.on) { hideFromRecents(lock?.on == true) }
            CompositionLocalProvider(LocalBengali provides bengali) {
                HisabTheme {
                    // testTagsAsResourceId lets UI tests / screenshot automation find elements by tag.
                    Box(Modifier.fillMaxSize().semantics { testTagsAsResourceId = true }) {
                        val s = start
                        val l = lock
                        if (s != null && l != null) LockedAppRoot(container, s, l)
                    }
                }
            }
        }
    }

    /** The app was already open (singleTask). */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        follow(intent)
    }

    /** A tapped reminder opens the book it is about; the home screen widget opens a new entry. */
    private fun follow(intent: Intent) {
        val container = (application as HisabApp).container
        val file = intent.getStringExtra(EXTRA_BOOK)
        val type = TxType.entries.firstOrNull { it.name == intent.getStringExtra(EXTRA_NEW_ENTRY) }
        if (file != null) container.appScope.launch { container.books.open(file) }
        if (type != null) container.entryToOpen.value = type
    }

    companion object {
        const val EXTRA_BOOK = "book"
        const val EXTRA_NEW_ENTRY = "new_entry"
    }

    /** With the app lock on, the recent-apps picture must not show the accounts. Before Android 13 this also blocks screenshots. */
    private fun hideFromRecents(hide: Boolean) {
        when {
            Build.VERSION.SDK_INT >= 33 -> setRecentsScreenshotEnabled(!hide)
            hide -> window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            else -> window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }
}
