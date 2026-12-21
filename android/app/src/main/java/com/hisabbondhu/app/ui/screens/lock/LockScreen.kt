package com.hisabbondhu.app.ui.screens.lock

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.withResumed
import com.hisabbondhu.app.R
import com.hisabbondhu.app.ui.appContainer
import com.hisabbondhu.app.ui.components.ConfirmDialog
import com.hisabbondhu.app.util.Biometric
import kotlinx.coroutines.launch

/** Shown instead of the app until the PIN or the phone's fingerprint/face matches. */
@Composable
fun LockScreen(biometricOn: Boolean) {
    val container = appContainer()
    val lock = container.appLock
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val biometric = biometricOn && remember { Biometric.available(context) }
    var forgot by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        if (biometric) lifecycle.withResumed { Biometric.ask(context, lock::unlock) }
    }

    Surface(Modifier.fillMaxSize().testTag("lock_screen"), color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        ) {
            Icon(Icons.Rounded.Lock, null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.primary)
            Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary)
            CheckPin(stringResource(R.string.lock_enter_pin), onRight = lock::unlock)
            if (biometric) {
                TextButton(onClick = { Biometric.ask(context, lock::unlock) }) {
                    Icon(Icons.Rounded.Fingerprint, null, Modifier.padding(end = 8.dp))
                    Text(stringResource(R.string.lock_use_biometric))
                }
            }
            TextButton(onClick = { forgot = true }) { Text(stringResource(R.string.lock_forgot)) }
        }
    }

    if (forgot) {
        ConfirmDialog(
            title = stringResource(R.string.lock_forgot),
            message = stringResource(R.string.lock_forgot_text),
            confirmLabel = stringResource(R.string.lock_forgot_confirm),
            // Not this screen's scope: the screen goes away as soon as the PIN is removed.
            onConfirm = { forgot = false; container.appScope.launch { container.auth.signInAgain() } },
            onDismiss = { forgot = false },
        )
    }
}
