package com.hisabbondhu.app.ui.nav

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Calculate
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.hisabbondhu.app.AppContainer
import com.hisabbondhu.app.R
import com.hisabbondhu.app.data.prefs.LockSettings
import com.hisabbondhu.app.domain.BookKind
import com.hisabbondhu.app.domain.BookRole
import com.hisabbondhu.app.domain.PartyType
import com.hisabbondhu.app.domain.TxType
import com.hisabbondhu.app.ui.Book
import com.hisabbondhu.app.ui.LocalBengali
import com.hisabbondhu.app.ui.LocalBook
import com.hisabbondhu.app.ui.appContainer
import com.hisabbondhu.app.ui.screens.home.HomeScreen
import com.hisabbondhu.app.ui.screens.home.PersonalHomeScreen
import com.hisabbondhu.app.ui.screens.lists.ListsScreen
import com.hisabbondhu.app.ui.screens.lock.AppLockScreen
import com.hisabbondhu.app.ui.screens.lock.LockScreen
import com.hisabbondhu.app.ui.screens.mess.MealsScreen
import com.hisabbondhu.app.ui.screens.mess.MemberEditScreen
import com.hisabbondhu.app.ui.screens.mess.MemberScreen
import com.hisabbondhu.app.ui.screens.mess.MembersScreen
import com.hisabbondhu.app.ui.screens.mess.MessEntryScreen
import com.hisabbondhu.app.ui.screens.mess.MessHomeScreen
import com.hisabbondhu.app.ui.screens.mess.MessMonthScreen
import com.hisabbondhu.app.ui.screens.mess.MessBoardScreen
import com.hisabbondhu.app.ui.screens.shared.ShareLedgerScreen
import com.hisabbondhu.app.ui.screens.shared.SharedLedgerScreen
import com.hisabbondhu.app.ui.screens.shared.SharedLedgersScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import com.hisabbondhu.app.ui.screens.mess.MessRulesScreen
import com.hisabbondhu.app.ui.screens.more.AccountScreen
import com.hisabbondhu.app.ui.screens.more.ContactScreen
import com.hisabbondhu.app.ui.screens.more.DeleteDataScreen
import com.hisabbondhu.app.ui.screens.more.LegalScreen
import com.hisabbondhu.app.ui.screens.more.MoreScreen
import com.hisabbondhu.app.ui.screens.more.ReferralScreen
import com.hisabbondhu.app.ui.screens.onboarding.AuthScreen
import com.hisabbondhu.app.ui.screens.onboarding.BusinessSetupScreen
import com.hisabbondhu.app.ui.screens.onboarding.LanguageScreen
import com.hisabbondhu.app.ui.screens.onboarding.ProfileScreen
import com.hisabbondhu.app.ui.screens.parties.PartiesScreen
import com.hisabbondhu.app.ui.screens.parties.PartyDetailScreen
import com.hisabbondhu.app.ui.screens.parties.PartyEditScreen
import com.hisabbondhu.app.ui.screens.plan.BillEditScreen
import com.hisabbondhu.app.ui.screens.plan.BillsScreen
import com.hisabbondhu.app.ui.screens.plan.BudgetScreen
import com.hisabbondhu.app.ui.screens.products.ProductDetailScreen
import com.hisabbondhu.app.ui.screens.products.ProductEditScreen
import com.hisabbondhu.app.ui.screens.products.ProductsScreen
import com.hisabbondhu.app.ui.screens.reports.PersonalReportScreen
import com.hisabbondhu.app.ui.screens.reports.ReportsScreen
import com.hisabbondhu.app.ui.screens.tx.TransactionsScreen
import com.hisabbondhu.app.ui.screens.tx.TxDetailScreen
import com.hisabbondhu.app.ui.screens.tx.TxEntryScreen
import com.hisabbondhu.app.ui.toBook
import com.hisabbondhu.app.widget.QuickEntryWidget
import kotlinx.coroutines.flow.filterNotNull

enum class StartState { Language, Auth, Profile, Setup, Main }

object Routes {
    const val HOME = "home"
    const val PARTIES = "parties"
    const val PRODUCTS = "products"
    const val REPORTS = "reports"
    const val MORE = "more"

    const val PARTY = "party/{id}"
    fun party(id: String) = "party/$id"

    const val PARTY_EDIT = "partyEdit?type={type}&id={id}"
    fun partyEdit(type: PartyType, id: String? = null) =
        "partyEdit?type=${type.name}" + (id?.let { "&id=$it" } ?: "")

