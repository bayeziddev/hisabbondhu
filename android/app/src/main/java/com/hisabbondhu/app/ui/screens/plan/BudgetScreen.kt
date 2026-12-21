package com.hisabbondhu.app.ui.screens.plan

import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import com.hisabbondhu.app.core.Limits
import com.hisabbondhu.app.core.Money
import com.hisabbondhu.app.domain.BookList
import com.hisabbondhu.app.domain.BudgetUse
import com.hisabbondhu.app.ui.LocalBengali
import com.hisabbondhu.app.ui.LocalBook
import com.hisabbondhu.app.ui.appContainer
import com.hisabbondhu.app.ui.appViewModel
import com.hisabbondhu.app.ui.categoryIcon
import com.hisabbondhu.app.ui.categoryLabel
import com.hisabbondhu.app.ui.components.AmountField
import com.hisabbondhu.app.ui.components.AppTopBar
import com.hisabbondhu.app.ui.money
import com.hisabbondhu.app.ui.num
import com.hisabbondhu.app.ui.screens.reports.byCategory
import com.hisabbondhu.app.ui.theme.LocalMoneyColors
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@OptIn(ExperimentalCoroutinesApi::class)
class BudgetViewModel(c: AppContainer) : ViewModel() {
    /** This month's spending by category. */
    val spent = Dates.today().flatMapLatest {
        val (from, to) = Dates.range(Dates.month())
        c.ledger.spending(from, to)
    }.map { rows -> rows.byCategory().associate { it.key to it.amount } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())
}

/** Monthly budget of a personal book: one for everything, and one for each category that needs it. */
@Composable
fun BudgetScreen(nav: NavHostController) {
    val vm = appViewModel { c, _ -> BudgetViewModel(c) }
    val spent by vm.spent.collectAsStateWithLifecycle()
    val book = LocalBook.current
    val config = book.config
    val used = config.budgetUse(spent)
    // A hidden category keeps its budget visible, so it can still be taken away.
    val free = config.choices(book.kind, BookList.EXPENSE).filter { it !in config.budget }
    val repo = appContainer().book
    val scope = rememberCoroutineScope()
    var editing by remember { mutableStateOf<BudgetKey?>(null) }

    Scaffold(
        topBar = {
            AppTopBar(stringResource(R.string.budget_title), subtitle = Dates.formatMonth(Dates.month(), LocalBengali.current), onBack = { nav.popBackStack() })
        },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(16.dp)) {
            item {
                Text(
                    stringResource(R.string.budget_help),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
            }
            if (config.budgetTotal <= 0) {
                item { AddRow(stringResource(R.string.budget_all), null, "budget_total") { editing = BudgetKey(null) } }
            }
            items(used, key = { "used:" + it.key }) { use ->
                BudgetBar(use, Modifier.clickable { editing = BudgetKey(use.key) }.testTag("budget_" + (use.key ?: "total")))
            }
            if (free.isNotEmpty()) {
                item {
                    Text(
                        stringResource(R.string.budget_by_category),
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.padding(top = 16.dp, bottom = 4.dp),
                    )
                }
            }
            items(free, key = { "free:$it" }) { key -> AddRow(categoryLabel(key), key, "budget_$key") { editing = BudgetKey(key) } }
        }
    }

    editing?.let { (key) ->
        BudgetDialog(
            title = if (key == null) stringResource(R.string.budget_all) else categoryLabel(key),
            current = if (key == null) config.budgetTotal else config.budget[key] ?: 0,
            onSave = { paisa -> editing = null; scope.launch { repo.setBudget(key, paisa) } },
            onDismiss = { editing = null },
        )
    }
}

private data class BudgetKey(val key: String?)

@Composable
private fun AddRow(label: String, key: String?, tag: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 14.dp).testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(budgetIcon(key), null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(12.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Icon(Icons.Rounded.Add, stringResource(R.string.budget_set), tint = MaterialTheme.colorScheme.primary)
    }
}

@Composable
private fun budgetIcon(key: String?) =
    if (key == null) Icons.Rounded.AccountBalanceWallet else categoryIcon(key, LocalBook.current.config)

/** Asks for the monthly amount; saving it empty takes the budget away. */
@Composable
fun BudgetDialog(title: String, current: Long, onSave: (Long) -> Unit, onDismiss: () -> Unit) {
    var amount by rememberSaveable { mutableStateOf(if (current > 0) Money.toInput(current) else "") }
    val save = { onSave((Money.parseToPaisa(amount) ?: 0).coerceIn(0, Limits.MAX_PAISA)) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            AmountField(
                amount, { amount = it }, stringResource(R.string.budget_month_amount),
                modifier = Modifier.testTag("budget_amount"),
                supportingText = if (current > 0) stringResource(R.string.budget_empty_removes) else null,
                imeAction = androidx.compose.ui.text.input.ImeAction.Done,
                onDone = save,
            )
        },
        confirmButton = { Button(onClick = save, modifier = Modifier.testTag("budget_save")) { Text(stringResource(R.string.save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun BudgetUse.color(): Color {
    val mc = LocalMoneyColors.current
    return when (level) {
        BudgetUse.Level.OK -> mc.positive
        BudgetUse.Level.NEAR -> mc.warning
        BudgetUse.Level.OVER -> mc.negative
    }
}

@Composable
private fun BudgetUse.leftText(): String = when {
    spent > limit -> stringResource(R.string.budget_over, money(spent - limit))
    spent == limit -> stringResource(R.string.budget_finished)
    else -> stringResource(R.string.budget_left, money(limit - spent))
}

/** Spent against the budget: green, orange from 80%, red from 100%. */
@Composable
fun BudgetBar(use: BudgetUse, modifier: Modifier = Modifier) {
    val color = use.color()
    Row(modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(budgetIcon(use.key), null, Modifier.size(22.dp), tint = color)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (use.key == null) stringResource(R.string.budget_all) else categoryLabel(use.key),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
                Text(money(use.spent) + " / " + money(use.limit), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            }
            LinearProgressIndicator(
                progress = { use.percent.coerceAtMost(100) / 100f },
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp).height(6.dp),
                color = color,
                trackColor = color.copy(alpha = 0.12f),
            )
            Text(
                stringResource(R.string.percent, num(use.percent)) + " • " + use.leftText(),
                style = MaterialTheme.typography.labelSmall,
                color = if (use.level == BudgetUse.Level.OK) MaterialTheme.colorScheme.onSurfaceVariant else color,
            )
        }
    }
}

/** One line under "Saved" when the entry took a budget to 80% or more. */
@Composable
fun BudgetAlert(use: BudgetUse) {
    val name = if (use.key == null) stringResource(R.string.budget_all) else categoryLabel(use.key)
    Text(
        stringResource(R.string.budget_alert, name, num(use.percent)) + " " + use.leftText(),
        color = use.color(),
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.padding(vertical = 4.dp).testTag("budget_alert"),
    )
}
