package com.hisabbondhu.app.ui.screens.mess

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
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.ShoppingBasket
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.hisabbondhu.app.R
import com.hisabbondhu.app.core.Dates
import com.hisabbondhu.app.data.remote.dto.JoinRequestDto
import com.hisabbondhu.app.data.remote.dto.MessState
import com.hisabbondhu.app.data.repo.MessView
import com.hisabbondhu.app.domain.MemberAccount
import com.hisabbondhu.app.domain.TxType
import com.hisabbondhu.app.ui.appViewModel
import com.hisabbondhu.app.ui.components.AppTopBar
import com.hisabbondhu.app.ui.components.NameAvatar
import com.hisabbondhu.app.ui.components.QuickAction
import com.hisabbondhu.app.ui.components.SectionCard
import com.hisabbondhu.app.ui.components.SyncChip
import com.hisabbondhu.app.ui.date
import com.hisabbondhu.app.ui.money
import com.hisabbondhu.app.ui.nav.Routes
import com.hisabbondhu.app.ui.nav.switchTab
import com.hisabbondhu.app.ui.qty
import com.hisabbondhu.app.ui.screens.books.BooksSheet
import com.hisabbondhu.app.ui.screens.home.HeroStat
import com.hisabbondhu.app.ui.screens.home.OfflineBanner
import com.hisabbondhu.app.ui.screens.plan.BillsDueCard
import com.hisabbondhu.app.ui.screens.tx.TxListItem
import com.hisabbondhu.app.ui.theme.LocalMoneyColors
import com.hisabbondhu.app.util.Share