    const val PRODUCT = "product/{id}"
    fun product(id: String) = "product/$id"

    const val PRODUCT_EDIT = "productEdit?id={id}"
    fun productEdit(id: String? = null) = "productEdit" + (id?.let { "?id=$it" } ?: "")

    const val TX_NEW = "txNew/{type}?partyId={partyId}&productId={productId}&billId={billId}&category={category}"
    /** [category]: mess only, a built-in key. */
    fun txNew(type: TxType, partyId: String? = null, productId: String? = null, billId: String? = null, category: String? = null): String {
        val params = listOfNotNull(
            partyId?.let { "partyId=$it" }, productId?.let { "productId=$it" }, billId?.let { "billId=$it" }, category?.let { "category=$it" },
        )
        return "txNew/${type.name}" + if (params.isEmpty()) "" else params.joinToString("&", prefix = "?")
    }

    const val TX = "tx/{id}"
    fun tx(id: String) = "tx/$id"

    const val TRANSACTIONS = "transactions"
    const val BUSINESS = "business"
    const val BOOK_NEW = "bookNew?join={join}"
    /** [join]: start with entering the code of a mess. */
    fun bookNew(join: Boolean = false) = "bookNew?join=$join"

    const val MEALS = "meals"
    const val MESS_RULES = "messRules"
    const val MESS_BOARD = "messBoard"
    const val SHARED = "shared"
    const val SHARED_LEDGER = "sharedLedger/{id}"
    fun sharedLedger(id: String) = "sharedLedger/$id"
    const val SHARE_LEDGER = "shareLedger/{id}"
    /** [id]: the customer who may see their own account. */
    fun shareLedger(id: String) = "shareLedger/$id"
    const val LISTS = "lists"
    const val BUDGET = "budget"
    const val BILLS = "bills"
    const val BILL_EDIT = "billEdit?id={id}"
    fun billEdit(id: String? = null) = "billEdit" + (id?.let { "?id=$it" } ?: "")
    const val APP_LOCK = "appLock"
    const val ACCOUNT = "account"
    const val PROFILE = "profile"
    const val CONTACT = "contact"
    const val REFERRAL = "referral"
    const val DELETE = "deleteData"
    const val LEGAL = "legal/{page}"
    fun legal(page: String) = "legal/$page"
}

private data class Tab(val route: String, @StringRes val label: Int, val icon: ImageVector)

private val tabs = listOf(
    Tab(Routes.HOME, R.string.nav_home, Icons.Rounded.Home),
    Tab(Routes.PARTIES, R.string.nav_khata, Icons.Rounded.Groups),
    Tab(Routes.PRODUCTS, R.string.nav_products, Icons.Rounded.Inventory2),
    Tab(Routes.REPORTS, R.string.nav_reports, Icons.Rounded.BarChart),
    Tab(Routes.MORE, R.string.nav_more, Icons.Rounded.MoreHoriz),
)

private val messTabs = listOf(
    tabs.first(),
    Tab(Routes.MEALS, R.string.mess_meals, Icons.Rounded.Restaurant),
    Tab(Routes.PARTIES, R.string.mess_members, Icons.Rounded.Groups),
    Tab(Routes.REPORTS, R.string.mess_month_tab, Icons.Rounded.Calculate),
    tabs.last(),
)

/** The app, or the lock screen in its place. What was open (and half written) is still there after unlocking. */
@Composable
fun LockedAppRoot(container: AppContainer, start: StartState, lock: LockSettings) {
    val app = rememberSaveableStateHolder()
    if (start == StartState.Main && lock.on && !container.appLock.unlocked) {
        LockScreen(lock.biometric)
    } else {
        app.SaveableStateProvider("app") { AppRoot(container, start) }
    }
}

@Composable
fun AppRoot(container: AppContainer, start: StartState) {
    if (start == StartState.Main) return MainNav()
    CenteredColumn(FORM_WIDTH) {
        when (start) {
            StartState.Language -> LanguageScreen()
            StartState.Auth -> AuthScreen()
            StartState.Profile -> ProfileScreen()
            else -> BusinessSetupScreen()
        }
    }
}

/** Tablets, and phones on their side: tabs at the side, and lines that do not run across the whole screen. */
private const val WIDE_FROM_DP = 600
private val CONTENT_WIDTH = 840.dp
private val FORM_WIDTH = 600.dp

/** Never wider than [max], in the middle. On a phone it is simply the screen. */
@Composable
private fun CenteredColumn(max: Dp, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(modifier.fillMaxSize().background(MaterialTheme.colorScheme.background), contentAlignment = Alignment.TopCenter) {
        Box(Modifier.widthIn(max = max).fillMaxSize()) { content() }
    }
}

