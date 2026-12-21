package com.hisabbondhu.app.ui.screens.parties

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.ContactsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Contacts
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.hisabbondhu.app.R
import com.hisabbondhu.app.core.Limits
import com.hisabbondhu.app.core.Money
import com.hisabbondhu.app.domain.PartyType
import com.hisabbondhu.app.ui.LocalBook
import com.hisabbondhu.app.ui.appContainer
import com.hisabbondhu.app.ui.components.AmountField
import com.hisabbondhu.app.ui.components.AppTopBar
import com.hisabbondhu.app.ui.words
import kotlinx.coroutines.launch

/** ACTION_PICK on phone numbers: grants one-time access to the chosen contact, no READ_CONTACTS needed. */
private class PickPhoneContract : ActivityResultContract<Unit, Uri?>() {
    override fun createIntent(context: Context, input: Unit) =
        Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI)

    override fun parseResult(resultCode: Int, intent: Intent?): Uri? =
        if (resultCode == Activity.RESULT_OK) intent?.data else null
}

/** Opens the phone's contacts and gives back the name and number of the one that was chosen. */
@Composable
fun rememberContactPicker(onPick: (name: String, phone: String) -> Unit): () -> Unit {
    val context = LocalContext.current
    val picker = rememberLauncherForActivityResult(remember { PickPhoneContract() }) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER),
                null, null, null,
            )?.use { c ->
                if (c.moveToFirst()) onPick(c.getString(0).orEmpty(), c.getString(1).orEmpty().filter { ch -> ch.isDigit() || ch == '+' })
            }
        }
    }
    return { runCatching { picker.launch(Unit) } }
}

@Composable
fun PartyEditScreen(nav: NavHostController) {
    val container = appContainer()
    val scope = rememberCoroutineScope()
    val args = nav.currentBackStackEntry?.arguments
    val id = remember { args?.getString("id") }
    val type = remember { args?.getString("type")?.let { PartyType.valueOf(it) } ?: PartyType.CUSTOMER }

    var name by rememberSaveable { mutableStateOf("") }
    var phone by rememberSaveable { mutableStateOf("") }
    var address by rememberSaveable { mutableStateOf("") }
    var opening by rememberSaveable { mutableStateOf("") }
    // A person in a personal book can owe us or be owed.
    val person = LocalBook.current.personal && type == PartyType.CUSTOMER
    var iOwe by rememberSaveable { mutableStateOf(false) }
    var note by rememberSaveable { mutableStateOf("") }
    var loaded by rememberSaveable { mutableStateOf(false) }
    var nameError by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }

    LaunchedEffect(id) {
        if (id != null && !loaded) {
            container.ledger.getParty(id)?.let {
                name = it.name; phone = it.phone.orEmpty(); address = it.address.orEmpty()
                iOwe = person && it.openingBalancePaisa < 0
                opening = Money.toInput(if (iOwe) -it.openingBalancePaisa else it.openingBalancePaisa); note = it.note.orEmpty()
            }
        }
        loaded = true
    }

    val pickContact = rememberContactPicker { contact, number ->
        if (name.isBlank()) name = contact
        phone = number
    }

    val isCustomer = type == PartyType.CUSTOMER
    val title = stringResource(
        when {
            id != null -> R.string.edit
            else -> type.words().add
        },
    )

    Scaffold(
        topBar = { AppTopBar(title, onBack = { nav.popBackStack() }) },
        bottomBar = {
            Button(
                enabled = !saving,
                onClick = {
                    if (name.isBlank()) { nameError = true; return@Button }
                    saving = true
                    scope.launch {
                        container.ledger.saveParty(
                            id = id, type = type, name = name, phone = phone, address = address, note = note,
                            openingBalancePaisa = (Money.parseToPaisa(opening) ?: 0) * (if (iOwe) -1 else 1),
                        )
                        nav.popBackStack()
                    }
                },
                modifier = Modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(16.dp).height(52.dp),
            ) { Text(stringResource(R.string.save)) }
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        ) {
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = name,
                onValueChange = { name = it.take(Limits.NAME); nameError = false },
                label = { Text(stringResource(R.string.name) + " *") },
                isError = nameError,
                supportingText = if (nameError) { { Text(stringResource(R.string.error_required)) } } else null,
                singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = phone,
                onValueChange = { phone = it.filter { c -> c.isDigit() || c == '+' }.take(Limits.PHONE) },
                label = { Text(stringResource(R.string.mobile_number)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                trailingIcon = {
                    IconButton(onClick = pickContact) {
                        Icon(Icons.Rounded.Contacts, stringResource(R.string.pick_from_contacts))
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            if (person) {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    SegmentedButton(!iOwe, { iOwe = false }, SegmentedButtonDefaults.itemShape(0, 2)) { Text(stringResource(R.string.opening_they_owe)) }
                    SegmentedButton(iOwe, { iOwe = true }, SegmentedButtonDefaults.itemShape(1, 2)) { Text(stringResource(R.string.opening_i_owe)) }
                }
                Spacer(Modifier.height(8.dp))
            }
            AmountField(
                value = opening,
                onValueChange = { opening = it },
                label = stringResource(
                    when {
                        person -> R.string.opening_person_label
                        isCustomer -> R.string.opening_due_customer
                        else -> R.string.opening_due_supplier
                    },
                ),
                supportingText = stringResource(R.string.opening_due_help),
            )
            Spacer(Modifier.height(4.dp))
            OutlinedTextField(
                value = address, onValueChange = { address = it.take(Limits.ADDRESS) },
                label = { Text(stringResource(R.string.address)) },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = note, onValueChange = { note = it.take(Limits.PARTY_NOTE) },
                label = { Text(stringResource(R.string.note)) },
                modifier = Modifier.fillMaxWidth(), minLines = 2,
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}
