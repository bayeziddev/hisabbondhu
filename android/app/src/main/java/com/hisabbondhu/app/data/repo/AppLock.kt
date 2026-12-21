package com.hisabbondhu.app.data.repo

import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.hisabbondhu.app.core.Dates
import com.hisabbondhu.app.data.prefs.SettingsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/** PIN lock over the whole app. The PIN stays on this phone, only as a salted hash. */
class AppLock(
    private val settings: SettingsStore,
    private val uptime: () -> Long = SystemClock::elapsedRealtime,
    private val now: () -> Long = Dates::now,
) {
    sealed interface Result {
        data object Right : Result
        data class Wrong(val triesLeft: Int) : Result
        data class Wait(val seconds: Int) : Result
    }

    /** Compose state, so the lock is drawn in the first frame when the app comes back. False after a fresh start. */
    var unlocked by mutableStateOf(false)
        private set

    private val checking = Mutex()
    private var hiddenAt: Long? = null

    fun onAppHidden() {
        hiddenAt = uptime()
    }

    /** A short trip to WhatsApp or the share sheet does not ask for the PIN again. */
    fun onAppShown() {
        hiddenAt?.let { if (uptime() - it >= GRACE_MS) lock() }
        hiddenAt = null
    }

    fun lock() {
        unlocked = false
    }

    fun unlock() {
        unlocked = true
    }

    suspend fun setPin(pin: String) {
        unlocked = true // whoever sets the PIN is already inside
        settings.setLockPin(withContext(Dispatchers.Default) { hash(pin, ByteArray(16).also(SecureRandom()::nextBytes)) })
    }

    suspend fun turnOff() = settings.clearLock()

    suspend fun check(pin: String): Result = checking.withLock {
        val lock = settings.lock.first()
        val stored = lock.pin ?: return Result.Right
        var wait = lock.waitUntil - now()
        if (wait > MAX_WAIT_MS) { // the phone's clock was set back
            wait = MAX_WAIT_MS
            settings.setLockTries(lock.fails, now() + wait)
        }
        if (wait > 0) return waiting(wait)
        if (withContext(Dispatchers.Default) { matches(pin, stored) }) {
            settings.setLockTries(0, 0)
            return Result.Right
        }
        val fails = lock.fails + 1
        wait = waitAfter(fails)
        settings.setLockTries(fails, if (wait > 0) now() + wait else 0)
        return if (wait > 0) waiting(wait) else Result.Wrong(FREE_TRIES - fails)
    }

    private fun waiting(ms: Long) = Result.Wait(((ms + 999) / 1000).toInt())

    companion object {
        const val PIN_LENGTH = 4
        const val GRACE_MS = 30_000L
        private const val FREE_TRIES = 5
        private const val MAX_WAIT_MS = 5 * 60_000L

        /** The fifth wrong PIN waits 30 seconds, then twice as long each time, up to 5 minutes. */
        fun waitAfter(fails: Int): Long =
            if (fails < FREE_TRIES) 0 else minOf(30_000L shl minOf(fails - FREE_TRIES, 10), MAX_WAIT_MS)

        internal fun hash(pin: String, salt: ByteArray): String {
            val key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1").generateSecret(PBEKeySpec(pin.toCharArray(), salt, 20_000, 160))
            return salt.hex() + ":" + key.encoded.hex()
        }

        internal fun matches(pin: String, stored: String): Boolean {
            val salt = stored.substringBefore(':').chunked(2).map { it.toInt(16).toByte() }.toByteArray()
            return MessageDigest.isEqual(hash(pin, salt).toByteArray(), stored.toByteArray())
        }

        private fun ByteArray.hex() = joinToString("") { "%02x".format(java.util.Locale.ROOT, it) }
    }
}
