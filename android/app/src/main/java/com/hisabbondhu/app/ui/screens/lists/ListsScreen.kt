package com.hisabbondhu.app.ui.screens.lists

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.hisabbondhu.app.R
import com.hisabbondhu.app.domain.BookConfig
import com.hisabbondhu.app.domain.BookList
import com.hisabbondhu.app.ui.LocalBook
import com.hisabbondhu.app.ui.appContainer
import com.hisabbondhu.app.ui.categoryIcon
import com.hisabbondhu.app.ui.components.AppTopBar
import com.hisabbondhu.app.ui.components.IconBadge
import com.hisabbondhu.app.ui.itemLabel
import kotlinx.coroutines.launch

/** Expense and income categories and family members: hide the built-in ones, add and remove own ones. */
@Composable
fun ListsScreen(nav: NavHostController) {
    val book = LocalBook.current
    val repo = appContainer().book
    val scope = rememberCoroutineScope()
    val lists = if (book.personal) BookList.entries else listOf(BookList.EXPENSE)
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var adding by remember { mutableStateOf(false) }
    val list = lists[tab.coerceAtMost(lists.lastIndex)]
    val icon = @Composable { key: String ->
        IconBadge(if (list == BookList.MEMBER) Icons.Rounded.Person else categoryIcon(key, book.config), MaterialTheme.colorScheme.primary, 38.dp, 20.dp)
    }

    Scaffold(
        topBar = {
            AppTopBar(stringResource(if (book.personal) R.string.lists_title else R.string.lists_title_shop), onBack = { nav.popBackStack() })
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { adding = true },
                icon = { Icon(Icons.Rounded.Add, null) },
                text = { Text(stringResource(if (list == BookList.MEMBER) R.string.add_member else R.string.add_category)) },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (lists.size > 1) {
                TabRow(selectedTabIndex = lists.indexOf(list)) {
                    lists.forEachIndexed { i, l ->
                        val title = when (l) {
                            BookList.EXPENSE -> R.string.list_expense
                            BookList.INCOME -> R.string.list_income
                            BookList.MEMBER -> R.string.list_member
                        }
                        Tab(selected = l == list, onClick = { tab = i }, text = { Text(stringResource(title)) })
                    }
                }
            }
            LazyColumn(contentPadding = PaddingValues(bottom = 96.dp)) {
                item {
                    Text(
                        stringResource(R.string.list_help),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp),
                    )
                }
                items(book.config.own(list), key = { "own:" + it.name }) { item ->
                    ItemRow({ icon(item.name) }, item.name) {
                        IconButton(onClick = { scope.launch { repo.remove(list, item.name) } }) {
                            Icon(Icons.Rounded.Delete, stringResource(R.string.delete), tint = MaterialTheme.colorScheme.error)
                        }
                    }
                }
                items(BookConfig.defaults(book.kind, list), key = { "key:$it" }) { key ->
                    val label = list.itemLabel(key)
                    ItemRow({ icon(key) }, label) {
                        if (key != BookConfig.OTHER) { // always needed as the fallback
                            Switch(
                                checked = !book.config.isHidden(list, key),
                                onCheckedChange = { on -> scope.launch { repo.setHidden(list, key, !on) } },
                                modifier = Modifier.semantics { contentDescription = label },
                            )
                        }
                    }
                }
            }
        }
    }
    if (adding) NewItemDialog(list, onAdded = { adding = false }, onDismiss = { adding = false })
}

@Composable
private fun ItemRow(icon: @Composable () -> Unit, label: String, action: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        icon()
        Spacer(Modifier.width(14.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        action()
    }
}
