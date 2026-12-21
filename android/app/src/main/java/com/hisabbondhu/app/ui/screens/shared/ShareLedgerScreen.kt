package com.hisabbondhu.app.ui.screens.shared

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.hisabbondhu.app.AppContainer
import com.hisabbondhu.app.R
import com.hisabbondhu.app.data.remote.dto.PartyShareDto
import com.hisabbondhu.app.ui.appViewModel
import com.hisabbondhu.app.ui.components.AppTopBar
import com.hisabbondhu.app.ui.components.SectionCard
import com.hisabbondhu.app.ui.date
import com.hisabbondhu.app.util.Share

class ShareLedgerViewModel(private val c: AppContainer, state: SavedStateHandle) : SharedViewModel() {
    private val id: String = checkNotNull(state["id"])
    val party = c.ledger.party(id)
    val business = c.settings.business
    var share by mutableStateOf<PartyShareDto?>(null)
        private set

    fun load() = run {
        // A customer the server does not know yet is not shared with anybody.
        share = try {
            c.shared.ofParty(id)
        } catch (e: Exception) {
            if (sharedError(e) != R.string.share_ledger_error_party) throw e
            PartyShareDto()
        }
    }

    fun make() = run { share = c.shared.makeCode(id) }
    fun stop() = run { share?.id?.let { c.shared.stop(it) }; share = PartyShareDto() }
}

/** The owner lets one customer see their own account: a code that works once, and who used it. */
@Composable
fun ShareLedgerScreen(nav: NavHostController) {
    val vm = appViewModel { c, s -> ShareLedgerViewModel(c, s) }
    LifecycleResumeEffect(Unit) { vm.load(); onPauseOrDispose { } }
    val context = LocalContext.current
    val party by vm.party.collectAsStateWithLifecycle(initialValue = null)
    val business by vm.business.collectAsStateWithLifecycle(initialValue = null)
    val share = vm.share
    val grey = MaterialTheme.colorScheme.onSurfaceVariant

    Scaffold(
        topBar = { AppTopBar(stringResource(R.string.share_ledger_title), subtitle = party?.party?.name, onBack = { nav.popBackStack() }) },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (vm.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            vm.error?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("shared_error")) }
            SectionCard {
                when {
                    share?.joinedAt != null -> {
                        Text(stringResource(R.string.share_ledger_on), style = MaterialTheme.typography.labelLarge, color = grey)
                        Text(share.name ?: "—", style = MaterialTheme.typography.titleLarge, modifier = Modifier.testTag("share_name"))
                        Text(listOfNotNull(share.phone, stringResource(R.string.share_ledger_since, date(share.joinedAt))).joinToString(" • "), color = grey)
                        Spacer(Modifier.height(12.dp))
                        OutlinedButton(onClick = { vm.stop() }, enabled = !vm.busy, modifier = Modifier.fillMaxWidth().testTag("share_stop")) { Text(stringResource(R.string.share_ledger_stop)) }
                    }
                    share?.code != null -> {
                        Text(stringResource(R.string.shared_code), style = MaterialTheme.typography.labelLarge, color = grey)
                        Text(
                            share.code, style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold, letterSpacing = 6.sp,
                            color = MaterialTheme.colorScheme.primary, modifier = Modifier.testTag("share_code"),
                        )
                        Text(stringResource(R.string.share_ledger_code_help), style = MaterialTheme.typography.bodySmall, color = grey)
                        Spacer(Modifier.height(12.dp))
                        val text = stringResource(R.string.share_ledger_text, business?.name.orEmpty(), share.code, share.shareUrl.orEmpty())
                        Button(onClick = { Share.whatsApp(context, party?.party?.phone, text) }, modifier = Modifier.fillMaxWidth()) { Text("WhatsApp") }
                        OutlinedButton(onClick = { Share.text(context, text) }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.share)) }
                        OutlinedButton(onClick = { vm.stop() }, enabled = !vm.busy, modifier = Modifier.fillMaxWidth().testTag("share_stop")) { Text(stringResource(R.string.share_ledger_cancel)) }
                    }
                    else -> {
                        Text(stringResource(R.string.share_ledger_help))
                        Spacer(Modifier.height(12.dp))
                        Button(onClick = { vm.make() }, enabled = !vm.busy, modifier = Modifier.fillMaxWidth().height(48.dp).testTag("share_make")) { Text(stringResource(R.string.mess_code_make)) }
                    }
                }
            }
            Text(stringResource(R.string.share_ledger_private), style = MaterialTheme.typography.bodySmall, color = grey)
        }
    }
}
