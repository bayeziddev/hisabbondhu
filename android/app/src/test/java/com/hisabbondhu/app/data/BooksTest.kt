package com.hisabbondhu.app.data

import androidx.test.core.app.ApplicationProvider
import com.hisabbondhu.app.HisabApp
import com.hisabbondhu.app.TestHisabApp
import com.hisabbondhu.app.data.local.BookDatabases
import com.hisabbondhu.app.data.prefs.BookSlot
import com.hisabbondhu.app.data.prefs.BusinessProfile
import com.hisabbondhu.app.data.remote.AppJson
import com.hisabbondhu.app.data.remote.HisabApi
import com.hisabbondhu.app.data.remote.dto.BusinessDto
import com.hisabbondhu.app.data.remote.dto.BusinessListResponse
import com.hisabbondhu.app.data.remote.dto.Cursors
import com.hisabbondhu.app.data.remote.dto.PullResponse
import com.hisabbondhu.app.data.remote.dto.PushRequest
import com.hisabbondhu.app.data.repo.BooksRepository
import com.hisabbondhu.app.data.repo.LedgerRepository
import com.hisabbondhu.app.data.repo.SyncEngine
import com.hisabbondhu.app.data.repo.SyncOutcome
import com.hisabbondhu.app.data.repo.TxDraft
import com.hisabbondhu.app.domain.SyncState
import com.hisabbondhu.app.domain.TxType
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

/** Several books on one phone: entries never mix, and each one syncs to its own book on the server. */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestHisabApp::class, sdk = [34])
class BooksTest {
    private val app = ApplicationProvider.getApplicationContext<HisabApp>()
    private val settings = app.container.settings
    private val databases = BookDatabases(app)

    /** The account on the server: its books, and how many entries each one received. */
    private val account = linkedMapOf<String, BusinessDto>()
    private val received = mutableMapOf<String, Int>()
    private var refuse: String? = null

