package com.hisabbondhu.app.ui.screens.lists

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.hisabbondhu.app.R
import com.hisabbondhu.app.domain.BookConfig
import com.hisabbondhu.app.domain.BookList
import com.hisabbondhu.app.ui.LocalBook
import com.hisabbondhu.app.ui.appContainer
import com.hisabbondhu.app.ui.categoryIcon
import com.hisabbondhu.app.ui.categoryIcons
import com.hisabbondhu.app.ui.itemLabel
import kotlinx.coroutines.launch

/**
 * The chips of one list (categories, or who it was for) plus "New".
 * [selected] is always offered, even if it was hidden or removed meanwhile.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChoiceChips(list: BookList, selected: String?, without: String? = null, onSelect: (String?) -> Unit) {
    val book = LocalBook.current
    var adding by remember { mutableStateOf(false) }
    val choices = book.config.choices(book.kind, list).minus(setOfNotNull(without)).let { if (selected != null && selected !in it) it + selected else it }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        choices.forEach { key ->
            FilterChip(
                selected = selected == key,
                // Who it was for is optional: a second tap takes it off.
                onClick = { onSelect(if (list == BookList.MEMBER && selected == key) null else key) },
                label = { Text(list.itemLabel(key)) },
                leadingIcon = if (list == BookList.MEMBER) null else {
                    { Icon(categoryIcon(key, book.config), null, Modifier.size(18.dp)) }
                },
            )
        }
        if (book.owner) AssistChip(
            onClick = { adding = true },
            label = { Text(stringResource(R.string.new_item)) },
            leadingIcon = { Icon(Icons.Rounded.Add, null, Modifier.size(18.dp)) },
            modifier = Modifier.testTag("add_${list.key}"),
        )
    }
    if (adding) NewItemDialog(list, onAdded = { adding = false; onSelect(it) }, onDismiss = { adding = false })
}

/** Asks for a name (and an icon for a category) and saves it in the owner's list. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NewItemDialog(list: BookList, onAdded: (String) -> Unit, onDismiss: () -> Unit) {
    val container = appContainer()
    val scope = rememberCoroutineScope()
    var name by rememberSaveable { mutableStateOf("") }
    var icon by rememberSaveable { mutableStateOf(BookConfig.OTHER) }
    var error by remember { mutableStateOf(false) }
    val member = list == BookList.MEMBER

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (member) R.string.add_member else R.string.add_category)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(BookConfig.MAX_NAME); error = false },
                    label = { Text(stringResource(if (member) R.string.name else R.string.category_name)) },
                    isError = error,
                    supportingText = if (error) { { Text(stringResource(R.string.error_item_exists)) } } else null,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier.fillMaxWidth().testTag("new_item_name"),
                )
                if (!member) {
                    Spacer(Modifier.height(12.dp))
                    Text(stringResource(R.string.choose_icon), style = MaterialTheme.typography.labelLarge)
                    Spacer(Modifier.height(8.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        categoryIcons.forEach { (key, image) ->
                            val on = icon == key
                            Surface(
                                onClick = { icon = key },
                                shape = CircleShape,
                                color = if (on) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                                border = if (on) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
                                modifier = Modifier.size(48.dp).semantics { contentDescription = key; selected = on },
                            ) { Icon(image, null, Modifier.padding(12.dp)) }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    scope.launch {
                        if (container.book.add(list, name, icon)) onAdded(BookConfig.cleanName(name)) else error = true
                    }
                },
                modifier = Modifier.testTag("new_item_save"),
            ) { Text(stringResource(R.string.save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
