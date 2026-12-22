package com.hisabbondhu.app.data.repo

import com.hisabbondhu.app.data.prefs.SettingsStore
import com.hisabbondhu.app.data.remote.AppJson
import com.hisabbondhu.app.data.remote.HisabApi
import com.hisabbondhu.app.data.remote.apiErrorCode
import com.hisabbondhu.app.data.remote.dto.CodeRequest
import com.hisabbondhu.app.data.remote.dto.PartyShareDto
import com.hisabbondhu.app.data.remote.dto.SharedLedgerDto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import retrofit2.HttpException
import java.io.File

/**
 * Connected ledger: a customer reads their own account in the book of a shop.
 * What was seen last stays in [dir] (cache), so it opens without the internet too.
 */
class SharedRepository(
    private val api: HisabApi,
    private val settings: SettingsStore,
    private val syncEngine: SyncEngine,
    private val dir: File,
) {
    private val listOf = ListSerializer(SharedLedgerDto.serializer())
    private fun list() = File(dir, "list.json")
    private fun entry(id: String) = File(dir, id.filter { it.isLetterOrDigit() || it == '-' } + ".json")

    suspend fun savedLedgers(): List<SharedLedgerDto>? = read(list()) { AppJson.decodeFromString(listOf, it) }
    suspend fun saved(id: String): SharedLedgerDto? = read(entry(id)) { AppJson.decodeFromString(SharedLedgerDto.serializer(), it) }

    suspend fun ledgers(): List<SharedLedgerDto> = api.sharedLedgers().ledgers.also { write(list(), AppJson.encodeToString(listOf, it)) }

    /** An account that is no longer shared is also forgotten here. */
    suspend fun ledger(id: String): SharedLedgerDto = try {
        api.sharedLedger(id).also { write(entry(id), AppJson.encodeToString(SharedLedgerDto.serializer(), it)) }
    } catch (e: HttpException) {
        if (e.apiErrorCode() == "share_not_found") forget(id)
        throw e
    }

    suspend fun join(code: String): SharedLedgerDto = api.joinShared(CodeRequest(code.trim()))

    suspend fun leave(id: String) {
        api.endShared(id)
        forget(id)
    }

    /** For the owner of the open book. */
    suspend fun ofParty(partyId: String): PartyShareDto = api.partyShare(bookId(), partyId)

    suspend fun makeCode(partyId: String): PartyShareDto {
        syncEngine.syncOnce() // the customer must be on the server first
        return api.makePartyShare(bookId(), partyId)
    }

    suspend fun stop(shareId: String) { api.endShared(shareId) }

    fun clear() { dir.deleteRecursively() }

    private suspend fun bookId() = settings.currentBusiness()?.id.orEmpty()

    private suspend fun forget(id: String) = withContext(Dispatchers.IO) {
        entry(id).delete()
        list().delete()
        Unit
    }

    private suspend fun <T> read(file: File, parse: (String) -> T): T? = withContext(Dispatchers.IO) {
        runCatching { parse(file.readText()) }.getOrNull()
    }

    private suspend fun write(file: File, text: String) = withContext(Dispatchers.IO) {
        // An answer that arrives after logging out is not kept.
        if (settings.currentAuth().loggedIn) runCatching { dir.mkdirs(); file.writeText(text) }
        Unit
    }
}
