package com.hisabbondhu.app.ui.screens.mess

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.hisabbondhu.app.R
import com.hisabbondhu.app.domain.MessRules
import com.hisabbondhu.app.ui.appContainer
import com.hisabbondhu.app.ui.appViewModel
import com.hisabbondhu.app.ui.components.AppTopBar
import com.hisabbondhu.app.ui.components.SectionCard
import com.hisabbondhu.app.ui.num
import com.hisabbondhu.app.ui.qty
import kotlinx.coroutines.launch

private val WEIGHTS = listOf(0, 250, 500, 750, 1000)
private val CUTOFFS = listOf(18, 19, 20, 21, 22, 23)

/** What a meal counts, when the month begins, until when members may change meals. Members can read it and report the mess. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MessRulesScreen(nav: NavHostController) {
    val container = appContainer()
    val scope = rememberCoroutineScope()
    val vm = appViewModel { c, _ -> MessViewModel(c) }
    val view by vm.view.collectAsStateWithLifecycle()
    val state by vm.state.collectAsStateWithLifecycle()
    var report by rememberSaveable { mutableStateOf("") }
    MessMessages(vm)
    LaunchedEffect(Unit) { vm.refresh() }

    Scaffold(topBar = { AppTopBar(stringResource(R.string.mess_rules), onBack = { nav.popBackStack() }) }) { padding ->
        val v = view ?: return@Scaffold
        val rules = v.rules
        fun set(change: (MessRules) -> MessRules) { scope.launch { container.book.setMess(change) } }
        val weights = rules.weightsOn(v.today)
        Column(
            Modifier.fillMaxSize().padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SectionCard(title = stringResource(R.string.mess_weights)) {
                Text(stringResource(R.string.mess_weights_help), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                weights.forEachIndexed { slot, now ->
                    Text(stringResource(mealName(slot)), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        (WEIGHTS + now).distinct().sorted().forEach { w ->
                            FilterChip(
                                selected = w == now,
                                enabled = v.manager,
                                onClick = { set { it.withWeights(weights.mapIndexed { i, old -> if (i == slot) w else old }, v.today) } },
                                label = { Text(if (w == 0) stringResource(R.string.mess_not_cooked) else qty(w.toLong())) },
                                modifier = Modifier.testTag("weight_${slot}_$w"),
                            )
                        }
                    }
                }
            }
            SectionCard(title = stringResource(R.string.mess_month_start)) {
                // The months that are closed were counted from this day, so it cannot move any more.
                val can = v.manager && rules.closed.isEmpty()
                Stepper(
                    stringResource(R.string.mess_month_start_day, num(rules.monthStart)),
                    { set { it.copy(monthStart = it.monthStart - 1) } }, { set { it.copy(monthStart = it.monthStart + 1) } },
                    canBack = can && rules.monthStart > 1, canNext = can && rules.monthStart < 28,
                )
                if (v.manager && !can) Text(stringResource(R.string.mess_month_start_fixed), style = MaterialTheme.typography.bodySmall)
            }
            SectionCard(title = stringResource(R.string.mess_cutoff)) {
                Text(stringResource(R.string.mess_cutoff_help), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    CUTOFFS.forEach { h ->
                        FilterChip(rules.cutoff == h, { set { it.copy(cutoff = h) } }, { Text(stringResource(if (h < 20) R.string.mess_hour_evening else R.string.mess_hour, num(h - 12))) }, enabled = v.manager)
                    }
                }
            }
            if (v.manager) {
                InviteCard(vm, v, state)
            } else {
                SectionCard(title = stringResource(R.string.mess_report)) {
                    OutlinedTextField(
                        report, { report = it.take(2000) }, Modifier.fillMaxWidth().testTag("report_text"),
                        label = { Text(stringResource(R.string.mess_report_what)) }, minLines = 2,
                        supportingText = { Text(stringResource(R.string.mess_report_help)) },
                    )
                    OutlinedButton(
                        onClick = { vm.run(R.string.mess_report_sent, onDone = { report = "" }) { report(report.trim()) } },
                        enabled = !vm.busy && report.trim().length >= 5,
                    ) { Text(stringResource(R.string.send_message)) }
                }
            }
        }
    }
}
