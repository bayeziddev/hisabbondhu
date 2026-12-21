package com.hisabbondhu.app.ui.screens.reports

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ListAlt
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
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
import com.hisabbondhu.app.data.local.SpendTotal
import com.hisabbondhu.app.ui.LocalBengali
import com.hisabbondhu.app.ui.LocalBook
import com.hisabbondhu.app.ui.appContainer
import com.hisabbondhu.app.ui.appViewModel
import com.hisabbondhu.app.ui.categoryIcon
import com.hisabbondhu.app.ui.categoryLabel
import com.hisabbondhu.app.ui.components.AppTopBar
import com.hisabbondhu.app.ui.components.EmptyState
import com.hisabbondhu.app.ui.components.LabelValue
import com.hisabbondhu.app.ui.components.NavRow
import com.hisabbondhu.app.ui.components.RowDivider
import com.hisabbondhu.app.ui.components.SectionCard
import com.hisabbondhu.app.ui.components.StatTile
import com.hisabbondhu.app.ui.memberLabel
import com.hisabbondhu.app.ui.money
import com.hisabbondhu.app.ui.nav.Routes
import com.hisabbondhu.app.ui.num
import com.hisabbondhu.app.ui.screens.plan.BudgetBar
import com.hisabbondhu.app.ui.theme.LocalMoneyColors
import com.hisabbondhu.app.util.Exporter
import com.hisabbondhu.app.util.PdfMonthReport
import com.hisabbondhu.app.util.Share
import java.time.YearMonth
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** One bar of a report; [key] null = not said. */
data class GroupTotal(val key: String?, val amount: Long)

private fun List<SpendTotal>.groupTotals(key: (SpendTotal) -> String?): List<GroupTotal> =
    groupBy(key).map { (k, rows) -> GroupTotal(k, rows.sumOf { it.amount }) }.filter { it.amount != 0L }.sortedByDescending { it.amount }

fun List<SpendTotal>.byCategory(): List<GroupTotal> = groupTotals { it.category }
fun List<SpendTotal>.byMember(): List<GroupTotal> = groupTotals { it.member }

data class PersonalReportUi(
    val month: YearMonth = Dates.month(),
    val summary: PeriodSummary = PeriodSummary.EMPTY,
    val categories: List<GroupTotal> = emptyList(),
    val members: List<GroupTotal> = emptyList(),
    val income: List<GroupTotal> = emptyList(),
    val lastSpent: Long = 0,
    /** Spending of the month before by category. */
    val lastCategories: Map<String?, Long> = emptyMap(),
    val dues: DueTotals = DueTotals(0, 0),
    val loaded: Boolean = false,
)

@OptIn(ExperimentalCoroutinesApi::class)
class PersonalReportViewModel(c: AppContainer) : ViewModel() {
    val month = MutableStateFlow(Dates.month())

    private val report = month.flatMapLatest { m ->
        val (from, to) = Dates.range(m)
        val (lastFrom, lastTo) = Dates.range(m.minusMonths(1))
        combine(
            c.ledger.summary(from, to),
            c.ledger.spending(from, to),
            c.ledger.incomeByCategory(from, to),
            c.ledger.spending(lastFrom, lastTo),
        ) { summary, spending, income, last ->
            PersonalReportUi(
                month = m,
                summary = summary,
                categories = spending.byCategory(),
                members = spending.byMember(),
                income = income.map { GroupTotal(it.category, it.amount) },
                lastSpent = last.sumOf { it.amount },
                lastCategories = last.byCategory().associate { it.key to it.amount },
                loaded = true,
            )
        }
    }

    val ui: StateFlow<PersonalReportUi> = combine(report, c.ledger.dueTotals()) { r, dues -> r.copy(dues = dues) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PersonalReportUi())
}

