package com.hisabbondhu.app.ui.screens.mess

import android.content.Context
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hisabbondhu.app.AppContainer
import com.hisabbondhu.app.R
import com.hisabbondhu.app.core.Dates
import com.hisabbondhu.app.data.local.TxRow
import com.hisabbondhu.app.data.remote.SessionExpiredException
import com.hisabbondhu.app.data.remote.apiErrorCode
import com.hisabbondhu.app.data.remote.dto.MessState
import com.hisabbondhu.app.data.repo.LedgerValidationException
import com.hisabbondhu.app.data.repo.MessRepository
import com.hisabbondhu.app.data.repo.MessView
import com.hisabbondhu.app.domain.MemberAccount
import com.hisabbondhu.app.domain.MessMember
import com.hisabbondhu.app.domain.Split
import com.hisabbondhu.app.ui.LocalBengali
import com.hisabbondhu.app.ui.date
import com.hisabbondhu.app.ui.screens.home.HomeSync
import com.hisabbondhu.app.ui.screens.home.homeSync
import com.hisabbondhu.app.ui.theme.LocalMoneyColors
import java.io.IOException
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Behind every screen of a mess: the accounts, what waits on the server, and changes that need the internet. */
class MessViewModel(private val c: AppContainer) : ViewModel() {
    private val mess = c.mess

    val view: StateFlow<MessView?> = mess.view.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val sync: StateFlow<HomeSync> = homeSync(c).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeSync())
    val state: StateFlow<MessState?> = mess.state
    val recent: StateFlow<List<TxRow>> = c.ledger.recent(8).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    var busy by mutableStateOf(false)
        private set
    var message by mutableStateOf<Int?>(null)

    /** Quietly: without the internet the synced book is still there. */
    fun refresh() {
        viewModelScope.launch {
            if (c.connectivity.isOnline()) runCatching { mess.refresh() }
        }
    }

    /** [stay] = false when the book closes with it, and this screen with the book. */
    fun run(@StringRes done: Int? = null, stay: Boolean = true, onDone: () -> Unit = {}, block: suspend MessRepository.() -> Unit) {
        if (busy) return
        busy = true
        val scope = if (stay) viewModelScope else c.appScope
        scope.launch(Dispatchers.Main) {
            try {
                mess.block()
                message = done
                onDone()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message = messError(e)
            } finally {
                busy = false
            }
        }
    }
}

@Composable
fun MessMessages(vm: MessViewModel) {
    val context = LocalContext.current
    LaunchedEffect(vm.message) {
        vm.message?.let { Toast.makeText(context, it, Toast.LENGTH_LONG).show() }
        vm.message = null
    }
}

@StringRes
fun messError(e: Exception): Int = when {
    e is LedgerValidationException && e.reason == LedgerValidationException.Reason.MONTH_CLOSED -> R.string.mess_error_closed
    e is SessionExpiredException -> R.string.err_session_expired
    e is IOException -> R.string.err_network
    else -> when (e.apiErrorCode()) {
        "invalid_code", "code_not_found" -> R.string.mess_error_code
        "too_many_tries", "rate_limited" -> R.string.err_rate_limited
        "already_member" -> R.string.mess_error_already
        "request_not_found" -> R.string.mess_error_request_gone
        "mess_full" -> R.string.mess_error_full
        "member_not_found" -> R.string.mess_error_no_member
        "member_taken" -> R.string.mess_error_taken
        "manager_must_transfer" -> R.string.mess_error_transfer
        "too_late" -> R.string.mess_error_late
        "too_many_proposals" -> R.string.mess_error_proposals
        "forbidden" -> R.string.mess_error_forbidden
        else -> R.string.err_server
    }
}

/** "Will pay ৳500", "Will get back ৳200" or "Settled". */
@Composable
fun dueLabel(due: Long): Pair<String, Color> {
    val mc = LocalMoneyColors.current
    return when {
        due > 0 -> stringResource(R.string.mess_will_pay) to mc.negative
        due < 0 -> stringResource(R.string.mess_will_get) to mc.positive
        else -> stringResource(R.string.balance_settled) to MaterialTheme.colorScheme.onSurfaceVariant
    }
}

