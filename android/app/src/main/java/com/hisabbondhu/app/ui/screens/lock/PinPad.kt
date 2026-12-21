package com.hisabbondhu.app.ui.screens.lock

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.hisabbondhu.app.R
import com.hisabbondhu.app.data.repo.AppLock
import com.hisabbondhu.app.ui.appContainer
import com.hisabbondhu.app.ui.num
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Four dots and a number pad. [onPin] is called with the whole PIN, then the dots are emptied. */
@Composable
fun PinPad(title: String, error: String?, onPin: (String) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    var pin by remember { mutableStateOf("") } // never in saved state
    fun press(digit: Int) {
        if (!enabled || pin.length >= AppLock.PIN_LENGTH) return
        pin += digit
        if (pin.length == AppLock.PIN_LENGTH) {
            val whole = pin
            pin = ""
            onPin(whole)
        }
    }
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        val typed = stringResource(R.string.lock_digits_typed, num(pin.length), num(AppLock.PIN_LENGTH))
        Row(
            Modifier.padding(vertical = 8.dp).semantics { contentDescription = typed },
            horizontalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            repeat(AppLock.PIN_LENGTH) { i ->
                val color = MaterialTheme.colorScheme.primary
                Box(Modifier.size(16.dp).border(2.dp, color, CircleShape).then(if (i < pin.length) Modifier.background(color, CircleShape) else Modifier))
            }
        }
        Text(
            error.orEmpty(),
            Modifier.heightIn(min = 24.dp).semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.error,
            textAlign = TextAlign.Center,
        )
        listOf(listOf(1, 2, 3), listOf(4, 5, 6), listOf(7, 8, 9), listOf(null, 0, -1)).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                row.forEach { key ->
                    Box(Modifier.size(72.dp), contentAlignment = Alignment.Center) {
                        when (key) {
                            null -> Unit
                            -1 -> IconButton(onClick = { pin = pin.dropLast(1) }, enabled = pin.isNotEmpty(), modifier = Modifier.size(72.dp)) {
                                Icon(Icons.AutoMirrored.Rounded.Backspace, stringResource(R.string.lock_erase))
                            }
                            else -> Surface(
                                onClick = { press(key) },
                                enabled = enabled,
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier.size(72.dp).testTag("pin_$key"),
                            ) {
                                Box(contentAlignment = Alignment.Center) { Text(num(key), style = MaterialTheme.typography.headlineSmall) }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Asks for the current PIN, with the waiting time after too many wrong ones. */
@Composable
fun CheckPin(title: String, modifier: Modifier = Modifier, onRight: () -> Unit) {
    val lock = appContainer().appLock
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }
    var triesLeft by remember { mutableStateOf<Int?>(null) }
    var wait by remember { mutableIntStateOf(0) }
    LaunchedEffect(wait) {
        if (wait > 0) {
            delay(1_000)
            wait--
        }
    }
    PinPad(
        title = title,
        error = when {
            wait > 0 -> stringResource(R.string.lock_wait, num(wait))
            else -> triesLeft?.let { stringResource(R.string.lock_wrong, num(it)) }
        },
        enabled = !checking && wait == 0,
        modifier = modifier,
        onPin = { pin ->
            checking = true
            triesLeft = null
            scope.launch {
                when (val result = lock.check(pin)) {
                    AppLock.Result.Right -> onRight()
                    is AppLock.Result.Wrong -> triesLeft = result.triesLeft
                    is AppLock.Result.Wait -> wait = result.seconds
                }
                checking = false
            }
        },
    )
}
