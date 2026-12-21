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
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.hisabbondhu.app.AppContainer
import com.hisabbondhu.app.HisabApp
import com.hisabbondhu.app.TestHisabApp
import com.hisabbondhu.app.core.Dates
import com.hisabbondhu.app.data.local.BookDatabases
import com.hisabbondhu.app.data.prefs.BusinessProfile
import com.hisabbondhu.app.data.remote.AppJson
import com.hisabbondhu.app.data.remote.HisabApi
import com.hisabbondhu.app.data.repo.SharedRepository
import com.hisabbondhu.app.data.repo.SyncEngine
import com.hisabbondhu.app.data.repo.TxDraft
import com.hisabbondhu.app.domain.PartyType
import com.hisabbondhu.app.domain.TxType
import com.hisabbondhu.app.ui.nav.AppRoot
import com.hisabbondhu.app.ui.nav.StartState
import com.hisabbondhu.app.ui.theme.HisabTheme
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

/** Connected ledger from both sides: the customer who reads, the shop that shares. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = TestHisabApp::class, sdk = [34], qualifiers = "bn-w411dp-h891dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SharedLedgerScreenTest {
    @get:Rule val compose = createComposeRule()
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val c = (context as HisabApp).container
    private val dir = File(context.cacheDir, "shared")
    private lateinit var view: View

    @Volatile private var answer: (String) -> Pair<Int, String> = { 200 to "{}" }
    private val calls = CopyOnWriteArrayList<String>()
    private val server = MockWebServer().apply {
        dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val call = "${request.method} ${request.path!!.removePrefix("/v1/")}"
                calls += call
                val (status, body) = answer(call)
                return MockResponse().setResponseCode(status).setHeader("Content-Type", "application/json").setBody(body)
            }
        }
    }

    @Before fun setUp() = runBlocking {
        val api = Retrofit.Builder().baseUrl(server.url("/"))
            .addConverterFactory(AppJson.asConverterFactory("application/json".toMediaType())).build().create(HisabApi::class.java)
        // The app's own databases: a second connection to the same file would wait for the first.
        val databases = AppContainer::class.java.getDeclaredField("databases").apply { isAccessible = true }.get(c) as BookDatabases
        val shared = SharedRepository(api, c.settings, SyncEngine(databases, c.settings, api), dir)
        AppContainer::class.java.getDeclaredField("shared").apply { isAccessible = true }.set(c, shared)
        c.settings.saveAuth("u1", "a@b.c", "করিম", "01812345678", false, "t", "r")
        dir.deleteRecursively()
        Unit
    }

    @After fun stop() = server.shutdown()

    private fun book(kind: String, name: String) = runBlocking {
        c.settings.saveBusiness(BusinessProfile("b1", name, "", "", "", "other", 0, updatedAt = 1, kind = kind), dirty = false)
    }

    private fun show() = compose.setContent {
        view = LocalView.current
        CompositionLocalProvider(LocalBengali provides true) { HisabTheme { AppRoot(c, StartState.Main) } }
    }

    private fun shot(name: String) = compose.runOnIdle {
        val root = view.rootView
        val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bitmap))
        File("build/screen-$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun waitTag(tag: String) = compose.waitUntilAtLeastOneExists(hasTestTag(tag), 5_000)
    private fun waitFor(text: String) = compose.waitUntilAtLeastOneExists(hasText(text, substring = true), 5_000)

    /** Buttons wait while a request runs; tap like a person would, until it is sent. */
    private fun tap(tag: String, call: String) = compose.waitUntil(call + " " + calls, 5_000) {
        compose.waitForIdle()
        if (call !in calls) runCatching { compose.onNodeWithTag(tag).performClick() }
        call in calls
    }

    @Test fun customerFromAnInvitationSeesTheAccount() {
        book("personal", "করিমের খাতা")
        runBlocking { c.settings.setKhataFromInstall("K7M2QX") }
        val day = Dates.now() - 86_400_000L
        val head = """"id":"s1","name":"মা স্টোর","phone":"01711111111","synced_at":$day,"balance_paisa":23000,"opening_paisa":10000"""
        val entries = """[{"id":"e4","type":"SALE","total_paisa":9900,"paid_paisa":0,"delta_paisa":9900,"occurred_at":$day,"cancelled":true},
            {"id":"e2","type":"PAYMENT_IN","total_paisa":12000,"paid_paisa":12000,"delta_paisa":-12000,"occurred_at":$day},
            {"id":"e1","type":"SALE","product":"চাল","unit":"kg","qty_milli":5000,"total_paisa":30000,"paid_paisa":5000,"delta_paisa":25000,"occurred_at":$day}]"""
        var shared = false
        answer = { call ->
            when (call) {
                "POST shared/join" -> { shared = true; 200 to """{"id":"s1","name":"মা স্টোর"}""" }
                "GET shared" -> 200 to """{"ledgers":[${if (shared) "{$head}" else ""}]}"""
                "GET shared/s1" -> if (shared) 200 to """{$head,"entries":$entries}""" else 404 to """{"error":"share_not_found"}"""
                else -> 200 to """{"ok":true}"""
            }
        }
        show()
        waitFor("K7M2QX") // opens by itself, the code already there
        shot("shared-join")
        assertNull(runBlocking { c.settings.khataFromInstall.first() })
        tap("shared_join", "POST shared/join")
        waitTag("shared_balance")
        waitFor("আপনি দেবেন")
        waitFor("চাল ৫")
        waitFor("টাকা দিয়েছেন")
        waitTag("shared_opening")
        shot("shared-ledger")
        assertEquals(23_000L, runBlocking { c.shared.saved("s1") }!!.balancePaisa) // for when there is no internet

        shared = false // the shop ends it
        compose.onNode(androidx.compose.ui.test.hasContentDescription("পেছনে")).performClick()
        waitTag("shared_code")
        compose.waitUntil(5_000) { calls.count { it == "GET shared" } >= 2 }
        assertTrue(runCatching { runBlocking { c.shared.ledger("s1") } }.isFailure)
        assertNull(runBlocking { c.shared.saved("s1") })
        assertNull(runBlocking { c.shared.savedLedgers() })
    }

    @Test fun shopMakesACodeAndSeesWhoUsesIt() {
        book("shop", "মা স্টোর")
        val party = runBlocking {
            c.ledger.saveParty(null, PartyType.CUSTOMER, "করিম", "01812345678", null, null, 0)
                .also { c.ledger.addTransaction(TxDraft(TxType.SALE, it, totalPaisa = 30_000, paidPaisa = 0)) }
        }
        var state = 404 to """{"error":"party_not_found"}"""
        answer = { call ->
            when {
                call == "POST businesses/link" -> 201 to """{"id":"b1","name":"মা স্টোর","type":"other","updated_at":1}"""
                call == "GET businesses" -> 200 to """{"businesses":[{"id":"b1","name":"মা স্টোর","type":"other","updated_at":1}]}"""
                call.endsWith("sync/push") -> 200 to """{"ok":true,"rejected":[]}"""
                call.endsWith("sync/pull") -> 200 to """{"parties":[],"products":[],"transactions":[],"cursors":{"parties":0,"products":0,"transactions":0},"has_more":false}"""
                call == "PUT shared/party/b1/$party" -> { state = 200 to """{"id":"s1","code":"K7M2QX","share_url":"https://x.y/z"}"""; state }
                call == "GET shared/party/b1/$party" -> state
                call == "DELETE shared/s1" -> { state = 200 to """{"id":null}"""; 200 to """{"ok":true}""" }
                else -> 200 to """{"ok":true}"""
            }
        }
        show()
        waitTag("tab_parties")
        compose.onNodeWithTag("tab_parties").performClick()
        waitFor("করিম")
        compose.onNodeWithText("করিম").performClick()
        waitTag("share_ledger")
        shot("party-share")
        compose.onNodeWithTag("share_ledger").performClick()
        waitTag("share_make")
        compose.waitUntil(5_000) { calls.any { it.startsWith("GET shared/party") } }
        compose.waitForIdle()
        compose.onNodeWithTag("shared_error").assertDoesNotExist() // not on the server yet is no error here
        tap("share_make", "PUT shared/party/b1/$party")
        waitTag("share_code")
        assertTrue(calls.indexOfFirst { it.endsWith("sync/push") } in 0 until calls.indexOf("PUT shared/party/b1/$party")) // the customer goes first
        shot("share-code")
        state = 200 to """{"id":"s1","code":null,"joined_at":${Dates.now()},"name":"করিম মিয়া","phone":"01812345678"}"""
        compose.onNode(androidx.compose.ui.test.hasContentDescription("পেছনে")).performClick()
        waitTag("share_ledger")
        compose.onNodeWithTag("share_ledger").performClick()
        waitTag("share_name")
        waitFor("করিম মিয়া")
        shot("share-on")
        tap("share_stop", "DELETE shared/s1")
        waitTag("share_make")
    }

    @Test fun aWrongCodeIsExplained() {
        book("personal", "করিমের খাতা")
        answer = { call -> if (call == "POST shared/join") 404 to """{"error":"code_not_found"}""" else 200 to "{}" }
        show()
        waitTag("tab_more")
        compose.onNodeWithTag("tab_more").performClick()
        waitTag("nav_shared")
        compose.onNodeWithTag("nav_shared").performClick()
        waitTag("shared_code")
        compose.onNodeWithTag("shared_code").performTextInput("abc-234")
        tap("shared_join", "POST shared/join")
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("shared_code"))
        waitTag("shared_error")
        waitFor("কোডটি কাজ করছে না")
    }
}
