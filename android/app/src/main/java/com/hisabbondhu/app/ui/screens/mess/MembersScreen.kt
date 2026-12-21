package com.hisabbondhu.app.ui.screens.mess

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Chat
import androidx.compose.material.icons.rounded.Contacts
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExitToApp
import androidx.compose.material.icons.rounded.ManageAccounts
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.PhoneLocked
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.SupervisorAccount
import androidx.compose.material3.Button
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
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
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.hisabbondhu.app.R
import com.hisabbondhu.app.core.Dates
import com.hisabbondhu.app.core.Limits
import com.hisabbondhu.app.core.Money
import com.hisabbondhu.app.domain.ADVANCE
import com.hisabbondhu.app.domain.BookRole
import com.hisabbondhu.app.domain.MemberInfo
import com.hisabbondhu.app.domain.PartyType
import com.hisabbondhu.app.domain.TxType
import com.hisabbondhu.app.ui.appContainer
import com.hisabbondhu.app.ui.appViewModel
import com.hisabbondhu.app.ui.components.AmountField
import com.hisabbondhu.app.ui.components.AppTopBar
import com.hisabbondhu.app.ui.components.ConfirmDialog
import com.hisabbondhu.app.ui.components.LabelValue
import com.hisabbondhu.app.ui.components.NameAvatar
import com.hisabbondhu.app.ui.components.NavRow
import com.hisabbondhu.app.ui.components.RowDivider
import com.hisabbondhu.app.ui.components.SectionCard
import com.hisabbondhu.app.ui.money
import com.hisabbondhu.app.ui.nav.Routes
import com.hisabbondhu.app.ui.screens.parties.rememberContactPicker
import com.hisabbondhu.app.ui.screens.tx.TxListItem
import com.hisabbondhu.app.util.MessPdf
import com.hisabbondhu.app.util.MessText
import com.hisabbondhu.app.util.Share
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Everybody in the mess, most owing first, and the code to invite others. */
@Composable
fun MembersScreen(nav: NavHostController) {
    val vm = appViewModel { c, _ -> MessViewModel(c) }
    val view by vm.view.collectAsStateWithLifecycle()
    val state by vm.state.collectAsStateWithLifecycle()
    MessMessages(vm)
    LaunchedEffect(Unit) { vm.refresh() }
    Scaffold(
        topBar = { AppTopBar(stringResource(R.string.mess_members)) },
        floatingActionButton = {
            if (view?.manager == true) {
                ExtendedFloatingActionButton(
                    onClick = { nav.navigate(Routes.partyEdit(PartyType.CUSTOMER)) },
                    icon = { Icon(Icons.Rounded.PersonAdd, null) },
                    text = { Text(stringResource(R.string.mess_member_add)) },
                    modifier = Modifier.testTag("member_add"),
                )
            }
        },
    ) { padding ->
        val v = view ?: return@Scaffold
        val here = v.current.accounts.filter { (it.member.info.left ?: Long.MAX_VALUE) >= v.today }.sortedByDescending { it.due }
        val gone = v.current.accounts - here.toSet()
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(bottom = 96.dp)) {
            item {
                SectionCard(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    here.forEach { a -> AccountRow(a) { nav.navigate(Routes.party(a.member.id)) } }
                }
            }
            if (v.manager) item { InviteCard(vm, v, state) }
            if (gone.isNotEmpty()) {
                item {
                    SectionCard(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), title = stringResource(R.string.mess_gone)) {
                        gone.forEach { a -> AccountRow(a) { nav.navigate(Routes.party(a.member.id)) } }
                    }
                }
            }
        }
    }
}

