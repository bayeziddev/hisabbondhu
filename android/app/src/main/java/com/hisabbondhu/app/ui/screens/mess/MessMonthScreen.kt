package com.hisabbondhu.app.ui.screens.mess

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Chat
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.hisabbondhu.app.R
import com.hisabbondhu.app.core.Dates
import com.hisabbondhu.app.domain.MessMonth
import com.hisabbondhu.app.ui.appContainer
import com.hisabbondhu.app.ui.appViewModel
import com.hisabbondhu.app.ui.categoryLabel
import com.hisabbondhu.app.ui.components.AppTopBar
import com.hisabbondhu.app.ui.components.ConfirmDialog
import com.hisabbondhu.app.ui.components.LabelValue
import com.hisabbondhu.app.ui.components.NavRow
import com.hisabbondhu.app.ui.components.RowDivider
import com.hisabbondhu.app.ui.components.SectionCard
import com.hisabbondhu.app.ui.money
import com.hisabbondhu.app.ui.nav.Routes
import com.hisabbondhu.app.ui.qty
import com.hisabbondhu.app.ui.screens.reports.ExportCard
import com.hisabbondhu.app.util.MessPdf
import com.hisabbondhu.app.util.MessText
import com.hisabbondhu.app.util.Share
import com.hisabbondhu.app.util.shown
import kotlinx.coroutines.launch

/** The accounts of a month: the rate, all costs, who pays and who gets back; sharing them and closing the month. */
@Composable
fun MessMonthScreen(nav: NavHostController) {
    val container = appContainer()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val vm = appViewModel { c, _ -> MessViewModel(c) }
    val view by vm.view.collectAsStateWithLifecycle()
    var chosen by rememberSaveable { mutableStateOf<String?>(null) }
    var asking by remember { mutableStateOf<MessMonth?>(null) }
    MessMessages(vm)

    Scaffold(topBar = { AppTopBar(stringResource(R.string.mess_month_accounts)) }) { padding ->
        val v = view ?: return@Scaffold
        val index = v.months.indexOfFirst { it.month.toString() == chosen }.takeIf { it >= 0 } ?: v.months.lastIndex
        val m = v.months[index]
        val closed = v.rules.isClosed(m.month)
        // Months are closed one after the other, and only the last closed one can be opened again.
        val canClose = v.manager && index < v.months.lastIndex && v.months.firstOrNull { !v.rules.isClosed(it.month) } == m
        val canOpen = v.manager && closed && v.rules.closed == m.month.toString()

        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Stepper(
                    monthText(m.month), { chosen = v.months[index - 1].month.toString() }, { chosen = v.months[index + 1].month.toString() },
                    canBack = index > 0, canNext = index < v.months.lastIndex,
                )
                Text(
                    stringResource(R.string.mess_day_range, dayText(m.days.first), dayText(m.days.last)) +
                        if (closed) " • " + stringResource(R.string.mess_closed) else "",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            item {
                SectionCard {
                    LabelValue(stringResource(R.string.mess_rate), money(m.rate), MaterialTheme.colorScheme.primary)
                    LabelValue(stringResource(R.string.mess_total_meals), qty(m.meals))
                    LabelValue(stringResource(R.string.mess_total_bazar), money(m.mealPool))
                    m.fixed.forEach { LabelValue(categoryLabel(it.category), money(it.paisa)) }
                    LabelValue(stringResource(R.string.mess_total_deposit), money(m.deposits))
                    LabelValue(stringResource(R.string.mess_cash), money(m.cash))
                }
            }
            item {
                SectionCard(title = stringResource(R.string.mess_who_owes)) {
                    m.shown().forEach { a -> AccountRow(a) { nav.navigate(Routes.party(a.member.id)) } }
                }
            }
            if (canClose) {
                item {
                    SectionCard {
                        Text(stringResource(R.string.mess_close_help), style = MaterialTheme.typography.bodyMedium)
                        Button(onClick = { asking = m }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp).testTag("month_close")) {
                            Icon(Icons.Rounded.Lock, null)
                            Text(stringResource(R.string.mess_close), Modifier.padding(start = 8.dp))
                        }
                    }
                }
            }
            if (canOpen) {
                item {
                    TextButton(onClick = {
                        val before = m.month.minusMonths(1).toString().takeIf { index > 0 }.orEmpty()
                        scope.launch { container.book.setMess { it.copy(closed = before) } }
                    }, modifier = Modifier.testTag("month_open")) {
                        Icon(Icons.Rounded.LockOpen, null)
                        Text(stringResource(R.string.mess_open_again), Modifier.padding(start = 8.dp))
                    }
                }
            }
            item {
                ExportCard(nav, stringResource(R.string.month_csv_desc), { Dates.startOfDay(java.time.LocalDate.ofEpochDay(m.days.first)) to dayMs(m.days.last + 1) }) {
                    NavRow(Icons.Rounded.Image, stringResource(R.string.mess_share_image), stringResource(R.string.mess_share_image_desc), tag = "share_image") {
                        scope.launch { Share.file(context, MessPdf.image(context, v.name, m), "image/png", context.getString(R.string.mess_month_accounts)) }
                    }
                    RowDivider()
                    NavRow(Icons.Rounded.Chat, stringResource(R.string.mess_share_text)) { Share.text(context, MessText.forGroup(context, v.name, m)) }
                    RowDivider()
                    NavRow(Icons.Rounded.PictureAsPdf, stringResource(R.string.month_pdf)) {
                        scope.launch { Share.file(context, MessPdf.pdf(context, v.name, m), "application/pdf", context.getString(R.string.month_pdf)) }
                    }
                    RowDivider()
                }
            }
            if (v.months.size > 1) item { MonthTable(v.months.takeLast(12).reversed()) }
        }
    }

    asking?.let { m ->
        ConfirmDialog(
            title = stringResource(R.string.mess_close),
            message = stringResource(R.string.mess_close_message, monthText(m.month)),
            confirmLabel = stringResource(R.string.mess_close),
            onConfirm = { asking = null; scope.launch { container.book.setMess { it.copy(closed = m.month.toString()) } } },
            onDismiss = { asking = null },
        )
    }
}

/** A year side by side: is the rate or the electricity bill rising? */
@Composable
private fun MonthTable(months: List<MessMonth>) {
    SectionCard(title = stringResource(R.string.mess_by_month)) {
        TableRow(
            stringResource(R.string.period_month_word), stringResource(R.string.mess_rate), stringResource(R.string.mess_total_bazar),
            stringResource(R.string.mess_other_costs), head = true,
        )
        months.forEach { m -> TableRow(monthText(m.month), money(m.rate), money(m.mealPool), money(m.fixedTotal)) }
    }
}

@Composable
private fun TableRow(a: String, b: String, c: String, d: String, head: Boolean = false) {
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        listOf(a, b, c, d).forEachIndexed { i, text ->
            Text(
                text, Modifier.weight(if (i == 0) 1.2f else 1f),
                style = MaterialTheme.typography.bodySmall, fontWeight = if (head) FontWeight.Bold else null,
                textAlign = if (i == 0) null else androidx.compose.ui.text.style.TextAlign.End,
            )
        }
    }
}