fun splitText(context: Context, split: String?, category: String?, name: (String) -> String?): String =
    when (val s = if (split == null) Split.default(category) else Split.of(split)) {
        Split.Meal -> context.getString(R.string.mess_split_meal)
        Split.Equal -> context.getString(R.string.mess_split_equal)
        Split.Seat -> context.getString(R.string.mess_split_seat)
        is Split.Only -> s.ids.mapNotNull(name).joinToString(", ").ifEmpty { context.getString(R.string.mess_split_only) }
    }

fun MessView.accountsByDue(): List<MemberAccount> =
    current.accounts.filter { it.member.presentOn(today) || it.due != 0L }.sortedByDescending { it.due }

fun dayMs(day: Long): Long = Dates.startOfDay(LocalDate.ofEpochDay(day))

@Composable
fun dayText(day: Long): String = date(dayMs(day))

/** Previous and next around a day or month. */
@Composable
fun Stepper(text: String, onBack: () -> Unit, onNext: () -> Unit, modifier: Modifier = Modifier, canBack: Boolean = true, canNext: Boolean = true) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack, enabled = canBack) { Icon(Icons.Rounded.ChevronLeft, stringResource(R.string.previous)) }
        Text(text, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
        IconButton(onClick = onNext, enabled = canNext, modifier = Modifier.testTag("next")) { Icon(Icons.Rounded.ChevronRight, stringResource(R.string.next)) }
    }
}

@Composable
fun monthText(month: YearMonth): String = Dates.formatMonth(month, LocalBengali.current)

/** Choosing one member from a list; [none] adds "nobody" with that text. */
@Composable
fun MemberField(label: String, members: List<MessMember>, selected: String?, modifier: Modifier = Modifier, none: String? = null, onSelect: (String?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Column(modifier) {
        Text(label, style = MaterialTheme.typography.titleSmall)
        OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
            Text(members.firstOrNull { it.id == selected }?.name ?: none ?: stringResource(R.string.mess_pick_member), Modifier.weight(1f))
            Icon(Icons.Rounded.ArrowDropDown, null)
        }
    }
    if (open) MemberDialog(label, members, selected, none, { open = false }) { open = false; onSelect(it) }
}

@Composable
fun MemberDialog(title: String, members: List<MessMember>, selected: String?, none: String?, onDismiss: () -> Unit, onSelect: (String?) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            LazyColumn(Modifier.heightIn(max = 420.dp)) {
                if (none != null) item { Choice(none, selected == null) { onSelect(null) } }
                items(members, key = { it.id }) { m -> Choice(m.name, m.id == selected) { onSelect(m.id) } }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun Choice(text: String, chosen: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick), verticalAlignment = Alignment.CenterVertically) {
        RadioButton(chosen, onClick)
        Text(text, Modifier.padding(vertical = 10.dp))
    }
}

/** A date, counted in days since 1970. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DayField(label: String, day: Long, modifier: Modifier = Modifier, onPick: (Long) -> Unit) {
    var open by remember { mutableStateOf(false) }
    OutlinedButton(onClick = { open = true }, modifier = modifier) {
        Icon(Icons.Rounded.Event, null)
        Text("$label: ${dayText(day)}", Modifier.padding(start = 8.dp))
    }
    if (open) {
        val state = rememberDatePickerState(initialSelectedDateMillis = day * DAY_MS)
        DatePickerDialog(
            onDismissRequest = { open = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { onPick(Math.floorDiv(it, DAY_MS)) }
                    open = false
                }) { Text(stringResource(R.string.ok)) }
            },
            dismissButton = { TextButton(onClick = { open = false }) { Text(stringResource(R.string.cancel)) } },
        ) { DatePicker(state = state) }
    }
}

private const val DAY_MS = 86_400_000L