    private val server = MockWebServer().apply {
        dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = synchronized(account) { answer(request) }
        }
    }
    private val api = Retrofit.Builder().baseUrl(server.url("/"))
        .addConverterFactory(AppJson.asConverterFactory("application/json".toMediaType()))
        .build().create(HisabApi::class.java)
    private val engine = SyncEngine(databases, settings, api)
    private val books = BooksRepository(databases, settings, api, engine) {}

    private fun json(body: String) = MockResponse().setHeader("Content-Type", "application/json").setBody(body)
    private fun error(status: Int, code: String) = json("""{"error":"$code"}""").setResponseCode(status)

    private fun answer(r: RecordedRequest): MockResponse {
        val path = r.path!!.removePrefix("/v1/businesses").trim('/')
        val id = path.substringBefore('/')
        fun body() = AppJson.decodeFromString<BusinessDto>(r.body.readUtf8())
        fun make(dto: BusinessDto) = json(AppJson.encodeToString(dto.also { account[it.id] = it })).setResponseCode(201)
        return when {
            r.method == "GET" -> json(AppJson.encodeToString(BusinessListResponse(account.values.toList())))
            path == "link" -> account.values.firstOrNull()?.let { json(AppJson.encodeToString(it)) } ?: make(body())
            r.method == "POST" && path == "" -> make(body())
            id !in account -> error(404, "business_not_found")
            id == refuse -> error(403, "forbidden")
            r.method == "DELETE" -> { account.remove(id); json("""{"ok":true}""") }
            r.method == "PUT" -> json(AppJson.encodeToString(body().also { account[id] = it }))
            path.endsWith("push") -> {
                received[id] = (received[id] ?: 0) + AppJson.decodeFromString<PushRequest>(r.body.readUtf8()).transactions.size
                json("""{"ok":true}""")
            }
            else -> json(AppJson.encodeToString(PullResponse(business = account[id], cursors = Cursors(0, 0, 0))))
        }
    }

    private fun profile(id: String, name: String = id, kind: String = "shop") = BusinessProfile(id, name, "", "", "", "other", 0, updatedAt = 1, kind = kind)

    private suspend fun write(file: String, paisa: Long) =
        LedgerRepository(databases[file], settings) {}.addTransaction(TxDraft(TxType.EXPENSE, totalPaisa = paisa, paidPaisa = paisa))

    private suspend fun ids() = settings.allBooks().map { it.profile.id }

    @Before fun signedIn() = runBlocking {
        settings.clearAll()
        databases.clear(BookSlot.MAIN_FILE)
        settings.saveAuth("u", "a@example.com", "A", "+8801700000000", false, "a", "r")
        settings.saveBusiness(profile("shop"), dirty = true)
    }

    @After fun close() = server.shutdown()

    @Test fun booksStayApartAndEachSyncsToItsOwn() = runBlocking {
        write(BookSlot.MAIN_FILE, 100)
        books.add(profile("home", kind = "personal"))
        val home = settings.openFile()
        assertEquals("home", settings.currentBusiness()!!.id)
        write(home, 200)
        write(home, 300)
        assertEquals(listOf(100L), databases[BookSlot.MAIN_FILE].dao().allTx().map { it.totalPaisa })

        assertEquals(SyncOutcome.Success, engine.syncOnce())
        assertEquals(mapOf("shop" to 1, "home" to 2), received)
        assertEquals("personal", account["home"]!!.kind)
        assertTrue(settings.allBooks().all { it.linked && !it.dirty })

        // Back to the first book: the profile and the order are as before.
        books.open(BookSlot.MAIN_FILE)
        assertEquals("shop", settings.currentBusiness()!!.id)
        assertEquals(listOf("shop", "home"), ids())
        engine.syncOnce()
        assertEquals(mapOf("shop" to 1, "home" to 2), received) // nothing is sent twice
    }

    @Test fun bookOfAnotherPhoneAppearsAndADeletedOneGoes() = runBlocking {
        engine.syncOnce()
        account["home"] = BusinessDto("home", "Home", kind = "personal", updatedAt = 5)
        engine.refreshBooks()
        assertEquals(listOf("shop", "home"), ids())
        assertEquals("shop", settings.currentBusiness()!!.id)

        val home = settings.allBooks().last().file
        books.open(home)
        write(home, 500)
        account.remove("home") // deleted on the other phone while it is open here
        assertEquals(SyncOutcome.Success, engine.syncOnce())
        assertEquals(listOf("shop"), ids())
        assertEquals("shop", settings.currentBusiness()!!.id)
        assertTrue(databases[home].dao().allTx().isEmpty())
    }

    @Test fun oneRefusedBookDoesNotStopTheOthers() = runBlocking {
        books.add(profile("home"))
        engine.syncOnce()
        write(BookSlot.MAIN_FILE, 100)
        write(settings.openFile(), 100)
        refuse = "shop"
        assertEquals(SyncOutcome.Failure("forbidden", retryable = false), engine.syncOnce())
        assertEquals(mapOf("home" to 1), received)
        assertEquals(SyncState.PENDING, databases[BookSlot.MAIN_FILE].dao().allTx().single().syncState)
    }

    @Test fun deletingABookLeavesTheOther() = runBlocking {
        write(BookSlot.MAIN_FILE, 100)
        books.add(profile("home"))
        engine.syncOnce()
        val home = settings.openFile()
        write(home, 200)
        books.delete(home)
        assertEquals(listOf("shop"), ids())
        assertEquals(setOf("shop"), account.keys)
        assertTrue(databases[home].dao().allTx().isEmpty())
        assertEquals(1, databases[BookSlot.MAIN_FILE].dao().allTx().size)
        assertFalse(settings.removeBook(BookSlot.MAIN_FILE)) // the last one stays
    }

    /** Written offline on a phone whose account already has a book: goes into that book, as before. */
    @Test fun firstBookJoinsTheAccountsOwn() = runBlocking {
        account["old"] = BusinessDto("old", "Old", updatedAt = 9)
        write(BookSlot.MAIN_FILE, 100)
        assertEquals(SyncOutcome.Success, engine.syncOnce())
        assertEquals(listOf("old"), ids())
        assertEquals(mapOf("old" to 1), received)
    }
}
