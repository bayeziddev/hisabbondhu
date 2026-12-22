package com.hisabbondhu.app.ui.screens.plan

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.EventRepeat
import androidx.compose.material3.Button
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.hisabbondhu.app.R
import com.hisabbondhu.app.core.Dates
import com.hisabbondhu.app.core.Limits
import com.hisabbondhu.app.core.Money
import com.hisabbondhu.app.domain.BillItem
import com.hisabbondhu.app.domain.BookConfig
import com.hisabbondhu.app.domain.BookList
import com.hisabbondhu.app.domain.TxType
import com.hisabbondhu.app.sync.Notifications
import com.hisabbondhu.app.ui.LocalBook
import com.hisabbondhu.app.ui.appContainer
import com.hisabbondhu.app.ui.categoryIcon
import com.hisabbondhu.app.ui.components.AmountField
import com.hisabbondhu.app.ui.components.AppTopBar
import com.hisabbondhu.app.ui.components.ConfirmDialog
import com.hisabbondhu.app.ui.components.EmptyState
import com.hisabbondhu.app.ui.components.IconBadge
import com.hisabbondhu.app.ui.components.SectionCard
import com.hisabbondhu.app.ui.date
import com.hisabbondhu.app.ui.money
import com.hisabbondhu.app.ui.nav.Routes
import com.hisabbondhu.app.ui.num
import com.hisabbondhu.app.ui.screens.lists.ChoiceChips
import com.hisabbondhu.app.ui.screens.mess.SplitPicker
import com.hisabbondhu.app.ui.theme.LocalMoneyColors
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

@Composable
private fun rememberToday(): LocalDate {
    val start by remember { Dates.today() }.collectAsStateWithLifecycle(initialValue = Dates.startOfToday())
    return Dates.localDate(start)
}

/** Bills that come back every month: rent, electricity, school fee, staff salary. */
@Composable
fun BillsScreen(nav: NavHostController) {
    val bills = LocalBook.current.config.bills.sortedBy { it.dueDate }
    val today = rememberToday()
    val repo = appContainer().book
    val scope = rememberCoroutineScope()
    var skipping by remember { mutableStateOf<BillItem?>(null) }
    // In a mess the others only see what is coming.
    val owner = LocalBook.current.owner

    Scaffold(
        topBar = { AppTopBar(stringResource(R.string.bills_title), onBack = { nav.popBackStack() }) },
        floatingActionButton = {
            if (owner) ExtendedFloatingActionButton(
                onClick = { nav.navigate(Routes.billEdit()) },
                icon = { Icon(Icons.Rounded.Add, null) },
                text = { Text(stringResource(R.string.bill_add)) },
                modifier = Modifier.testTag("bill_add"),
            )
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (bills.isEmpty()) {
                item { EmptyState(Icons.Rounded.EventRepeat, stringResource(R.string.bills_empty_title), stringResource(R.string.bills_empty_message)) }
            }
            items(bills, key = { it.id }) { bill ->
                SectionCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        BillLine(bill, today, Modifier.weight(1f))
                        if (owner) IconButton(onClick = { nav.navigate(Routes.billEdit(bill.id)) }) {
                            Icon(Icons.Rounded.Edit, stringResource(R.string.edit) + ": " + bill.name)
                        }
                    }
                    if (owner) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = { skipping = bill }) { Text(stringResource(R.string.bill_skip)) }
                        Spacer(Modifier.width(8.dp))
                        Button(onClick = { nav.navigate(Routes.txNew(TxType.EXPENSE, billId = bill.id)) }) { Text(stringResource(R.string.bill_pay)) }
                    }
                }
            }
        }
    }

    skipping?.let { bill ->
        ConfirmDialog(
            title = stringResource(R.string.bill_skip),
            message = stringResource(R.string.bill_skip_message, bill.name, date(Dates.startOfDay(bill.done().dueDate))),
            confirmLabel = stringResource(R.string.bill_skip_confirm),
            onConfirm = { skipping = null; scope.launch { repo.billDone(bill.id) } },
            onDismiss = { skipping = null },
        )
    }
}

@Composable
private fun BillLine(bill: BillItem, today: LocalDate, modifier: Modifier = Modifier) {
    val mc = LocalMoneyColors.current
    val days = bill.daysLeft(today)
    val color = if (days < 0) mc.negative else if (days <= 1) mc.warning else MaterialTheme.colorScheme.onSurfaceVariant
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        IconBadge(categoryIcon(bill.category, LocalBook.current.config), if (days <= 1) color else MaterialTheme.colorScheme.primary, 40.dp, 22.dp)
        Spacer(Modifier.width(12.dp))
        Column {
            Text(bill.name, style = MaterialTheme.typography.titleSmall)
            Text(
                if (bill.amountPaisa > 0) money(bill.amountPaisa) else stringResource(R.string.bill_amount_varies),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (bill.amountPaisa > 0) FontWeight.SemiBold else null,
            )
            val whenText = when {
                days < 0 -> stringResource(R.string.bill_days_late, num(-days))
                days == 0 -> stringResource(R.string.bill_today)
                days == 1 -> stringResource(R.string.bill_tomorrow)
                else -> stringResource(R.string.bill_days_left, num(days))
            }
            Text(date(Dates.startOfDay(bill.dueDate)) + " • " + whenText, style = MaterialTheme.typography.bodySmall, color = color)
        }
    }
}

