package com.hisabbondhu.app.data.repo

import android.os.Build
import com.hisabbondhu.app.BuildConfig
import com.hisabbondhu.app.core.Dates
import com.hisabbondhu.app.data.prefs.SettingsStore
import com.hisabbondhu.app.data.remote.dto.CrashDto
import com.hisabbondhu.app.data.remote.dto.UsageRequest
import com.hisabbondhu.app.domain.BookKind
import com.hisabbondhu.app.domain.TxType
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import retrofit2.HttpException

/**
 * Counts which features are used and keeps the last crash, and sends the totals once a day with the sync.
 * Only fixed words and numbers: never names, amounts, notes or anything else the user typed.
 */
class UsageStats(
    private val settings: SettingsStore,
    private val send: suspend (UsageRequest) -> Unit,
    private val scope: CoroutineScope,
    private val crashFile: File,
    /** Debug builds (developers, emulators) must not mix into the numbers. */
    private val canSend: Boolean = !BuildConfig.DEBUG,
) {
    private val waiting = HashMap<String, Int>()
    private val sending = Mutex()

    fun count(name: String) = synchronized(waiting) { waiting[name] = (waiting[name] ?: 0) + 1 }

    /** "party/{id}" counts as screen_party: the route pattern, not the id. */
    fun screen(route: String) = count("screen_" + word(route.takeWhile { it != '/' && it != '?' }))

    fun saved(type: TxType, products: Int) {
        count("save_" + word(type.name))
        if (products > 1) count("save_several_products")
    }

    fun onAppShown() {
        count("app_open")
        scope.launch { if (settings.markActiveDay(today())) count("active_day") }
    }

    /** Counting is in memory; written down when the app goes to the background. */
    fun onAppHidden() {
        scope.launch { write() }
    }

    private suspend fun write() {
        val counts = synchronized(waiting) { waiting.toMap().also { waiting.clear() } }
        if (counts.isNotEmpty()) settings.addUsage(counts)
    }

    /** Called after a successful sync. Failing is fine: the totals stay for the next day's attempt. */
    suspend fun sendIfDue() = sending.withLock {
        write()
        if (!canSend) return@withLock
        if (!settings.usageEnabled.first()) {
            settings.clearUsage()
            crashFile.delete()
            return@withLock
        }
        if (settings.usageSentDay() == today()) return@withLock
        val counts = settings.usage()
        val crash = readCrash()
        if (counts.isEmpty() && crash == null) return@withLock
        val kind = BookKind.of(settings.currentBusiness()?.kind).key
        try {
            send(UsageRequest(version(BuildConfig.VERSION_NAME), kind, counts, crash))
        } catch (e: HttpException) {
            if (e.code() != 422) throw e // refused as wrong: sending the same again would never work
        }
        settings.usageSent(counts, today())
        crashFile.delete()
    }

    private fun readCrash(): CrashDto? = runCatching {
        val (version, android, trace) = crashFile.readText().split('\n', limit = 3)
        CrashDto(version(version), android.toInt(), trace)
    }.getOrNull()

    /** Writes the crash down, then lets Android handle it as usual (so Play Console sees it too). */
    fun watchCrashes() {
        val system = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching { crashFile.writeText("${BuildConfig.VERSION_NAME}\n${Build.VERSION.SDK_INT}\n${trace(error)}") }
            system?.uncaughtException(thread, error)
        }
    }

    companion object {
        private fun today() = Dates.localDate(Dates.now()).toString()

        /** "1.2.0-debug" → "1.2.0" */
        private fun version(name: String) = name.takeWhile { it.isDigit() || it == '.' }.trim('.').takeIf { '.' in it } ?: "0.0"

        private fun word(s: String) = s.replace(Regex("([a-z])([A-Z])"), "$1_$2").lowercase(java.util.Locale.ROOT)

        /** Class names and line numbers. Messages are left out: they can contain what the user typed. */
        internal fun trace(error: Throwable): String = buildString {
            var e: Throwable? = error
            var depth = 0
            while (e != null && depth < 5) {
                append(if (depth == 0) "" else "Caused by: ").append(e.javaClass.name).append('\n')
                e.stackTrace.take(30).forEach { append("  at ").append(it.className).append('.').append(it.methodName).append('(').append(it.fileName).append(':').append(it.lineNumber).append(")\n") }
                e = e.cause
                depth++
            }
        }.take(7_000)
    }
}
