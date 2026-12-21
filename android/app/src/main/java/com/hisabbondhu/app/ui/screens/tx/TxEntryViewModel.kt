package com.hisabbondhu.app.ui.screens.tx

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hisabbondhu.app.AppContainer
import com.hisabbondhu.app.core.Dates
import com.hisabbondhu.app.core.Money
import com.hisabbondhu.app.core.Qty
import com.hisabbondhu.app.data.local.PartyEntity
import com.hisabbondhu.app.data.local.ProductEntity
import com.hisabbondhu.app.data.local.ProductWithStock
import com.hisabbondhu.app.data.local.TxRow
import com.hisabbondhu.app.data.repo.LedgerValidationException
import com.hisabbondhu.app.data.repo.TxDraft
import com.hisabbondhu.app.domain.BookConfig
import com.hisabbondhu.app.domain.BookKind
import com.hisabbondhu.app.domain.BookList
import com.hisabbondhu.app.domain.BudgetUse
import com.hisabbondhu.app.domain.Ledger
import com.hisabbondhu.app.domain.Memo
import com.hisabbondhu.app.domain.PartyType
import com.hisabbondhu.app.domain.PayMethod
import com.hisabbondhu.app.domain.TxType
import com.hisabbondhu.app.ui.screens.reports.byCategory
import com.hisabbondhu.app.util.ReceiptData
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** A product already put into the memo. */
data class CartLine(val product: ProductEntity, val qtyMilli: Long, val ratePaisa: Long, val discountPaisa: Long) {
    val totalPaisa: Long get() = maxOf(0, Qty.lineTotal(qtyMilli, ratePaisa) - discountPaisa)
}

