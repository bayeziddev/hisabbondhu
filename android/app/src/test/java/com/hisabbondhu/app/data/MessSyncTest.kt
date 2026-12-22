package com.hisabbondhu.app.data

import androidx.test.core.app.ApplicationProvider
import com.hisabbondhu.app.HisabApp
import com.hisabbondhu.app.TestHisabApp
import com.hisabbondhu.app.core.Dates
import com.hisabbondhu.app.data.local.BookDatabases
import com.hisabbondhu.app.data.prefs.BookSlot
import com.hisabbondhu.app.data.prefs.BusinessProfile
import com.hisabbondhu.app.data.remote.AppJson
import com.hisabbondhu.app.data.remote.HisabApi
import com.hisabbondhu.app.data.remote.dto.BusinessDto
import com.hisabbondhu.app.data.remote.dto.BusinessListResponse
import com.hisabbondhu.app.data.remote.dto.Cursors
import com.hisabbondhu.app.data.remote.dto.JoinRequestDto
import com.hisabbondhu.app.data.remote.dto.JoinRequestList
import com.hisabbondhu.app.data.remote.dto.MealDto
import com.hisabbondhu.app.data.remote.dto.MessState
import com.hisabbondhu.app.data.remote.dto.PartyDto
import com.hisabbondhu.app.data.remote.dto.ProposalDto
import com.hisabbondhu.app.data.remote.dto.PullRequest
import com.hisabbondhu.app.data.remote.dto.PullResponse
import com.hisabbondhu.app.data.remote.dto.PushRequest
import com.hisabbondhu.app.data.remote.dto.TxDto
import com.hisabbondhu.app.data.repo.BooksRepository
import com.hisabbondhu.app.data.repo.LedgerRepository
import com.hisabbondhu.app.data.repo.LedgerValidationException
import com.hisabbondhu.app.data.repo.MessRepository
import com.hisabbondhu.app.data.repo.SyncEngine
import com.hisabbondhu.app.data.repo.TxDraft
import com.hisabbondhu.app.domain.BookRole
import com.hisabbondhu.app.domain.DayMeals
import com.hisabbondhu.app.domain.TxType
import java.io.IOException
import kotlinx.coroutines.flow.first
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

/** One phone in a shared mess, against a small server that holds the book: joining, roles, meals, handing over, leaving. */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestHisabApp::class, sdk = [34])
class MessSyncTest {
    private val app = ApplicationProvider.getApplicationContext<HisabApp>()
    private val settings = app.container.settings
    private val databases = BookDatabases(app)

    // The mess on the server, as this account sees it.
    private var mess: BusinessDto? = null
    private var home: BusinessDto? = null
    private var role = "owner"
    private var me: String? = null
    private val parties = linkedMapOf<String, PartyDto>()
    private val txs = linkedMapOf<String, TxDto>()
    private val meals = linkedMapOf<Pair<String, Long>, MealDto>()
    private var waiting = emptyList<JoinRequestDto>()
    private var refusePush = false
    private val calls = mutableListOf<String>()

