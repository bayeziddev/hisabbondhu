package com.hisabbondhu.app.ui.screens.mess

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.hisabbondhu.app.R
import com.hisabbondhu.app.core.Dates
import com.hisabbondhu.app.core.Limits
import com.hisabbondhu.app.core.Money
import com.hisabbondhu.app.core.newId
import com.hisabbondhu.app.data.remote.dto.ProposalDto
import com.hisabbondhu.app.data.repo.LedgerValidationException
import com.hisabbondhu.app.data.repo.MessView
import com.hisabbondhu.app.data.repo.TxDraft
import com.hisabbondhu.app.domain.ADVANCE
import com.hisabbondhu.app.domain.BookList
import com.hisabbondhu.app.domain.PayMethod
import com.hisabbondhu.app.domain.Split
import com.hisabbondhu.app.domain.TxType
import com.hisabbondhu.app.ui.LocalBook
import com.hisabbondhu.app.ui.appContainer
import com.hisabbondhu.app.ui.appViewModel
import com.hisabbondhu.app.ui.components.AmountField
import com.hisabbondhu.app.ui.components.AppTopBar
import com.hisabbondhu.app.ui.labelRes
import com.hisabbondhu.app.ui.screens.lists.ChoiceChips
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Bazar, bills, deposits and advances of a mess. What a plain member writes goes to the manager to agree with. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MessEntryScreen(nav: NavHostController) {
    val container = appContainer()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val book = LocalBook.current
    val args = remember { nav.currentBackStackEntry?.arguments }
    val money = remember { args?.getString("type").let { it == TxType.PAYMENT_IN.name || it == TxType.PAYMENT_OUT.name } }
    val bill = remember { book.config.bills.firstOrNull { it.id == args?.getString("billId") } }
    val vm = appViewModel { c, _ -> MessViewModel(c) }
    val view by vm.view.collectAsStateWithLifecycle()

    var back by rememberSaveable { mutableStateOf(args?.getString("type") == TxType.PAYMENT_OUT.name) }
    var advance by rememberSaveable { mutableStateOf(args?.getString("category") == ADVANCE) }
    var member by rememberSaveable { mutableStateOf(args?.getString("partyId") ?: if (book.canWrite) null else book.me) }
    var category by rememberSaveable { mutableStateOf(bill?.category ?: args?.getString("category") ?: "bazar") }
    var amount by rememberSaveable { mutableStateOf(bill?.amountPaisa?.takeIf { it > 0 }?.let(Money::toInput).orEmpty()) }
    // null = as usual for the category
    var split by rememberSaveable { mutableStateOf(bill?.split) }
    var note by rememberSaveable { mutableStateOf(bill?.name.orEmpty()) }
    var method by rememberSaveable { mutableStateOf(PayMethod.CASH) }
    var day by rememberSaveable { mutableLongStateOf(LocalDate.now(Dates.zone).toEpochDay()) }
    var error by remember { mutableStateOf<Int?>(null) }
    var saving by remember { mutableStateOf(false) }

    val type = if (!money) TxType.EXPENSE else if (back) TxType.PAYMENT_OUT else TxType.PAYMENT_IN
    val title = when {
        money && advance -> if (back) R.string.mess_advance_back else R.string.cat_advance
        money -> if (back) R.string.mess_refund else R.string.mess_deposit
        category == "bazar" -> R.string.mess_bazar
        else -> R.string.mess_bill
    }

    fun save() {
        val paisa = Money.parseToPaisa(amount) ?: 0
        val chosen = split ?: Split.default(category).text
        error = when {
            paisa <= 0 -> R.string.error_amount_required
            money && member == null -> R.string.mess_pick_member
            !money && chosen == Split.Only(emptyList()).text -> R.string.mess_split_pick
            else -> null
        }
        if (error != null || saving) return
        saving = true
        scope.launch(Dispatchers.Main) {
            try {
                val at = Dates.withDate(LocalDate.ofEpochDay(day))
                val text = note.trim().ifEmpty { null }
                if (book.canWrite) {
                    container.ledger.addTransaction(
                        TxDraft(
                            type = type,
                            partyId = if (money) member else null,
                            totalPaisa = paisa, paidPaisa = paisa, method = method,
                            category = if (!money) category else if (advance) ADVANCE else null,
                            note = text, occurredAt = at,
                            member = if (money) null else member,
                            split = if (money) null else chosen,
                        ),
                    )
                    container.usage.saved(type, 1)
                    bill?.let { container.book.billDone(it.id) }
                    Toast.makeText(context, R.string.saved_title, Toast.LENGTH_SHORT).show()
                } else {
                    container.mess.propose(
                        ProposalDto(
                            id = newId(), kind = if (money) "deposit" else "bazar", totalPaisa = paisa, method = method.name,
                            note = text, occurredAt = at, deviceId = container.settings.deviceId(),
                        ),
                    )
                    Toast.makeText(context, R.string.mess_proposal_sent, Toast.LENGTH_LONG).show()
                }
                nav.popBackStack()
            } catch (e: CancellationException) {
                throw e
            } catch (e: LedgerValidationException) {
                error = if (e.reason == LedgerValidationException.Reason.AMOUNT_TOO_LARGE) R.string.error_amount_too_large else messError(e)
            } catch (e: Exception) {
                error = messError(e)
            } finally {
                saving = false
            }
        }
    }

    Scaffold(
        topBar = { AppTopBar(stringResource(title), onBack = { nav.popBackStack() }) },
        bottomBar = {
            Column(Modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(16.dp)) {
                error?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                if (!book.canWrite) Text(stringResource(R.string.mess_proposal_help), style = MaterialTheme.typography.bodySmall)
                Button(onClick = ::save, enabled = !saving, modifier = Modifier.fillMaxWidth().height(54.dp).testTag("entry_save")) {
                    Text(stringResource(if (book.canWrite) R.string.save else R.string.mess_proposal_send), style = MaterialTheme.typography.titleMedium)
                }
            }
        },
    ) { padding ->
        val v = view ?: return@Scaffold
        LaunchedEffect(Unit) { if (args?.getString("partyId") == null && money && book.canWrite && v.active.size == 1) member = v.active.first().id }
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            AmountField(amount, { amount = it; error = null }, stringResource(R.string.amount), Modifier.testTag("amount"), big = true)
            if (money) {
                if (book.canWrite) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(!advance && !back, { advance = false; back = false }, { Text(stringResource(R.string.mess_deposit)) })
                        FilterChip(advance && !back, { advance = true; back = false }, { Text(stringResource(R.string.cat_advance)) }, Modifier.testTag("kind_advance"))
                        FilterChip(!advance && back, { advance = false; back = true }, { Text(stringResource(R.string.mess_refund)) })
                        FilterChip(advance && back, { advance = true; back = true }, { Text(stringResource(R.string.mess_advance_back)) })
                    }
                    if (advance) Hint(R.string.mess_advance_help)
                    MemberField(stringResource(if (back) R.string.mess_to_whom else R.string.mess_from_whom), v.active, member, Modifier.testTag("pick_member")) { member = it; error = null }
                }
            } else {
                if (book.canWrite) {
                    Column {
                        Text(stringResource(R.string.category), style = MaterialTheme.typography.titleSmall)
                        ChoiceChips(BookList.EXPENSE, category) { category = it ?: "bazar"; split = null }
                    }
                    MemberField(
                        stringResource(R.string.mess_paid_by), v.active, member, Modifier.testTag("pick_member"), none = stringResource(R.string.mess_paid_cash),
                    ) { member = it }
                    if (member != null) Hint(R.string.mess_paid_by_help)
                    SplitPicker(v, category, split) { split = it; error = null }
                }
            }
            DayField(stringResource(R.string.date), day) { day = it }
            Column {
                Text(stringResource(R.string.payment_method), style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PayMethod.entries.filter { it != PayMethod.OTHER }.forEach { m -> FilterChip(method == m, { method = m }, { Text(stringResource(m.labelRes())) }) }
                }
            }
            OutlinedTextField(
                value = note, onValueChange = { note = it.take(Limits.TX_NOTE) },
                label = { Text(stringResource(if (category == "bazar" && !money) R.string.mess_bazar_note else R.string.note)) },
                modifier = Modifier.fillMaxWidth().testTag("entry_note"), minLines = 2,
            )
        }
    }
}

