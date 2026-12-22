package com.hisabbondhu.app.ui.screens.books

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.GroupAdd
import androidx.compose.material.icons.rounded.HourglassTop
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.hisabbondhu.app.R
import com.hisabbondhu.app.data.prefs.BookSlot
import com.hisabbondhu.app.data.remote.dto.JoinRequestDto
import com.hisabbondhu.app.data.repo.BooksRepository
import com.hisabbondhu.app.domain.BookKind
import com.hisabbondhu.app.ui.appContainer
import com.hisabbondhu.app.ui.components.NavRow
import com.hisabbondhu.app.ui.nav.Routes
import kotlinx.coroutines.launch

@StringRes
fun BookKind.labelRes(): Int = when (this) {
    BookKind.SHOP -> R.string.kind_shop
    BookKind.PERSONAL -> R.string.kind_personal
    BookKind.MESS -> R.string.kind_mess
}

val BookKind.icon: ImageVector get() = when (this) {
    BookKind.SHOP -> Icons.Rounded.Storefront
    BookKind.PERSONAL -> Icons.Rounded.Person
    BookKind.MESS -> Icons.Rounded.Restaurant
}

/** All books of the account: tap one to open it, or start a new one. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BooksSheet(nav: NavHostController, onClose: () -> Unit) {
    val container = appContainer()
    val books by container.books.all.collectAsStateWithLifecycle(initialValue = emptyList())
    // Books made on another phone show up while the list is open.
    LaunchedEffect(Unit) {
        if (container.connectivity.isOnline()) runCatching { container.syncEngine.refreshBooks() }
    }
    val scope = rememberCoroutineScope()
    var waiting by remember { mutableStateOf<List<JoinRequestDto>>(emptyList()) }
    LaunchedEffect(Unit) {
        if (container.connectivity.isOnline()) runCatching { waiting = container.books.joinRequests() }
    }
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        BookList(
            books = books,
            openFile = container.show().file,
            onOpen = { file ->
                onClose()
                if (file != container.show().file) container.appScope.launch { container.books.open(file) }
            },
            onNew = { onClose(); nav.navigate(Routes.bookNew()) },
            onJoin = { onClose(); nav.navigate(Routes.bookNew(join = true)) },
            waiting = waiting,
            onCancel = { id -> scope.launch { runCatching { container.books.cancelJoin(id) }.onSuccess { waiting = waiting.filter { it.id != id } } } },
        )
    }
}

@Composable
fun BookList(
    books: List<BookSlot>,
    openFile: String,
    onOpen: (String) -> Unit,
    onNew: () -> Unit,
    onJoin: () -> Unit = {},
    waiting: List<JoinRequestDto> = emptyList(),
    onCancel: (String) -> Unit = {},
) {
    Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding()) {
        Text(stringResource(R.string.books_title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
        books.forEach { slot ->
            val kind = BookKind.of(slot.profile.kind)
            NavRow(
                icon = kind.icon,
                title = slot.profile.name,
                subtitle = stringResource(kind.labelRes()),
                trailing = {
                    if (slot.file == openFile) Icon(Icons.Rounded.CheckCircle, stringResource(R.string.books_open_now), tint = MaterialTheme.colorScheme.primary)
                },
                tag = "book_${slot.profile.id}",
            ) { onOpen(slot.file) }
        }
        waiting.forEach { request ->
            NavRow(
                Icons.Rounded.HourglassTop, request.name.orEmpty(), stringResource(R.string.mess_join_waiting),
                trailing = { TextButton(onClick = { onCancel(request.id) }) { Text(stringResource(R.string.cancel)) } },
            ) {}
        }
        NavRow(Icons.Rounded.GroupAdd, stringResource(R.string.mess_join), stringResource(R.string.mess_join_desc), tag = "mess_join", onClick = onJoin)
        if (books.count { it.own } < BooksRepository.MAX) {
            NavRow(Icons.Rounded.Add, stringResource(R.string.books_new), stringResource(R.string.books_new_desc), tag = "book_new", onClick = onNew)
        } else {
            Text(
                stringResource(R.string.books_full),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(16.dp),
            )
        }
        Spacer(Modifier.height(16.dp))
    }
}
