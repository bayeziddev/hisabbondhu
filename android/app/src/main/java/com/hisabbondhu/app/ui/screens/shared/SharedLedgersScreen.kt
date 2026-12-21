package com.hisabbondhu.app.ui.screens.shared

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavHostController
import com.hisabbondhu.app.AppContainer
import com.hisabbondhu.app.R
import com.hisabbondhu.app.data.remote.dto.SharedEntryDto
import com.hisabbondhu.app.data.remote.dto.SharedLedgerDto
import com.hisabbondhu.app.ui.appViewModel
import com.hisabbondhu.app.ui.components.AppTopBar
import com.hisabbondhu.app.ui.components.ConfirmDialog
import com.hisabbondhu.app.ui.components.NameAvatar
import com.hisabbondhu.app.ui.components.NavRow
import com.hisabbondhu.app.ui.components.SectionCard
import com.hisabbondhu.app.ui.date
import com.hisabbondhu.app.ui.dateTime
import com.hisabbondhu.app.ui.money
import com.hisabbondhu.app.ui.nav.Routes
import com.hisabbondhu.app.ui.qty
import com.hisabbondhu.app.ui.theme.LocalMoneyColors
import com.hisabbondhu.app.ui.unitRes
import com.hisabbondhu.app.util.Share
import com.hisabbondhu.app.util.cleanReferralCode
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.abs

class SharedLedgersViewModel(private val c: AppContainer) : SharedViewModel() {
    var ledgers by mutableStateOf<List<SharedLedgerDto>?>(null)
        private set
    var code by mutableStateOf("")

    init {
        viewModelScope.launch {
            // Invited by link: the code came along with the installation. Offered once.
            c.settings.khataFromInstall.first()?.let {
                code = it
                c.settings.setKhataFromInstall(null)
            }
            if (ledgers == null) ledgers = c.shared.savedLedgers()
        }
    }

    fun load() = run { ledgers = c.shared.ledgers() }

    fun join(onDone: (String) -> Unit) = run {
        val joined = c.shared.join(code)
        code = ""
        onDone(joined.id)
    }
}

/** Shops that let me see what they have written about me. */
@Composable
fun SharedLedgersScreen(nav: NavHostController) {
    val vm = appViewModel { c, _ -> SharedLedgersViewModel(c) }
    LifecycleResumeEffect(Unit) { vm.load(); onPauseOrDispose { } }

    Scaffold(topBar = { AppTopBar(stringResource(R.string.shared_title), onBack = { nav.popBackStack() }) }) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (vm.busy) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            vm.error?.let { item { Text(stringResource(it), color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("shared_error")) } }
            items(vm.ledgers.orEmpty(), key = { it.id }) { ledger ->
                SectionCard(contentPadding = PaddingValues(vertical = 8.dp)) {
                    val (label, color) = myBalance(ledger.balancePaisa)
                    NavRow(
                        Icons.Rounded.Storefront, ledger.name, label, tag = "shared_ledger",
                        trailing = { Text(money(abs(ledger.balancePaisa)), style = MaterialTheme.typography.titleMedium, color = color) },
                    ) { nav.navigate(Routes.sharedLedger(ledger.id)) }
                }
            }
            item {
                SectionCard(title = stringResource(R.string.shared_add)) {
                    Text(stringResource(R.string.shared_help), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = vm.code,
                        onValueChange = { vm.code = cleanReferralCode(it) },
                        label = { Text(stringResource(R.string.shared_code)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                        modifier = Modifier.fillMaxWidth().testTag("shared_code"),
                    )
                    Spacer(Modifier.height(8.dp))
                    Button(
                        onClick = { vm.join { nav.navigate(Routes.sharedLedger(it)) } },
                        enabled = vm.code.length == 6 && !vm.busy,
                        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("shared_join"),
                    ) { Text(stringResource(R.string.shared_join)) }
                }
            }
        }
    }
}

class SharedLedgerViewModel(private val c: AppContainer, state: SavedStateHandle) : SharedViewModel() {
    private val id: String = checkNotNull(state["id"])
    var ledger by mutableStateOf<SharedLedgerDto?>(null)
        private set

    init {
        viewModelScope.launch { c.shared.saved(id)?.let { if (ledger == null && error != R.string.shared_error_gone) ledger = it } }
    }

    fun load() = run {
        try {
            ledger = c.shared.ledger(id)
        } catch (e: Exception) {
            if (sharedError(e) == R.string.shared_error_gone) ledger = null
            throw e
        }
    }

    fun leave(onDone: () -> Unit) = run { c.shared.leave(id); onDone() }
}

