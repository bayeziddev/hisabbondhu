package com.hisabbondhu.app.ui.screens.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ReceiptLong
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavHostController
import com.hisabbondhu.app.AppContainer
import com.hisabbondhu.app.R
import com.hisabbondhu.app.core.Dates
import com.hisabbondhu.app.data.local.DueTotals
import com.hisabbondhu.app.data.local.PeriodSummary
import com.hisabbondhu.app.data.local.TxRow
import com.hisabbondhu.app.domain.TxType
import com.hisabbondhu.app.ui.LocalBook
import com.hisabbondhu.app.ui.appViewModel
import com.hisabbondhu.app.ui.components.AppTopBar
import com.hisabbondhu.app.ui.components.EmptyState
import com.hisabbondhu.app.ui.components.QuickAction
import com.hisabbondhu.app.ui.components.SectionCard
import com.hisabbondhu.app.ui.components.StatTile
import com.hisabbondhu.app.ui.components.SyncChip
import com.hisabbondhu.app.ui.date
import com.hisabbondhu.app.ui.icon
import com.hisabbondhu.app.ui.money
import com.hisabbondhu.app.ui.nav.Routes
import com.hisabbondhu.app.ui.nav.switchTab
import com.hisabbondhu.app.ui.screens.books.BooksSheet
import com.hisabbondhu.app.ui.screens.plan.BillsDueCard
import com.hisabbondhu.app.ui.screens.plan.BudgetBar
import com.hisabbondhu.app.ui.screens.reports.CategoryBars
import com.hisabbondhu.app.ui.screens.reports.GroupTotal
import com.hisabbondhu.app.ui.screens.reports.byCategory
import com.hisabbondhu.app.ui.screens.tx.TxListItem
import com.hisabbondhu.app.ui.theme.LocalMoneyColors
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn

data class PersonalHomeUi(
    val name: String = "",
    val month: PeriodSummary = PeriodSummary.EMPTY,
    val categories: List<GroupTotal> = emptyList(),
    val dues: DueTotals = DueTotals(0, 0),
    val cashBalance: Long = 0,
    val recent: List<TxRow> = emptyList(),
    val sync: HomeSync = HomeSync(),
    val loaded: Boolean = false,
)

@OptIn(ExperimentalCoroutinesApi::class)
class PersonalHomeViewModel(c: AppContainer) : ViewModel() {
    // Follows the calendar: a new month starts at zero without reopening the app.
    private val month = Dates.today().flatMapLatest {
        val (from, to) = Dates.range(Dates.month())
        combine(c.ledger.summary(from, to), c.ledger.spending(from, to), ::Pair)
    }

    private val money = combine(
        month, c.ledger.dueTotals(), c.ledger.balanceByMethod(), c.settings.business,
    ) { (summary, spending), dues, methods, book ->
        PersonalHomeUi(
            name = book?.name.orEmpty(),
            month = summary,
            categories = spending.byCategory(),
            dues = dues,
            cashBalance = (book?.openingCashPaisa ?: 0) + methods.sumOf { it.amount },
        )
    }

    val ui: StateFlow<PersonalHomeUi> = combine(money, c.ledger.recent(8), homeSync(c)) { m, recent, sync ->
        m.copy(recent = recent, sync = sync, loaded = true)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PersonalHomeUi())
}