/** One member: how this month's result comes about, reminders, entries, and what the manager decides about them. */
@Composable
fun MemberScreen(nav: NavHostController, id: String) {
    val container = appContainer()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val vm = appViewModel { c, _ -> MessViewModel(c) }
    val view by vm.view.collectAsStateWithLifecycle()
    val state by vm.state.collectAsStateWithLifecycle()
    val rows by remember(id) { container.ledger.memberTransactions(id) }.collectAsStateWithLifecycle(initialValue = emptyList())
    var monthText by rememberSaveable { mutableStateOf<String?>(null) }
    var ask by remember { mutableStateOf<Ask?>(null) }
    MessMessages(vm)
    LaunchedEffect(Unit) { vm.refresh() }

    val v = view
    val person = v?.person(id)
    Scaffold(
        topBar = {
            AppTopBar(
                person?.name.orEmpty(), onBack = { nav.popBackStack() },
                actions = {
                    if (v?.manager == true) IconButton(onClick = { nav.navigate(Routes.partyEdit(PartyType.CUSTOMER, id)) }) { Icon(Icons.Rounded.Edit, stringResource(R.string.edit)) }
                },
            )
        },
    ) { padding ->
        if (v == null || person == null) return@Scaffold
        val index = v.months.indexOfFirst { it.month.toString() == monthText }.takeIf { it >= 0 } ?: v.months.lastIndex
        val month = v.months[index]
        val account = month.of(id) ?: return@Scaffold
        val info = account.member.info
        val account0 = state?.members?.firstOrNull { it.partyId == id }
        val role = BookRole.of(account0?.role).takeIf { account0 != null }
        val gone = (info.left ?: Long.MAX_VALUE) < v.today

        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                SectionCard(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        NameAvatar(person.name, 48.dp)
                        Column(Modifier.weight(1f).padding(start = 12.dp)) {
                            val lines = listOfNotNull(
                                when (role) {
                                    BookRole.OWNER -> stringResource(R.string.mess_manager)
                                    BookRole.ASSISTANT -> stringResource(R.string.mess_assistant)
                                    else -> null
                                },
                                info.room.ifBlank { null }?.let { stringResource(R.string.mess_room_value, it) },
                                info.rent.takeIf { it > 0 }?.let { stringResource(R.string.mess_rent_value, money(it)) },
                                info.joined?.let { stringResource(R.string.mess_joined_value, dayText(it)) },
                                info.left?.let { stringResource(R.string.mess_left_value, dayText(it)) },
                                person.phone,
                            )
                            lines.forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        }
                        person.phone?.let { phone -> IconButton(onClick = { Share.dial(context, phone) }) { Icon(Icons.Rounded.Call, stringResource(R.string.call)) } }
                    }
                }
            }
            item {
                SectionCard(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    Stepper(
                        monthText(month.month), { monthText = v.months[index - 1].month.toString() }, { monthText = v.months[index + 1].month.toString() },
                        canBack = index > 0, canNext = index < v.months.lastIndex,
                    )
                    val (_, color) = dueLabel(account.due)
                    MessText.statement(context, month, account).let { lines ->
                        lines.forEachIndexed { i, line ->
                            if (i == lines.lastIndex) {
                                Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                                    Text(line.label, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = color)
                                    Text(line.value, style = MaterialTheme.typography.titleLarge, color = color, fontWeight = FontWeight.Bold, modifier = Modifier.testTag("member_due"))
                                }
                            } else {
                                LabelValue(line.label, line.value)
                            }
                        }
                    }
                    if (account.advance != 0L) LabelValue(stringResource(R.string.mess_advance_held), money(account.advance))
                    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val text = { MessText.forMember(context, v.name, month, account) }
                        if (person.phone != null) {
                            Button(onClick = { Share.whatsApp(context, person.phone, text()) }) { Text(stringResource(R.string.whatsapp)) }
                            OutlinedButton(onClick = { Share.sms(context, person.phone, text()) }) { Text(stringResource(R.string.sms)) }
                        } else {
                            Button(onClick = { Share.text(context, text()) }) { Icon(Icons.Rounded.Chat, null); Text(stringResource(R.string.share), Modifier.padding(start = 6.dp)) }
                        }
                        IconButton(onClick = {
                            scope.launch { Share.file(context, MessPdf.pdf(context, v.name, month, account), "application/pdf", context.getString(R.string.mess_statement)) }
                        }) { Icon(Icons.Rounded.PictureAsPdf, stringResource(R.string.mess_statement)) }
                    }
                }
            }
            if (v.canWrite) {
                item {
                    Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { nav.navigate(Routes.txNew(TxType.PAYMENT_IN, id)) }, modifier = Modifier.weight(1f).testTag("member_deposit")) { Text(stringResource(R.string.mess_deposit)) }
                        OutlinedButton(onClick = { nav.navigate(Routes.txNew(TxType.PAYMENT_IN, id, category = ADVANCE)) }, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.cat_advance)) }
                    }
                }
            }
            val actions = buildList<@Composable () -> Unit> {
                if (v.manager && id != v.me && !gone) {
                    if (role == null) add { NavRow(Icons.Rounded.PhoneLocked, stringResource(R.string.mess_no_app), stringResource(R.string.mess_no_app_desc), trailing = {}) {} }
                    else {
                        add {
                            val on = role == BookRole.ASSISTANT
                            val flip = { vm.run { setRole(id, if (on) BookRole.MEMBER else BookRole.ASSISTANT) } }
                            NavRow(
                                Icons.Rounded.SupervisorAccount, stringResource(R.string.mess_assistant), stringResource(R.string.mess_assistant_desc),
                                trailing = { Switch(on, { flip() }, enabled = !vm.busy) },
                            ) { flip() }
                        }
                        add { NavRow(Icons.Rounded.ManageAccounts, stringResource(R.string.mess_hand_over), stringResource(R.string.mess_hand_over_desc), tag = "hand_over") { ask = Ask.HAND_OVER } }
                    }
                    add { NavRow(Icons.Rounded.ExitToApp, stringResource(R.string.mess_mark_left), stringResource(R.string.mess_mark_left_desc), tint = MaterialTheme.colorScheme.error, tag = "mark_left") { ask = Ask.REMOVE } }
                }
                if (id == v.me) {
                    add {
                        val flip = { vm.run { setPhonePrivate(!info.phonePrivate) } }
                        NavRow(
                            Icons.Rounded.PhoneLocked, stringResource(R.string.mess_phone_private), stringResource(R.string.mess_phone_private_desc),
                            trailing = { Switch(info.phonePrivate, { flip() }, enabled = !vm.busy) },
                        ) { flip() }
                    }
                    if (!v.manager) add { NavRow(Icons.Rounded.ExitToApp, stringResource(R.string.mess_leave), stringResource(R.string.mess_leave_desc), tint = MaterialTheme.colorScheme.error, tag = "mess_leave") { ask = Ask.LEAVE } }
                }
            }
            if (actions.isNotEmpty()) {
                item {
                    SectionCard(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), contentPadding = PaddingValues(vertical = 8.dp)) {
                        actions.forEachIndexed { i, action -> if (i > 0) RowDivider(); action() }
                    }
                }
            }
            items(rows, key = { it.tx.id }) { row -> TxListItem(row) { nav.navigate(Routes.tx(row.tx.id)) } }
        }

        ask?.let { a ->
            val now = v.current.of(id)
            val result = now?.let { MessText.result(context, it.due) + " " + money(kotlin.math.abs(it.due)) }.orEmpty() +
                (now?.advance?.takeIf { it != 0L }?.let { "\n" + stringResource(R.string.mess_advance_held) + ": " + money(it) }).orEmpty()
            ConfirmDialog(
                title = stringResource(
                    when (a) {
                        Ask.HAND_OVER -> R.string.mess_hand_over
                        Ask.REMOVE -> R.string.mess_mark_left
                        Ask.LEAVE -> R.string.mess_leave
                    },
                ),
                message = when (a) {
                    Ask.HAND_OVER -> stringResource(R.string.mess_hand_over_message, person.name, money(v.current.cash))
                    Ask.REMOVE -> stringResource(R.string.mess_remove_message, person.name, result)
                    Ask.LEAVE -> stringResource(R.string.mess_leave_message, result)
                },
                confirmLabel = stringResource(R.string.yes),
                destructive = a != Ask.HAND_OVER,
                onConfirm = {
                    ask = null
                    when (a) {
                        Ask.HAND_OVER -> vm.run(R.string.mess_handed_over) { setRole(id, BookRole.OWNER) }
                        Ask.REMOVE -> vm.run { removeMember(id) }
                        Ask.LEAVE -> vm.run(R.string.mess_left_done, stay = false) { leave() }
                    }
                },
                onDismiss = { ask = null },
            )
        }
    }
}