/** My account in one shop. Only the shop writes here. */
@Composable
fun SharedLedgerScreen(nav: NavHostController) {
    val vm = appViewModel { c, s -> SharedLedgerViewModel(c, s) }
    LifecycleResumeEffect(Unit) { vm.load(); onPauseOrDispose { } }
    val context = LocalContext.current
    var confirm by remember { mutableStateOf(false) }
    val ledger = vm.ledger

    Scaffold(
        topBar = {
            AppTopBar(
                ledger?.name.orEmpty(),
                onBack = { nav.popBackStack() },
                actions = {
                    ledger?.phone?.takeIf { it.isNotBlank() }?.let { phone ->
                        IconButton(onClick = { Share.dial(context, phone) }) { Icon(Icons.Rounded.Call, stringResource(R.string.call)) }
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(bottom = 24.dp)) {
            if (vm.busy) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            vm.error?.let { item { Text(stringResource(it), color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(16.dp).testTag("shared_error")) } }
            if (ledger == null) return@LazyColumn
            item {
                SectionCard(Modifier.padding(16.dp)) {
                    val (label, color) = myBalance(ledger.balancePaisa)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        NameAvatar(ledger.name, 52.dp)
                        Spacer(Modifier.width(14.dp))
                        Column {
                            Text(label, style = MaterialTheme.typography.labelLarge, color = color)
                            Text(money(abs(ledger.balancePaisa)), style = MaterialTheme.typography.headlineMedium, color = color, modifier = Modifier.testTag("shared_balance"))
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    val grey = MaterialTheme.colorScheme.onSurfaceVariant
                    ledger.syncedAt?.let { Text(stringResource(R.string.shared_synced, dateTime(it)), style = MaterialTheme.typography.bodySmall, color = grey) }
                    Text(stringResource(R.string.shared_read_only), style = MaterialTheme.typography.bodySmall, color = grey)
                }
            }
            items(ledger.entries, key = { it.id }) { SharedEntryRow(it) }
            if (ledger.openingPaisa != 0L) item {
                val (label, color) = myBalance(ledger.openingPaisa)
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp).testTag("shared_opening"), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.opening_person_label), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text(money(abs(ledger.openingPaisa)), style = MaterialTheme.typography.titleMedium, color = color)
                }
            }
            item {
                SectionCard(Modifier.padding(16.dp), contentPadding = PaddingValues(vertical = 8.dp)) {
                    NavRow(Icons.Rounded.Flag, stringResource(R.string.shared_report), stringResource(R.string.shared_report_desc)) { nav.navigate(Routes.CONTACT) }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    NavRow(Icons.Rounded.LinkOff, stringResource(R.string.shared_leave), stringResource(R.string.shared_leave_desc), tint = MaterialTheme.colorScheme.error, tag = "shared_leave") { confirm = true }
                }
            }
        }
    }
    if (confirm) {
        ConfirmDialog(
            title = stringResource(R.string.shared_leave),
            message = stringResource(R.string.shared_leave_message),
            confirmLabel = stringResource(R.string.yes),
            destructive = true,
            onConfirm = { confirm = false; vm.leave { nav.popBackStack() } },
            onDismiss = { confirm = false },
        )
    }
}

@Composable
private fun SharedEntryRow(e: SharedEntryDto) {
    val mc = LocalMoneyColors.current
    val grey = MaterialTheme.colorScheme.onSurfaceVariant
    val strike = if (e.cancelled) TextDecoration.LineThrough else null
    val what = e.product?.let { name -> name + if (e.qtyMilli != 0L) " " + qty(abs(e.qtyMilli)) + e.unit?.let { " " + stringResource(unitRes(it)) }.orEmpty() else "" }
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp).testTag("shared_entry"), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(mySide(e.type)), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, textDecoration = strike)
            val sub = listOfNotNull(what, date(e.occurredAt), if (e.cancelled) stringResource(R.string.shared_cancelled) else null)
            Text(sub.joinToString(" • "), style = MaterialTheme.typography.bodySmall, color = grey)
        }
        Column(horizontalAlignment = Alignment.End) {
            val payment = e.type.startsWith("PAYMENT")
            Text(
                money(if (payment) e.paidPaisa else e.totalPaisa),
                style = MaterialTheme.typography.titleMedium,
                color = if (e.cancelled) MaterialTheme.colorScheme.outline else if (e.deltaPaisa > 0) mc.negative else if (e.deltaPaisa < 0) mc.positive else MaterialTheme.colorScheme.onSurface,
                textDecoration = strike,
            )
            if (!payment && !e.cancelled && e.totalPaisa != e.paidPaisa) {
                Text(stringResource(R.string.shared_due, money(e.totalPaisa - e.paidPaisa)), style = MaterialTheme.typography.bodySmall, color = grey)
            }
        }
    }
}
