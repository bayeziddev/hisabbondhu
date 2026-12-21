package com.hisabbondhu.app.ui.screens.more

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SettingsBackupRestore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hisabbondhu.app.AppContainer
import com.hisabbondhu.app.R
import com.hisabbondhu.app.data.repo.BackupException
import com.hisabbondhu.app.data.repo.RestorePlan
import com.hisabbondhu.app.ui.appViewModel
import com.hisabbondhu.app.ui.components.NavRow
import com.hisabbondhu.app.ui.date
import com.hisabbondhu.app.ui.num
import java.io.IOException
import java.io.InputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface RestoreState {
    data object Idle : RestoreState
    data object Working : RestoreState
    data class Ask(val plan: RestorePlan) : RestoreState
    data class Done(val entries: Int) : RestoreState
    /** [reason] null = the file could not be opened. */
    data class Failed(val reason: BackupException.Reason?) : RestoreState
}

class RestoreViewModel(private val c: AppContainer) : ViewModel() {
    var state by mutableStateOf<RestoreState>(RestoreState.Idle)
        private set

    fun open(input: () -> InputStream?) = run {
        val stream = withContext(Dispatchers.IO) { input() } ?: throw IOException("no stream")
        state = RestoreState.Ask(c.backup.read(stream))
    }

    fun restore(plan: RestorePlan) = run {
        val done = c.backup.restore(plan.file)
        c.usage.count("restore_backup")
        state = RestoreState.Done(done.transactions.size)
    }

    fun close() { state = RestoreState.Idle }

    private fun run(work: suspend () -> Unit) {
        if (state == RestoreState.Working) return
        state = RestoreState.Working
        viewModelScope.launch {
            try {
                work()
            } catch (e: BackupException) {
                state = RestoreState.Failed(e.reason)
            } catch (e: IOException) {
                state = RestoreState.Failed(null)
            } catch (e: SecurityException) {
                state = RestoreState.Failed(null)
            }
        }
    }
}

/** More → restore from a backup file: pick it, see what it would add, confirm. */
@Composable
fun RestoreBackupRow() {
    val vm = appViewModel { c, _ -> RestoreViewModel(c) }
    val context = LocalContext.current
    // Phones label .json files differently, so every file can be picked; anything else is refused after reading.
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) vm.open { context.contentResolver.openInputStream(uri) }
    }
    val working = vm.state == RestoreState.Working
    NavRow(
        Icons.Rounded.SettingsBackupRestore,
        stringResource(R.string.restore_title),
        stringResource(if (working) R.string.loading else R.string.restore_desc),
        tag = "nav_restore",
    ) { if (!working) pick.launch(arrayOf("*/*")) }
    RestoreDialog(vm.state, onRestore = { vm.restore(it) }, onClose = vm::close)
}

@Composable
fun RestoreDialog(state: RestoreState, onRestore: (RestorePlan) -> Unit, onClose: () -> Unit) {
    val message: String
    var plan: RestorePlan? = null
    when (state) {
        RestoreState.Idle, RestoreState.Working -> return
        is RestoreState.Done -> message = stringResource(R.string.restore_done, num(state.entries))
        is RestoreState.Failed -> message = stringResource(
            when (state.reason) {
                BackupException.Reason.NOT_A_BACKUP -> R.string.restore_not_backup
                BackupException.Reason.NEWER_APP -> R.string.restore_newer_app
                BackupException.Reason.TOO_BIG -> R.string.restore_too_big
                BackupException.Reason.OTHER_KIND -> R.string.restore_other_kind
                null -> R.string.restore_cannot_open
            },
        )
        is RestoreState.Ask -> {
            plan = state.plan.takeIf { !it.nothingNew }
            message = stringResource(if (plan == null) R.string.restore_nothing_new else R.string.restore_only_adds)
        }
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.restore_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                plan?.let { p ->
                    Text(
                        listOfNotNull(p.file.business?.name?.ifBlank { null }, date(p.file.exportedAt)).joinToString(" • "),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(stringResource(R.string.restore_will_add, num(p.transactions.size), num(p.parties.size), num(p.products.size)))
                    if (p.otherBook && !p.bookIsEmpty) Text(stringResource(R.string.restore_other_book), color = MaterialTheme.colorScheme.error)
                    if (p.skipped > 0) Text(stringResource(R.string.restore_skipped, num(p.skipped)), color = MaterialTheme.colorScheme.error)
                }
                Text(message)
            }
        },
        confirmButton = {
            val p = plan
            if (p == null) Button(onClick = onClose) { Text(stringResource(R.string.ok)) }
            else Button(onClick = { onRestore(p) }, modifier = Modifier.testTag("restore_confirm")) { Text(stringResource(R.string.restore_confirm)) }
        },
        dismissButton = if (plan == null) null else { { TextButton(onClick = onClose) { Text(stringResource(R.string.cancel)) } } },
    )
}
