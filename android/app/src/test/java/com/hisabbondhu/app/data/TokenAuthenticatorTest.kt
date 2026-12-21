package com.hisabbondhu.app.data

import com.hisabbondhu.app.data.remote.SessionExpiredException
import com.hisabbondhu.app.data.remote.TokenAuthenticator
import com.hisabbondhu.app.data.remote.TokenStore
import com.hisabbondhu.app.data.remote.dto.AuthResponse
import com.hisabbondhu.app.data.remote.dto.UserDto
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.ResponseBody.Companion.toResponseBody
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response
import java.io.IOException

/** A shopkeeper must stay signed in through bad networks and server problems. */
class TokenAuthenticatorTest {
    private class Store(var access: String?, var refresh: String?) : TokenStore {
        override suspend fun tokens() = refresh?.let { access to it }
        override suspend fun replaceTokens(oldRefresh: String, access: String, refresh: String): Boolean {
            if (this.refresh != oldRefresh) return false
            this.access = access
            this.refresh = refresh
            return true
        }
        override suspend fun endSession(oldRefresh: String) {
            if (refresh == oldRefresh) { access = null; refresh = null }
        }
    }

    private val server = MockWebServer()
    private val store = Store("old", "r1")
    private val renewed = AuthResponse("new", "r2", user = UserDto("u", "a@example.com"))

    @After fun close() = server.shutdown()

    private fun call(refresh: suspend (String) -> AuthResponse): Int {
        val client = OkHttpClient.Builder().authenticator(TokenAuthenticator(store, refresh) {}).build()
        val request = Request.Builder().url(server.url("/")).header("Authorization", "Bearer old").build()
        return client.newCall(request).execute().use { it.code }
    }

    private fun httpError(code: Int) = HttpException(Response.error<Any>(code, "".toResponseBody()))

    @Test fun renewsAndRetries() {
        server.enqueue(MockResponse().setResponseCode(401))
        server.enqueue(MockResponse().setResponseCode(200))
        assertEquals(200, call { renewed })
        server.takeRequest()
        assertEquals("Bearer new", server.takeRequest().getHeader("Authorization"))
        assertEquals("r2", store.refresh)
    }

    @Test fun networkOrServerProblemKeepsTheSession() {
        listOf(IOException("no network"), httpError(500), httpError(429), IllegalStateException("login page")).forEach { problem ->
            server.enqueue(MockResponse().setResponseCode(401))
            val e = assertThrows(IOException::class.java) { call { throw problem } }
            assertFalse(e is SessionExpiredException)
            assertEquals("r1", store.refresh)
        }
    }

    @Test fun refusedRefreshEndsTheSession() {
        server.enqueue(MockResponse().setResponseCode(401))
        assertThrows(SessionExpiredException::class.java) { call { throw httpError(401) } }
        assertNull(store.refresh)
    }

    @Test fun logoutDuringRefreshStaysLoggedOut() {
        server.enqueue(MockResponse().setResponseCode(401))
        assertEquals(401, call { store.endSession("r1"); renewed })
        assertNull(store.refresh)
        assertNull(store.access)
    }
}
