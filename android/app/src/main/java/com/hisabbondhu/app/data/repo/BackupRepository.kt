package com.hisabbondhu.app.data.repo

import androidx.room.withTransaction
import com.hisabbondhu.app.core.Dates
import com.hisabbondhu.app.core.Limits
import com.hisabbondhu.app.data.local.AppDatabase
import com.hisabbondhu.app.data.local.MealEntity
import com.hisabbondhu.app.data.local.PartyEntity
import com.hisabbondhu.app.data.local.ProductEntity
import com.hisabbondhu.app.data.local.TxEntity
import com.hisabbondhu.app.data.prefs.SettingsStore
import com.hisabbondhu.app.data.remote.AppJson
import com.hisabbondhu.app.data.remote.dto.BusinessDto
import com.hisabbondhu.app.data.remote.dto.MealDto
import com.hisabbondhu.app.data.remote.dto.PartyDto
import com.hisabbondhu.app.data.remote.dto.ProductDto
import com.hisabbondhu.app.data.remote.dto.TxDto
import com.hisabbondhu.app.domain.BookKind
import com.hisabbondhu.app.domain.SyncState
import com.hisabbondhu.app.domain.TxType
import java.io.InputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class BackupFile(
    val format: String = FORMAT,
    val version: Int = VERSION,
    @SerialName("exported_at") val exportedAt: Long,
    val business: BusinessDto?,
    val parties: List<PartyDto>,
    val products: List<ProductDto>,
    val transactions: List<TxDto>,
    val meals: List<MealDto> = emptyList(),
) {
    companion object {
        const val FORMAT = "hisabbondhu-backup"
        const val VERSION = 1
    }
}

class BackupException(val reason: Reason) : Exception(reason.name) {
    enum class Reason { NOT_A_BACKUP, NEWER_APP, TOO_BIG, OTHER_KIND }
}

/** What restoring a file would add to the open book. */
data class RestorePlan(
    val file: BackupFile,
    val parties: List<PartyEntity>,
    val products: List<ProductEntity>,
    val transactions: List<TxEntity>,
    val meals: List<MealEntity>,
    /** Rows that break the ledger rules (a damaged or edited file); the server would refuse them too. */
    val skipped: Int,
    /** Nothing written here yet: the book also takes over the kind, opening cash and own lists of the file. */
    val bookIsEmpty: Boolean,
    /** The file is of another book than the open one; its entries would be mixed in. */
    val otherBook: Boolean,
) {
    val nothingNew: Boolean get() = parties.isEmpty() && products.isEmpty() && transactions.isEmpty() && meals.isEmpty()
}

/**
 * Backup file: write it, and put back what is missing. Restoring only adds: nothing written since the backup is
 * changed or removed, and doing it twice adds nothing the second time (rows keep their ids).
 */