class TxEntryViewModel(
    private val c: AppContainer,
    state: SavedStateHandle,
    kind: BookKind = BookKind.SHOP,
) : ViewModel() {
    val type: TxType = TxType.valueOf(checkNotNull(state.get<String>("type")))
    private val initialPartyId: String? = state["partyId"]
    private val initialProductId: String? = state["productId"]
    /** The monthly bill this expense pays; it moves to the next month once this is saved. */
    private var billId: String? = state["billId"]

    private val personal = kind == BookKind.PERSONAL
    /** Personal books write a purchase only for what was bought on credit; paid shopping is an expense. */
    private val shopCredit = personal && type == TxType.PURCHASE

    var party by mutableStateOf<PartyEntity?>(null)
    var product by mutableStateOf<ProductEntity?>(null)
    var amount by mutableStateOf("")
    var qty by mutableStateOf("1")
    var rate by mutableStateOf("")
    var discount by mutableStateOf("")
    var paid by mutableStateOf("")
    var credit by mutableStateOf(shopCredit || (initialPartyId != null && (type == TxType.SALE || type == TxType.PURCHASE)))
    var method by mutableStateOf(PayMethod.CASH)
    var category by mutableStateOf(BookConfig.OTHER)
    /** Personal books: who it was for; null = not said. */
    var member by mutableStateOf<String?>(null)
    var note by mutableStateOf("")
    var occurredAt by mutableStateOf(Dates.now())
    var increase by mutableStateOf(true)
    var error by mutableStateOf<LedgerValidationException.Reason?>(null)
    /** Products added with "+ more products"; the one being typed is not in here yet. */
    var lines by mutableStateOf<List<CartLine>>(emptyList())
        private set
    /** What was just saved: one row per product. */
    var saved by mutableStateOf<List<TxRow>?>(null)
    var budgetAlerts by mutableStateOf<List<BudgetUse>>(emptyList())
        private set
    var saving by mutableStateOf(false)

    val parties = c.ledger.allParties().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val products = c.ledger.products().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val showsParty = type !in setOf(TxType.EXPENSE, TxType.STOCK_ADJUST, TxType.CASH_IN, TxType.CASH_OUT)
    val showsProduct = Ledger.usesProduct(type) && !personal
    val allowsCredit = Ledger.allowsCredit(type)
    val showsCreditSwitch = allowsCredit && !shopCredit
    val defaultPartyType: PartyType = when {
        shopCredit -> PartyType.SUPPLIER
        personal -> PartyType.CUSTOMER
        else -> Ledger.defaultPartyType(type) ?: PartyType.CUSTOMER
    }
    /** The list its categories come from; null when this entry has none. */
    val categories: BookList? = when {
        type == TxType.EXPENSE || shopCredit -> BookList.EXPENSE
        personal && type == TxType.CASH_IN -> BookList.INCOME
        else -> null
    }
    val showsMember = personal && categories == BookList.EXPENSE

    init {
        viewModelScope.launch {
            initialPartyId?.let { party = c.ledger.getParty(it) }
            billId?.let { id ->
                val bill = BookConfig.parse(c.settings.currentBusiness()?.config).bills.firstOrNull { it.id == id } ?: return@let
                if (bill.amountPaisa > 0) amount = Money.toInput(bill.amountPaisa)
                category = bill.category
                note = bill.name
            }
            initialProductId?.let { id -> c.ledger.getProduct(id)?.let { selectProduct(it) } }
        }
    }

    fun selectProduct(p: ProductEntity) {
        product = p
        val price = if (type == TxType.SALE || type == TxType.SALE_RETURN) p.salePricePaisa else p.purchasePricePaisa
        rate = Money.toInput(price)
        if (qty.isBlank()) qty = "1"
        error = null
    }

    fun selectProduct(p: ProductWithStock) = selectProduct(p.product)

    fun clearProduct() {
        product = null
        rate = ""
        discount = ""
    }

    private fun currentLine(): CartLine? =
        product?.let { CartLine(it, qtyMilli, Money.parseToPaisa(rate) ?: 0, Money.parseToPaisa(discount) ?: 0) }

    /** Moves the product being typed into the memo. false (and an error shown) when it is not complete. */
    fun addLine(): Boolean {
        val line = currentLine() ?: return true
        error = when {
            line.qtyMilli <= 0 -> LedgerValidationException.Reason.QTY_REQUIRED
            line.totalPaisa <= 0 -> LedgerValidationException.Reason.AMOUNT_REQUIRED
            else -> null
        }
        if (error != null) return false
        lines = lines + line
        clearProduct()
        qty = "1"
        return true
    }

    fun editLine(index: Int) {
        val line = lines.getOrNull(index) ?: return
        if (!addLine()) return
        lines = lines.filterIndexed { i, _ -> i != index }
        product = line.product
        qty = Qty.toInput(line.qtyMilli)
        rate = Money.toInput(line.ratePaisa)
        discount = Money.toInput(line.discountPaisa)
    }

    fun removeLine(index: Int) {
        lines = lines.filterIndexed { i, _ -> i != index }
    }

    fun quickAddParty(name: String, phone: String, partyType: PartyType) {
        viewModelScope.launch {
            val id = c.ledger.saveParty(null, partyType, name, phone, null, null, 0)
            party = c.ledger.getParty(id)
            error = null
        }
    }

    val qtyMilli: Long get() = Qty.parseToMilli(qty) ?: 0

    val totalPaisa: Long
        get() = when {
            type == TxType.STOCK_ADJUST -> 0
            product != null || lines.isNotEmpty() -> lines.sumOf { it.totalPaisa } + (currentLine()?.totalPaisa ?: 0)
            else -> Money.parseToPaisa(amount) ?: 0
        }

    val paidPaisa: Long
        get() = when {
            type == TxType.STOCK_ADJUST -> 0
            allowsCredit && credit -> Money.parseToPaisa(paid) ?: 0
            else -> totalPaisa
        }

    val duePaisa: Long get() = (totalPaisa - paidPaisa).coerceAtLeast(0)

    fun save() {
        if (saving) return
        error = null
        val base = TxDraft(
            type = type,
            partyId = party?.id,
            totalPaisa = totalPaisa,
            paidPaisa = paidPaisa,
            method = method,
            category = if (categories != null) category else null,
            member = if (showsMember) member else null,
            note = note,
            occurredAt = occurredAt,
        )
        val items = lines + listOfNotNull(currentLine())
        val drafts = when {
            type == TxType.STOCK_ADJUST ->
                listOf(base.copy(productId = product?.id, qtyMilli = if (increase) qtyMilli else -qtyMilli))
            items.isEmpty() -> listOf(base)
            else -> {
                val paidParts = Memo.allocatePaid(items.map { it.totalPaisa }, paidPaisa)
                items.mapIndexed { i, line ->
                    base.copy(
                        productId = line.product.id,
                        qtyMilli = line.qtyMilli,
                        ratePaisa = line.ratePaisa,
                        discountPaisa = line.discountPaisa,
                        totalPaisa = line.totalPaisa,
                        paidPaisa = paidParts[i],
                        note = if (i == 0) note else null,
                    )
                }
            }
        }
        saving = true
        viewModelScope.launch {
            try {
                val rows = c.ledger.addMemo(drafts)
                c.usage.saved(rows.first().type, rows.size)
                billId?.let { c.book.billDone(it) }
                billId = null
                budgetAlerts = if (showsMember) budgetAlerts() else emptyList()
                val names = (items.map { it.product } + listOfNotNull(product)).associateBy { it.id }
                saved = rows.map { tx ->
                    val p = tx.productId?.let { names[it] }
                    TxRow(tx, party?.name, party?.phone, p?.name, p?.unit, isReversed = false)
                }
            } catch (e: LedgerValidationException) {
                error = e.reason
            } finally {
                saving = false
            }
        }
    }

    /** The budgets this expense counts in that are nearly or fully used. */
    private suspend fun budgetAlerts(): List<BudgetUse> {
        val config = BookConfig.parse(c.settings.currentBusiness()?.config)
        if (config.budget.isEmpty() && config.budgetTotal <= 0) return emptyList()
        val (from, to) = Dates.range(Dates.month(occurredAt))
        val spent = c.ledger.spending(from, to).first().byCategory().associate { it.key to it.amount }
        return config.budgetUse(spent).filter { (it.key == null || it.key == category) && it.level != BudgetUse.Level.OK }
    }

    /** Clear the form for the next entry but keep the type (fast repeated entry at the counter). */
    fun reset() {
        saved = null
        lines = emptyList()
        party = null
        product = null
        amount = ""; qty = "1"; rate = ""; discount = ""; paid = ""; note = ""
        credit = shopCredit
        member = null
        occurredAt = Dates.now()
        error = null
    }

    suspend fun partyBalance(id: String): Long? = c.ledger.partyWithBalance(id)?.receivablePaisa
    suspend fun businessName(): String = c.settings.currentBusiness()?.name.orEmpty()
    suspend fun receipt(rows: List<TxRow>): ReceiptData = c.receiptData(rows)
}