/** Home of a personal book: this month's spending and income, who owes whom, where the money went. */
@Composable
fun PersonalHomeScreen(nav: NavHostController) {
    val vm = appViewModel { c, _ -> PersonalHomeViewModel(c) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    var showBooks by rememberSaveable { mutableStateOf(false) }
    if (showBooks) BooksSheet(nav) { showBooks = false }
    val mc = LocalMoneyColors.current
    val budgets = LocalBook.current.config.budgetUse(ui.categories.associate { it.key to it.amount })

    Scaffold(
        topBar = {
            AppTopBar(
                title = ui.name.ifBlank { stringResource(R.string.app_name) },
                subtitle = date(Dates.now()),
                onTitleClick = { showBooks = true },
                actions = {
                    SyncChip(ui.sync.state, ui.sync.pending) { nav.navigate(Routes.ACCOUNT) }
                    Spacer(Modifier.width(8.dp))
                },
            )
        },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(bottom = 24.dp)) {
            if (!ui.sync.online) item { OfflineBanner() }
            item { MonthCard(ui.month) { nav.switchTab(Routes.REPORTS) } }
            item { BillsDueCard(nav) }
            item {
                val action: @Composable (TxType, Int, Color, Modifier) -> Unit = { type, label, color, modifier ->
                    QuickAction(type.icon(), stringResource(label), color, modifier) { nav.navigate(Routes.txNew(type)) }
                }
                Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        action(TxType.EXPENSE, R.string.action_expense, mc.expense, Modifier.weight(1f).testTag("qa_expense"))
                        action(TxType.CASH_IN, R.string.tx_income, mc.sale, Modifier.weight(1f).testTag("qa_income"))
                        action(TxType.PURCHASE, R.string.action_shop_credit, mc.warning, Modifier.weight(1f).testTag("qa_shop_credit"))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        action(TxType.PAYMENT_OUT, R.string.action_payment_out, mc.purchase, Modifier.weight(1f).testTag("qa_gave"))
                        action(TxType.PAYMENT_IN, R.string.action_payment_in, mc.paymentIn, Modifier.weight(1f).testTag("qa_got"))
                    }
                }
            }
            item {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    val toParties = Modifier.weight(1f).clip(MaterialTheme.shapes.medium).clickable { nav.switchTab(Routes.PARTIES) }
                    StatTile(stringResource(R.string.cash_in_hand), money(ui.cashBalance), MaterialTheme.colorScheme.primary, Modifier.weight(1.2f))
                    StatTile(stringResource(R.string.you_will_get), money(ui.dues.receivable), mc.positive, toParties)
                    StatTile(stringResource(R.string.you_will_give), money(ui.dues.payable), mc.warning, toParties)
                }
            }
            if (budgets.isNotEmpty()) {
                item {
                    SectionCard(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp).testTag("home_budget"),
                        title = stringResource(R.string.budget_title),
                        action = { TextButton(onClick = { nav.navigate(Routes.BUDGET) }) { Text(stringResource(R.string.see_all)) } },
                    ) { budgets.take(3).forEach { BudgetBar(it) } }
                }
            }
            if (ui.categories.isNotEmpty()) {
                item {
                    SectionCard(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        title = stringResource(R.string.top_categories),
                    ) { CategoryBars(ui.categories.take(4), ui.month.spent) }
                }
            }
            item {
                Row(
                    Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stringResource(R.string.recent_transactions), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    TextButton(onClick = { nav.navigate(Routes.TRANSACTIONS) }) { Text(stringResource(R.string.see_all)) }
                }
            }
            if (ui.loaded && ui.recent.isEmpty()) {
                item {
                    EmptyState(
                        icon = Icons.Rounded.ReceiptLong,
                        title = stringResource(R.string.empty_home_title),
                        message = stringResource(R.string.empty_personal_message),
                        actionLabel = stringResource(R.string.action_first_expense),
                        onAction = { nav.navigate(Routes.txNew(TxType.EXPENSE)) },
                    )
                }
            }
            items(ui.recent, key = { it.tx.id }) { row -> TxListItem(row) { nav.navigate(Routes.tx(row.tx.id)) } }
        }
    }
}

@Composable
private fun MonthCard(month: PeriodSummary, onClick: () -> Unit) {
    val mc = LocalMoneyColors.current
    val left = month.income - month.spent
    Box(
        Modifier
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.extraLarge)
            .background(Brush.linearGradient(listOf(mc.heroStart, mc.heroEnd)))
            .clickable(onClick = onClick),
    ) {
        Column(Modifier.padding(20.dp)) {
            Text(stringResource(R.string.month_spent), color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.labelLarge)
            Text(
                money(month.spent), color = Color.White, style = MaterialTheme.typography.displaySmall,
                fontWeight = FontWeight.Bold, modifier = Modifier.testTag("month_spent"),
            )
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth()) {
                HeroStat(stringResource(R.string.month_income), money(month.income), Modifier.weight(1f))
                HeroStat(
                    stringResource(if (left < 0) R.string.month_short else R.string.month_left),
                    money(kotlin.math.abs(left)),
                    Modifier.weight(1f),
                )
            }
        }
    }
}
