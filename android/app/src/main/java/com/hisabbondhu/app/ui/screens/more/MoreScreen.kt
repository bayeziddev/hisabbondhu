package com.hisabbondhu.app.ui.screens.more

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.CardGiftcard
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.Chat
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.DonutLarge
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.EventRepeat
import androidx.compose.material.icons.rounded.Gavel
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.LibraryBooks
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Policy
import androidx.compose.material.icons.rounded.Rule
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.SupportAgent
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.hisabbondhu.app.BuildConfig
import com.hisabbondhu.app.R
import com.hisabbondhu.app.data.prefs.LockSettings
import com.hisabbondhu.app.sync.Notifications
import com.hisabbondhu.app.ui.LocalBengali
import com.hisabbondhu.app.ui.LocalBook
import com.hisabbondhu.app.ui.appContainer
import com.hisabbondhu.app.ui.businessTypeRes
import com.hisabbondhu.app.ui.components.AppTopBar
import com.hisabbondhu.app.ui.components.NameAvatar
import com.hisabbondhu.app.ui.components.NavRow
import com.hisabbondhu.app.ui.components.RowDivider
import com.hisabbondhu.app.ui.components.SectionCard
import com.hisabbondhu.app.ui.screens.books.labelRes
import com.hisabbondhu.app.ui.nav.Routes
import com.hisabbondhu.app.ui.screens.books.BooksSheet
import com.hisabbondhu.app.util.Share
import com.hisabbondhu.app.widget.QuickEntryWidget
import kotlinx.coroutines.launch