/** Home of a mess: the meal rate as it stands, plates today, what waits for the manager, and who owes how much. */
@Composable
fun MessHomeScreen(nav: NavHostController) {
    val vm = appViewModel { c, _ -> MessViewModel(c) }
    val view by vm.view.collectAsStateWithLifecycle()
    val state by vm.state.collectAsStateWithLifecycle()
    val sync by vm.sync.collectAsStateWithLifecycle()
    val recent by vm.recent.collectAsStateWithLifecycle()
    var showBooks by rememberSaveable { mutableStateOf(false) }
    if (showBooks) BooksSheet(nav) { showBooks = false }
    val mc = LocalMoneyColors.current
    MessMessages(vm)
    LaunchedEffect(sync.online) { vm.refresh() }

    Scaffold(
        topBar = {
            AppTopBar(
                title = view?.name.orEmpty().ifBlank { stringResource(R.string.kind_mess) },
                subtitle = date(Dates.now()),
                onTitleClick = { showBooks = true },
                actions = {
                    SyncChip(sync.state, sync.pending) { nav.navigate(Routes.ACCOUNT) }
                    Spacer(Modifier.width(8.dp))
                },
            )
        },
    ) { padding ->
        val v = view ?: return@Scaffold
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(bottom = 24.dp)) {
            if (!sync.online) item { OfflineBanner() }
            item { RateCard(v) { nav.switchTab(Routes.REPORTS) } }
            item {
                SectionCard(
                    Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    title = stringResource(R.string.mess_plates_today),
                    action = { TextButton(onClick = { nav.switchTab(Routes.MEALS) }) { Text(stringResource(R.string.mess_meal_sheet)) } },
                ) { Plates(v, v.today) }
            }
            item {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    QuickAction(Icons.Rounded.ShoppingBasket, stringResource(R.string.mess_bazar), mc.expense, Modifier.weight(1f).testTag("qa_bazar")) {
                        nav.navigate(Routes.txNew(TxType.EXPENSE, category = "bazar"))
                    }
                    QuickAction(Icons.Rounded.Payments, stringResource(R.string.mess_deposit), mc.paymentIn, Modifier.weight(1f).testTag("qa_deposit")) {
                        nav.navigate(Routes.txNew(TxType.PAYMENT_IN))
                    }
                    if (v.canWrite) {
                        QuickAction(Icons.Rounded.ReceiptLong, stringResource(R.string.mess_bill), mc.warning, Modifier.weight(1f).testTag("qa_bill")) {
                            nav.navigate(Routes.txNew(TxType.EXPENSE, category = "rent"))
                        }
                    } else {
                        QuickAction(Icons.Rounded.Restaurant, stringResource(R.string.mess_my_meals), mc.warning, Modifier.weight(1f)) { nav.switchTab(Routes.MEALS) }
                    }
                }
            }
            state?.let { s ->
                items(s.requests, key = { "r" + it.id }) { JoinRequestCard(vm, v, s, it) }
                items(s.proposals, key = { "p" + it.id }) { p -> ProposalCard(vm, v, p) }
            }
            if (v.manager) {
                if (v.active.size < 2) item { InviteCard(vm, v, state) }
                val open = v.months.dropLast(1).firstOrNull { !v.rules.isClosed(it.month) }
                if (open != null) {
                    item {
                        SectionCard(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                            Text(stringResource(R.string.mess_close_hint, monthText(open.month)), style = MaterialTheme.typography.bodyMedium)
                            TextButton(onClick = { nav.switchTab(Routes.REPORTS) }) { Text(stringResource(R.string.mess_month_accounts)) }
                        }
                    }
                }
            }
            item { BoardCard(v) { nav.navigate(Routes.MESS_BOARD) } }
            item { BillsDueCard(nav) }
            v.current.of(v.me)?.let { mine ->
                item {
                    SectionCard(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), title = stringResource(R.string.mess_my_account)) {
                        AccountRow(mine) { nav.navigate(Routes.party(mine.member.id)) }
                    }
                }
            }
            item {
                SectionCard(
                    Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    title = stringResource(R.string.mess_who_owes),
                    action = { TextButton(onClick = { nav.switchTab(Routes.PARTIES) }) { Text(stringResource(R.string.see_all)) } },
                ) { v.accountsByDue().take(5).forEach { a -> AccountRow(a) { nav.navigate(Routes.party(a.member.id)) } } }
            }
            item {
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.recent_transactions), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    TextButton(onClick = { nav.navigate(Routes.TRANSACTIONS) }) { Text(stringResource(R.string.see_all)) }
                }
            }
            if (recent.isEmpty()) {
                item {
                    Text(
                        stringResource(R.string.mess_empty), Modifier.padding(16.dp),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(recent, key = { it.tx.id }) { row -> TxListItem(row) { nav.navigate(Routes.tx(row.tx.id)) } }
        }
    }
}

@Composable
private fun RateCard(v: MessView, onClick: () -> Unit) {
    val mc = LocalMoneyColors.current
    val m = v.current
    Box(
        Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth().clip(MaterialTheme.shapes.extraLarge)
            .background(Brush.linearGradient(listOf(mc.heroStart, mc.heroEnd))).clickable(onClick = onClick).testTag("meal_rate"),
    ) {
        Column(Modifier.padding(20.dp)) {
            Text(
                monthText(m.month) + " • " + stringResource(R.string.mess_rate),
                color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.labelLarge,
            )
            Text(money(m.rate), color = Color.White, style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth()) {
                HeroStat(stringResource(R.string.mess_total_meals), qty(m.meals), Modifier.weight(1f))
                HeroStat(stringResource(R.string.mess_total_bazar), money(m.mealPool), Modifier.weight(1f))
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth()) {
                HeroStat(stringResource(R.string.mess_total_deposit), money(m.deposits), Modifier.weight(1f))
                HeroStat(stringResource(R.string.mess_cash), money(m.cash), Modifier.weight(1f))
            }
        }
    }
}

