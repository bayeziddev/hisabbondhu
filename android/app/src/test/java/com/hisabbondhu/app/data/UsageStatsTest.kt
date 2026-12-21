package com.hisabbondhu.app.data

import androidx.test.core.app.ApplicationProvider
import com.hisabbondhu.app.HisabApp
import com.hisabbondhu.app.TestHisabApp
import com.hisabbondhu.app.data.remote.dto.UsageRequest
import com.hisabbondhu.app.data.repo.UsageStats
import com.hisabbondhu.app.domain.TxType
import com.hisabbondhu.app.ui.nav.Routes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(application = TestHisabApp::class, sdk = [34])
class UsageStatsTest {
    private val settings = ApplicationProvider.getApplicationContext<HisabApp>().container.settings
    private val crash = File.createTempFile("crash", ".txt").apply { delete() }
    private val sent = mutableListOf<UsageRequest>()
    private var online = true

    private fun stats() = UsageStats(
        settings,
        send = { if (online) sent += it else throw IOException("offline") },
        scope = CoroutineScope(Dispatchers.Unconfined),
        crashFile = crash,
        canSend = true,
    )

    @Before fun clean() = runBlocking<Unit> {
        settings.clearAll()
        settings.setUsageEnabled(true)
    }

    @Test fun sendsTotalsOnceADayAndKeepsThemWhileOffline() = runBlocking {
        val stats = stats()
        stats.screen(Routes.PARTY)
        stats.screen(Routes.TX_NEW)
        stats.saved(TxType.PAYMENT_IN, 1)
        stats.saved(TxType.SALE, 3)
        online = false
        runCatching { stats.sendIfDue() }
        online = true
        crash.writeText("1.1.0-debug\n30\njava.lang.Error\n  at a.b(c:1)")
        stats().sendIfDue() // a fresh start of the app
        val expected = mapOf("screen_party" to 1, "screen_tx_new" to 1, "save_payment_in" to 1, "save_sale" to 1, "save_several_products" to 1)
        assertEquals(expected, sent.single().events)
        // The server accepts only names of this form.
        assertTrue(expected.keys.all { Regex("[a-z][a-z_]{1,39}").matches(it) })
        assertEquals("1.1.0", sent.single().crash!!.appVersion)
        assertFalse(crash.exists())

        stats.count("app_open")
        stats.sendIfDue()
        assertEquals("not twice on one day", 1, sent.size)
        assertEquals(mapOf("app_open" to 1), settings.usage())
    }

    @Test fun switchedOffSendsNothing() = runBlocking {
        settings.setUsageEnabled(false)
        val stats = stats()
        stats.count("app_open")
        crash.writeText("1.2.0\n30\nx")
        stats.sendIfDue()
        assertTrue(sent.isEmpty() && settings.usage().isEmpty())
        assertFalse(crash.exists())
    }

    @Test fun crashTraceHasNoMessages() {
        val trace = UsageStats.trace(IllegalStateException("Karim owes 500", IllegalArgumentException("01712345678")))
        assertFalse("Karim" in trace || "01712345678" in trace)
        assertTrue(trace.startsWith("java.lang.IllegalStateException\n  at "))
        assertTrue("Caused by: java.lang.IllegalArgumentException" in trace)
        assertNull(Regex(".{8001}", RegexOption.DOT_MATCHES_ALL).find(trace))
    }
}