@Composable
private fun Hint(text: Int) =
    Text(stringResource(text), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

/** Who shares a cost. [split] null = as usual for [category]. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SplitPicker(v: MessView, category: String, split: String?, onChange: (String) -> Unit) {
    val now = if (split == null) Split.default(category) else Split.of(split)
    Column {
        Text(stringResource(R.string.mess_split), style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(now == Split.Meal, { onChange(Split.Meal.text) }, { Text(stringResource(R.string.mess_split_meal)) })
            FilterChip(now == Split.Equal, { onChange(Split.Equal.text) }, { Text(stringResource(R.string.mess_split_equal)) })
            FilterChip(now == Split.Seat, { onChange(Split.Seat.text) }, { Text(stringResource(R.string.mess_split_seat)) })
            FilterChip(now is Split.Only, { if (now !is Split.Only) onChange(Split.Only(emptyList()).text) }, { Text(stringResource(R.string.mess_split_only)) }, Modifier.testTag("split_only"))
        }
        Hint(
            when (now) {
                Split.Meal -> R.string.mess_split_meal_help
                Split.Equal -> R.string.mess_split_equal_help
                Split.Seat -> R.string.mess_split_seat_help
                is Split.Only -> R.string.mess_split_only_help
            },
        )
        if (now is Split.Only) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                v.active.forEach { m ->
                    val on = m.id in now.ids
                    FilterChip(on, { onChange(Split.Only(if (on) now.ids - m.id else now.ids + m.id).text) }, { Text(m.name) })
                }
            }
        }
    }
}