@Composable
fun MoreScreen(nav: NavHostController) {
    val container = appContainer()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val business by container.settings.business.collectAsStateWithLifecycle<com.hisabbondhu.app.data.prefs.BusinessProfile?>(initialValue = null)
    val auth by container.settings.auth.collectAsStateWithLifecycle<com.hisabbondhu.app.data.prefs.AuthState?>(initialValue = null)
    val reminders by container.settings.remindersEnabled.collectAsStateWithLifecycle(initialValue = true)
    val lock by container.settings.lock.collectAsStateWithLifecycle(initialValue = LockSettings())
    val usageOn by container.settings.usageEnabled.collectAsStateWithLifecycle(initialValue = true)
    val book = LocalBook.current
    var showLanguage by remember { mutableStateOf(false) }
    val canAddWidget = remember { QuickEntryWidget.canAdd(context) }
    var showBooks by remember { mutableStateOf(false) }
    if (showBooks) BooksSheet(nav) { showBooks = false }
    val bengali = LocalBengali.current
    val notifPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }

    Scaffold(topBar = { AppTopBar(stringResource(R.string.nav_more)) }) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                SectionCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        NameAvatar(business?.name ?: "H", 52.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(business?.name.orEmpty(), style = MaterialTheme.typography.titleMedium)
                            val sub = listOfNotNull(
                                business?.ownerName?.takeIf { it.isNotBlank() },
                                if (!book.shop) stringResource(book.kind.labelRes()) else business?.type?.let { stringResource(businessTypeRes(it)) },
                            ).joinToString(" • ")
                            Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (book.owner) IconButton(onClick = { nav.navigate(Routes.BUSINESS) }) { Icon(Icons.Rounded.Edit, stringResource(R.string.edit)) }
                    }
                }
            }
            item {
                SectionCard(contentPadding = PaddingValues(vertical = 8.dp)) {
                    NavRow(Icons.Rounded.LibraryBooks, stringResource(R.string.books_title), stringResource(R.string.books_desc), tag = "nav_books") { showBooks = true }
                    RowDivider()
                    NavRow(Icons.Rounded.Storefront, stringResource(R.string.shared_title), stringResource(R.string.shared_desc), tag = "nav_shared") { nav.navigate(Routes.SHARED) }
                    RowDivider()
                    NavRow(
                        Icons.Rounded.CardGiftcard,
                        stringResource(R.string.referral_title),
                        stringResource(R.string.referral_menu_desc),
                        tag = "nav_referral",
                    ) { nav.navigate(Routes.REFERRAL) }
                }
            }
            if (book.mess) {
                item {
                    SectionCard(title = stringResource(R.string.kind_mess), contentPadding = PaddingValues(vertical = 8.dp)) {
                        NavRow(Icons.Rounded.Campaign, stringResource(R.string.mess_board), stringResource(R.string.mess_board_desc), tag = "nav_mess_board") { nav.navigate(Routes.MESS_BOARD) }
                        RowDivider()
                        NavRow(Icons.Rounded.Rule, stringResource(R.string.mess_rules), stringResource(R.string.mess_rules_desc), tag = "nav_mess_rules") { nav.navigate(Routes.MESS_RULES) }
                        book.me?.let { me ->
                            RowDivider()
                            NavRow(Icons.Rounded.Person, stringResource(R.string.mess_my_account), stringResource(R.string.mess_my_account_desc), tag = "nav_mess_me") { nav.navigate(Routes.party(me)) }
                        }
                    }
                }
            }
            item {
                SectionCard(title = stringResource(R.string.section_plan), contentPadding = PaddingValues(vertical = 8.dp)) {
                    if (book.personal) {
                        NavRow(Icons.Rounded.DonutLarge, stringResource(R.string.budget_title), stringResource(R.string.budget_desc), tag = "nav_budget") { nav.navigate(Routes.BUDGET) }
                        RowDivider()
                    }
                    NavRow(Icons.Rounded.EventRepeat, stringResource(R.string.bills_title), stringResource(R.string.bills_desc), tag = "nav_bills") { nav.navigate(Routes.BILLS) }
                }
            }
            item {
                SectionCard(title = stringResource(R.string.section_backup), contentPadding = PaddingValues(vertical = 8.dp)) {
                    NavRow(
                        Icons.Rounded.CloudSync,
                        stringResource(R.string.online_backup_sync),
                        stringResource(R.string.logged_in_as, auth?.email.orEmpty()),
                    ) { nav.navigate(Routes.ACCOUNT) }
                    // Somebody else's mess comes from the server; there is nothing of it to bring back here.
                    if (book.owner) {
                        RowDivider()
                        RestoreBackupRow()
                    }
                }
            }
            item {
                SectionCard(title = stringResource(R.string.section_settings), contentPadding = PaddingValues(vertical = 8.dp)) {
                    NavRow(Icons.Rounded.Language, stringResource(R.string.language), if (bengali) "বাংলা" else "English") { showLanguage = true }
                    RowDivider()
                    if (book.owner) NavRow(
                        Icons.Rounded.Category,
                        stringResource(if (book.shop) R.string.lists_title_shop else if (book.mess) R.string.mess_lists_title else R.string.lists_title),
                        stringResource(R.string.lists_desc),
                        tag = "nav_lists",
                    ) { nav.navigate(Routes.LISTS) }
                    RowDivider()
                    NavRow(
                        Icons.Rounded.Lock,
                        stringResource(R.string.lock_title),
                        stringResource(if (lock.on) R.string.lock_is_on else R.string.lock_is_off),
                        tag = "nav_lock",
                    ) { nav.navigate(Routes.APP_LOCK) }
                    RowDivider()
                    NavRow(
                        Icons.Rounded.Notifications,
                        stringResource(if (book.mess) R.string.mess_reminders else if (book.personal) R.string.due_reminders_personal else R.string.due_reminders),
                        stringResource(R.string.due_reminders_desc),
                        trailing = {
                            Switch(checked = reminders, onCheckedChange = { on ->
                                scope.launch { container.settings.setRemindersEnabled(on) }
                                if (on && Build.VERSION.SDK_INT >= 33 && !Notifications.canNotify(context)) {
                                    notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                                }
                            })
                        },
                    ) { scope.launch { container.settings.setRemindersEnabled(!reminders) } }
                    RowDivider()
                    if (canAddWidget) {
                        NavRow(Icons.Rounded.Widgets, stringResource(R.string.widget_add), stringResource(R.string.widget_desc), tag = "nav_widget") { QuickEntryWidget.add(context) }
                        RowDivider()
                    }
                    NavRow(
                        Icons.Rounded.BarChart,
                        stringResource(R.string.usage_title),
                        stringResource(R.string.usage_desc),
                        trailing = { Switch(checked = usageOn, onCheckedChange = { on -> scope.launch { container.settings.setUsageEnabled(on) } }) },
                        tag = "nav_usage",
                    ) { scope.launch { container.settings.setUsageEnabled(!usageOn) } }
                }
            }
            item {
                SectionCard(title = stringResource(R.string.section_help_legal), contentPadding = PaddingValues(vertical = 8.dp)) {
                    NavRow(Icons.Rounded.SupportAgent, stringResource(R.string.contact_us), stringResource(R.string.contact_us_desc), tag = "nav_contact") { nav.navigate(Routes.CONTACT) }
                    RowDivider()
                    NavRow(Icons.Rounded.Chat, stringResource(R.string.whatsapp_us), "+" + BuildConfig.SUPPORT_WHATSAPP, tint = androidx.compose.ui.graphics.Color(0xFF25D366)) {
                        Share.whatsApp(context, BuildConfig.SUPPORT_WHATSAPP, context.getString(R.string.whatsapp_greeting))
                    }
                    RowDivider()
                    NavRow(Icons.Rounded.Policy, stringResource(R.string.privacy_policy)) { nav.navigate(Routes.legal("privacy")) }
                    RowDivider()
                    NavRow(Icons.Rounded.Gavel, stringResource(R.string.terms)) { nav.navigate(Routes.legal("terms")) }
                    RowDivider()
                    NavRow(Icons.Rounded.VerifiedUser, stringResource(R.string.your_rights)) { nav.navigate(Routes.legal("your-rights")) }
                    RowDivider()
                    NavRow(
                        Icons.Rounded.DeleteForever,
                        stringResource(R.string.delete_account_data),
                        stringResource(R.string.delete_account_data_desc),
                        tint = MaterialTheme.colorScheme.error,
                    ) { nav.navigate(Routes.DELETE) }
                }
            }
            item {
                SectionCard(title = stringResource(R.string.section_about), contentPadding = PaddingValues(vertical = 8.dp)) {
                    NavRow(Icons.Rounded.Star, stringResource(R.string.rate_app)) {
                        val market = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=${Share.PLAY_PACKAGE}"))
                        runCatching { context.startActivity(market) }.onFailure {
                            Share.openUrl(context, Share.PLAY_URL)
                        }
                    }
                    RowDivider()
                    NavRow(Icons.Rounded.Share, stringResource(if (book.shop) R.string.share_app else R.string.share_app_personal)) {
                        Share.text(context, context.getString(if (book.shop) R.string.share_app_text else R.string.share_app_text_personal, Share.PLAY_URL))
                    }
                    RowDivider()
                    NavRow(Icons.Rounded.Info, stringResource(R.string.app_version), BuildConfig.VERSION_NAME, trailing = {}) {
                        nav.navigate(Routes.legal("licenses"))
                    }
                }
            }
            item {
                Text(
                    stringResource(R.string.made_in_bd),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth().padding(8.dp),
                )
            }
        }
    }

    if (showLanguage) {
        AlertDialog(
            onDismissRequest = { showLanguage = false },
            title = { Text(stringResource(R.string.language)) },
            text = {
                Column {
                    listOf("bn" to "বাংলা", "en" to "English").forEach { (tag, label) ->
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            RadioButton(
                                selected = (tag == "bn") == bengali,
                                onClick = {
                                    showLanguage = false
                                    AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(tag))
                                },
                            )
                            Text(label)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showLanguage = false }) { Text(stringResource(R.string.close)) } },
        )
    }
}