/** Monthly report of a personal book. */
@Composable
fun PersonalReportScreen(nav: NavHostController) {
    val vm = appViewModel { c, _ -> PersonalReportViewModel(c) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val mc = LocalMoneyColors.current
    val context = LocalContext.current
    val container = appContainer()
    val scope = rememberCoroutineScope()
    val s = ui.summary
    val left = s.income - s.spent
    val budgets = LocalBook.current.config.budgetUse(ui.categories.associate { it.key to it.amount })

    Scaffold(topBar = { AppTopBar(stringResource(R.string.report_month)) }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { vm.month.value = ui.month.minusMonths(1) }) {
                        Icon(Icons.Rounded.ChevronLeft, stringResource(R.string.previous_month))
                    }
                    Text(
                        Dates.formatMonth(ui.month, LocalBengali.current),
                        style = MaterialTheme.typography.titleLarge,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = { vm.month.value = ui.month.plusMonths(1) }, enabled = ui.month < Dates.month()) {
                        Icon(Icons.Rounded.ChevronRight, stringResource(R.string.next_month))
                    }
                }
            }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        StatTile(stringResource(R.string.list_expense), money(s.spent), mc.expense, Modifier.weight(1f))
                        StatTile(stringResource(R.string.month_income), money(s.income), mc.sale, Modifier.weight(1f))
                    }
                    StatTile(
                        stringResource(if (left < 0) R.string.month_short else R.string.month_left),
                        money(kotlin.math.abs(left)),
                        if (left < 0) mc.negative else mc.positive,
                        Modifier.fillMaxWidth(),
                    )
                    if (ui.lastSpent > 0) {
                        val more = s.spent - ui.lastSpent
                        Text(
                            when {
                                more > 0 -> stringResource(R.string.more_than_last_month, money(more))
                                more < 0 -> stringResource(R.string.less_than_last_month, money(-more))
                                else -> stringResource(R.string.same_as_last_month)
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (more > 0) mc.negative else mc.positive,
                        )
                    }
                }
            }
            if (ui.loaded && s.txCount == 0) {
                item { EmptyState(Icons.Rounded.ListAlt, stringResource(R.string.no_transactions_yet), stringResource(R.string.no_spending_month)) }
            }
            if (ui.categories.isNotEmpty()) {
                item {
                    SectionCard(title = stringResource(R.string.top_categories)) {
                        CategoryBars(ui.categories, s.spent, ui.lastCategories.takeIf { ui.lastSpent > 0 })
                        if (s.purchases != 0L) LabelValue(stringResource(R.string.spent_on_credit), money(s.purchases), mc.warning)
                    }
                }
            }
            if (budgets.isNotEmpty()) {
                item { SectionCard(title = stringResource(R.string.budget_title)) { budgets.forEach { BudgetBar(it) } } }
            }
            if (ui.members.any { it.key != null }) {
                item {
                    SectionCard(title = stringResource(R.string.by_member)) {
                        ui.members.forEach { Bar(memberLabel(it.key), it.amount, s.spent, mc.purchase) }
                    }
                }
            }
            if (ui.income.isNotEmpty()) {
                item {
                    SectionCard(title = stringResource(R.string.income_sources)) {
                        ui.income.forEach { Bar(categoryLabel(it.key), it.amount, s.income, mc.sale) }
                    }
                }
            }
            item {
                SectionCard(title = stringResource(R.string.balances_now)) {
                    LabelValue(stringResource(R.string.total_receivable), money(ui.dues.receivable), mc.positive)
                    LabelValue(stringResource(R.string.total_payable), money(ui.dues.payable), mc.warning)
                }
            }
            item {
                SectionCard(title = stringResource(R.string.export_data), contentPadding = PaddingValues(vertical = 8.dp)) {
                    NavRow(Icons.Rounded.ListAlt, stringResource(R.string.all_transactions)) { nav.navigate(Routes.TRANSACTIONS) }
                    RowDivider()
                    NavRow(Icons.Rounded.PictureAsPdf, stringResource(R.string.month_pdf), stringResource(R.string.month_pdf_desc)) {
                        scope.launch {
                            val file = PdfMonthReport.create(context, ui, container.settings.currentBusiness()?.name.orEmpty())
                            Share.file(context, file, "application/pdf", context.getString(R.string.month_pdf))
                        }
                    }
                    RowDivider()
                    NavRow(Icons.Rounded.TableChart, stringResource(R.string.export_csv), stringResource(R.string.month_csv_desc)) {
                        scope.launch {
                            val (from, to) = Dates.range(ui.month)
                            val file = Exporter.transactionsCsv(context, container, from, to)
                            Share.file(context, file, "text/csv", context.getString(R.string.export_csv))
                        }
                    }
                    RowDivider()
                    NavRow(Icons.Rounded.Backup, stringResource(R.string.export_backup), stringResource(R.string.export_backup_desc)) {
                        scope.launch {
                            val file = Exporter.fullBackupJson(context, container)
                            Share.file(context, file, "application/json", context.getString(R.string.export_backup))
                            Toast.makeText(context, R.string.backup_ready, Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }
            item {
                Text(
                    stringResource(R.string.personal_disclaimer),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** Spending by category; [last] = the month before, when there is something to compare with. */
@Composable
fun CategoryBars(items: List<GroupTotal>, total: Long, last: Map<String?, Long>? = null) {
    val mc = LocalMoneyColors.current
    val config = LocalBook.current.config
    items.forEach { c ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(categoryIcon(c.key, config), null, Modifier.size(20.dp), tint = mc.expense)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Bar(
                    categoryLabel(c.key), c.amount, total, mc.expense,
                    last?.let { stringResource(R.string.last_month_value, money(it[c.key] ?: 0)) },
                )
            }
        }
    }
}

/** Share of the whole in percent, never outside 0–100 (a correction can make a group negative). */
fun percentOf(amount: Long, total: Long): Int = if (total <= 0) 0 else (amount * 100 / total).coerceIn(0, 100).toInt()

@Composable
private fun Bar(label: String, amount: Long, total: Long, color: androidx.compose.ui.graphics.Color, note: String? = null) {
    val percent = percentOf(amount, total)
    Column(Modifier.padding(vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Text(money(amount), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
        }
        LinearProgressIndicator(
            progress = { percent / 100f },
            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp).height(6.dp),
            color = color,
            trackColor = color.copy(alpha = 0.12f),
        )
        Text(
            listOfNotNull(stringResource(R.string.percent, num(percent)), note).joinToString(" • "),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
