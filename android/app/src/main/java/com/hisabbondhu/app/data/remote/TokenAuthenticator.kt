package com.hisabbondhu.app.data.remote

import com.hisabbondhu.app.data.remote.dto.AuthResponse
import kotlinx.coroutines.runBlocking
import okhttp3.Authenticator
import okhttp3.Request
import okhttp3.Response
import okhttp3.Route
import retrofit2.HttpException
import java.io.IOException

/** Where the session tokens live. Writes name the refresh token they replace, so a logout in between always wins. */
interface TokenStore {
    /** access to refresh, or null when signed out. */
    suspend fun tokens(): Pair<String?, String>?
    suspend fun replaceTokens(oldRefresh: String, access: String, refresh: String): Boolean
    suspend fun endSession(oldRefresh: String)
}

/**
 * Renews the 15-minute access token when the server answers 401.
 *
 * Only the server saying "401" to the refresh itself ends the session. A bad network or a server problem is
 * reported as an IOException, so sync simply tries again later and the shopkeeper stays signed in.
 */
class TokenAuthenticator(
    private val store: TokenStore,
    private val refresh: suspend (refreshToken: String) -> AuthResponse,
    private val onAccessChanged: (String?) -> Unit,
) : Authenticator {

    override fun authenticate(route: Route?, response: Response): Request? {
        if (response.priorResponse != null) return null // already retried with a new token
        synchronized(this) {
            val (access, refreshToken) = runBlocking { store.tokens() } ?: return null
            val sent = response.request.header("Authorization")?.removePrefix("Bearer ")
            if (access != null && access != sent) { // another request already renewed it
                onAccessChanged(access)
                return response.request.withToken(access)
            }
            val res = try {
                runBlocking { refresh(refreshToken) }
            } catch (e: HttpException) {
                if (e.code() == 401) {
                    runBlocking { store.endSession(refreshToken) }
                    onAccessChanged(null)
                    throw SessionExpiredException()
                }
                throw IOException("refresh failed: http ${e.code()}", e)
            } catch (e: IOException) {
                throw e
            } catch (e: Exception) { // e.g. a Wi-Fi login page answering instead of the server
                throw IOException("refresh failed", e)
            }
            if (!runBlocking { store.replaceTokens(refreshToken, res.accessToken, res.refreshToken) }) return null
            onAccessChanged(res.accessToken)
            return response.request.withToken(res.accessToken)
        }
    }

    private fun Request.withToken(token: String) = newBuilder().header("Authorization", "Bearer $token").build()
}