@Composable
fun AccountRow(a: MemberAccount, onClick: () -> Unit) {
    val (label, color) = dueLabel(a.due)
    Row(Modifier.fillMaxWidth().testTag("account_row").clickable(onClick = onClick).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        NameAvatar(a.member.name, 36.dp)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(a.member.name, style = MaterialTheme.typography.titleSmall)
            Text(stringResource(R.string.mess_meal_count, qty(a.meals)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(money(kotlin.math.abs(a.due)), style = MaterialTheme.typography.titleMedium, color = color)
            Text(label, style = MaterialTheme.typography.labelSmall, color = color)
        }
    }
}

/** Somebody with the code asks to be let in. The manager says who it is: a new member, or one already on the list. */
@Composable
private fun JoinRequestCard(vm: MessViewModel, v: MessView, state: MessState, request: JoinRequestDto) {
    var choosing by remember { mutableStateOf(false) }
    SectionCard(Modifier.padding(horizontal = 16.dp, vertical = 4.dp).testTag("join_request")) {
        Text(stringResource(R.string.mess_wants_in, request.name.orEmpty()), style = MaterialTheme.typography.titleSmall)
        request.phone?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { choosing = true }, enabled = !vm.busy) { Text(stringResource(R.string.mess_approve)) }
            OutlinedButton(onClick = { vm.run { refuse(request.id) } }, enabled = !vm.busy) { Text(stringResource(R.string.mess_refuse)) }
        }
    }
    if (choosing) {
        val linked = state.members.mapNotNull { it.partyId }.toSet()
        MemberDialog(
            stringResource(R.string.mess_who_is, request.name.orEmpty()), v.active.filter { it.id !in linked && it.id != v.me }, null,
            none = stringResource(R.string.mess_new_member), onDismiss = { choosing = false },
        ) { party ->
            choosing = false
            vm.run(R.string.mess_approved) { approve(request.id, party) }
        }
    }
}

@Composable
private fun ProposalCard(vm: MessViewModel, v: MessView, p: com.hisabbondhu.app.data.remote.dto.ProposalDto) {
    SectionCard(Modifier.padding(horizontal = 16.dp, vertical = 4.dp).testTag("proposal")) {
        Text(
            stringResource(if (p.kind == "bazar") R.string.mess_says_bazar else R.string.mess_says_deposit, v.person(p.partyId)?.name.orEmpty(), money(p.totalPaisa)),
            style = MaterialTheme.typography.titleSmall,
        )
        Text(
            listOfNotNull(date(p.occurredAt), p.note).joinToString(" • "),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (v.manager) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { vm.run(R.string.mess_proposal_done) { approveProposal(p) } }, enabled = !vm.busy) { Text(stringResource(R.string.mess_approve)) }
                OutlinedButton(onClick = { vm.run { removeProposal(p.id) } }, enabled = !vm.busy) { Text(stringResource(R.string.mess_refuse)) }
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.mess_waiting_manager), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = { vm.run { removeProposal(p.id) } }, enabled = !vm.busy) { Text(stringResource(R.string.mess_take_back)) }
            }
        }
    }
}

/** The code others join with. Needs the internet once; the manager can change it or close it. */
@Composable
fun InviteCard(vm: MessViewModel, v: MessView, state: MessState?) {
    val context = LocalContext.current
    SectionCard(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), title = stringResource(R.string.mess_invite)) {
        Text(stringResource(R.string.mess_invite_message), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        val code = state?.code
        if (code == null) {
            Button(onClick = { vm.run { refresh(); setCodeOpen(true) } }, enabled = !vm.busy, modifier = Modifier.padding(top = 8.dp).testTag("mess_make_code")) {
                Text(stringResource(R.string.mess_code_make))
            }
        } else {
            Text(code, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary, modifier = Modifier.testTag("mess_code"))
            Button(
                onClick = { Share.text(context, context.getString(R.string.mess_invite_text, v.name, code, state.shareUrl ?: Share.PLAY_URL)) },
                modifier = Modifier.fillMaxWidth(),
            ) { Text(stringResource(R.string.mess_invite_send)) }
            Row {
                TextButton(onClick = { vm.run { setCodeOpen(true) } }, enabled = !vm.busy) { Text(stringResource(R.string.mess_code_new)) }
                TextButton(onClick = { vm.run { setCodeOpen(false) } }, enabled = !vm.busy) { Text(stringResource(R.string.mess_code_close)) }
            }
        }
    }
}