class BackupRepository(
    private val db: AppDatabase,
    private val settings: SettingsStore,
    /** The book of [db]. */
    private val bookFile: String,
    private val onLocalChange: () -> Unit,
) {
    private val dao = db.dao()

    suspend fun create(): BackupFile = BackupFile(
        exportedAt = Dates.now(),
        business = settings.book(bookFile)?.profile?.toDto(),
        parties = dao.allParties().map { it.toDto() },
        products = dao.allProducts().map { it.toDto() },
        transactions = dao.allTx().map { it.toDto() },
        meals = dao.allMeals().map { it.toDto() },
    )

    fun encode(file: BackupFile): String = AppJson.encodeToString(BackupFile.serializer(), file)

    suspend fun read(input: InputStream): RestorePlan = withContext(Dispatchers.IO) {
        val bytes = input.use { it.readAtMost(MAX_BYTES) } ?: throw BackupException(BackupException.Reason.TOO_BIG)
        val file = runCatching { AppJson.decodeFromString(BackupFile.serializer(), bytes.toString(Charsets.UTF_8).removePrefix("\uFEFF")) }
            .getOrElse { throw BackupException(BackupException.Reason.NOT_A_BACKUP) }
        if (file.format != BackupFile.FORMAT) throw BackupException(BackupException.Reason.NOT_A_BACKUP)
        if (file.version > BackupFile.VERSION) throw BackupException(BackupException.Reason.NEWER_APP)
        plan(file)
    }

    private suspend fun plan(file: BackupFile): RestorePlan {
        val parties = dao.allParties().associateBy { it.id }
        val products = dao.allProducts().associateBy { it.id }
        val known = dao.allTx().mapTo(HashSet()) { it.id }
        val book = settings.book(bookFile)?.profile
        val empty = parties.isEmpty() && products.isEmpty() && known.isEmpty()
        val fileKind = BookKind.of(file.business?.kind)
        if (!empty && fileKind != BookKind.of(book?.kind)) throw BackupException(BackupException.Reason.OTHER_KIND)

        val goodParties = file.parties.filter { it.valid() }.mapNotNull { it.toEntityOrNull() }.distinctBy { it.id }
        val goodProducts = file.products.filter { it.valid() }.map { it.toEntity() }.distinctBy { it.id }
        val goodTx = file.transactions.filter { it.valid() }.mapNotNull { it.toEntityOrNull() }.distinctBy { it.id }
        val meals = dao.allMeals().associateBy { it.partyId to it.day }
        val goodMeals = file.meals.filter { it.valid() }.map { it.toEntity() }.distinctBy { it.partyId to it.day }
        val now = Dates.now()
        return RestorePlan(
            file = file,
            parties = goodParties.mapNotNull { new ->
                val old = parties[new.id]
                newer(new.updatedAt, new.deleted, old?.updatedAt, old?.deleted, now)?.let { new.copy(updatedAt = it, syncState = SyncState.PENDING) }
            },
            products = goodProducts.mapNotNull { new ->
                val old = products[new.id]
                newer(new.updatedAt, new.deleted, old?.updatedAt, old?.deleted, now)?.let { new.copy(updatedAt = it, syncState = SyncState.PENDING) }
            },
            transactions = goodTx.filter { it.id !in known }.map { it.copy(syncState = SyncState.PENDING) },
            meals = goodMeals.filter { it.updatedAt > (meals[it.partyId to it.day]?.updatedAt ?: -1) }.map { it.copy(syncState = SyncState.PENDING) },
            skipped = file.parties.size + file.products.size + file.transactions.size + file.meals.size -
                goodParties.size - goodProducts.size - goodTx.size - goodMeals.size,
            bookIsEmpty = empty,
            otherBook = file.business?.id != book?.id,
        )
    }

    /** The time to store a row of the file with, or null to keep what is here. A deleted name comes back. */
    private fun newer(at: Long, deleted: Boolean, oldAt: Long?, oldDeleted: Boolean?, now: Long): Long? = when {
        oldAt == null || oldDeleted == null -> at
        oldDeleted && !deleted -> maxOf(now, oldAt + 1)
        !deleted && at > oldAt -> at
        else -> null
    }

    /** Adds what is still missing (a sync may have brought some of it since [read]). */
    suspend fun restore(file: BackupFile): RestorePlan = withContext(Dispatchers.IO) {
        val done = db.withTransaction {
            val plan = plan(file)
            dao.upsertParties(plan.parties)
            dao.upsertProducts(plan.products)
            dao.insertAllTx(plan.transactions)
            dao.upsertMeals(plan.meals)
            plan
        }
        val from = file.business
        if (done.bookIsEmpty && from != null) {
            settings.updateBook(bookFile) { slot ->
                val old = slot.profile
                slot.copy(
                    dirty = true,
                    profile = old.copy(
                        kind = BookKind.of(from.kind).key,
                        openingCashPaisa = from.openingCashPaisa.coerceIn(-Limits.MAX_PAISA, Limits.MAX_PAISA),
                        config = from.config ?: old.config,
                        updatedAt = maxOf(Dates.now(), old.updatedAt + 1),
                    ),
                )
            }
        }
        onLocalChange()
        done
    }

    private fun InputStream.readAtMost(max: Int): ByteArray? {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val n = read(buffer)
            if (n < 0) return out.toByteArray()
            if (out.size() + n > max) return null
            out.write(buffer, 0, n)
        }
    }

    // The same limits as backend/src/lib/validate.ts.
    private fun String?.id(): Boolean = this != null && ID.matches(this)
    private fun String?.idOrNone(): Boolean = this == null || ID.matches(this)
    private fun money(vararg values: Long): Boolean = values.all { it in -Limits.MAX_PAISA..Limits.MAX_PAISA }
    private fun time(vararg values: Long?): Boolean = values.all { it == null || it in 0..MAX_TIME }

    private fun PartyDto.valid() = id.id() && deviceId.id() && name.isNotBlank() && money(openingBalancePaisa) &&
        time(createdAt, updatedAt, reminderAt) && (extra?.length ?: 0) <= 1000

    private fun MealDto.valid() = partyId.id() && deviceId.id() && day in 0..50_000 && time(updatedAt) && SLOTS.matches(slots) && GUESTS.matches(guests)

    private fun ProductDto.valid() = id.id() && deviceId.id() && name.isNotBlank() && unit.length in 1..20 &&
        money(purchasePricePaisa, salePricePaisa, openingStockMilli, minStockMilli) && time(createdAt, updatedAt)

    private fun TxDto.valid(): Boolean {
        val sign = if (reversalOf != null) -1 else 1
        val total = totalPaisa * sign
        val paid = paidPaisa * sign
        return id.id() && deviceId.id() && listOf(partyId, productId, reversalOf, memoId).all { it.idOrNone() } &&
            money(qtyMilli, ratePaisa, unitCostPaisa, discountPaisa, totalPaisa, paidPaisa) && time(occurredAt, createdAt) &&
            (category?.length ?: 0) <= 40 && (member?.length ?: 0) <= 40 && (split?.length ?: 0) <= 2000 &&
            (type == TxType.STOCK_ADJUST.name || (total > 0 && paid in 0..total)) &&
            (partyId != null || (type != TxType.PAYMENT_IN.name && type != TxType.PAYMENT_OUT.name))
    }

    private companion object {
        const val MAX_BYTES = 30 * 1024 * 1024
        const val MAX_TIME = 4_102_444_800_000L
        val ID = Regex("[A-Za-z0-9-]{8,64}")
        val SLOTS = Regex("(0|500|1000)(,(0|500|1000)){0,4}")
        val GUESTS = Regex("\\d{1,2}(,\\d{1,2}){0,4}")
    }
}
