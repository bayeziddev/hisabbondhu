package com.hisabbondhu.app.ui.screens.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hisabbondhu.app.AppContainer
import com.hisabbondhu.app.core.Dates
import com.hisabbondhu.app.core.ReportPeriod
import com.hisabbondhu.app.data.local.DueTotals
import com.hisabbondhu.app.data.local.PeriodSummary
import com.hisabbondhu.app.data.local.TxRow
import com.hisabbondhu.app.ui.components.SyncUiState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn

data class HomeUi(
    val businessName: String = "",
    val today: PeriodSummary = PeriodSummary.EMPTY,
    val dues: DueTotals = DueTotals(0, 0),
    val cashBalance: Long = 0,
    val lowStock: Int = 0,
    val recent: List<TxRow> = emptyList(),
    val online: Boolean = true,
    val sync: SyncUiState = SyncUiState.OFFLINE_ONLY,
    val pending: Int = 0,
    val loaded: Boolean = false,
)

fun syncUiState(loggedIn: Boolean, online: Boolean, running: Boolean, pending: Int, lastError: String?, rejected: Int = 0): SyncUiState = when {
    !loggedIn -> SyncUiState.OFFLINE_ONLY
    running -> SyncUiState.SYNCING
    !online && pending > 0 -> SyncUiState.OFFLINE_PENDING
    rejected > 0 -> SyncUiState.ERROR
    lastError != null && lastError != "network" -> SyncUiState.ERROR
    pending > 0 -> SyncUiState.PENDING
    else -> SyncUiState.SYNCED
}

data class HomeSync(
    val state: SyncUiState = SyncUiState.OFFLINE_ONLY,
    val pending: Int = 0,
    val online: Boolean = true,
)

/** What the sync chip and the offline banner show on both home screens. */
fun homeSync(c: AppContainer): Flow<HomeSync> = combine(
    c.settings.auth, c.connectivity.online, c.scheduler.running, c.ledger.pending(), c.settings.syncInfo,
) { auth, online, running, pending, info ->
    HomeSync(syncUiState(auth.loggedIn, online, running, pending.total, info.lastError, pending.rejected), pending.total, online)
}

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModel(c: AppContainer) : ViewModel() {
    private val money = combine(
        Dates.today().flatMapLatest { day -> Dates.range(ReportPeriod.TODAY, day).let { (from, to) -> c.ledger.summary(from, to) } },
        c.ledger.dueTotals(),
        c.ledger.balanceByMethod(),
        c.settings.business,
        c.ledger.lowStockCount(),
    ) { today, dues, methods, biz, low ->
        HomeUi(
            businessName = biz?.name.orEmpty(),
            today = today,
            dues = dues,
            cashBalance = (biz?.openingCashPaisa ?: 0) + methods.sumOf { it.amount },
            lowStock = low,
        )
    }

    val ui: StateFlow<HomeUi> = combine(money, c.ledger.recent(8), homeSync(c)) { m, recent, s ->
        m.copy(recent = recent, sync = s.state, pending = s.pending, online = s.online, loaded = true)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeUi())
}
