package com.hisabbondhu.app.ui.screens.reports

import android.widget.Toast
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.GridOn
import androidx.compose.material.icons.rounded.ListAlt
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.hisabbondhu.app.R
import com.hisabbondhu.app.ui.appContainer
import com.hisabbondhu.app.ui.components.NavRow
import com.hisabbondhu.app.ui.components.RowDivider
import com.hisabbondhu.app.ui.components.SectionCard
import com.hisabbondhu.app.ui.nav.Routes
import com.hisabbondhu.app.util.Exporter
import com.hisabbondhu.app.util.Share
import kotlinx.coroutines.launch

/** Taking the data out: Excel and CSV of [range], the full backup, and what a screen adds in [extra]. */
@Composable
fun ExportCard(nav: NavHostController, periodText: String, range: () -> Pair<Long, Long>, extra: @Composable () -> Unit = {}) {
    val context = LocalContext.current
    val container = appContainer()
    val scope = rememberCoroutineScope()
    SectionCard(title = stringResource(R.string.export_data), contentPadding = PaddingValues(vertical = 8.dp)) {
        NavRow(Icons.Rounded.ListAlt, stringResource(R.string.all_transactions)) { nav.navigate(Routes.TRANSACTIONS) }
        RowDivider()
        extra()
        NavRow(Icons.Rounded.GridOn, stringResource(R.string.export_xlsx), periodText, tag = "export_xlsx") {
            scope.launch {
                val (from, to) = range()
                val file = Exporter.xlsx(context, container, from, to)
                Share.file(context, file, Exporter.XLSX_MIME, context.getString(R.string.export_xlsx))
            }
        }
        RowDivider()
        NavRow(Icons.Rounded.TableChart, stringResource(R.string.export_csv), periodText) {
            scope.launch {
                val (from, to) = range()
                val file = Exporter.transactionsCsv(context, container, from, to)
                Share.file(context, file, "text/csv", context.getString(R.string.export_csv))
            }
        }
        RowDivider()
        NavRow(Icons.Rounded.Backup, stringResource(R.string.export_backup), stringResource(R.string.export_backup_desc)) {
            scope.launch {
                val file = Exporter.fullBackupJson(context, container)
                Share.file(context, file, "application/json", context.getString(R.string.export_backup))
                Toast.makeText(context, R.string.backup_ready, Toast.LENGTH_SHORT).show()
            }
        }
    }
}