/** On the home screen: bills due within three days or late. Shows nothing when there are none. */
@Composable
fun BillsDueCard(nav: NavHostController) {
    val today = rememberToday()
    val book = LocalBook.current
    val due = book.config.bills.filter { it.daysLeft(today) <= 3 }.sortedBy { it.dueDate }
    if (due.isEmpty()) return
    SectionCard(
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp).testTag("home_bills"),
        title = stringResource(R.string.bills_due),
        action = { TextButton(onClick = { nav.navigate(Routes.BILLS) }) { Text(stringResource(R.string.see_all)) } },
    ) {
        due.take(3).forEach { bill ->
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                BillLine(bill, today, Modifier.weight(1f))
                if (book.owner) Button(
                    onClick = { nav.navigate(Routes.txNew(TxType.EXPENSE, billId = bill.id)) },
                    modifier = Modifier.testTag("pay_bill"),
                ) { Text(stringResource(R.string.bill_pay)) }
            }
        }
    }
}

@Composable
fun BillEditScreen(nav: NavHostController, id: String?) {
    val book = LocalBook.current
    val old = remember { book.config.bills.firstOrNull { it.id == id } }
    val today = rememberToday()
    val container = appContainer()
    val repo = container.book
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var name by rememberSaveable { mutableStateOf(old?.name.orEmpty()) }
    var amount by rememberSaveable { mutableStateOf(old?.amountPaisa?.takeIf { it > 0 }?.let(Money::toInput).orEmpty()) }
    var day by rememberSaveable { mutableStateOf(old?.day?.toString().orEmpty()) }
    var category by rememberSaveable { mutableStateOf(old?.category ?: BookConfig.OTHER) }
    var split by rememberSaveable { mutableStateOf(old?.split) }
    var tried by rememberSaveable { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var full by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val dayNumber = day.toIntOrNull()?.takeIf { it in 1..31 }

    // Asked when it first makes sense: right after adding something to be reminded of.
    val notifPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { nav.popBackStack() }

    val next = dayNumber?.let { d ->
        when {
            old == null -> BillItem.firstMonth(d, today)
            d == old.day -> old.next
            else -> maxOf(old.next, BillItem.firstMonth(d, today))
        }
    }

    fun save() {
        tried = true
        if (saving || name.isBlank() || dayNumber == null || next == null) return
        saving = true
        scope.launch(Dispatchers.Main) { // navigation needs the main thread, also in tests
            val bill = BillItem(
                id = old?.id ?: UUID.randomUUID().toString(),
                name = name,
                amountPaisa = (Money.parseToPaisa(amount) ?: 0).coerceIn(0, Limits.MAX_PAISA),
                category = category,
                day = dayNumber,
                next = next,
                split = split,
            )
            full = !repo.saveBill(bill)
            saving = false
            when {
                full -> Unit
                Build.VERSION.SDK_INT >= 33 && !Notifications.canNotify(context) -> notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                else -> nav.popBackStack()
            }
        }
    }

    Scaffold(
        topBar = {
            AppTopBar(
                stringResource(if (old == null) R.string.bill_add else R.string.bill_edit),
                onBack = { nav.popBackStack() },
                actions = {
                    if (old != null) IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Rounded.Delete, stringResource(R.string.delete)) }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it.take(BookConfig.MAX_NAME) },
                label = { Text(stringResource(R.string.bill_name)) },
                placeholder = { Text(stringResource(if (!book.shop) R.string.bill_name_hint else R.string.bill_name_hint_shop)) },
                isError = tried && name.isBlank(),
                singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth().testTag("bill_name"),
            )
            AmountField(amount, { amount = it }, stringResource(R.string.amount), Modifier.testTag("bill_amount"), supportingText = stringResource(R.string.bill_amount_help))
            OutlinedTextField(
                value = day,
                onValueChange = { text -> day = Money.toAsciiDigits(text).filter { it in '0'..'9' }.take(2) },
                label = { Text(stringResource(R.string.bill_day)) },
                isError = (tried || day.isNotEmpty()) && dayNumber == null,
                supportingText = {
                    Text(
                        if (next != null) stringResource(R.string.bill_next, date(Dates.startOfDay(BillItem("", "", day = dayNumber, next = next).dueDate)))
                        else stringResource(R.string.bill_day_help),
                    )
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth().testTag("bill_day"),
            )
            Text(stringResource(R.string.category), style = MaterialTheme.typography.titleSmall)
            ChoiceChips(BookList.EXPENSE, category) { category = it ?: BookConfig.OTHER; split = null }
            if (book.mess) {
                val mess by remember { container.mess.view }.collectAsStateWithLifecycle(initialValue = null)
                mess?.let { SplitPicker(it, category, split) { chosen -> split = chosen } }
            }
            if (full) Text(stringResource(R.string.bill_too_many), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            Button(onClick = ::save, enabled = !saving, modifier = Modifier.fillMaxWidth().height(54.dp)) {
                Text(stringResource(R.string.save), style = MaterialTheme.typography.titleMedium)
            }
        }
    }

    if (confirmDelete && old != null) {
        ConfirmDialog(
            title = stringResource(R.string.bill_delete_title),
            message = stringResource(R.string.bill_delete_message),
            confirmLabel = stringResource(R.string.delete),
            destructive = true,
            onConfirm = { confirmDelete = false; scope.launch(Dispatchers.Main) { repo.removeBill(old.id); nav.popBackStack() } },
            onDismiss = { confirmDelete = false },
        )
    }
}