    private val server = MockWebServer().apply {
        dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = synchronized(calls) { answer(request) }
        }
    }
    private val api = Retrofit.Builder().baseUrl(server.url("/"))
        .addConverterFactory(AppJson.asConverterFactory("application/json".toMediaType()))
        .build().create(HisabApi::class.java)
    private val engine = SyncEngine(databases, settings, api)
    private val books = BooksRepository(databases, settings, api, engine) {}

    private inline fun <reified T> json(body: T) = MockResponse().setHeader("Content-Type", "application/json").setBody(AppJson.encodeToString(body))
    private val ok get() = MockResponse().setHeader("Content-Type", "application/json").setBody("""{"ok":true}""")

    private fun answer(r: RecordedRequest): MockResponse {
        val path = r.path!!.removePrefix("/v1/")
        val body = r.body.readUtf8()
        calls += "${r.method} $path"
        fun list() = listOfNotNull(home, mess?.copy(role = role, partyId = me))
        return when {
            path == "businesses" && r.method == "GET" -> json(BusinessListResponse(list()))
            path == "businesses" || path == "businesses/link" -> {
                val dto = AppJson.decodeFromString<BusinessDto>(body)
                if (dto.kind == "mess") mess = dto else home = dto
                json(dto).setResponseCode(201)
            }
            path.endsWith("sync/push") && refusePush -> MockResponse().setResponseCode(500)
            path.endsWith("sync/push") -> {
                val push = AppJson.decodeFromString<PushRequest>(body)
                push.parties.forEach { parties[it.id] = it }
                push.transactions.forEach { txs[it.id] = it }
                push.meals.forEach { meals[it.partyId to it.day] = it }
                ok
            }
            path.endsWith("sync/pull") && path.contains("/mess1/") -> {
                val fresh = AppJson.decodeFromString<PullRequest>(body).cursors.parties == 0L
                json(
                    PullResponse(
                        business = mess, role = role, partyId = me, cursors = Cursors(1, 1, 1, 1),
                        parties = if (fresh) parties.values.toList() else emptyList(),
                        transactions = if (fresh) txs.values.toList() else emptyList(),
                        meals = if (fresh) meals.values.toList() else emptyList(),
                    ),
                )
            }
            path.endsWith("sync/pull") -> json(PullResponse(cursors = Cursors()))
            path == "mess/join" -> { waiting = listOf(JoinRequestDto("r1", "সবুজ মেস")); MockResponse().setHeader("Content-Type", "application/json").setBody("""{"name":"সবুজ মেস"}""") }
            path == "mess/requests" -> json(JoinRequestList(waiting))
            path == "mess/mess1" -> json(MessState(role = role, partyId = me, members = emptyList()))
            path.startsWith("mess/mess1/members/") && r.method == "PUT" -> { if ("owner" in body) role = "viewer"; ok }
            path.startsWith("mess/mess1/members/") -> { mess = null; ok }
            else -> if (r.method == "PUT") json(AppJson.decodeFromString<BusinessDto>(body).also { if (it.kind == "mess") mess = it }) else ok
        }
    }

    private fun profile(id: String, kind: String) = BusinessProfile(id, id, "", "", "", "other", 0, updatedAt = 1, kind = kind)
    private suspend fun file() = settings.allBooks().first { it.profile.id == "mess1" }.file
    private suspend fun repo() = MessRepository(databases[file()], settings, file(), api, engine) {}
    private fun party(id: String) = PartyDto(id = id, type = "CUSTOMER", name = id, createdAt = 1, updatedAt = 1, deviceId = "d", extra = """{"joined":0}""")

    /** Somebody else's mess with this account as the member "me". */
    private suspend fun joined() {
        mess = BusinessDto("mess1", "সবুজ মেস", kind = "mess", updatedAt = 5)
        role = "viewer"; me = "me"
        listOf("me", "boss").forEach { parties[it] = party(it) }
        engine.refreshBooks()
        books.open(file())
        engine.syncOnce()
    }

    @Before fun signedIn() = runBlocking {
        settings.clearAll()
        databases.clear(BookSlot.MAIN_FILE)
        settings.saveAuth("u", "a@example.com", "Karim", "+8801700000000", false, "a", "r")
        settings.saveBusiness(profile("home", "personal"), dirty = true)
    }

    @After fun close() = server.shutdown()

    @Test fun theManagerSendsMealsAndIsAMember() = runBlocking {
        books.add(profile("mess1", "mess"))
        val mine = settings.book(file())!!.me!!
        me = mine
        val today = Dates.localDate(Dates.now()).toEpochDay()
        repo().setMeals(mine, listOf(today), DayMeals.OFF)
        engine.syncOnce()
        assertEquals("Karim", parties[mine]!!.name)
        assertEquals("0,0,0", meals[mine to today]!!.slots)
        engine.syncOnce()
        assertEquals(1, calls.count { it.endsWith("mess1/sync/push") }) // nothing is sent twice
        assertTrue(repo().view.first().manager)
    }

    @Test fun aJoinedMessAppearsOnceTheManagerAgrees() = runBlocking {
        engine.syncOnce()
        assertEquals("সবুজ মেস", books.join("ABCD"))
        assertTrue(settings.messWaiting())
        engine.syncOnce()
        assertEquals(1, settings.allBooks().size)

        mess = BusinessDto("mess1", "সবুজ মেস", kind = "mess", updatedAt = 5)
        role = "viewer"; me = "me"; parties["me"] = party("me"); waiting = emptyList()
        engine.syncOnce() // without waiting for the next look at the list of books
        assertFalse(settings.messWaiting())
        assertEquals(BookRole.MEMBER, BookRole.of(settings.book(file())!!.role))
        assertEquals("home", settings.currentBusiness()!!.id) // the open book stays open
    }

    @Test fun aMemberWritesOnlyThroughTheServer() = runBlocking {
        joined()
        val repo = repo()
        val v = repo.view.first()
        assertFalse(v.canWrite)
        val day = v.rules.firstOpenDay(Dates.now())
        assertTrue(v.canChangeMeals(v.members.first { it.id == "me" }, day))
        assertFalse(v.canChangeMeals(v.members.first { it.id == "me" }, v.today))
        assertFalse(v.canChangeMeals(v.members.first { it.id == "boss" }, day))
        repo.setMeals("me", listOf(day), DayMeals.OFF)
        assertTrue("POST mess/mess1/meals" in calls)
        repo.propose(ProposalDto("p1", kind = "deposit", totalPaisa = 100, method = "CASH", occurredAt = Dates.now()))
        assertTrue("POST mess/mess1/proposals" in calls)
        assertFalse(calls.any { it.endsWith("mess1/sync/push") })
    }

    @Test fun handingOverNeedsEverythingSentFirst() = runBlocking {
        books.add(profile("mess1", "mess"))
        me = settings.book(file())!!.me
        engine.syncOnce()
        LedgerRepository(databases[file()], settings, file()) {}.addTransaction(TxDraft(TxType.EXPENSE, totalPaisa = 500, paidPaisa = 500, category = "bazar"))
        refusePush = true
        val repo = repo()
        assertThrows(IOException::class.java) { runBlocking { repo.setRole("boss", BookRole.OWNER) } }
        assertFalse(calls.any { it.startsWith("PUT mess/mess1/members") })

        refusePush = false
        repo.setRole("boss", BookRole.OWNER)
        assertEquals(1, txs.size)
        assertEquals(BookRole.MEMBER, BookRole.of(settings.book(file())!!.role))
        assertEquals(500L, repo().view.first().current.mealPool) // the book came back from the server
    }

    @Test fun leavingKeepsAPersonalBook() = runBlocking {
        joined()
        val file = file()
        repo().leave()
        assertNull(settings.book(file))
        assertEquals(listOf("home"), settings.allBooks().map { it.profile.id })
    }

    @Test fun aClosedMonthStaysAsItIs() = runBlocking {
        books.add(profile("mess1", "mess"))
        val v = repo().view.first()
        val last = v.rules.monthOf(v.today).minusMonths(1)
        app.container.settings.updateBook(file()) {
            it.copy(profile = it.profile.copy(config = """{"mess":{"closed":"$last"}}"""))
        }
        val e = assertThrows(LedgerValidationException::class.java) {
            runBlocking { repo().setMeals(v.me!!, listOf(v.rules.days(last).last), DayMeals.OFF) }
        }
        assertEquals(LedgerValidationException.Reason.MONTH_CLOSED, e.reason)
    }
}
