package com.hisabbondhu.app.ui.screens.onboarding

import android.widget.Toast
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hisabbondhu.app.R
import com.hisabbondhu.app.core.Dates
import com.hisabbondhu.app.core.Limits
import com.hisabbondhu.app.core.Money
import com.hisabbondhu.app.core.newId
import com.hisabbondhu.app.data.prefs.BusinessProfile
import com.hisabbondhu.app.domain.BUSINESS_TYPES
import com.hisabbondhu.app.domain.BookKind
import com.hisabbondhu.app.ui.appContainer
import com.hisabbondhu.app.ui.businessTypeRes
import com.hisabbondhu.app.ui.components.AmountField
import com.hisabbondhu.app.ui.components.AppTopBar
import com.hisabbondhu.app.ui.components.ConfirmDialog
import com.hisabbondhu.app.ui.screens.books.icon
import com.hisabbondhu.app.ui.screens.books.labelRes
import com.hisabbondhu.app.ui.screens.mess.messError
import com.hisabbondhu.app.ui.screens.more.LegalContent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Setup wizard (first run), one more book ([newBook]) and business profile editor (from Settings). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BusinessSetupScreen(editMode: Boolean = false, newBook: Boolean = false, joinMess: Boolean = false, onDone: () -> Unit = {}) {
    val container = appContainer()
    val scope = rememberCoroutineScope()
    var loaded by remember { mutableStateOf(false) }
    var existing by remember { mutableStateOf<BusinessProfile?>(null) }
    var name by rememberSaveable { mutableStateOf("") }
    var owner by rememberSaveable { mutableStateOf("") }
    var phone by rememberSaveable { mutableStateOf("") }
    var address by rememberSaveable { mutableStateOf("") }
    var type by rememberSaveable { mutableStateOf("general_store") }
    var cash by rememberSaveable { mutableStateOf("") }
    var kindKey by rememberSaveable { mutableStateOf(if (joinMess) BookKind.MESS.key else BookKind.SHOP.key) }
    var joining by rememberSaveable { mutableStateOf(joinMess) }
    var code by rememberSaveable { mutableStateOf("") }
    var codeError by remember { mutableStateOf<Int?>(null) }
    val context = LocalContext.current
    var kindLocked by remember { mutableStateOf(editMode) }
    var accountName by remember { mutableStateOf("") }
    val personal = kindKey == BookKind.PERSONAL.key
    val mess = kindKey == BookKind.MESS.key
    val join = mess && joining && !editMode
    var nameError by remember { mutableStateOf(false) }
    var legalPage by remember { mutableStateOf<String?>(null) }
    val defaultName = stringResource(if (mess) R.string.kind_mess else if (personal) R.string.default_book_name else R.string.default_shop_name)

    LaunchedEffect(Unit) {
        if (!newBook) container.settings.business.first()?.let { b ->
            existing = b
            if (!loaded) {
                name = b.name; owner = b.ownerName; phone = b.phone; address = b.address
                type = b.type; cash = Money.toInput(b.openingCashPaisa)
                kindKey = b.kind
            }
        }
        accountName = container.settings.auth.first().name.orEmpty()
        // Words, reports and balances depend on the kind, so it is fixed once something is written.
        if (editMode) kindLocked = container.ledger.hasEntries()
        // Invited by link: the code came along with the installation.
        if (!editMode && code.isEmpty()) container.settings.messFromInstall.first()?.let {
            code = it
            joining = true
            kindKey = BookKind.MESS.key
        }
        // Came to see their account at a shop: most likely not a shop themselves.
        if (!editMode && !newBook && !joining && !loaded && container.settings.khataFromInstall.first() != null) kindKey = BookKind.PERSONAL.key
        loaded = true
    }

    fun chooseKind(kind: BookKind) {
        kindKey = kind.key
        // A personal book is usually called after its owner.
        if (kind == BookKind.PERSONAL && name.isBlank()) name = accountName
        if (kind != BookKind.PERSONAL && name == accountName) name = ""
        nameError = false
    }

    var saving by remember { mutableStateOf(false) }
    fun save(skip: Boolean) {
        if (saving) return
        val finalName = name.trim().ifBlank { if (skip) defaultName else "" }
        if (finalName.isBlank()) { nameError = true; return }
        saving = true
        scope.launch {
            val profile = BusinessProfile(
                id = existing?.id ?: newId(),
                name = finalName,
                ownerName = owner.trim(),
                phone = phone.trim(),
                address = address.trim(),
                type = type,
                openingCashPaisa = Money.parseToPaisa(cash) ?: 0,
                kind = kindKey,
                config = existing?.config,
                updatedAt = maxOf(Dates.now(), (existing?.updatedAt ?: 0) + 1),
            )
            if (editMode) {
                container.settings.saveBusiness(profile, dirty = true)
                container.scheduler.requestSync()
            } else if (newBook) {
                container.books.add(profile) // opens it: this screen goes away with the old book
                return@launch
            } else {
                container.auth.createBusiness(profile)
            }
            onDone()
        }
    }

    /** The mess comes once its manager agrees; whoever is new starts with a personal book meanwhile. */
    fun sendJoin() {
        if (saving || code.isBlank()) { if (code.isBlank()) codeError = R.string.error_required; return }
        saving = true
        scope.launch {
            try {
                val messName = container.books.join(code.trim())
                Toast.makeText(context, context.getString(R.string.mess_join_sent, messName), Toast.LENGTH_LONG).show()
                if (!newBook) {
                    container.auth.createBusiness(
                        BusinessProfile(
                            id = newId(), name = accountName.ifBlank { context.getString(R.string.default_book_name) }, ownerName = "", phone = "", address = "",
                            type = type, openingCashPaisa = 0, kind = BookKind.PERSONAL.key, updatedAt = Dates.now(),
                        ),
                    )
                }
                onDone()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                codeError = messError(e)
            } finally {
                saving = false
            }
        }
    }

    Scaffold(
        topBar = {
            if (newBook) AppTopBar(stringResource(if (joinMess) R.string.mess_join else R.string.books_new), onBack = onDone)
            if (editMode) AppTopBar(stringResource(if (mess) R.string.mess_profile else if (personal) R.string.book_profile else R.string.business_profile), onBack = onDone)
        },
        bottomBar = {
            Column(Modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(16.dp)) {
                Button(onClick = { if (join) sendJoin() else save(skip = false) }, enabled = !saving, modifier = Modifier.fillMaxWidth().height(52.dp).testTag("setup_save")) {
                    Text(stringResource(if (join) R.string.mess_join_send else if (editMode) R.string.save else if (newBook) R.string.books_make else R.string.setup_start))
                }
                if (!editMode && !newBook && !join) {
                    TextButton(onClick = { save(skip = true) }, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.setup_skip))
                    }
                }
            }
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
        ) {
            if (!editMode && !newBook) {
                Spacer(Modifier.height(40.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Image(painterResource(R.drawable.ic_brand_logo), null, Modifier.size(48.dp))
                    Spacer(Modifier.size(12.dp))
                    Column {
                        Text(stringResource(if (mess) R.string.setup_title_mess else if (personal) R.string.setup_title_personal else R.string.setup_title), style = MaterialTheme.typography.headlineSmall)
                        Text(
                            stringResource(R.string.setup_subtitle),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Spacer(Modifier.height(20.dp))
            } else {
                Spacer(Modifier.height(8.dp))
            }
            if (kindLocked) {
                Text(
                    stringResource(BookKind.of(kindKey).labelRes()) + " — " + stringResource(R.string.kind_locked),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Text(stringResource(R.string.kind_question), style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(6.dp))
                KindCard(BookKind.SHOP, R.string.kind_shop_desc, kindKey) { chooseKind(BookKind.SHOP) }
                KindCard(BookKind.PERSONAL, R.string.kind_personal_desc, kindKey) { chooseKind(BookKind.PERSONAL) }
                KindCard(BookKind.MESS, R.string.kind_mess_desc, kindKey) { chooseKind(BookKind.MESS) }
                if (mess) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(!joining, { joining = false }, { Text(stringResource(R.string.mess_new)) })
                        FilterChip(joining, { joining = true }, { Text(stringResource(R.string.mess_join)) }, Modifier.testTag("setup_join"))
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            if (join) {
                OutlinedTextField(
                    value = code,
                    onValueChange = { code = it.uppercase().filter { c -> c.isLetterOrDigit() || c == '-' }.take(12); codeError = null },
                    label = { Text(stringResource(R.string.mess_code)) },
                    isError = codeError != null,
                    supportingText = { Text(stringResource(codeError ?: R.string.mess_join_help)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                    modifier = Modifier.fillMaxWidth().testTag("setup_code"),
                )
            }
            if (!join) OutlinedTextField(
                value = name,
                onValueChange = { name = it.take(Limits.NAME); nameError = false },
                label = { Text(stringResource(if (mess) R.string.mess_name else if (personal) R.string.book_name else R.string.shop_name) + " *") },
                isError = nameError,
                supportingText = when {
                    nameError -> { { Text(stringResource(R.string.error_required)) } }
                    personal -> { { Text(stringResource(R.string.book_name_help)) } }
                    else -> null
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                modifier = Modifier.fillMaxWidth().testTag("setup_name"),
            )
            Spacer(Modifier.height(10.dp))
            if (!personal && !mess) {
                OutlinedTextField(
                    value = owner, onValueChange = { owner = it.take(Limits.NAME) },
                    label = { Text(stringResource(R.string.owner_name)) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = phone, onValueChange = { phone = it.filter { c -> c.isDigit() || c == '+' }.take(Limits.PHONE) },
                    label = { Text(stringResource(R.string.mobile_number)) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(16.dp))
                Text(stringResource(R.string.business_type), style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BUSINESS_TYPES.forEach { key ->
                        FilterChip(
                            selected = type == key,
                            onClick = { type = key },
                            label = { Text(stringResource(businessTypeRes(key))) },
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
            if (!join) AmountField(
                value = cash, onValueChange = { cash = it },
                label = stringResource(R.string.opening_cash),
                supportingText = stringResource(if (mess) R.string.mess_cash_help else if (personal) R.string.opening_cash_help_personal else R.string.opening_cash_help),
            )
            if (!personal && !join) {
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = address, onValueChange = { address = it.take(Limits.ADDRESS) },
                    label = { Text(stringResource(R.string.address)) },
                    modifier = Modifier.fillMaxWidth(), minLines = 2,
                )
            }
            if (editMode) DeleteBookButton()
            if (!editMode && !newBook) {
                Spacer(Modifier.height(16.dp))
                Text(
                    stringResource(R.string.setup_privacy_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row {
                    TextButton(onClick = { legalPage = "terms" }) { Text(stringResource(R.string.terms)) }
                    TextButton(onClick = { legalPage = "privacy" }) { Text(stringResource(R.string.privacy_policy)) }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    legalPage?.let { page ->
        Dialog(onDismissRequest = { legalPage = null }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            LegalContent(page = page, onClose = { legalPage = null })
        }
    }
}

/** Only with two books or more: the last one goes with the account. */
@Composable
private fun DeleteBookButton() {
    val container = appContainer()
    val context = LocalContext.current
    val books by container.books.all.collectAsStateWithLifecycle(initialValue = emptyList())
    val slot = books.firstOrNull { it.file == container.show().file && it.own } ?: return
    if (books.size < 2) return
    var confirm by remember { mutableStateOf(false) }
    var working by remember { mutableStateOf(false) }
    Spacer(Modifier.height(24.dp))
    OutlinedButton(
        onClick = { confirm = true },
        enabled = !working,
        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
        modifier = Modifier.fillMaxWidth().testTag("book_delete"),
    ) { Text(stringResource(R.string.books_delete)) }
    if (confirm) {
        ConfirmDialog(
            title = stringResource(R.string.books_delete_title, slot.profile.name),
            message = stringResource(if (slot.profile.kind == BookKind.MESS.key) R.string.mess_delete_message else R.string.books_delete_message),
            confirmLabel = stringResource(R.string.delete),
            destructive = true,
            onConfirm = {
                confirm = false
                working = true
                // On success another book opens and this screen is gone, so it cannot run in the screen's own scope.
                container.appScope.launch(Dispatchers.Main) {
                    runCatching { container.books.delete(slot.file) }
                        .onSuccess { Toast.makeText(context, R.string.books_deleted, Toast.LENGTH_LONG).show() }
                        .onFailure { Toast.makeText(context, R.string.delete_failed_online, Toast.LENGTH_LONG).show() }
                    working = false
                }
            },
            onDismiss = { confirm = false },
        )
    }
}

@Composable
private fun KindCard(
    kind: BookKind,
    @StringRes description: Int,
    selectedKey: String,
    onClick: () -> Unit,
) {
    val chosen = kind.key == selectedKey
    Surface(
        selected = chosen,
        onClick = onClick,
        shape = MaterialTheme.shapes.medium,
        color = if (chosen) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(if (chosen) 2.dp else 1.dp, if (chosen) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp).testTag("kind_${kind.key}"),
    ) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(kind.icon, null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.size(12.dp))
            Column {
                Text(stringResource(kind.labelRes()), style = MaterialTheme.typography.titleSmall)
                Text(stringResource(description), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
