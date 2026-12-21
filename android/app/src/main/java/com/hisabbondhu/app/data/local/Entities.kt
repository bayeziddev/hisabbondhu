package com.hisabbondhu.app.data.local

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.hisabbondhu.app.domain.PartyType
import com.hisabbondhu.app.domain.PayMethod
import com.hisabbondhu.app.domain.SyncState
import com.hisabbondhu.app.domain.TxType

@Entity(
    tableName = "parties",
    indices = [Index("type"), Index("syncState"), Index("name")],
)
data class PartyEntity(
    @PrimaryKey val id: String,
    val type: PartyType,
    val name: String,
    val phone: String?,
    val address: String?,
    val note: String?,
    /** Opening due in the party's natural direction (customer owes us / we owe supplier). */
    val openingBalancePaisa: Long,
    val reminderAt: Long?,
    val createdAt: Long,
    val updatedAt: Long,
    val deleted: Boolean = false,
    val deviceId: String,
    val syncState: SyncState = SyncState.PENDING,
    /** Mess: [com.hisabbondhu.app.domain.MemberInfo] as JSON. */
    val extra: String? = null,
)

@Entity(
    tableName = "products",
    indices = [Index("syncState"), Index("name"), Index("barcode")],
)
data class ProductEntity(
    @PrimaryKey val id: String,
    val name: String,
    val category: String?,
    val sku: String?,
    val barcode: String?,
    val unit: String,
    val purchasePricePaisa: Long,
    val salePricePaisa: Long,
    val openingStockMilli: Long,
    val minStockMilli: Long,
    val createdAt: Long,
    val updatedAt: Long,
    val deleted: Boolean = false,
    val deviceId: String,
    val syncState: SyncState = SyncState.PENDING,
)

@Entity(
    tableName = "transactions",
    indices = [
        Index("occurredAt"), Index("partyId"), Index("productId"), Index("type"),
        Index("syncState"), Index("reversalOf"), Index("memoId"),
    ],
)
data class TxEntity(
    @PrimaryKey val id: String,
    val type: TxType,
    val partyId: String?,
    val productId: String?,
    val qtyMilli: Long,
    val ratePaisa: Long,
    /** Purchase price per unit at the time of a sale (for profit estimate). */
    val unitCostPaisa: Long,
    val discountPaisa: Long,
    val totalPaisa: Long,
    val paidPaisa: Long,
    val method: PayMethod,
    val category: String?,
    val note: String?,
    val occurredAt: Long,
    val createdAt: Long,
    val deviceId: String,
    val reversalOf: String?,
    val syncState: SyncState = SyncState.PENDING,
    /** Shared by the products sold (or bought) together; null = a single entry. */
    val memoId: String? = null,
    /** Personal books: who it was for — a key from FAMILY_MEMBERS or a name the user added. */
    /** In a mess: the member who paid this expense from their own pocket. */
    val member: String? = null,
    /** Mess: who shares an expense, see [com.hisabbondhu.app.domain.Split]. */
    val split: String? = null,
    /** Mess: the member who wrote it. */
    val author: String? = null,
) {
    val duePaisa: Long get() = totalPaisa - paidPaisa
}

/** Mess: a member's day that differs from "all meals, no guests". */
@Entity(tableName = "meals", primaryKeys = ["partyId", "day"], indices = [Index("day"), Index("syncState")])
data class MealEntity(
    val partyId: String,
    /** Days since 1970. */
    val day: Long,
    /** Thousandths of each meal: "1000,0,500". */
    val slots: String,
    val guests: String,
    val author: String?,
    val updatedAt: Long,
    val deviceId: String,
    val syncState: SyncState = SyncState.PENDING,
)

data class PartyWithBalance(
    @Embedded val party: PartyEntity,
    /** Positive = they owe us. Negative = we owe them. */
    val receivablePaisa: Long,
    val lastTxAt: Long?,
)

data class ProductWithStock(
    @Embedded val product: ProductEntity,
    val stockMilli: Long,
)

data class TxRow(
    @Embedded val tx: TxEntity,
    val partyName: String?,
    val partyPhone: String?,
    val productName: String?,
    val productUnit: String?,
    val isReversed: Boolean,
    /** Mess only: names for [TxEntity.member] and [TxEntity.author]. */
    val payerName: String? = null,
    val authorName: String? = null,
)

data class PeriodSummary(
    val sales: Long,
    val dueSales: Long,
    val purchases: Long,
    val expenses: Long,
    val cashIn: Long,
    val cashOut: Long,
    val salesReturns: Long,
    val costOfSales: Long,
    val costOfReturns: Long,
    val paymentsIn: Long,
    val paymentsOut: Long,
    /** Money added that is not a sale or a payment: the income of a personal book. */
    val income: Long,
    val txCount: Int,
) {
    val netSales: Long get() = sales - salesReturns
    val estimatedProfit: Long get() = netSales - (costOfSales - costOfReturns) - expenses

    /** Personal books: everything used up, also what was bought on credit. Paying a shop later is not spending again. */
    val spent: Long get() = expenses + purchases

    companion object {
        val EMPTY = PeriodSummary(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0)
    }
}

data class DueTotals(val receivable: Long, val payable: Long)

data class MethodTotal(val method: com.hisabbondhu.app.domain.PayMethod, val amount: Long)

data class ExpenseCategoryTotal(val category: String?, val amount: Long)

/** One group of a personal month: what for, and for whom. */
data class SpendTotal(val category: String?, val member: String?, val amount: Long)

/** [rejected] rows were refused by the server: they exist only on this phone until a later sync succeeds. */
data class PendingCounts(val parties: Int, val products: Int, val transactions: Int, val rejected: Int = 0, val meals: Int = 0) {
    val total: Int get() = parties + products + transactions + meals + rejected
}