private enum class Ask { HAND_OVER, REMOVE, LEAVE }

/** A member the manager writes down: also those who do not use the app. */
@Composable
fun MemberEditScreen(nav: NavHostController, id: String?) {
    val container = appContainer()
    val scope = rememberCoroutineScope()
    val today = remember { LocalDate.now(Dates.zone).toEpochDay() }
    var loaded by rememberSaveable { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf("") }
    var phone by rememberSaveable { mutableStateOf("") }
    var room by rememberSaveable { mutableStateOf("") }
    var rent by rememberSaveable { mutableStateOf("") }
    var opening by rememberSaveable { mutableStateOf("") }
    var getsBack by rememberSaveable { mutableStateOf(false) }
    var note by rememberSaveable { mutableStateOf("") }
    var joined by rememberSaveable { mutableLongStateOf(today) }
    var left by rememberSaveable { mutableStateOf<Long?>(null) }
    var error by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    val pick = rememberContactPicker { contact, number -> if (name.isBlank()) name = contact; phone = number }

    LaunchedEffect(id) {
        if (id != null && !loaded) container.ledger.getParty(id)?.let { p ->
            val info = MemberInfo.parse(p.extra)
            name = p.name; phone = p.phone.orEmpty(); note = p.note.orEmpty(); room = info.room
            rent = if (info.rent > 0) Money.toInput(info.rent) else ""
            getsBack = p.openingBalancePaisa < 0
            opening = if (p.openingBalancePaisa != 0L) Money.toInput(kotlin.math.abs(p.openingBalancePaisa)) else ""
            joined = info.joined ?: today; left = info.left
        }
        loaded = true
    }

    fun save() {
        if (name.isBlank()) { error = true; return }
        if (saving) return
        saving = true
        scope.launch(Dispatchers.Main) {
            val old = id?.let { container.ledger.getParty(it) }
            val info = MemberInfo.parse(old?.extra).copy(room = room.trim(), rent = Money.parseToPaisa(rent) ?: 0, joined = joined, left = left?.coerceAtLeast(joined))
            container.ledger.saveParty(
                id = id, type = PartyType.CUSTOMER, name = name, phone = phone, address = old?.address, note = note,
                openingBalancePaisa = (Money.parseToPaisa(opening) ?: 0) * (if (getsBack) -1 else 1), extra = info.toJson(old?.extra),
            )
            nav.popBackStack()
        }
    }

    Scaffold(
        topBar = { AppTopBar(stringResource(if (id == null) R.string.mess_member_add else R.string.edit), onBack = { nav.popBackStack() }) },
        bottomBar = {
            Button(::save, Modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(16.dp).height(52.dp).testTag("member_save"), enabled = !saving) { Text(stringResource(R.string.save)) }
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OutlinedTextField(
                name, { name = it.take(Limits.NAME); error = false }, Modifier.fillMaxWidth().testTag("member_name"),
                label = { Text(stringResource(R.string.name) + " *") }, isError = error, singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
            )
            OutlinedTextField(
                phone, { phone = it.filter { c -> c.isDigit() || c == '+' }.take(Limits.PHONE) }, Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.mobile_number)) }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                trailingIcon = { IconButton(onClick = pick) { Icon(Icons.Rounded.Contacts, stringResource(R.string.pick_from_contacts)) } },
            )
            OutlinedTextField(room, { room = it.take(40) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.mess_room)) }, singleLine = true)
            AmountField(rent, { rent = it }, stringResource(R.string.mess_rent), Modifier.testTag("member_rent"), supportingText = stringResource(R.string.mess_rent_help))
            DayField(stringResource(R.string.mess_joined), joined, Modifier.fillMaxWidth()) { joined = it }
            left?.let { day ->
                DayField(stringResource(R.string.mess_left_on), day, Modifier.fillMaxWidth()) { left = it }
                TextButton(onClick = { left = null }) { Text(stringResource(R.string.mess_back_again)) }
            }
            AmountField(opening, { opening = it }, stringResource(R.string.mess_opening), supportingText = stringResource(R.string.mess_opening_help))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.mess_opening_back), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                Switch(getsBack, { getsBack = it })
            }
            OutlinedTextField(note, { note = it.take(Limits.PARTY_NOTE) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.note)) }, minLines = 2)
        }
    }
}