@Composable
private fun SideTabs(tabs: List<Tab>, route: String?, onSelect: (Tab) -> Unit) {
    NavigationRail(Modifier.testTag("side_tabs"), containerColor = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.fillMaxHeight().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically)) {
            tabs.forEach { tab ->
                NavigationRailItem(
                    selected = route == tab.route,
                    modifier = Modifier.testTag("tab_${tab.route}"),
                    onClick = { onSelect(tab) },
                    icon = { Icon(tab.icon, contentDescription = null) },
                    label = { Text(stringResource(tab.label)) },
                )
            }
        }
    }
}

fun NavHostController.switchTab(route: String) {
    navigate(route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

@Composable
private fun MainNav() {
    val container = appContainer()
    val slot by container.settings.openBook.collectAsStateWithLifecycle(initialValue = null)
    // Wait for the book, so a personal user never sees the shop home flash by.
    val open = slot ?: return
    val screens = viewModel<BookScreens>()
    // Another book starts from its own home, with nothing left of the one before.
    key(open.file) {
        remember { container.show(open.file) }
        val owner = remember { screens.owner(open.file) }
        LaunchedEffect(Unit) { screens.keepOnly(open.file) }
        val book = remember(open.profile, open.role, open.me) { open.profile.toBook(BookRole.of(open.role), open.me) }
        val context = LocalContext.current
        LaunchedEffect(open.profile.name, open.profile.kind, LocalBengali.current) { QuickEntryWidget.refresh(context) }
        CompositionLocalProvider(LocalBook provides book, LocalViewModelStoreOwner provides owner) { BookNav(book) }
    }
}

/** Screen data of the open book; that of the book before is dropped. */
class BookScreens : ViewModel() {
    private class Owner : ViewModelStoreOwner {
        override val viewModelStore = ViewModelStore()
    }

    private val owners = mutableMapOf<String, Owner>()

    fun owner(file: String): ViewModelStoreOwner = owners.getOrPut(file) { Owner() }

    fun keepOnly(file: String) {
        (owners.keys - file).forEach { owners.remove(it)?.viewModelStore?.clear() }
    }

    override fun onCleared() = owners.values.forEach { it.viewModelStore.clear() }
}

@Composable
private fun BookNav(book: Book) {
    val tabs = when (book.kind) {
        BookKind.SHOP -> tabs
        BookKind.PERSONAL -> tabs.filter { it.route != Routes.PRODUCTS }
        BookKind.MESS -> messTabs
    }
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    val container = appContainer()
    LaunchedEffect(route) { route?.let(container.usage::screen) }
    // After the graph is set (this effect runs once the NavHost below is composed).
    LaunchedEffect(Unit) {
        container.entryToOpen.filterNotNull().collect { type ->
            container.entryToOpen.value = null
            nav.navigate(Routes.txNew(type)) { launchSingleTop = true }
        }
    }
    // Installed from a shop's invitation: straight to where the code is entered.
    LaunchedEffect(Unit) {
        withContext(Dispatchers.Main) {
            if (container.settings.khataFromInstall.first() != null) nav.navigate(Routes.SHARED) { launchSingleTop = true }
        }
    }
    val showBar = tabs.any { it.route == route }
    val wide = LocalConfiguration.current.screenWidthDp >= WIDE_FROM_DP

    Scaffold(
        bottomBar = {
            if (showBar && !wide) {
                NavigationBar {
                    tabs.forEach { tab ->
                        NavigationBarItem(
                            selected = route == tab.route,
                            modifier = Modifier.testTag("tab_${tab.route}"),
                            onClick = { nav.switchTab(tab.route) },
                            icon = { Icon(tab.icon, contentDescription = null) },
                            label = { Text(stringResource(tab.label)) },
                        )
                    }
                }
            }
        },
    ) { padding ->
        val bottom = PaddingValues(bottom = padding.calculateBottomPadding())
        Row(Modifier.fillMaxSize().padding(bottom).consumeWindowInsets(bottom)) {
            if (showBar && wide) SideTabs(tabs, route) { nav.switchTab(it.route) }
            // The month of a mess is a table: it gets all the room there is.
            CenteredColumn(if (route == Routes.MEALS) Dp.Unspecified else CONTENT_WIDTH, Modifier.weight(1f)) {
                NavHost(
                    navController = nav,
                    startDestination = Routes.HOME,
                ) {
                    composable(Routes.HOME) { if (book.mess) MessHomeScreen(nav) else if (book.personal) PersonalHomeScreen(nav) else HomeScreen(nav) }
                    composable(Routes.MEALS) { MealsScreen() }
                    composable(Routes.PARTIES) { if (book.mess) MembersScreen(nav) else PartiesScreen(nav) }
                    composable(Routes.PRODUCTS) { ProductsScreen(nav) }
                    composable(Routes.REPORTS) { if (book.mess) MessMonthScreen(nav) else if (book.personal) PersonalReportScreen(nav) else ReportsScreen(nav) }
                    composable(Routes.MORE) { MoreScreen(nav) }

                    composable(Routes.PARTY, listOf(navArgument("id") { type = NavType.StringType })) {
                        if (book.mess) MemberScreen(nav, it.arguments?.getString("id").orEmpty()) else PartyDetailScreen(nav)
                    }
                    composable(
                        Routes.PARTY_EDIT,
                        listOf(
                            navArgument("type") { type = NavType.StringType; defaultValue = PartyType.CUSTOMER.name },
                            navArgument("id") { type = NavType.StringType; nullable = true; defaultValue = null },
                        ),
                    ) { if (book.mess) MemberEditScreen(nav, it.arguments?.getString("id")) else PartyEditScreen(nav) }

                    composable(Routes.PRODUCT, listOf(navArgument("id") { type = NavType.StringType })) { ProductDetailScreen(nav) }
                    composable(
                        Routes.PRODUCT_EDIT,
                        listOf(navArgument("id") { type = NavType.StringType; nullable = true; defaultValue = null }),
                    ) { ProductEditScreen(nav) }

                    composable(
                        Routes.TX_NEW,
                        listOf(
                            navArgument("type") { type = NavType.StringType },
                            navArgument("partyId") { type = NavType.StringType; nullable = true; defaultValue = null },
                            navArgument("productId") { type = NavType.StringType; nullable = true; defaultValue = null },
                            navArgument("billId") { type = NavType.StringType; nullable = true; defaultValue = null },
                            navArgument("category") { type = NavType.StringType; nullable = true; defaultValue = null },
                        ),
                    ) { if (book.mess) MessEntryScreen(nav) else TxEntryScreen(nav) }
                    composable(Routes.TX, listOf(navArgument("id") { type = NavType.StringType })) { TxDetailScreen(nav) }
                    composable(Routes.TRANSACTIONS) { TransactionsScreen(nav) }

                    composable(Routes.BUSINESS) { BusinessSetupScreen(editMode = true, onDone = { nav.popBackStack() }) }
                    composable(Routes.BOOK_NEW, listOf(navArgument("join") { type = NavType.BoolType; defaultValue = false })) {
                        BusinessSetupScreen(newBook = true, joinMess = it.arguments?.getBoolean("join") == true, onDone = { nav.popBackStack() })
                    }
                    composable(Routes.MESS_RULES) { MessRulesScreen(nav) }
                    composable(Routes.MESS_BOARD) { MessBoardScreen(nav) }
                    composable(Routes.SHARED) { SharedLedgersScreen(nav) }
                    composable(Routes.SHARED_LEDGER) { SharedLedgerScreen(nav) }
                    composable(Routes.SHARE_LEDGER) { ShareLedgerScreen(nav) }
                    composable(Routes.LISTS) { ListsScreen(nav) }
                    composable(Routes.BUDGET) { BudgetScreen(nav) }
                    composable(Routes.BILLS) { BillsScreen(nav) }
                    composable(
                        Routes.BILL_EDIT,
                        listOf(navArgument("id") { type = NavType.StringType; nullable = true; defaultValue = null }),
                    ) { BillEditScreen(nav, it.arguments?.getString("id")) }
                    composable(Routes.APP_LOCK) { AppLockScreen(nav) }
                    composable(Routes.ACCOUNT) { AccountScreen(nav) }
                    composable(Routes.PROFILE) { ProfileScreen(editMode = true, onDone = { nav.popBackStack() }) }
                    composable(Routes.CONTACT) { ContactScreen(nav) }
                    composable(Routes.REFERRAL) { ReferralScreen(nav) }
                    composable(Routes.DELETE) { DeleteDataScreen(nav) }
                    composable(Routes.LEGAL, listOf(navArgument("page") { type = NavType.StringType })) {
                        LegalScreen(nav, it.arguments?.getString("page") ?: "privacy")
                    }
                }
            }
        }
    }
}
