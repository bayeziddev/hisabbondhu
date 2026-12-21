package com.hisabbondhu.app.ui.screens.shared

import androidx.annotation.StringRes
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hisabbondhu.app.R
import com.hisabbondhu.app.data.remote.SessionExpiredException
import com.hisabbondhu.app.data.remote.apiErrorCode
import com.hisabbondhu.app.domain.TxType
import com.hisabbondhu.app.ui.theme.LocalMoneyColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.io.IOException

/** Runs one request at a time and keeps what went wrong as a text to show. */
abstract class SharedViewModel : ViewModel() {
    var busy by mutableStateOf(false)
        private set
    var error by mutableStateOf<Int?>(null)

    protected fun run(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = null
        viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = sharedError(e)
            } finally {
                busy = false
            }
        }
    }
}

@StringRes
fun sharedError(e: Exception): Int = when (e) {
    is SessionExpiredException -> R.string.err_session_expired
    is IOException -> R.string.err_network
    else -> when (e.apiErrorCode()) {
        "invalid_code", "code_not_found" -> R.string.shared_error_code
        "own_ledger" -> R.string.shared_error_own
        "too_many_shared" -> R.string.shared_error_many
        "already_shared" -> R.string.share_ledger_error_taken
        "party_not_found" -> R.string.share_ledger_error_party
        "share_not_found" -> R.string.shared_error_gone
        "too_many_tries", "rate_limited" -> R.string.err_rate_limited
        else -> R.string.err_server
    }
}

/** The balance from the customer's side. */
@Composable
fun myBalance(paisa: Long): Pair<String, Color> {
    val mc = LocalMoneyColors.current
    return when {
        paisa > 0 -> stringResource(R.string.shared_you_owe) to mc.negative
        paisa < 0 -> stringResource(R.string.shared_you_get) to mc.positive
        else -> stringResource(R.string.balance_settled) to MaterialTheme.colorScheme.onSurfaceVariant
    }
}

/** What the shop calls a sale is a purchase for the customer. */
@StringRes
fun mySide(type: String): Int = when (runCatching { TxType.valueOf(type) }.getOrNull()) {
    TxType.SALE -> R.string.shared_bought
    TxType.PAYMENT_IN -> R.string.shared_paid
    TxType.PAYMENT_OUT -> R.string.shared_received
    TxType.SALE_RETURN -> R.string.shared_returned
    TxType.PURCHASE -> R.string.shared_sold
    TxType.PURCHASE_RETURN -> R.string.shared_took_back
    else -> R.string.shared_other
}
