package com.hisabbondhu.app.ui.screens.mess

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.hisabbondhu.app.R
import com.hisabbondhu.app.core.Dates
import com.hisabbondhu.app.data.repo.MessView
import com.hisabbondhu.app.domain.MessBoard
import com.hisabbondhu.app.ui.appContainer
import com.hisabbondhu.app.ui.appViewModel
import com.hisabbondhu.app.ui.components.AppTopBar
import com.hisabbondhu.app.ui.components.SectionCard
import com.hisabbondhu.app.ui.date
import com.hisabbondhu.app.ui.num
import com.hisabbondhu.app.util.Share
import kotlinx.coroutines.launch

/** Notices, the shopping list and whose turn it is to shop. The manager writes; everyone reads and can share the list. */
@Composable
fun MessBoardScreen(nav: NavHostController) {
    val container = appContainer()
    val scope = rememberCoroutineScope()
    val vm = appViewModel { c, _ -> MessViewModel(c) }
    val view by vm.view.collectAsStateWithLifecycle()
    MessMessages(vm)
    LaunchedEffect(Unit) { vm.refresh() }

    Scaffold(topBar = { AppTopBar(stringResource(R.string.mess_board), onBack = { nav.popBackStack() }) }) { padding ->
        val v = view ?: return@Scaffold
        /** [change] gives null when there is nothing to write or no room. */
        fun set(onDone: () -> Unit = {}, change: (MessBoard) -> MessBoard?) {
            scope.launch { if (container.book.setBoard(change)) onDone() else vm.message = R.string.mess_board_full }
        }
        Column(
            Modifier.fillMaxSize().padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Notices(v, ::set)
            ShoppingList(v, ::set)
            Turns(v, ::set)
            if (v.manager || v.board.rentDay > 0) {
                SectionCard(title = stringResource(R.string.mess_rent_day)) {
                    Text(stringResource(R.string.mess_rent_day_help), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    val day = v.board.rentDay
                    Stepper(
                        if (day == 0) stringResource(R.string.mess_rent_day_none) else stringResource(R.string.mess_month_start_day, num(day)),
                        { set { it.copy(rentDay = it.rentDay - 1) } }, { set { it.copy(rentDay = it.rentDay + 1) } },
                        modifier = Modifier.testTag("rent_day"), canBack = v.manager && day > 0, canNext = v.manager && day < 28,
                    )
                }
            }
        }
    }
}

private typealias Change = (onDone: () -> Unit, change: (MessBoard) -> MessBoard?) -> Unit

@Composable
private fun Notices(v: MessView, set: Change) {
    var text by rememberSaveable { mutableStateOf("") }
    SectionCard(title = stringResource(R.string.mess_notices)) {
        if (v.manager) {
            OutlinedTextField(
                text, { text = it.take(MessBoard.MAX_NOTICE) }, Modifier.fillMaxWidth().testTag("notice_text"),
                label = { Text(stringResource(R.string.mess_notice_hint)) }, minLines = 2,
            )
            Button(
                onClick = { val now = Dates.now(); set({ text = "" }) { it.addNotice(text, now) } },
                enabled = text.isNotBlank(), modifier = Modifier.testTag("notice_add"),
            ) { Text(stringResource(R.string.mess_notice_add)) }
        }
        if (v.board.notices.isEmpty()) Empty(R.string.mess_notices_empty)
        v.board.notices.forEach { n ->
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(n.text, style = MaterialTheme.typography.bodyLarge)
                    Text(date(n.at), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (v.manager) Remove { set({}) { it.removeNotice(n.id) } }
            }
        }
    }
}

@Composable
private fun ShoppingList(v: MessView, set: Change) {
    val context = LocalContext.current
    var text by rememberSaveable { mutableStateOf("") }
    SectionCard(
        title = stringResource(R.string.mess_list),
        action = {
            if (v.board.toBuy.isNotEmpty()) {
                IconButton(onClick = { Share.text(context, listText(context, v)) }, modifier = Modifier.testTag("list_share")) {
                    Icon(Icons.Rounded.Share, stringResource(R.string.share_via))
                }
            }
        },
    ) {
        if (v.manager) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    text, { text = it.take(400) }, Modifier.weight(1f).testTag("list_text"),
                    label = { Text(stringResource(R.string.mess_list_hint)) },
                )
                IconButton(onClick = { set({ text = "" }) { it.addItems(text) } }, enabled = text.isNotBlank(), modifier = Modifier.testTag("list_add")) {
                    Icon(Icons.Rounded.Add, stringResource(R.string.mess_list_add))
                }
            }
        }
        if (v.board.list.isEmpty()) Empty(R.string.mess_list_empty)
        v.board.list.forEach { item ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Checkbox(item.done, { done -> set({}) { it.setDone(item.id, done) } }, enabled = v.manager, modifier = Modifier.testTag("list_item"))
                Text(
                    item.text, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge,
                    textDecoration = if (item.done) TextDecoration.LineThrough else null,
                    color = if (item.done) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                )
                if (v.manager) Remove { set({}) { it.removeItem(item.id) } }
            }
        }
        if (v.manager && v.board.list.any { it.done }) {
            TextButton(onClick = { set({}) { it.clearDone() } }) { Text(stringResource(R.string.mess_list_clear)) }
        }
    }
}

