package com.hisabbondhu.app.ui.screens.lock

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Password
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.hisabbondhu.app.R
import com.hisabbondhu.app.data.prefs.LockSettings
import com.hisabbondhu.app.ui.appContainer
import com.hisabbondhu.app.ui.components.AppTopBar
import com.hisabbondhu.app.ui.components.NavRow
import com.hisabbondhu.app.ui.components.RowDivider
import com.hisabbondhu.app.ui.components.SectionCard
import com.hisabbondhu.app.util.Biometric
import kotlinx.coroutines.launch

private enum class Step { Menu, CheckToChange, CheckToTurnOff, New, Repeat }

/** Turning the app lock on and off, changing the PIN, fingerprint/face. */
@Composable
fun AppLockScreen(nav: NavHostController) {
    val container = appContainer()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings by container.settings.lock.collectAsStateWithLifecycle<LockSettings?>(initialValue = null)
    var step by remember { mutableStateOf(Step.Menu) }
    var first by remember { mutableStateOf("") }
    var different by remember { mutableStateOf(false) }
    val biometricAvailable = remember { Biometric.available(context) }
    BackHandler(step != Step.Menu) { step = Step.Menu }

    Scaffold(
        topBar = {
            AppTopBar(stringResource(R.string.lock_title), onBack = { if (step == Step.Menu) nav.popBackStack() else step = Step.Menu })
        },
    ) { padding ->
        val lock = settings ?: return@Scaffold
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            when (step) {
                Step.Menu -> {
                    SectionCard(contentPadding = PaddingValues(vertical = 8.dp)) {
                        if (!lock.on) {
                            NavRow(Icons.Rounded.Lock, stringResource(R.string.lock_turn_on), stringResource(R.string.lock_turn_on_desc), tag = "lock_on") {
                                different = false
                                step = Step.New
                            }
                        } else {
                            NavRow(Icons.Rounded.Password, stringResource(R.string.lock_change), tag = "lock_change") { step = Step.CheckToChange }
                            if (biometricAvailable) {
                                RowDivider()
                                val toggle = { on: Boolean -> scope.launch { container.settings.setLockBiometric(on) }; Unit }
                                NavRow(
                                    Icons.Rounded.Fingerprint,
                                    stringResource(R.string.lock_use_biometric),
                                    stringResource(R.string.lock_biometric_desc),
                                    trailing = { Switch(checked = lock.biometric, onCheckedChange = toggle) },
                                ) { toggle(!lock.biometric) }
                            }
                            RowDivider()
                            NavRow(Icons.Rounded.LockOpen, stringResource(R.string.lock_turn_off), tag = "lock_off") { step = Step.CheckToTurnOff }
                        }
                    }
                    Text(
                        stringResource(R.string.lock_help),
                        Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Step.CheckToChange -> CheckPin(stringResource(R.string.lock_enter_old)) {
                    different = false
                    step = Step.New
                }
                Step.CheckToTurnOff -> CheckPin(stringResource(R.string.lock_enter_old)) {
                    scope.launch { container.appLock.turnOff() }
                    step = Step.Menu
                }
                Step.New -> PinPad(
                    stringResource(R.string.lock_enter_new),
                    error = if (different) stringResource(R.string.lock_different) else null,
                    onPin = { first = it; step = Step.Repeat },
                )
                Step.Repeat -> PinPad(stringResource(R.string.lock_repeat), error = null, onPin = {
                    if (it == first) {
                        scope.launch { container.appLock.setPin(it) }
                        step = Step.Menu
                    } else {
                        different = true
                        step = Step.New
                    }
                    first = ""
                })
            }
        }
    }
}