@Composable
private fun Turns(v: MessView, set: Change) {
    var picking by remember { mutableStateOf<Long?>(null) }
    SectionCard(title = stringResource(R.string.mess_turns)) {
        Text(stringResource(R.string.mess_turns_help), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (v.manager) {
            OutlinedButton(onClick = { set({}) { it.fillTurns(v.active, v.today) } }, modifier = Modifier.testTag("turns_fill")) {
                Text(stringResource(R.string.mess_turns_fill))
            }
        }
        val days = (v.today until v.today + MessBoard.TURN_DAYS).filter { v.manager || v.board.turnOn(it) != null }
        if (days.isEmpty()) Empty(R.string.mess_turns_empty)
        days.forEach { day ->
            val who = v.board.turnOn(day)
            Row(
                Modifier.fillMaxWidth().clickable(enabled = v.manager) { picking = day }.padding(vertical = 10.dp).testTag("turn"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(turnDay(v, day), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                Text(
                    if (who == null) "—" else v.person(who)?.name.orEmpty(), style = MaterialTheme.typography.titleSmall,
                    color = if (who != null && who == v.me) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
    picking?.let { day ->
        MemberDialog(dayText(day), v.active.filter { it.presentOn(day) }, v.board.turnOn(day), stringResource(R.string.mess_turn_none), { picking = null }) { who ->
            picking = null
            set({}) { it.setTurn(day, who, v.today) }
        }
    }
}

@Composable
private fun turnDay(v: MessView, day: Long): String = when (day) {
    v.today -> stringResource(R.string.mess_today, dayText(day))
    v.today + 1 -> stringResource(R.string.mess_tomorrow, dayText(day))
    else -> dayText(day)
}

@Composable
private fun Empty(text: Int) = Text(stringResource(text), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun Remove(onClick: () -> Unit) = IconButton(onClick = onClick) { Icon(Icons.Rounded.Close, stringResource(R.string.delete)) }

fun listText(context: Context, v: MessView): String =
    context.getString(R.string.mess_list_share, v.name) + "\n" + v.board.toBuy.joinToString("\n") { "• " + it.text }

/** On the home page: the newest notice, whose turn it is today and tomorrow, and how much there is to buy. */
@Composable
fun BoardCard(v: MessView, onClick: () -> Unit) {
    val notice = v.board.notices.firstOrNull()?.takeIf { Dates.now() - it.at < NOTICE_DAYS * 86_400_000L }
    val turns = listOf(v.today, v.today + 1).mapNotNull { day -> v.board.turnOn(day)?.let { day to it } }
    val toBuy = v.board.toBuy.size
    if (notice == null && turns.isEmpty() && toBuy == 0) return
    SectionCard(
        Modifier.padding(horizontal = 16.dp, vertical = 4.dp).testTag("board_card"), title = stringResource(R.string.mess_board),
        action = { TextButton(onClick = onClick) { Text(stringResource(R.string.see_all)) } },
    ) {
        notice?.let { Text(it.text, style = MaterialTheme.typography.bodyLarge) }
        turns.forEach { (day, who) ->
            Text(
                stringResource(if (day == v.today) R.string.mess_turn_today else R.string.mess_turn_tomorrow, v.person(who)?.name.orEmpty()),
                style = MaterialTheme.typography.bodyMedium, color = if (who == v.me) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            )
        }
        if (toBuy > 0) Text(stringResource(R.string.mess_list_count, num(toBuy)), style = MaterialTheme.typography.bodyMedium)
    }
}

private const val NOTICE_DAYS = 7
